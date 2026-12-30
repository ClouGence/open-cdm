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
package com.clougence.clouddm.console.web.component.cicd.impl;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.api.common.boot.UnifiedPostConstruct;
import com.clougence.clouddm.console.web.component.cicd.ChangeFlowConstants;
import com.clougence.clouddm.console.web.component.cicd.ImMessageType;
import com.clougence.clouddm.console.web.component.cicd.ImSenderService;
import com.clougence.clouddm.console.web.component.cicd.action.*;
import com.clougence.clouddm.console.web.component.cluster.ConsoleClusterService;
import com.clougence.clouddm.console.web.component.config.ConsoleConfig;
import com.clougence.clouddm.console.web.component.config.RootUserConfig;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.service.cicd.ChangeCascadeService;
import com.clougence.clouddm.platform.dal.access.ChangeFlowDal;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.model.cicd.*;
import com.clougence.clouddm.platform.dal.model.system.DmSysUserConfDO;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.StringUtils;
import com.clougence.utils.ThreadUtils;
import com.clougence.utils.i18n.I18nUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class ChangeScheduleServiceImpl implements UnifiedPostConstruct {

    private static final long             STALE_TRANSFER_MILLIS = TimeUnit.MINUTES.toMillis(15);

    @Resource
    private ConsoleClusterService         cluster;
    @Resource
    private SystemDal                     systemDal;
    @Resource
    private ChangeFlowDal                 changeFlowDal;
    @Resource
    private ConsoleConfig                 config;
    @Resource
    private ApplicationContext            applicationContext;
    @Resource
    protected ImSenderService             senderService;
    @Resource
    private ChangeCascadeService          changeCascadeService;

    private Set<Long>                     taskInQueueSet;
    private Set<Long>                     transferInQueueSet;
    private ThreadPoolExecutor            threadPoolExecutor;
    private ScheduledThreadPoolExecutor   scheduledThreadPoolExecutor;
    private final AtomicBoolean           inited                = new AtomicBoolean();
    private Map<ChangeStep, ChangeAction> actionMap;

    @Override
    public void init() {
        if (!inited.compareAndSet(false, true)) {
            return;
        }
        this.taskInQueueSet = ConcurrentHashMap.newKeySet();
        this.transferInQueueSet = ConcurrentHashMap.newKeySet();

        LinkedBlockingQueue<Runnable> queue = new LinkedBlockingQueue<>(this.config.getAsyncTaskQueueSize());
        ThreadFactory workerTF = ThreadUtils.daemonThreadFactory(this.getClass().getClassLoader(), "change-worker-%s");
        // if queue is full, ignore the latest additions
        this.threadPoolExecutor = new ThreadPoolExecutor(3, 10, 1, TimeUnit.MINUTES, queue, workerTF, new ThreadPoolExecutor.AbortPolicy());

        ThreadFactory scheduledTF = ThreadUtils.daemonThreadFactory(this.getClass().getClassLoader(), "change-scheduled-%s");
        this.scheduledThreadPoolExecutor = new ScheduledThreadPoolExecutor(1, scheduledTF);
        this.scheduledThreadPoolExecutor.scheduleWithFixedDelay(this::scanPendingJob, 5, 5, TimeUnit.SECONDS);
        this.scheduledThreadPoolExecutor.scheduleWithFixedDelay( //
                this::cleanupOrphanTriggerReceipts, //
                ChangeFlowConstants.ORPHAN_RECEIPT_CLEANUP_INTERVAL_MINUTES, //
                ChangeFlowConstants.ORPHAN_RECEIPT_CLEANUP_INTERVAL_MINUTES, //
                TimeUnit.MINUTES //
        );

        log.info("changeScheduleService started");

        this.actionMap = new HashMap<>();
        this.actionMap.put(ChangeStep.INIT, this.applicationContext.getBean(ChangeActionForInit.class));
        this.actionMap.put(ChangeStep.APPROVAL, this.applicationContext.getBean(ChangeActionForApproval.class));
        this.actionMap.put(ChangeStep.FINISH, this.applicationContext.getBean(ChangeActionForFinish.class));
        this.actionMap.put(ChangeStep.INIT_SNAPSHOT, this.applicationContext.getBean(ChangeActionForInitSnapshot.class));
    }

    @Override
    public void stop() {
        if (this.scheduledThreadPoolExecutor != null) {
            this.scheduledThreadPoolExecutor.shutdownNow();
        }
        if (this.threadPoolExecutor != null) {
            this.threadPoolExecutor.shutdownNow();
        }
        this.inited.set(false);
    }

    private void scanPendingJob() {
        Date date = new Date(DmTime.now().getTime() - TimeUnit.SECONDS.toMillis(5));

        try {
            if (!this.cluster.isSchedulerLeader()) {
                return;
            }

            recoverFailedFinishChanges();
            int recovered = this.changeCascadeService.recoverStaleTransfers(new Date(DmTime.now().getTime() - STALE_TRANSFER_MILLIS));
            if (recovered > 0) {
                log.warn("recovered " + recovered + " stale change transfers");
            }
            int finishedBatches = this.changeCascadeService.finishCompletedBatches();
            if (finishedBatches > 0) {
                log.info("finished " + finishedBatches + " completed change batches");
            }
            List<DmChangeDO> changeList = this.changeFlowDal.changeMapper().queryReadyChangeListByDate(date, 50);
            for (DmChangeDO change : changeList) {
                submitTask(change);
            }
            List<DmChangeTransferDO> transferList = this.changeCascadeService.queryReadyTransfers(date, 50);
            for (DmChangeTransferDO transfer : transferList) {
                submitTransfer(transfer);
            }
        } catch (Exception e) {
            log.warn("changeSchedule scanPendingJob and submit failed,msg:" + ExceptionUtils.getRootCauseMessage(e), e);
        }
    }

    private void recoverFailedFinishChanges() {
        // Common precondition failures did not run FINISH or increment try_times. Do not reset exhausted retries.
        Map<String, List<DmChangeDO>> changesByOwner = new LinkedHashMap<>();
        for (DmChangeDO change : this.changeFlowDal.changeMapper().queryFailedFinishChanges()) {
            changesByOwner.computeIfAbsent(change.getOwnerUid(), key -> new ArrayList<>()).add(change);
        }

        for (Map.Entry<String, List<DmChangeDO>> entry : changesByOwner.entrySet()) {
            Set<Long> flowIds = new HashSet<>();
            for (DmChangeDO change : entry.getValue()) {
                flowIds.add(change.getRefFlowId());
            }

            Set<Long> activeFlowIds = new HashSet<>();
            for (DmChangeFlowDO flow : this.changeFlowDal.flowMapper().queryByIds(entry.getKey(), flowIds)) {
                if (!flow.isDeleted() && flow.getChangeFlowStatus() == ChangeFlowStatus.NORMAL) {
                    activeFlowIds.add(flow.getId());
                }
            }

            for (DmChangeDO change : entry.getValue()) {
                if (activeFlowIds.contains(change.getRefFlowId())
                    && this.changeFlowDal.changeMapper().updateStatusTo(change.getId(), change.getVersion(), ChangeStatus.READY, "") == 1) {
                    log.info("recovered completed ticket change " + change.getId() + " for finishing");
                }
            }
        }
    }

    private void submitTransfer(DmChangeTransferDO transfer) {
        if (!this.cluster.isSchedulerLeader()) {
            return;
        }

        Long transferId = transfer.getId();
        try {
            if (this.transferInQueueSet.contains(transferId) || !this.changeCascadeService.assignTransfer(transferId)) {
                return;
            }
            this.transferInQueueSet.add(transferId);
            this.threadPoolExecutor.execute(() -> {
                try {
                    this.cluster.requireSchedulerLeader();
                    this.changeCascadeService.processTransfer(transfer);
                } catch (Throwable e) {
                    log.error("change transfer[" + transferId + "] failed " + e.getMessage(), e);
                    if (this.cluster.isSchedulerLeader()) {
                        this.changeCascadeService.markTransferFailure(transfer, e);
                    }
                } finally {
                    this.transferInQueueSet.remove(transferId);
                }
            });
        } catch (RejectedExecutionException e) {
            log.error("changeSchedule reject transferId:" + transferId + ",queue full.", e);
            this.transferInQueueSet.remove(transferId);
            this.changeCascadeService.releaseTransfer(transferId);
        }
    }

    private void cleanupOrphanTriggerReceipts() {
        try {
            List<Long> orphanIds = this.changeFlowDal.triggerReceiptMapper().queryOrphanIds(ChangeFlowConstants.ORPHAN_RECEIPT_CLEANUP_BATCH_SIZE);
            if (orphanIds != null && !orphanIds.isEmpty()) {
                this.changeFlowDal.triggerReceiptMapper().deleteOrphansByIds(orphanIds);
            }
        } catch (Exception e) {
            log.warn("changeSchedule cleanup orphan trigger receipts failed,msg:" + ExceptionUtils.getRootCauseMessage(e), e);
        }
    }

    private void submitTask(DmChangeDO change) {
        if (!this.cluster.isSchedulerLeader()) {
            return;
        }

        Long changeId = change.getId();
        try {
            // is running or on queue， avoid repeat ticket task
            if (this.taskInQueueSet.contains(changeId)) {
                return;
            }

            int res = this.changeFlowDal.changeMapper().assignReadyChange(changeId, change.getVersion());
            if (res == 0) {
                return;
            }

            this.taskInQueueSet.add(changeId);
            this.threadPoolExecutor.execute(() -> {
                try {
                    this.doChange(change);
                } finally {
                    this.taskInQueueSet.remove(changeId);
                }
            });
        } catch (RejectedExecutionException e) {
            log.error("changeSchedule reject changeId:" + changeId + ",queue full.", e);
            this.taskInQueueSet.remove(changeId);
        }
    }

    private void doChange(DmChangeDO change) {
        if (!this.cluster.isSchedulerLeader()) {
            return;
        }

        ChangeStep step = change.getCurrentStep();
        try {
            this.actionMap.get(step).doAction(change);
        } catch (Throwable e) {
            if (!this.cluster.isSchedulerLeader()) {
                return;
            }

            log.error("changeAction[" + change.getId() + "] " + step + " failed " + e.getMessage(), e);
            DmChangeDO changeDO = this.changeFlowDal.changeMapper().queryChangeById(change.getId());
            this.changeFlowDal.changeMapper().increTryTimes(change.getId(), changeDO.getVersion(), e.getMessage());

            int maxFailedTimes = maxFailedTimes(change.getOwnerUid());
            if (change.getTryTimes() >= maxFailedTimes) {
                String language = this.senderService.getFlowLanguage(change.getOwnerUid(), change.getRefFlowId());
                Locale locale = I18nUtils.getLocale(language);

                String errorMsg = DmI18nUtils.getMessage(I18nDmMsgKeys.CICD_CHANGE_SCM_INIT_MULTIPLE_RETRIES_ERROR.name(), locale, change.getChangeName(), maxFailedTimes);
                this.senderService.sendMessage(change.getOwnerUid(), change.getRefFlowId(), ImMessageType.ChangeNotice, errorMsg);
                this.changeFlowDal.changeMapper().updateStatusTo(change.getId(), changeDO.getVersion() + 1, ChangeStatus.FAILED, errorMsg);
            }
        }
    }

    private int maxFailedTimes(String ownerUid) {
        DmSysUserConfDO currentConfig = this.systemDal.userConfMapper().queryByUidAndConfigName(ownerUid, RootUserConfig.Fields.cicdMaxFailedTimes);
        if (currentConfig == null || StringUtils.isBlank(currentConfig.getConfigValue())) {
            return 3;
        } else {
            return Integer.parseInt(currentConfig.getConfigValue());
        }
    }
}
