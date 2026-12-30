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

import java.io.BufferedOutputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.*;
import java.util.stream.Stream;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.common.exception.DmErrorCode;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.console.autoexec.AutoExecTaskPackageInfo;
import com.clougence.clouddm.api.console.autoexec.DdlExecType;
import com.clougence.clouddm.api.console.autoexec.ErrorStrategy;
import com.clougence.clouddm.api.console.rollback.RollbackCaptureDTO;
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecJobDTO;
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecProgress;
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecRService;
import com.clougence.clouddm.api.sidecar.autoexec.RollbackSqlValidator;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.comm.model.RSocketSendDTO;
import com.clougence.clouddm.comm.model.RSocketSendType;
import com.clougence.clouddm.console.web.component.analysis.AnalysisQueryOptions;
import com.clougence.clouddm.console.web.component.analysis.ExportQueryValidator;
import com.clougence.clouddm.console.web.component.analysis.QueryAnalysisFeature;
import com.clougence.clouddm.console.web.component.analysis.QueryAnalysisService;
import com.clougence.clouddm.console.web.component.approval.ApprovalStateService;
import com.clougence.clouddm.console.web.component.approval.CustomApprovalService;
import com.clougence.clouddm.console.web.component.cluster.ConsoleClusterService;
import com.clougence.clouddm.console.web.component.dsconfig.DmDsConfigService;
import com.clougence.clouddm.console.web.component.execute.AutoExecService;
import com.clougence.clouddm.console.web.component.execute.model.AutoExecCreateMO;
import com.clougence.clouddm.console.web.component.execute.rollback.DataRollbackConsoleService;
import com.clougence.clouddm.console.web.component.file.LocalFileService;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.model.vo.DmPageVO;
import com.clougence.clouddm.console.web.model.vo.ticket.*;
import com.clougence.clouddm.console.web.service.security.AuditService;
import com.clougence.clouddm.console.web.util.CallUtils;
import com.clougence.clouddm.console.web.util.DmDsUtils;
import com.clougence.clouddm.console.web.util.DmTeamUtils;
import com.clougence.clouddm.console.web.util.MessageUtils;
import com.clougence.clouddm.platform.dal.access.*;
import com.clougence.clouddm.platform.dal.access.entry.DsEntry;
import com.clougence.clouddm.platform.dal.model.approval.ApprovalStatus;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.execution.*;
import com.clougence.clouddm.platform.dal.model.monitor.DmMonBizLogDO;
import com.clougence.clouddm.platform.dal.model.monitor.LogDependBizType;
import com.clougence.clouddm.platform.dal.model.monitor.Loglevel;
import com.clougence.clouddm.platform.dal.model.system.DmSysWorkerDO;
import com.clougence.clouddm.platform.dal.model.system.SysAttachmentType;
import com.clougence.clouddm.platform.dal.util.PageObj;
import com.clougence.clouddm.platform.dal.util.PageUtils;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.SessionContextDTO;
import com.clougence.clouddm.sdk.execute.session.SessionSpi;
import com.clougence.clouddm.sdk.rollback.DataRollbackSpi;
import com.clougence.clouddm.sdk.rollback.RollbackPolicyConfig;
import com.clougence.clouddm.sdk.service.secrules.Requester;
import com.clougence.clouddm.sdk.sql.SqlParserParameters;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;
import com.clougence.clouddm.sdk.sql.parser.SplitScript;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.utils.DateTimeUtils;
import com.clougence.utils.JsonUtils;
import com.clougence.utils.StringUtils;
import com.clougence.utils.format.DateFormatType;
import com.fasterxml.jackson.core.JsonGenerator;
import com.google.common.base.Utf8;
import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class AutoExecServiceImpl implements AutoExecService {
    private static final int           AUTO_EXEC_TASK_INSERT_BATCH_SIZE = 100;

    private static final long          AUTO_EXEC_TASK_INSERT_MAX_BYTES  = 4L * 1024 * 1024;

    private static final int           TASK_FETCH_BATCH_SIZE            = 100;

    @Resource
    private ConsoleClusterService      cluster;

    @Resource
    private SystemDal                  systemDal;

    @Resource
    private MonitorDal                 monitorDal;

    @Resource
    private ExecutionDal               execDal;

    @Resource
    private DataSourceDal              dsDal;

    @Resource
    private ObjectQueryDao             objectQueryDao;

    @Resource
    private AutoExecRService           execRService;

    @Resource
    private DmDsConfigService          configService;

    @Resource
    private ApprovalStateService       approvalStateService;

    @Resource
    private QueryAnalysisService       analysisService;

    @Resource
    private AuditService               auditService;

    @Resource
    private LocalFileService           localFileService;

    @Resource
    private CustomApprovalService      customApprovalService;

    @Resource
    private ApprovalDal                approvalDal;

    @Resource
    private PlatformTransactionManager txManager;

    @Resource
    private DataRollbackConsoleService dataRollbackConsoleService;

    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    @Override
    public void createJob(AutoExecCreateMO request, Stream<SplitScript> scripts) {
        validateJobRequest(request);
        DmExecAutoJobDO job = insertJob(request);
        createTasks(job, scripts);
    }

    private void validateJobRequest(AutoExecCreateMO request) {
        if (StringUtils.isBlank(request.getJobBizId())) {
            throw new IllegalArgumentException("Auto execution job biz id is required.");
        }

        if (request.getDdlExecType() == DdlExecType.ONLINE_DDL) {
            if (Boolean.TRUE.equals(request.getEnableRollbackBackup()) || request.getRollbackBackupId() != null || request.getExportFormat() != null) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_DDL_MODE_CONFLICT));
            }
            return;
        }

        if (request.getErrorStrategy() != ErrorStrategy.RETRY) {
            return;
        }

        if (request.getRetryWaitTime() == null || request.getRetryCount() == null) {
            throw new ErrorMessageException("Retry wait time and retry count must not be null");
        }

        if (request.getRetryWaitTime() < 0 || request.getRetryCount() < 0) {
            throw new ErrorMessageException("Retry wait time and retry count cannot be negative");
        }
    }

    private DmExecAutoJobDO insertJob(AutoExecCreateMO request) {
        String bizId = request.getBizId();
        DmExecAutoJobDO job = new DmExecAutoJobDO();
        job.setLevels(request.getDsLevels().dbLevels());
        job.setDataSourceId(request.getDsLevels().dsDO().getId());
        job.setDependOnBizId(bizId);
        job.setBizId(request.getJobBizId());
        job.setExecType(request.getExecType());
        job.setStatus(AutoExecJobStatus.PREPARING);
        job.setConfig(buildJobConfig(request, job.getDataSourceId()));
        if (job.getExecType() == AutoExecType.IMMEDIATE) {
            job.setScheduleTime(DmTime.now());
        } else {
            job.setScheduleTime(new Date(request.getExecTime()));
        }

        this.execDal.autoJobMapper().insert(job);
        return job;
    }

    private RsExecAutoJobConfigObj buildJobConfig(AutoExecCreateMO request, Long dataSourceId) {
        RsExecAutoJobConfigObj jobConfig = new RsExecAutoJobConfigObj();
        if (request.getDdlExecType() == DdlExecType.ONLINE_DDL) {
            // An Online DDL cut-over cannot be rolled back or replayed by the SQL executor.
            jobConfig.setDdlExecType(DdlExecType.ONLINE_DDL);
            jobConfig.setDdlExecOptions(request.getDdlExecOptions());
            jobConfig.setLanguageTag(request.getLanguageTag());
            jobConfig.setEnableTransactional(false);
            jobConfig.setEnableRollbackBackup(false);
            jobConfig.setRollbackReplay(false);
            jobConfig.setErrorStrategy(ErrorStrategy.NONE);
            jobConfig.setRetryWaitTime(0L);
            jobConfig.setRetryCount(0L);
            return jobConfig;
        }

        jobConfig.setDdlExecType(DdlExecType.DIRECT);
        boolean enableRollback = Boolean.TRUE.equals(request.getEnableRollbackBackup());
        if (enableRollback) {
            DataRollbackSpi rollbackPlugin = dataRollbackConsoleService.requirePlugin();
            RollbackPolicyConfig policy = dataRollbackConsoleService.requireEnabledPolicy(request.getPrimaryUid());
            DmDsDO source = request.getDsLevels().dsDO();
            if (!rollbackPlugin.supports(source.getDataSourceType())) {
                throw new ErrorMessageException("Data rollback backup is not supported for this data source.");
            }

            jobConfig.setRollbackPolicy(policy);
        }

        boolean replay = dataRollbackConsoleService.isRollbackReplay(request.getRollbackBackupId(), dataSourceId);
        jobConfig.setRollbackReplay(replay);
        jobConfig.setExportFormat(request.getExportFormat());
        boolean transactional = false;
        if (request.getExportFormat() == null) {
            transactional = enableRollback || replay || request.isTransactional();
        }

        jobConfig.setEnableTransactional(transactional);
        jobConfig.setErrorStrategy(replay ? ErrorStrategy.NONE : request.getErrorStrategy());

        jobConfig.setRetryWaitTime(request.getRetryWaitTime());
        jobConfig.setRetryCount(request.getRetryCount());
        jobConfig.setLanguageTag(request.getLanguageTag());
        jobConfig.setEnableRollbackBackup(enableRollback);
        return jobConfig;
    }

    private void createTasks(DmExecAutoJobDO job, Stream<SplitScript> scripts) {
        RsExecAutoJobConfigObj jobConfig = job.getConfig();
        int order = 1;
        Hasher taskDigest = jobConfig.requiresCompleteExecution() ? Hashing.sha256().newHasher() : null;
        long taskBatchBytes = 0;
        List<DmExecAutoTaskDO> taskBatch = new ArrayList<>(AUTO_EXEC_TASK_INSERT_BATCH_SIZE);
        Iterator<SplitScript> iterator = scripts.iterator();
        while (iterator.hasNext()) {
            SplitScript script = iterator.next();
            if (jobConfig.requiresCompleteExecution()) {
                RollbackSqlValidator.requireDml(script.getType(), Boolean.TRUE.equals(jobConfig.getRollbackReplay()));
            }

            long scriptBytes = Utf8.encodedLength(script.getScript());
            if (!taskBatch.isEmpty() && taskBatchBytes + scriptBytes > AUTO_EXEC_TASK_INSERT_MAX_BYTES) {
                insertTasks(taskBatch);
                taskBatch.clear();
                taskBatchBytes = 0;
            }

            DmExecAutoTaskDO execTask = new DmExecAutoTaskDO();
            execTask.setExecSql(script.getScript());
            execTask.setExecOrder(order++);
            if (script.getBodyStartCodeLine() > 0) {
                execTask.setSourceLine(script.getBodyStartCodeLine());
            }

            execTask.setStatus(AutoExecTaskStatus.WAIT_EXEC);
            execTask.setAutoExecJobId(job.getId());
            execTask.setBizId(DmTeamUtils.nextExecTaskBizId());
            execTask.setQueryId(UUID.randomUUID().toString());

            if (taskDigest != null) {
                hashTask(taskDigest, execTask);
            }

            taskBatch.add(execTask);
            taskBatchBytes += scriptBytes;
            if (taskBatch.size() == AUTO_EXEC_TASK_INSERT_BATCH_SIZE) {
                insertTasks(taskBatch);
                taskBatch.clear();
                taskBatchBytes = 0;
            }
        }

        if (order == 1) {
            throw new IllegalStateException("Auto execution job must contain at least one SQL statement.");
        }

        if (!taskBatch.isEmpty()) {
            insertTasks(taskBatch);
        }

        if (taskDigest != null) {
            jobConfig.setReplayTaskDigest(taskDigest.hash().toString());
            if (this.execDal.autoJobMapper().updateById(job) != 1) {
                throw new IllegalStateException("Cannot persist the approved rollback task list.");
            }
        }
    }

    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    @Override
    public void startJob(String jobBizId, String operatorUid) {
        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryByBizId(jobBizId);
        this.startPreparedJob(job, operatorUid, "jobBizId: " + jobBizId);
    }

    private void startPreparedJob(DmExecAutoJobDO job, String operatorUid, String jobIdentity) {
        if (StringUtils.isBlank(operatorUid)) {
            throw new IllegalArgumentException("Auto execution operator uid is required.");
        }

        if (job == null || this.execDal.autoJobMapper().startPreparedJob(job.getId(), operatorUid) != 1) {
            throw new IllegalStateException("Auto execution job is not ready to start, " + jobIdentity);
        }
    }

    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    @Override
    public void deleteJob(String jobBizId) {
        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryByBizId(jobBizId);
        if (job != null) {
            this.doDeleteJob(job.getId());
        }
    }

    private void doDeleteJob(long jobId) {
        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryByIdForUpdate(jobId);
        if (job == null) {
            return;
        }

        this.execDal.autoTaskMapper().deleteByJobId(jobId);
        this.execDal.autoJobMapper().deleteById(jobId);
    }

    @Override
    public void dispatchJob(Long jobId) {
        TransactionTemplate tx = new TransactionTemplate(this.txManager);
        Boolean claimed = tx.execute(status -> claimForPackaging(jobId));
        if (!Boolean.TRUE.equals(claimed)) {
            return;
        }

        AutoExecTaskPackageInfo taskPackage;
        try {
            taskPackage = this.create(jobId);
        } catch (RuntimeException e) {
            tx.executeWithoutResult(status -> failPackaging(jobId, e));
            throw e;
        }

        Map.Entry<RSocketSendDTO, AutoExecJobDTO> dispatch = tx.execute(status -> prepareDispatch(jobId, taskPackage));
        if (dispatch == null) {
            return;
        }

        DmExecAutoJobDO dispatchedJob = this.execDal.autoJobMapper().queryById(jobId);
        this.approvalStateService.markExecutionDispatched(dispatchedJob.getDependOnBizId());
        try {
            this.cluster.requireSchedulerLeader();
            this.execRService.dispatchJob(dispatch.getKey(), dispatch.getValue());
        } catch (Throwable e) {
            log.error("Dispatch auto exec job failed, jobId: {}.msg:{}", jobId, ExceptionUtils.getRootCauseMessage(e), e);
        }
    }

    private boolean claimForPackaging(Long jobId) {
        this.cluster.requireSchedulerLeader();
        DmExecAutoJobDO pending = execDal.autoJobMapper().queryById(jobId);
        if (pending == null || pending.getStatus() != AutoExecJobStatus.INIT) {
            return false;
        }

        DmApprovalDO ticket = approvalDal.approvalMapper().queryByBizId(pending.getDependOnBizId());
        DmApprovalDO customTicket = null;
        if (ticket != null && customApprovalService.isCustomApproval(ticket)) {
            // Keep the ticket-before-job lock order used by ticket control operations.
            customTicket = approvalDal.approvalMapper().selectByIdForUpdate(ticket.getId());
            if (customTicket == null || ApprovalStatus.isEndStatus(customTicket.getTicketStatus())) {
                return false;
            }
        }

        if (execDal.autoJobMapper().claimJobForPackaging(jobId) != 1) {
            return false;
        }

        if (customTicket != null && !customApprovalService.canExecute(customTicket, pending.getUid())) {
            execDal.autoJobMapper().updateJobStatus(jobId, AutoExecJobStatus.FAILED);
            approvalStateService.failExecution(pending.getDependOnBizId(), DmI18nUtils.getMessage(I18nDmMsgKeys.CUSTOM_APPROVAL_NO_PERMISSION.name()));
            return false;
        }
        return true;
    }

    private void failPackaging(Long jobId, RuntimeException error) {
        DmExecAutoJobDO failedJob = execDal.autoJobMapper().queryById(jobId);
        if (failedJob == null || execDal.autoJobMapper().markJobFailedIfActive(jobId) != 1) {
            return;
        }

        Locale locale = DmI18nUtils.getLocale();
        RsExecAutoJobConfigObj config = failedJob.getConfig();
        if (config != null && StringUtils.isNotBlank(config.getLanguageTag())) {
            locale = Locale.forLanguageTag(config.getLanguageTag());
        }

        String message = DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_JOB_PREPARE_ERROR_MESSAGE.name(), locale, ExceptionUtils.getRootCauseMessage(error));
        this.monitorDal.bizLogMapper().insert(new DmMonBizLogDO(Loglevel.ERROR, message, LogDependBizType.AUTO_EXEC_JOB, failedJob.getBizId()));
        this.approvalStateService.failExecution(failedJob.getDependOnBizId(), message);
    }

    private Map.Entry<RSocketSendDTO, AutoExecJobDTO> prepareDispatch(Long jobId, AutoExecTaskPackageInfo taskPackage) {
        this.cluster.requireSchedulerLeader();
        DmExecAutoJobDO jobDO = execDal.autoJobMapper().queryByIdForUpdate(jobId);
        if (jobDO == null || jobDO.getStatus() != AutoExecJobStatus.PACKAGING) {
            log.info("Job {} was dispatched by another console", jobId);
            return null;
        }

        DsEntry dsEntry = objectQueryDao.queryByDsId(jobDO.getDataSourceId());
        if (dsEntry.getClusterId() == null) {
            execDal.autoJobMapper().updateJobStatus(jobDO.getId(), AutoExecJobStatus.FAILED);
            return null;
        }

        RSocketSendDTO sendDTO = buildRSocketSendDTO(dsEntry.getClusterId());
        AutoExecJobDTO autoExecJob = prepareJobData(jobDO, taskPackage);

        RsExecAutoJobConfigObj config = jobDO.getConfig();
        if (config != null && config.requiresCompleteExecution()) {
            config.setRollbackAttemptId(taskPackage.getAttachmentId());
            if (Boolean.TRUE.equals(config.getEnableRollbackBackup())) {
                Date expires = DateTimeUtils.plusHourDate(DmTime.now(), config.requireRollbackPolicy().getTtlHours());
                RollbackCaptureState capture = new RollbackCaptureState();
                capture.setExpiresAt(expires.getTime());
                config.setCapture(capture);
            }
        }

        jobDO.setStatus(AutoExecJobStatus.WAIT_EXEC);
        jobDO.setLastReportTime(DmTime.now());
        jobDO.setWorkerSeqNumber(sendDTO.getWorkerSeqNumber());
        execDal.autoJobMapper().updateById(jobDO);
        return new AbstractMap.SimpleImmutableEntry<>(sendDTO, autoExecJob);
    }

    private void insertTasks(List<DmExecAutoTaskDO> tasks) {
        if (this.execDal.autoTaskMapper().batchInsert(tasks) != tasks.size()) {
            throw new IllegalStateException("Batch insert auto execution tasks failed.");
        }
    }

    private void hashTask(Hasher digest, DmExecAutoTaskDO task) {
        String query = task.getQueryId();
        String sql = task.getExecSql();
        digest.putInt(task.getExecOrder());
        digest.putInt(query.length()).putString(query, StandardCharsets.UTF_8);
        digest.putInt(sql.length()).putString(sql, StandardCharsets.UTF_8);
    }

    @Override
    public AutoExecTaskPackageInfo create(long jobId) {
        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryById(jobId);
        if (job.getStatus() != AutoExecJobStatus.PACKAGING) {
            throw new IllegalStateException("Auto execution job is not ready for packaging, jobId: " + jobId);
        }

        DmDsDO dsDO = this.dsDal.dsMapper().queryDsIdentityById(job.getDataSourceId());
        DataSourceConfig dsConfig = this.configService.fetchDsConfigFromExists(dsDO.getId());
        List<String> levels = new ArrayList<>();
        levels.add(dsDO.getDsEnvId().toString());
        levels.add(dsDO.getId().toString());
        levels.addAll(job.getLevels());

        Map<UmiTypes, Object> levelsParam = this.configService.parseLevels(levels).levelsParam();
        SqlParserParameters parserParameters = this.configService.fetchSqlParserParameters(dsConfig, levelsParam);

        // Approved exports use the primary account for execution and masking. Keep the actual operator
        // in job.uid for SQL audit, the execution history and task package ownership.
        boolean export = job.getConfig() != null && job.getConfig().getExportFormat() != null;
        String executionUid = job.getUid();
        if (export) {
            executionUid = AuthDal.ROOT_USER_UID;
        }

        AnalysisQueryOptions options = AnalysisQueryOptions.builder()
            .currentUid(executionUid)
            .dataSourceId(dsDO.getId())
            .levels(levelsParam) //
            .parameters(parserParameters) //
            .skip(QueryAnalysisFeature.REWRITE)
            .build();

        ExportQueryValidator exportValidator = null;
        if (export) {
            exportValidator = new ExportQueryValidator(this.configService, dsConfig, options.getParameters().version());
        }

        QueryRequest template = DmDsUtils.createRequestCtx(dsConfig);
        template.setRequester(Requester.TICKET);
        DmDsUtils.fillRequestConfig(Collections.singletonList(template), dsDO.getId());

        String packageFileName = jobId + ".tasks.zip";
        Path writingFile = Path.of(GlobalConfUtils.getTempDataHome(), "exec", packageFileName + ".tmp");
        try {
            Files.createDirectories(writingFile.getParent());
            Files.deleteIfExists(writingFile);
            Files.createFile(writingFile);

            MessageDigest digest = MessageDigest.getInstance("MD5");

            try (OutputStream fileOutput = Files.newOutputStream(writingFile, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
                    DigestOutputStream digestOutput = new DigestOutputStream(fileOutput, digest);
                    BufferedOutputStream buffered = new BufferedOutputStream(digestOutput, 64 * 1024);
                    ZipOutputStream zipOutput = new ZipOutputStream(buffered, StandardCharsets.UTF_8)) {
                zipOutput.setLevel(Deflater.BEST_SPEED);

                writeTaskEntries(job, zipOutput, dsConfig, options, template, exportValidator);
            }

            String md5 = HexFormat.of().formatHex(digest.digest());
            long fileSize = Files.size(writingFile);
            long attachmentId = this.localFileService.addAsEditing(job.getUid(), writingFile, packageFileName, SysAttachmentType.SQL_FILE_TASK);

            AutoExecTaskPackageInfo info = new AutoExecTaskPackageInfo();
            info.setAttachmentId(attachmentId);
            info.setFileSize(fileSize);
            info.setMd5(md5);
            return info;
        } catch (Exception e) {
            try {
                Files.deleteIfExists(writingFile);
            } catch (Exception deleteError) {
                log.warn("Delete incomplete auto execution task package failed: {}", writingFile, deleteError);
            }

            throw new IllegalStateException("Create auto execution task package failed, jobId: " + jobId, e);
        }
    }

    private void writeTaskEntries(DmExecAutoJobDO job, ZipOutputStream zipOutput, DataSourceConfig dsConfig, AnalysisQueryOptions options, QueryRequest template,
                                  ExportQueryValidator exportValidator) throws Exception {
        long jobId = job.getId();
        RsExecAutoJobConfigObj config = job.getConfig();
        boolean complete = config != null && config.requiresCompleteExecution();
        Hasher taskDigest = null;
        if (complete) {
            requireCompleteReplay(job);
            taskDigest = Hashing.sha256().newHasher();
        }

        if (config != null && Boolean.TRUE.equals(config.getEnableRollbackBackup())) {
            config.requireRollbackPolicy();
        }

        int maxExecOrder = this.execDal.autoTaskMapper().queryNeedExecTaskMaxOrder(jobId);
        int totalTaskCount = this.execDal.autoTaskMapper().queryNeedExecTaskCount(jobId);
        if (complete && totalTaskCount == 0) {
            throw new IllegalStateException("Cannot execute an empty rollback package.");
        }

        int processedTaskCount = 0;
        reportPackageProgress(job, 0, totalTaskCount);
        int fileNameWidth = Math.max(1, String.valueOf(maxExecOrder).length());

        int afterExecOrder = 0;
        while (true) {
            List<DmExecAutoTaskDO> tasks = this.execDal.autoTaskMapper().queryPackageTasks(jobId, afterExecOrder, TASK_FETCH_BATCH_SIZE);
            if (tasks.isEmpty()) {
                break;
            }

            ZipEntry entry = new ZipEntry(String.format(Locale.ROOT, "%0" + fileNameWidth + "d", tasks.get(0).getExecOrder()));
            entry.setTime(0L);
            zipOutput.putNextEntry(entry);
            try (JsonGenerator jsonOutput = JsonUtils.defaultObjectMapper().getFactory().createGenerator(zipOutput)) {
                jsonOutput.disable(JsonGenerator.Feature.AUTO_CLOSE_TARGET);
                jsonOutput.setRootValueSeparator(null);
                for (DmExecAutoTaskDO task : tasks) {
                    checkPackageTask(jobId, task, taskDigest, processedTaskCount + 1);
                    QueryRequest request = buildTaskRequest(task, dsConfig, options, template, config, exportValidator);
                    this.auditService.prepareAudit(job.getDataSourceId(), job.getUid(), request);
                    JsonUtils.defaultObjectMapper().writeValue(jsonOutput, request);
                    jsonOutput.writeRaw('\n');

                    processedTaskCount++;
                    reportPackageProgress(job, processedTaskCount, totalTaskCount);
                }
            }

            zipOutput.closeEntry();
            afterExecOrder = tasks.get(tasks.size() - 1).getExecOrder();
        }

        String digest = complete ? taskDigest.hash().toString() : null;
        if (complete && !digest.equals(config.getReplayTaskDigest())) {
            throw new IllegalStateException("Rollback tasks differ from the approved SQL or execution order.");
        }

        if (processedTaskCount != totalTaskCount) {
            throw new IllegalStateException("Auto execution tasks changed while creating package.");
        }
    }

    private void reportPackageProgress(DmExecAutoJobDO job, int processed, int total) {
        if (processed == total || processed % 10 == 0) {
            approvalStateService.reportExecutionPreparationProgress(job.getDependOnBizId(), processed, total);
        }
    }

    private void checkPackageTask(long jobId, DmExecAutoTaskDO task, Hasher digest, int expectedOrder) {
        if (execDal.autoJobMapper().heartbeatPackaging(jobId) != 1) {
            throw new IllegalStateException("Auto execution job stopped while creating task package.");
        }

        if (digest == null) {
            return;
        }

        if (task.getExecOrder() != expectedOrder) {
            throw new IllegalStateException("Incomplete rollback task sequence.");
        }

        hashTask(digest, task);
    }

    private QueryRequest buildTaskRequest(DmExecAutoTaskDO task, DataSourceConfig dsConfig, AnalysisQueryOptions options, QueryRequest template, RsExecAutoJobConfigObj config,
                                          ExportQueryValidator exportValidator) throws Exception {
        try (Stream<QueryRequest> analyzed = this.analysisService.analysisRequestsStream( //
                dsConfig, //
                new StringReader(task.getExecSql()), //
                Collections.emptyList(), //
                1, //
                0, //
                options //
        )) {
            Iterator<QueryRequest> iterator = analyzed.iterator();
            if (!iterator.hasNext()) {
                throw new IllegalStateException("Auto execution task must contain exactly one SQL statement.");
            }

            QueryRequest source = iterator.next();
            if (iterator.hasNext()) {
                throw new IllegalStateException("Auto execution task must contain exactly one SQL statement.");
            }

            if (config != null && config.getDdlExecType() == DdlExecType.ONLINE_DDL
                && (!source.hasQueryType(SplitQueryType.ALTER_TABLE) || source.hasQueryType(SplitQueryType.RENAME_TABLE))) {
                Locale locale = StringUtils.isNotBlank(config.getLanguageTag()) ? Locale.forLanguageTag(config.getLanguageTag()) : DmI18nUtils.getLocale();
                throw new IllegalStateException(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_DDL_STATEMENT_UNSUPPORTED_MESSAGE.name(), locale, task.getExecOrder()));
            }

            if (exportValidator != null) {
                exportValidator.validate(source);
            }

            if (config != null && config.requiresCompleteExecution()) {
                RollbackSqlValidator.requireDml(source.getQueryTypes(), Boolean.TRUE.equals(config.getRollbackReplay()));
            }

            QueryRequest request = DmDsUtils.createRequestCtx(dsConfig);
            request.setQueryId(task.getQueryId());
            request.setIndex(task.getExecOrder());
            if (task.getSourceLine() != null) {
                request.setBodyStartCodeLine(task.getSourceLine());
            }

            request.setQueryBody(source.getQueryBody());
            request.setQueryArgs(source.getQueryArgs());
            request.setQueryTypes(source.getQueryTypes());
            request.setDsId(template.getDsId());
            request.setDsType(source.getDsType());
            request.setRelations(source.getRelations());
            request.setColumnList(source.getColumnList());
            request.setUsingValueProcess(source.isUsingValueProcess());
            request.setRequester(Requester.TICKET);
            request.setRequestTime(task.getGmtCreate());
            request.setResultConf(template.getResultConf().clone());
            if (request.hasQueryType(SplitQueryType.SELECT)) {
                request.getResultConf().setFileOnly(true);
            }
            return request;
        }
    }

    @Override
    public byte[] read(long jobId, long attachmentId, long offset, int length) {
        if (offset < 0 || length <= 0) {
            throw new IllegalArgumentException("Invalid auto execution task package read range.");
        }

        DmExecAutoJobDO job = this.requireJob(jobId);
        return this.localFileService.consumeEditing(job.getUid(), attachmentId, packageFile -> {
            try (FileChannel channel = FileChannel.open(packageFile, StandardOpenOption.READ)) {
                long fileSize = channel.size();
                if (offset >= fileSize) {
                    this.localFileService.renewEditing(job.getUid(), attachmentId);
                    return new byte[0];
                }

                int readLength = (int) Math.min(length, fileSize - offset);
                ByteBuffer buffer = ByteBuffer.allocate(readLength);
                channel.position(offset);
                while (buffer.hasRemaining() && channel.read(buffer) >= 0) {
                    // Continue until the requested block is full or EOF is reached.
                }

                byte[] result;
                if (buffer.position() == readLength) {
                    result = buffer.array();
                } else {
                    result = new byte[buffer.position()];
                    buffer.flip();
                    buffer.get(result);
                }

                this.localFileService.renewEditing(job.getUid(), attachmentId);
                return result;
            }
        });
    }

    @Override
    public void delete(long attachmentId) {
        this.localFileService.deleteRecord(attachmentId);
    }

    private DmExecAutoJobDO requireJob(long jobId) {
        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryById(jobId);
        if (job == null) {
            throw new IllegalStateException("Auto execution job does not exist, jobId: " + jobId);
        }
        return job;
    }

    private SessionContextDTO createSessionContext(DataSourceConfig dsConfig, Map<UmiTypes, Object> levelsParam) {
        Map<String, Object> params = new HashMap<>();
        params.put(SessionSpi.PARAMS_DEFAULT_DB, StringUtils.toString(levelsParam.get(UmiTypes.Catalog)));
        params.put(SessionSpi.PARAMS_DEFAULT_SCHEMA, StringUtils.toString(levelsParam.get(UmiTypes.Schema)));
        SessionSpi sessionSpi = PluginManager.findSessionSpi(dsConfig.getDataSourceType());
        return sessionSpi.createSessionContext(dsConfig, params);
    }

    private AutoExecJobDTO prepareJobData(DmExecAutoJobDO job, AutoExecTaskPackageInfo taskPackage) {
        RsExecAutoJobConfigObj config = job.getConfig();
        AutoExecJobDTO job4Auto = new AutoExecJobDTO();
        job4Auto.setDdlExecType(config.getDdlExecType());
        job4Auto.setDdlExecOptions(config.getDdlExecOptions());
        job4Auto.setLanguageTag(config.getLanguageTag());
        job4Auto.setExportFormat(config.getExportFormat());
        job4Auto.setErrorStrategy(config.getErrorStrategy());
        job4Auto.setRetryCount(config.getRetryCount());
        job4Auto.setRetryWaitTime(config.getRetryWaitTime());
        job4Auto.setEnableTransactional(config.isEnableTransactional());
        job4Auto.setEnableRollbackBackup(config.getEnableRollbackBackup());
        job4Auto.setRollbackReplay(config.getRollbackReplay());
        DmDsDO dsDO = this.dsDal.dsMapper().queryDsIdentityById(job.getDataSourceId());
        DataSourceConfig dsConfig = this.configService.fetchDsConfigFromExists(dsDO.getId());

        job4Auto.setContextDTO(createJobSession(job, dsDO, dsConfig));
        job4Auto.setDsId(dsDO.getId());
        job4Auto.setJobId(job.getId());
        job4Auto.setTaskPackage(taskPackage);
        if (Boolean.TRUE.equals(config.getEnableRollbackBackup())) {
            job4Auto.setEnableTransactional(true);
            job4Auto.setRollbackPolicy(config.requireRollbackPolicy());
        }
        return job4Auto;
    }

    private SessionContextDTO createJobSession(DmExecAutoJobDO job, DmDsDO dsDO, DataSourceConfig dsConfig) {
        List<String> levels = new ArrayList<>();
        levels.add(dsDO.getDsEnvId().toString());
        levels.add(dsDO.getId().toString());
        levels.addAll(job.getLevels());
        Map<UmiTypes, Object> levelsParam = this.configService.parseLevels(levels).levelsParam();

        SessionContextDTO context = createSessionContext(dsConfig, levelsParam);
        if (job.getConfig().getExportFormat() != null) {
            // Conversion can outlast the idle timeout. The job closes the session and its result files.
            context.setMaxIdleTimeSec(0);
            context.setRdbReadOnly(true);
            context.setRdbAutoCommit(true);
        }
        return context;
    }

    @Override
    public RollbackCaptureDTO pollRollbackCapture(String worker, List<Long> runningJobIds) {
        DmExecAutoJobDO candidate = nextCaptureJob(worker, new HashSet<>(runningJobIds), DmTime.now());
        if (candidate == null) {
            return null;
        }

        // Load the source and checkpoint outside the job lock. Only a ready task consumes a capture attempt.
        RollbackCaptureDTO task = prepareCapture(candidate);
        return new TransactionTemplate(txManager).execute(status -> claimCapture(candidate, worker, task));
    }

    private RollbackCaptureDTO prepareCapture(DmExecAutoJobDO candidate) {
        RsExecAutoJobConfigObj config = candidate.getConfig();
        if (config.getCapture().retriesExhausted()) {
            return null;
        }

        try {
            RollbackCaptureDTO task = new RollbackCaptureDTO();
            task.setJobId(candidate.getId());
            task.setAttachmentId(Objects.requireNonNull(config.getRollbackAttemptId(), "Missing rollback attempt."));
            task.setRollbackPolicy(config.requireRollbackPolicy());
            task.setDsConfig(Objects.requireNonNull(configService.fetchDsConfigFromExists(candidate.getDataSourceId()), "Missing rollback data source."));
            task.setCheckpoint(dataRollbackConsoleService.readCheckpoint(candidate));
            return task;
        } catch (RuntimeException e) {
            log.error("Failed to prepare rollback capture, jobId: {}.msg:{}", candidate.getId(), ExceptionUtils.getRootCauseMessage(e), e);
            return null;
        }
    }

    private DmExecAutoJobDO nextCaptureJob(String worker, Set<Long> runningJobIds, Date now) {
        Date staleBefore = DateTimeUtils.plusMinuteDate(now, -5);
        DmExecAutoJobDO next = null;
        long afterJobId = 0;
        while (true) {
            List<Long> jobIds = execDal.rollbackBackupMapper().listPendingCaptureJobIds(now, afterJobId, TASK_FETCH_BATCH_SIZE);
            if (jobIds.isEmpty()) {
                return next;
            }

            List<DmExecAutoJobDO> candidates = execDal.autoJobMapper().listCaptureCandidates(worker, staleBefore, jobIds);
            next = earliestCapture(candidates, next, runningJobIds, now);
            // A full backup page may contain no jobs assigned to this worker.
            if (jobIds.size() < TASK_FETCH_BATCH_SIZE) {
                return next;
            }

            afterJobId = jobIds.get(jobIds.size() - 1);
        }
    }

    private DmExecAutoJobDO earliestCapture(List<DmExecAutoJobDO> page, DmExecAutoJobDO next, Set<Long> runningJobIds, Date now) {
        long earliest = next == null ? Long.MAX_VALUE : next.getConfig().getCapture().getRetryAt();
        for (DmExecAutoJobDO job : page) {
            if (runningJobIds.contains(job.getId())) {
                continue;
            }

            RollbackCaptureState capture = dueCapture(job.getConfig(), now);
            if (capture != null && capture.getRetryAt() < earliest) {
                next = job;
                earliest = capture.getRetryAt();
            }
        }
        return next;
    }

    private RollbackCaptureState dueCapture(RsExecAutoJobConfigObj config, Date now) {
        if (config == null || !Boolean.TRUE.equals(config.getEnableRollbackBackup())) {
            return null;
        }

        RollbackCaptureState capture = config.getCapture();
        if (capture == null || !capture.retryDue(now)) {
            return null;
        }
        return capture;
    }

    private RollbackCaptureDTO claimCapture(DmExecAutoJobDO candidate, String worker, RollbackCaptureDTO task) {
        DmExecAutoJobDO job = execDal.autoJobMapper().queryByIdForUpdate(candidate.getId());
        if (job == null || !Objects.equals(worker, job.getWorkerSeqNumber()) || !Objects.equals(candidate.getDataSourceId(), job.getDataSourceId())) {
            return null;
        }

        Date now = DmTime.now();
        if (job.getStatus() != AutoExecJobStatus.FINISH && (job.getLastReportTime() == null || !job.getLastReportTime().before(DateTimeUtils.plusMinuteDate(now, -5)))) {
            return null;
        }

        RsExecAutoJobConfigObj config = job.getConfig();
        RollbackCaptureState capture = dueCapture(config, now);
        Long attemptId = candidate.getConfig().getRollbackAttemptId();
        if (capture == null || !Objects.equals(config.getRollbackAttemptId(), attemptId)) {
            return null;
        }

        if (capture.retriesExhausted()) {
            capture.setStatus(BackupStatus.CAPTURE_FAILED);
            task = null;
            capture.setErrorMessage("Rollback capture timed out after the final attempt.");
            capture.setRetryAt(null);
        } else if (task == null) {
            capture.failPreparation("Cannot prepare rollback capture. Check the data source, policy and checkpoint.", DateTimeUtils.plusMinuteDate(now, 5).getTime());
        } else {
            capture.claim(DateTimeUtils.plusMinuteDate(now, 5).getTime());
            task.setCaptureAttempt(capture.getAttempts());
        }

        dataRollbackConsoleService.saveCaptureState(job);
        return task;
    }

    private boolean canChangeTaskSelection(DmExecAutoJobDO job) {
        boolean stopped = job.getStatus() == AutoExecJobStatus.PAUSE || job.getStatus() == AutoExecJobStatus.FAILED;
        return stopped && (job.getConfig() == null || !job.getConfig().requiresCompleteExecution());
    }

    @Override
    public void continueTask(String bizId, long taskId) {
        DmExecAutoJobDO job = requireJob(bizId);
        if (!canChangeTaskSelection(job)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_WRONG_OPERATE_ERROR_MESSAGE.name()));
        }

        DmExecAutoTaskDO execTaskDO = execDal.autoTaskMapper().selectById(taskId);
        if (execTaskDO == null || !execTaskDO.getAutoExecJobId().equals(job.getId())) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_TASK_JOB_NOT_MATCH_ERROR_MESSAGE.name()));
        }

        if (execTaskDO.getStatus() != AutoExecTaskStatus.CANCELED) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_TASK_NOT_SKIPPED.name()));
        }

        execDal.autoTaskMapper().updateStatusByTaskId(execTaskDO.getId(), AutoExecTaskStatus.WAIT_EXEC);
    }

    @Override
    public boolean skipTask(String bizId, long taskId) {
        DmExecAutoJobDO job = requireJob(bizId);
        if (!canChangeTaskSelection(job)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_WRONG_OPERATE_ERROR_MESSAGE.name()));
        }

        DmExecAutoTaskDO execTaskDO = execDal.autoTaskMapper().selectById(taskId);
        if (execTaskDO == null || !Objects.equals(execTaskDO.getAutoExecJobId(), job.getId())) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_TASK_JOB_NOT_MATCH_ERROR_MESSAGE.name()));
        }

        if (execTaskDO.getStatus() == AutoExecTaskStatus.FINISH || execTaskDO.getStatus() == AutoExecTaskStatus.WAIT_CONFIRM) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_TASK_IS_FINISH.name()));
        }

        execDal.autoTaskMapper().updateStatusByTaskId(execTaskDO.getId(), AutoExecTaskStatus.CANCELED);

        int count = this.execDal.autoTaskMapper().queryNeedExecTaskCount(job.getId());
        if (count == 0) {
            this.execDal.autoJobMapper().finishJob(job.getId());
            this.approvalStateService.completeExecution(job.getDependOnBizId());
            return true;
        }
        return false;
    }

    @Override
    public DmAutoExecJobVO queryAutoExecJob(String bizId, boolean canOperate) {
        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryByDependOnBizId(bizId);
        if (job == null) {
            return null;
        }

        DmAutoExecJobVO vo = new DmAutoExecJobVO();
        vo.setExecType(job.getExecType());
        vo.setLastReportTime(DateFormatType.s_yyyyMMdd_HHmmss.format(job.getLastReportTime()));
        if (job.getStatus() == AutoExecJobStatus.PACKAGING) {
            vo.setStatus(AutoExecJobStatus.INIT);
        } else {
            vo.setStatus(job.getStatus());
        }

        vo.setExecTime(DateFormatType.s_yyyyMMdd_HHmmss.format(job.getScheduleTime()));
        vo.setQueryId(job.getQueryId());
        vo.setId(job.getId());
        vo.setDdlExecType(job.getConfig().getDdlExecType());
        vo.setEnableTransactional(job.getConfig().isEnableTransactional());

        if (job.getWorkerSeqNumber() != null && job.getStatus() != AutoExecJobStatus.INIT && job.getStatus() != AutoExecJobStatus.FINISH
            && job.getStatus() != AutoExecJobStatus.TERMINATION) {
            DmSysWorkerDO workerStatus = this.systemDal.workerMapper().getByWsn(job.getWorkerSeqNumber());
            vo.setWorkerIP(workerStatus.getWorkerIp());
            vo.setWorkerStatus(workerStatus.getConnStatus());
            vo.setWorkerSeqNumber(workerStatus.getWorkerSeqNumber());
        }

        if (!job.getNormal()) {
            vo.setNormal(false);
            vo.setMessage(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_JOB_ERROR_STATUS_MESSAGE.name()));
        }

        boolean executionUnknown = this.isExecutionUnknown(job);
        if (executionUnknown) {
            vo.setNormal(false);
            vo.setMessage(DmI18nUtils.getMessage(I18nDmMsgKeys.CLUSTER_EXECUTION_UNKNOWN.name()));
        }

        if (!canOperate) {
            return vo;
        }

        if (executionUnknown) {
            vo.setCanEnd(true);
            return vo;
        }

        switch (job.getStatus()) {
            case INIT:
            case WAIT_EXEC:
            case EXECUTING: {
                vo.setCanPause(true);
                break;
            }
            case PAUSE: {
                vo.setCanRestart(true);
                vo.setCanEnd(true);
                break;
            }
            case FAILED: {
                vo.setCanRetry(true);
                vo.setCanEnd(true);
                break;
            }
        }
        return vo;
    }

    private boolean isExecutionUnknown(DmExecAutoJobDO job) {
        if (job.getStatus() == AutoExecJobStatus.FAILED || job.getStatus() == AutoExecJobStatus.PAUSE) {
            RsExecAutoJobConfigObj config = job.getConfig();
            return config != null && Boolean.TRUE.equals(config.getRollbackCommitPending());
        }

        if (job.getStatus() != AutoExecJobStatus.EXECUTING && job.getStatus() != AutoExecJobStatus.PAUSING) {
            return false;
        }
        return job.getLastReportTime().before(DateTimeUtils.plusMinuteDate(DmTime.now(), -5));
    }

    @Override
    public DmAutoExecProgressVO queryAutoExecProgress(String bizId) {
        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryByDependOnBizId(bizId);
        if (job == null) {
            return null;
        }

        if (job.getConfig() != null && job.getConfig().getDdlExecType() == DdlExecType.ONLINE_DDL) {
            return null;
        }

        int total = 0;
        int finished = 0;
        int failed = 0;
        int skipped = 0;
        List<AutoExecTaskStatusCountDO> statusCounts = this.execDal.autoTaskMapper().countByStatus(job.getId());
        if (statusCounts != null) {
            for (AutoExecTaskStatusCountDO count : statusCounts) {
                total += count.getTaskCount();
                if (count.getStatus() == AutoExecTaskStatus.FINISH) {
                    finished += count.getTaskCount();
                } else if (count.getStatus() == AutoExecTaskStatus.FAILED) {
                    failed += count.getTaskCount();
                } else if (count.getStatus() == AutoExecTaskStatus.CANCELED) {
                    skipped += count.getTaskCount();
                }
            }
        }

        DmAutoExecStatementProgressVO currentTask = null;
        if (job.getStatus() == AutoExecJobStatus.EXECUTING || job.getStatus() == AutoExecJobStatus.PAUSING) {
            currentTask = queryCurrentStatementProgress(job);
        }

        DmAutoExecProgressVO vo = new DmAutoExecProgressVO();
        vo.setJobId(job.getId());
        if (job.getStatus() == AutoExecJobStatus.PACKAGING) {
            vo.setJobStatus(AutoExecJobStatus.INIT);
        } else {
            vo.setJobStatus(job.getStatus());
        }

        vo.setTotalTaskCount(total);
        vo.setFinishedTaskCount(finished);
        vo.setFailedTaskCount(failed);
        vo.setSkippedTaskCount(skipped);
        vo.setCurrentTask(currentTask);
        return vo;
    }

    private DmAutoExecStatementProgressVO queryCurrentStatementProgress(DmExecAutoJobDO job) {
        AutoExecProgress live = queryWorkerProgress(job);
        if (live != null && StringUtils.isNotBlank(live.queryId())) {
            DmExecAutoTaskDO task = this.execDal.autoTaskMapper().queryByQueryId(live.queryId());
            if (task != null && job.getId().equals(task.getAutoExecJobId()) && task.getStatus() != AutoExecTaskStatus.FINISH && task.getStatus() != AutoExecTaskStatus.CANCELED
                && task.getStatus() != AutoExecTaskStatus.FAILED) {
                DmAutoExecStatementProgressVO current = new DmAutoExecStatementProgressVO();
                current.setTaskId(task.getId());
                current.setExecuteOrder(task.getExecOrder());
                current.setPhase(live.phase());
                current.setUnit(live.unit());
                current.setProcessedCount(live.processedCount());
                current.setTotalCount(live.totalCount());
                current.setEstimated(live.estimated());
                return current;
            }
        }

        DmExecAutoTaskDO executing = this.execDal.autoTaskMapper().queryFirstExecutingByJobId(job.getId());
        if (executing == null) {
            return null;
        }

        DmAutoExecStatementProgressVO current = new DmAutoExecStatementProgressVO();
        current.setTaskId(executing.getId());
        current.setExecuteOrder(executing.getExecOrder());
        return current;
    }

    private AutoExecProgress queryWorkerProgress(DmExecAutoJobDO job) {
        if (StringUtils.isBlank(job.getWorkerSeqNumber()) || isExecutionUnknown(job)) {
            return null;
        }

        DmSysWorkerDO worker = this.systemDal.workerMapper().queryConnectedByWsn(job.getWorkerSeqNumber());
        if (worker == null) {
            return null;
        }

        RSocketSendDTO sendDTO = new RSocketSendDTO();
        sendDTO.setClusterId(worker.getClusterId());
        sendDTO.setWorkerSeqNumber(worker.getWorkerSeqNumber());
        sendDTO.setWorkerIP(worker.getWorkerIp());
        sendDTO.setUid(worker.getUid());
        sendDTO.setRSocketSendType(RSocketSendType.SPECIFIED);
        try {
            return this.execRService.queryProgress(sendDTO, job.getId());
        } catch (Exception e) {
            // Fall back to persisted task state when the Worker cannot report a live snapshot.
            log.error("Failed to query auto execution progress, jobId={}, wsn={}", job.getId(), job.getWorkerSeqNumber(), e);
            return null;
        }
    }

    @Override
    public List<DmAutoExecExportFileVO> queryAutoExecExportFiles(String bizId, boolean canDownload) {
        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryByDependOnBizId(bizId);
        if (job == null) {
            return List.of();
        }

        List<DmExecAutoTaskFileDO> records = this.execDal.autoTaskFileMapper().queryListByJobId(job.getId());
        if (records == null || records.isEmpty()) {
            return List.of();
        }

        long nowMs = System.currentTimeMillis();
        List<DmAutoExecExportFileVO> result = new ArrayList<>(records.size());
        for (DmExecAutoTaskFileDO file : records) {
            AutoExecTaskFileStatus effectiveStatus = AutoExecService.effectiveFileStatus(file, nowMs);

            DmAutoExecExportFileVO vo = new DmAutoExecExportFileVO();
            vo.setFileId(file.getId());
            vo.setTaskId(file.getAutoExecTaskId());
            vo.setExecuteOrder(file.getExecOrder());
            vo.setFileName(file.getFileName());
            vo.setFileFormat(file.getFileFormat());
            vo.setFileSize(file.getFileSize());
            vo.setRowCount(file.getRowCount());
            vo.setStatus(effectiveStatus);
            vo.setExpireTimeMs(file.getExpireTimeMs());
            vo.setDownloadable(canDownload && effectiveStatus == AutoExecTaskFileStatus.READY);
            result.add(vo);
        }

        return result;
    }

    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    @Override
    public void stopJob(String bizId) {
        DmExecAutoJobDO job = requireJob(bizId);
        this.stopJob(job.getId());
    }

    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    @Override
    public void endJob(String bizId) {
        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryByDependOnBizId(bizId);
        if (job == null) {
            return;
        }

        job = this.execDal.autoJobMapper().queryByIdForUpdate(job.getId());
        if (job == null || job.getStatus() == AutoExecJobStatus.TERMINATION) {
            return;
        }

        boolean executionUnknown = this.isExecutionUnknown(job);
        if (job.getStatus() != AutoExecJobStatus.PAUSE && job.getStatus() != AutoExecJobStatus.FAILED && !executionUnknown) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_RETRY_JOB_ERROR_MESSAGE.name()));
        }

        job.setStatus(AutoExecJobStatus.TERMINATION);
        execDal.autoJobMapper().updateById(job);
        execDal.autoTaskMapper().cancelAllWaitTask(job.getId());
        if (executionUnknown) {
            String message = DmI18nUtils.getMessage(I18nDmMsgKeys.CLUSTER_EXECUTION_UNKNOWN.name());
            this.monitorDal.bizLogMapper().insert(new DmMonBizLogDO(Loglevel.WARING, message, LogDependBizType.AUTO_EXEC_JOB, job.getBizId()));
        }

        this.approvalStateService.cancelExecution(job.getDependOnBizId());
    }

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void retryJob(String bizId) {
        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryByIdForUpdate(requireJob(bizId).getId());
        if (job == null || (job.getStatus() != AutoExecJobStatus.FAILED && job.getStatus() != AutoExecJobStatus.PAUSE)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_RETRY_JOB_ERROR_MESSAGE.name()));
        }

        RsExecAutoJobConfigObj config = job.getConfig();
        if (config != null && Boolean.TRUE.equals(config.getRollbackCommitPending())) {
            throw new ErrorMessageException("Cannot retry a rollback transaction with an unconfirmed commit.");
        }

        if (config != null && Boolean.TRUE.equals(config.getRollbackReplay())) {
            requireCompleteReplay(job);
        }

        if (config != null && Boolean.TRUE.equals(config.getEnableRollbackBackup())) {
            this.dataRollbackConsoleService.requirePlugin();
            RollbackCaptureState capture = config.getCapture();
            if (capture != null && capture.getStatus() != BackupStatus.DISCARDED && capture.getStatus() != BackupStatus.PREPARING) {
                throw new ErrorMessageException("Cannot retry job while database commit status is unconfirmed. Please verify target database state manually.");
            }
        }

        job.setStatus(AutoExecJobStatus.INIT);
        int updateCount = execDal.autoJobMapper().retryJob(job.getId());
        if (updateCount <= 0) {
            return;
        }

        execDal.autoTaskMapper().retryTask(job.getId());
    }

    private void requireCompleteReplay(DmExecAutoJobDO job) {
        RsExecAutoJobConfigObj config = job.getConfig();
        String digest = config.getReplayTaskDigest();
        if (StringUtils.isBlank(digest)) {
            throw new ErrorMessageException("Missing approved rollback task digest.");
        }

        if (Boolean.TRUE.equals(config.getRollbackCommitPending()) || this.execDal.autoTaskMapper().countUnsafeReplayTasks(job.getId()) != 0) {
            throw new ErrorMessageException("Cannot replay an incomplete or unconfirmed rollback. Verify the target database first.");
        }
    }

    @Override
    public DmPageVO<DmAutoExecTaskVO> queryAutoExecTaskSummaryList(String bizId, boolean canOperate, AutoExecTaskStatus status, PageObj pageDO, int sqlSummaryLength) {
        Page<?> page = PageUtils.startPage(pageDO);
        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryByDependOnBizId(bizId);
        if (job == null) {
            return new DmPageVO<>(page);
        }

        IPage<DmExecAutoTaskDO> iPage = this.execDal.autoTaskMapper().querySummaryListByJobId(page, job.getId(), status, sqlSummaryLength);
        return this.convertTaskPage(job, canOperate, iPage);
    }

    private DmPageVO<DmAutoExecTaskVO> convertTaskPage(DmExecAutoJobDO job, boolean canOperate, IPage<DmExecAutoTaskDO> iPage) {
        DmPageVO<DmAutoExecTaskVO> result = new DmPageVO<>(iPage);

        for (DmExecAutoTaskDO taskDO : iPage.getRecords()) {
            DmAutoExecTaskVO vo = new DmAutoExecTaskVO();
            vo.setTaskId(taskDO.getId());
            vo.setStatus(taskDO.getStatus());
            vo.setExecSql(taskDO.getExecSql());
            vo.setAffectLine(taskDO.getAffectRow() != null ? taskDO.getAffectRow() : 0L);
            vo.setExecCount(taskDO.getExecCount());
            vo.setExecuteOrder(taskDO.getExecOrder());
            vo.setSourceLine(taskDO.getSourceLine());
            vo.setActualStartTime(DateFormatType.s_yyyyMMdd_HHmmss.format(taskDO.getGmtLastStart()));
            vo.setActualEndTime(DateFormatType.s_yyyyMMdd_HHmmss.format(taskDO.getGmtLastEnd()));
            if (canOperate && canChangeTaskSelection(job)) {
                AutoExecTaskStatus status = taskDO.getStatus();
                boolean canceled = status == AutoExecTaskStatus.CANCELED;
                vo.setCanSkip(!canceled && status != AutoExecTaskStatus.FINISH && status != AutoExecTaskStatus.WAIT_CONFIRM);
                vo.setCanCancelSkip(canceled);
            }

            result.getRecords().add(vo);
        }
        return result;
    }

    @Override
    public String queryAutoExecTaskSql(String bizId, long taskId) {
        DmExecAutoJobDO job = this.requireJob(bizId);
        DmExecAutoTaskDO task = this.execDal.autoTaskMapper().selectById(taskId);
        if (task == null || !job.getId().equals(task.getAutoExecJobId())) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_WRONG_OPERATE_ERROR_MESSAGE.name()));
        }
        return task.getExecSql();
    }

    private DmExecAutoJobDO requireJob(String bizId) {
        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryByDependOnBizId(bizId);
        if (job == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_WRONG_OPERATE_ERROR_MESSAGE.name()));
        }
        return job;
    }

    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    private void stopJob(Long jobId) {
        DmExecAutoJobDO job = execDal.autoJobMapper().queryByIdForUpdate(jobId);

        AutoExecJobStatus status = job.getStatus();
        if (status == AutoExecJobStatus.INIT || status == AutoExecJobStatus.PACKAGING) {
            job.setStatus(AutoExecJobStatus.PAUSE);
            this.execDal.autoJobMapper().updateById(job);
            return;
        }

        if (status == AutoExecJobStatus.PAUSE || status == AutoExecJobStatus.FAILED || status == AutoExecJobStatus.FINISH || status == AutoExecJobStatus.TERMINATION) {
            log.warn("Job {} was already stopped", jobId);
            return;
        }

        if (status == AutoExecJobStatus.PAUSING) {
            return;
        }

        this.execRService.pauseJob(CallUtils.buildSendDTO(job.getWorkerSeqNumber()), jobId);

        job.setStatus(AutoExecJobStatus.PAUSING);
        this.execDal.autoJobMapper().updateById(job);
    }

    private RSocketSendDTO buildRSocketSendDTO(long bindClusterId) {
        List<DmSysWorkerDO> workers = this.systemDal.workerMapper().queryConnectedByClusterId(bindClusterId);
        if (workers.isEmpty()) {
            throw new ErrorMessageException(DmErrorCode.CLUSTER_HAVE_NO_WORKS_ERROR.code(), MessageUtils.getClusterHaveNoWorksErrorMessage(bindClusterId));
        }

        DmSysWorkerDO worker = workers.get(new Random(System.currentTimeMillis()).nextInt(workers.size()));

        RSocketSendDTO sendDTO = new RSocketSendDTO();
        sendDTO.setClusterId(worker.getClusterId());
        sendDTO.setWorkerSeqNumber(worker.getWorkerSeqNumber());
        sendDTO.setWorkerIP(worker.getWorkerIp());
        sendDTO.setRSocketSendType(RSocketSendType.SPECIFIED);

        return sendDTO;
    }
}
