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
package com.clougence.clouddm.console.web.provider;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.api.console.autoexec.ExecJobRService;
import com.clougence.clouddm.api.console.autoexec.ExpiredExportFile;
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecExportFile;
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecMessageDTO;
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecMessageType;
import com.clougence.clouddm.comm.RSocketApiClass;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;
import com.clougence.clouddm.console.web.component.approval.ApprovalStateService;
import com.clougence.clouddm.console.web.component.execute.AutoExecService;
import com.clougence.clouddm.console.web.component.execute.rollback.DataRollbackConsoleService;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.platform.dal.access.ExecutionDal;
import com.clougence.clouddm.platform.dal.access.MonitorDal;
import com.clougence.clouddm.platform.dal.mapper.execution.DmExecAutoTaskMapper;
import com.clougence.clouddm.platform.dal.model.execution.*;
import com.clougence.clouddm.platform.dal.model.monitor.DmMonBizLogDO;
import com.clougence.clouddm.platform.dal.model.monitor.LogDependBizType;
import com.clougence.clouddm.platform.dal.model.monitor.Loglevel;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RSocketApiClass
public class ExecJobRServiceProvider extends AbstractBasicProvider implements ExecJobRService {
    private static final Pattern       EXPORT_TIMEOUT_PATTERN = Pattern.compile( //
            "^Ticket export timed out \\(phase=([A-Z_]+), elapsed=(\\d+)s, timeout=(\\d+)s, processedRows=(\\d+)\\).*" //
    );

    @Resource
    private MonitorDal                 monitorDal;

    @Resource
    private ExecutionDal               execDal;

    @Resource
    private ApprovalStateService       approvalStateService;

    @Resource
    private AutoExecService            autoExecService;

    @Resource
    private DataRollbackConsoleService dataRollbackConsoleService;

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public boolean startJob(WorkerIdentity identity, Long jobId) {
        if (!checkAccessKey(identity)) {
            return false;
        }

        DmExecAutoJobDO job = this.execDal.autoJobMapper().selectById(jobId);
        if (job == null || this.execDal.autoJobMapper().startJob(jobId, identity.getWorkerSeqNumber()) <= 0) {
            return false;
        }
        return true;
    }

    @Override
    public byte[] readPackage(WorkerIdentity identity, Long jobId, long attachmentId, long offset, int length) {
        if (!checkAccessKey(identity)) {
            throw new IllegalStateException("Worker authentication failed.");
        }

        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryById(jobId);
        if (job == null || !Objects.equals(job.getWorkerSeqNumber(), identity.getWorkerSeqNumber())) {
            throw new IllegalStateException("Auto execution job is not owned by current worker, jobId: " + jobId);
        }

        RsExecAutoJobConfigObj config = job.getConfig();
        if (config != null && config.requiresCompleteExecution() && !Objects.equals(config.getRollbackAttemptId(), attachmentId)) {
            throw new IllegalStateException("Task package does not match current rollback attempt.");
        }

        if (job.getStatus() != AutoExecJobStatus.EXECUTING) {
            throw new IllegalStateException("Job no longer requires its task package.");
        }
        return this.autoExecService.read(jobId, attachmentId, offset, length);
    }

    @Override
    @Transactional(rollbackFor = Throwable.class)
    public List<ExpiredExportFile> listExpiredExports(WorkerIdentity identity, long afterId) {
        if (!checkAccessKey(identity)) {
            throw new IllegalStateException("Worker authentication failed.");
        }

        String worker = identity.getWorkerSeqNumber();
        long nowMs = DmTime.millis();
        var mapper = execDal.autoTaskFileMapper();
        List<DmExecAutoTaskFileDO> files = mapper.queryExpired(worker, afterId, nowMs);
        if (files.isEmpty()) {
            return List.of();
        }

        mapper.markExpired(worker, files.stream().map(DmExecAutoTaskFileDO::getId).toList(), nowMs);
        return files.stream().map(file -> new ExpiredExportFile(file.getId(), file.getFileKey())).toList();
    }

    @Override
    public void reportDeletedExports(WorkerIdentity identity, List<Long> fileIds) {
        if (!checkAccessKey(identity)) {
            throw new IllegalStateException("Worker authentication failed.");
        }
        if (CollectionUtils.isNotEmpty(fileIds)) {
            execDal.autoTaskFileMapper().markDeleted(identity.getWorkerSeqNumber(), fileIds);
        }
    }

    @Override
    public void reportActiveJobs(WorkerIdentity identity, List<Long> jobIdList) {
        if (!checkAccessKey(identity) || CollectionUtils.isEmpty(jobIdList)) {
            return;
        }

        this.execDal.autoJobMapper().updateReportTime(jobIdList);
    }

    private void updateRollbackConfig(DmExecAutoJobDO job) {
        DmExecAutoJobDO update = new DmExecAutoJobDO();
        update.setId(job.getId());
        update.setConfig(job.getConfig());
        if (execDal.autoJobMapper().updateById(update) != 1) {
            throw new IllegalStateException("Failed to persist rollback commit state.");
        }
    }

    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    @Override
    public void reportMessage(WorkerIdentity identity, List<AutoExecMessageDTO> messages) {
        if (!checkAccessKey(identity) || CollectionUtils.isEmpty(messages)) {
            return;
        }

        // A worker flushes a single job's pending task events with its terminal message.
        AutoExecMessageDTO last = messages.get(messages.size() - 1);
        if (last.getJobId() != null && last.getAttachmentId() != null && last.getType() != AutoExecMessageType.TASK_START) {
            DmExecAutoJobDO job = execDal.autoJobMapper().queryByIdForUpdate(last.getJobId());
            if (job == null || !Objects.equals(job.getWorkerSeqNumber(), identity.getWorkerSeqNumber())) {
                return;
            }

            RsExecAutoJobConfigObj config = job.getConfig();
            boolean active = job.getStatus() == AutoExecJobStatus.EXECUTING || job.getStatus() == AutoExecJobStatus.PAUSING;
            boolean guarded = config != null && config.requiresCompleteExecution();
            if (guarded && (!active || !Objects.equals(config.getRollbackAttemptId(), last.getAttachmentId()))) {
                return;
            }
        }

        for (AutoExecMessageDTO message : messages) {
            switch (message.getType()) {
                case TASK_START -> taskStart(message);
                case TASK_FAILED -> taskFailed(message);
                case TASK_FINISH -> taskFinish(identity, message);
                case TASK_WAIT_CONFIRM -> taskWaitConfirm(message);
                case TASK_SKIP -> taskSkip(message);
                case JOB_FAILED -> jobFailed(message);
                case JOB_PAUSE -> jobPause(message);
                case JOB_FINISH -> {
                    jobFinish(message);
                    if (message.getAttachmentId() != null) {
                        autoExecService.delete(message.getAttachmentId());
                    }
                }
                case CREATE_SESSION_FAILED -> createSessionFailed(message);
                case JOB_PREPARE_FAILED -> jobPrepareFailed(message);
                case QUERY_ID -> execDal.autoJobMapper().updateQueryIdByJobId(message.getJobId(), message.getQueryId());
                case TRANSACTION_FINISH -> transactionFinish(message);
                case TRANSACTION_ROLLBACK -> transactionRollback(message);
            }
        }
    }

    private void taskSkip(AutoExecMessageDTO dto) {
        DmExecAutoTaskDO taskDO = execDal.autoTaskMapper().queryByQueryId(dto.getQueryId());
        if (taskDO == null || taskDO.getStatus() == AutoExecTaskStatus.CANCELED) {
            return;
        }

        DmExecAutoJobDO job = execDal.autoJobMapper().queryById(taskDO.getAutoExecJobId());
        if (job == null || (job.getConfig() != null && job.getConfig().requiresCompleteExecution())) {
            return;
        }

        int updateCount = this.execDal.autoTaskMapper().taskSkip(dto.getQueryId());
        if (updateCount == 0) {
            return;
        }

        this.jobLog(Loglevel.WARING, I18nDmMsgKeys.AUTO_EXEC_TRANSACTION_SKIP_MESSAGE, dto.getJobId(), taskDO.getExecOrder(), taskDO.getExecSql());
    }

    private void jobPause(AutoExecMessageDTO dto) {
        DmExecAutoJobDO jobDO = this.execDal.autoJobMapper().selectById(dto.getJobId());
        if (jobDO == null) {
            return;
        }

        if (this.execDal.autoJobMapper().pauseJobIfActive(dto.getJobId()) == 0) {
            return;
        }

        this.jobLog(Loglevel.INFO, I18nDmMsgKeys.AUTO_EXEC_JOB_PAUSE_MESSAGE, dto.getJobId());
    }

    private void transactionRollback(AutoExecMessageDTO message) {
        int updateCount = finishTransaction(message.getJobId(), false);
        if (updateCount == 0) {
            return;
        }

        this.jobLog(Loglevel.INFO, I18nDmMsgKeys.AUTO_EXEC_GROUP_ROLLBACK_MESSAGE, message.getJobId());
    }

    private void transactionFinish(AutoExecMessageDTO dto) {
        finishTransaction(dto.getJobId(), true);
    }

    // Keep the report transaction atomic, but bound each indexed update below the JDBC read timeout.
    private int finishTransaction(long jobId, boolean commit) {
        DmExecAutoTaskMapper mapper = this.execDal.autoTaskMapper();
        int max = mapper.maxTaskOrder(jobId);
        int updated = 0;
        for (long first = 0; first <= max; first += 10000) {
            updated += mapper.finishTransactionRange(jobId, first, first + 9999, commit);
        }
        return updated;
    }

    private void createSessionFailed(AutoExecMessageDTO dto) {
        DmExecAutoJobDO jobDO = this.execDal.autoJobMapper().selectById(dto.getJobId());
        if (jobDO == null) {
            return;
        }

        if (this.execDal.autoJobMapper().markJobFailedIfActive(dto.getJobId()) == 0) {
            return;
        }

        this.jobLog(Loglevel.ERROR, I18nDmMsgKeys.AUTO_EXEC_CREATE_SESSION_ERROR_MESSAGE, dto.getJobId(), dto.getMessage());

        this.approvalStateService.failExecution(jobDO.getDependOnBizId(), null);
    }

    private void jobPrepareFailed(AutoExecMessageDTO dto) {
        DmExecAutoJobDO jobDO = this.execDal.autoJobMapper().selectById(dto.getJobId());
        if (jobDO == null || this.execDal.autoJobMapper().markJobFailedIfActive(dto.getJobId()) == 0) {
            return;
        }

        this.jobLog(Loglevel.ERROR, I18nDmMsgKeys.AUTO_EXEC_JOB_PREPARE_ERROR_MESSAGE, dto.getJobId(), dto.getMessage());
        this.approvalStateService.failExecution(jobDO.getDependOnBizId(), null);
    }

    private void jobFinish(AutoExecMessageDTO dto) {
        DmExecAutoJobDO jobDO = this.execDal.autoJobMapper().queryByIdForUpdate(dto.getJobId());
        if (jobDO == null) {
            return;
        }

        if (this.execDal.autoJobMapper().finishJobIfActive(dto.getJobId()) == 0) {
            return;
        }

        RsExecAutoJobConfigObj config = jobDO.getConfig();
        if (config != null && (Boolean.TRUE.equals(config.getEnableRollbackBackup()) || Boolean.TRUE.equals(config.getRollbackCommitPending()))) {
            if (Boolean.TRUE.equals(config.getEnableRollbackBackup())) {
                dataRollbackConsoleService.confirmCaptureCommit(jobDO);
            }

            config.setRollbackCommitPending(false);
            updateRollbackConfig(jobDO);
        }

        this.jobLog(Loglevel.INFO, I18nDmMsgKeys.AUTO_EXEC_JOB_FINISH_MESSAGE, dto.getJobId());

        this.approvalStateService.completeExecution(jobDO.getDependOnBizId());
    }

    private void jobFailed(AutoExecMessageDTO dto) {
        DmExecAutoJobDO jobDO = this.execDal.autoJobMapper().selectById(dto.getJobId());
        DmExecAutoTaskDO taskDO = execDal.autoTaskMapper().queryByQueryId(dto.getQueryId());
        if (jobDO == null || taskDO == null || !Objects.equals(taskDO.getAutoExecJobId(), jobDO.getId())) {
            return;
        }

        if (this.execDal.autoJobMapper().markJobFailedIfActive(dto.getJobId()) == 0) {
            return;
        }

        this.jobLog(Loglevel.ERROR, I18nDmMsgKeys.AUTO_EXEC_JOB_FAILED_MESSAGE, dto.getJobId(), taskDO.getExecOrder(), taskDO.getExecSql());

        this.approvalStateService.failExecution(jobDO.getDependOnBizId(), null);
    }

    private void taskWaitConfirm(AutoExecMessageDTO message) {
        DmExecAutoTaskDO taskDO = execDal.autoTaskMapper().queryByQueryId(message.getQueryId());
        if (taskDO == null || taskDO.getStatus() == AutoExecTaskStatus.WAIT_CONFIRM) {
            return;
        }

        taskDO.setStatus(AutoExecTaskStatus.WAIT_CONFIRM);
        taskDO.setExecCount(taskDO.getExecCount() + message.getExecCount());
        taskDO.setAffectRow(message.getAffectLine());
        taskDO.setGmtLastEnd(message.getTime());
        execDal.autoTaskMapper().updateById(taskDO);
    }

    private void taskFinish(WorkerIdentity identity, AutoExecMessageDTO dto) {
        DmExecAutoTaskDO taskDO = execDal.autoTaskMapper().queryByQueryId(dto.getQueryId());
        if (taskDO == null || taskDO.getStatus() == AutoExecTaskStatus.FINISH) {
            return;
        }

        AutoExecExportFile file = dto.getExportFile();
        if (file != null) {
            DmExecAutoJobDO job = execDal.autoJobMapper().queryByIdForUpdate(taskDO.getAutoExecJobId());
            if (job == null || !job.getId().equals(dto.getJobId()) || !Objects.equals(job.getWorkerSeqNumber(), identity.getWorkerSeqNumber())
                || (job.getStatus() != AutoExecJobStatus.EXECUTING && job.getStatus() != AutoExecJobStatus.PAUSING) || taskDO.getStatus() != AutoExecTaskStatus.EXECUTING
                || job.getConfig().getExportFormat() == null) {
                log.warn("Ignoring stale export report for query {} and batch {}", dto.getQueryId(), file.batchId());
                return;
            }

            String format = job.getConfig().getExportFormat().name();
            DmExecAutoTaskFileDO record = new DmExecAutoTaskFileDO();
            record.setAutoExecTaskId(taskDO.getId());
            record.setBatchId(file.batchId());
            record.setWorkerSeqNumber(identity.getWorkerSeqNumber());
            record.setStorageType(file.storageType());
            record.setFileKey(file.fileKey());
            record.setFileName("result-" + taskDO.getExecOrder() + "." + format.toLowerCase(Locale.ROOT));
            record.setFileFormat(format);
            record.setFileSize(file.fileSize());
            record.setRowCount(dto.getAffectLine());
            record.setFileSha256(file.fileSha256());
            record.setExpireTimeMs(file.expireTimeMs());
            execDal.autoTaskFileMapper().insertIfAbsent(record);
        }

        taskDO.setStatus(AutoExecTaskStatus.FINISH);
        taskDO.setExecCount(taskDO.getExecCount() + dto.getExecCount());
        taskDO.setAffectRow(dto.getAffectLine());
        taskDO.setGmtLastEnd(dto.getTime());
        execDal.autoTaskMapper().updateById(taskDO);
    }

    private void taskFailed(AutoExecMessageDTO message) {
        DmExecAutoTaskDO taskDO = execDal.autoTaskMapper().queryByQueryId(message.getQueryId());
        if (taskDO == null || taskDO.getStatus() == AutoExecTaskStatus.FAILED) {
            return;
        }

        taskDO.setStatus(AutoExecTaskStatus.FAILED);
        taskDO.setExecCount(taskDO.getExecCount() + message.getExecCount());
        taskDO.setAffectRow(0L);
        taskDO.setGmtLastEnd(message.getTime());
        execDal.autoTaskMapper().updateById(taskDO);

        DmMonBizLogDO logDO = new DmMonBizLogDO(Loglevel.ERROR,
            formatTaskFailureMessage(taskDO, message.getMessage()),
            LogDependBizType.AUTO_EXEC_TASK, //
            taskDO.getBizId());
        monitorDal.bizLogMapper().insert(logDO);
    }

    private String formatTaskFailureMessage(DmExecAutoTaskDO taskDO, String rawMessage) {
        if (StringUtils.isBlank(rawMessage)) {
            return rawMessage;
        }
        Matcher matcher = EXPORT_TIMEOUT_PATTERN.matcher(rawMessage);
        if (!matcher.matches()) {
            return rawMessage;
        }

        DmExecAutoJobDO job = execDal.autoJobMapper().queryById(taskDO.getAutoExecJobId());
        Locale locale = resolveJobLocale(job);
        String phase = formatExportPhase(matcher.group(1), locale);
        return DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_EXPORT_TIMEOUT_MESSAGE.name(), locale, phase, matcher.group(2), matcher.group(3), matcher.group(4));
    }

    private String formatExportPhase(String phase, Locale locale) {
        if ("QUERYING".equals(phase)) {
            return DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_EXPORT_PHASE_QUERYING.name(), locale);
        }
        if ("CONVERTING".equals(phase)) {
            return DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_EXPORT_PHASE_CONVERTING.name(), locale);
        }
        if ("PUBLISHING".equals(phase)) {
            return DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_EXPORT_PHASE_PUBLISHING.name(), locale);
        }
        return phase;
    }

    private Locale resolveJobLocale(DmExecAutoJobDO job) {
        if (job != null && job.getConfig() != null && StringUtils.isNotBlank(job.getConfig().getLanguageTag())) {
            return Locale.forLanguageTag(job.getConfig().getLanguageTag());
        }
        return DmI18nUtils.getLocale();
    }

    private void taskStart(AutoExecMessageDTO message) {
        DmExecAutoTaskDO taskDO = execDal.autoTaskMapper().queryByQueryId(message.getQueryId());
        // repeat message
        if (this.shouldIgnoreTaskStart(taskDO)) {
            return;
        }

        DmExecAutoJobDO jobDO = this.execDal.autoJobMapper().queryByIdForUpdate(taskDO.getAutoExecJobId());
        if (jobDO == null || (jobDO.getStatus() != AutoExecJobStatus.EXECUTING && jobDO.getStatus() != AutoExecJobStatus.PAUSING)) {
            return;
        }

        Long attemptId = jobDO.getConfig() == null ? null : jobDO.getConfig().getRollbackAttemptId();
        if (attemptId != null && !attemptId.equals(message.getAttachmentId())) {
            return;
        }

        taskDO.setStatus(AutoExecTaskStatus.EXECUTING);
        taskDO.setGmtLastStart(message.getTime());
        execDal.autoTaskMapper().updateById(taskDO);
        this.approvalStateService.markExecutionRunning(jobDO.getDependOnBizId());
        if (StringUtils.isNotBlank(message.getMessage())) {
            DmMonBizLogDO logDO = new DmMonBizLogDO(Loglevel.WARING, message.getMessage(), LogDependBizType.AUTO_EXEC_TASK, taskDO.getBizId());
            monitorDal.bizLogMapper().insert(logDO);
        }
    }

    private boolean shouldIgnoreTaskStart(DmExecAutoTaskDO taskDO) {
        if (taskDO == null || taskDO.getStatus() == AutoExecTaskStatus.EXECUTING) {
            return true;
        }
        return taskDO.getStatus() == AutoExecTaskStatus.CANCELED || taskDO.getStatus() == AutoExecTaskStatus.FINISH;
    }

    private void jobLog(Loglevel logLevel, I18nDmMsgKeys messageKey, Long jobId, Object... args) {
        DmExecAutoJobDO job = execDal.autoJobMapper().queryById(jobId);
        Locale locale = resolveJobLocale(job);
        String message = DmI18nUtils.getMessage(messageKey.name(), locale, args);
        DmMonBizLogDO logDO = new DmMonBizLogDO(logLevel, message, LogDependBizType.AUTO_EXEC_JOB, job.getBizId());
        monitorDal.bizLogMapper().insert(logDO);
    }

}
