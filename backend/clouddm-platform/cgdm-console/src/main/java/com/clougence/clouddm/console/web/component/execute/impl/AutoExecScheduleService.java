/*
 * Copyright 2026 杭州开云集致科技有限公司
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.clougence.clouddm.console.web.component.execute.impl;

import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.api.common.boot.UnifiedPostConstruct;
import com.clougence.clouddm.console.web.component.approval.ApprovalStateService;
import com.clougence.clouddm.console.web.component.cluster.ConsoleClusterService;
import com.clougence.clouddm.console.web.component.config.ConsoleConfig;
import com.clougence.clouddm.console.web.component.execute.AutoExecService;
import com.clougence.clouddm.console.web.component.execute.rollback.RollbackBackupService;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.platform.dal.access.ExecutionDal;
import com.clougence.clouddm.platform.dal.model.execution.AutoExecJobStatus;
import com.clougence.clouddm.platform.dal.model.execution.DmExecAutoJobDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecRollbackBackupDO;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.ThreadUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class AutoExecScheduleService implements UnifiedPostConstruct {

    private static final int            BACKUP_CLEANUP_BATCH_SIZE = 50;

    @Resource
    private ConsoleClusterService       cluster;

    @Resource
    private ApprovalStateService        approvalStateService;

    @Resource
    private ExecutionDal                executionDal;

    @Resource
    private ConsoleConfig               config;

    @Resource
    private AutoExecService             autoExecService;

    @Resource
    private RollbackBackupService       rollbackBackupService;

    private ThreadPoolExecutor          threadPoolExecutor;

    private ScheduledThreadPoolExecutor scheduledThreadPoolExecutor;

    private Set<Long>                   taskInQueueSet;

    private final AtomicBoolean         inited                    = new AtomicBoolean();

    private boolean                     stopped;

    @Override
    public synchronized void init() {
        if (this.stopped || !inited.compareAndSet(false, true)) {
            return;
        }

        try {
            LinkedBlockingQueue<Runnable> queue = new LinkedBlockingQueue<>(this.config.getAsyncTaskQueueSize());
            ThreadFactory threadFactory = ThreadUtils.daemonThreadFactory(this.getClass().getClassLoader(), "AutoExec-job-%s");
            // if queue is full, ignore the latest additions
            this.threadPoolExecutor = new ThreadPoolExecutor(10, 10, 1, TimeUnit.MINUTES, queue, threadFactory, new ThreadPoolExecutor.AbortPolicy());

            this.taskInQueueSet = Collections.newSetFromMap(new ConcurrentHashMap<>());
            this.scheduledThreadPoolExecutor = new ScheduledThreadPoolExecutor(2, threadFactory);
            this.scheduledThreadPoolExecutor.scheduleWithFixedDelay(this::scanPendingJob, 5, 5, TimeUnit.SECONDS);
            this.scheduledThreadPoolExecutor.scheduleWithFixedDelay(this::updateOverOutJob, 0, 1, TimeUnit.MINUTES);
            this.scheduledThreadPoolExecutor.scheduleWithFixedDelay(this::cleanupExpiredBackups, 2, 60, TimeUnit.MINUTES);
            log.info("TicketTaskScheduleServiceImpl started");
        } catch (RuntimeException | Error e) {
            this.stop();
            throw e;
        }
    }

    @Override
    public synchronized void stop() {
        if (this.stopped) {
            return;
        }

        this.stopped = true;
        this.inited.set(false);
        if (this.scheduledThreadPoolExecutor != null) {
            this.scheduledThreadPoolExecutor.shutdownNow();
        }

        if (this.threadPoolExecutor != null) {
            this.threadPoolExecutor.shutdownNow();
        }
    }

    private void cleanupExpiredBackups() {
        try {
            if (!this.cluster.isSchedulerLeader()) {
                return;
            }

            Date now = DmTime.now();
            this.executionDal.rollbackBackupMapper().deleteExpiredPending(now, BACKUP_CLEANUP_BATCH_SIZE);
            List<DmExecRollbackBackupDO> expired = this.executionDal.rollbackBackupMapper().listExpiredBackups(now, BACKUP_CLEANUP_BATCH_SIZE);
            if (expired == null || expired.isEmpty()) {
                return;
            }

            for (DmExecRollbackBackupDO item : expired) {
                try {
                    this.rollbackBackupService.expire(item, now);
                } catch (Exception e) {
                    log.warn("[Data Rollback Console] Cleanup expired backup failed, id={}", item.getId(), e);
                }
            }
        } catch (Exception e) {
            log.warn("[Data Rollback Console] Cleanup expired backups task failed", e);
        }
    }

    private void updateOverOutJob() {
        try {
            if (!this.cluster.isSchedulerLeader()) {
                return;
            }

            long cutoffMillis = DmTime.now().getTime() - TimeUnit.MINUTES.toMillis(5);
            Date date = new Date(cutoffMillis);
            List<AutoExecJobStatus> statuses = List.of(AutoExecJobStatus.PACKAGING, AutoExecJobStatus.WAIT_EXEC);
            for (DmExecAutoJobDO job : this.executionDal.autoJobMapper().queryByStatusesAndLastReportTimeBefore(statuses, date)) {
                if (this.executionDal.autoJobMapper().updateStatusByIdAndLastReportTimeBefore(job.getId(), AutoExecJobStatus.FAILED, statuses, date) == 1) {
                    this.approvalStateService.failExecution(job.getDependOnBizId(), DmI18nUtils.getMessage(I18nDmMsgKeys.CLUSTER_EXECUTION_UNKNOWN.name()));
                }
            }
        } catch (Exception e) {
            log.error("Failed to run updateOverOutJob, msg:{}", ExceptionUtils.getRootCauseMessage(e), e);
        }
    }

    private void scanPendingJob() {
        Date date = new Date(DmTime.now().getTime() - TimeUnit.SECONDS.toMillis(5));

        try {
            if (!this.cluster.isSchedulerLeader()) {
                return;
            }

            List<Long> doList = this.executionDal.autoJobMapper().listUnFinishJobIdList(date);

            // schedule task
            for (Long id : doList) {
                submitTask(id);
            }
        } catch (Exception e) {
            log.warn("Scan and submit failed,msg:{}", ExceptionUtils.getRootCauseMessage(e), e);
        }
    }

    private void submitTask(Long id) {
        try {
            // is running or on queue， avoid repeat ticket task
            if (!this.taskInQueueSet.add(id)) {
                return;
            }

            threadPoolExecutor.execute(() -> {
                try {
                    autoExecService.dispatchJob(id);
                } finally {
                    this.taskInQueueSet.remove(id);
                }
            });
        } catch (RejectedExecutionException e) {
            // queue full
            log.warn("Reject job id:{}, msg:{}", id, ExceptionUtils.getRootCauseMessage(e));
            this.taskInQueueSet.remove(id);
        }
    }

}
