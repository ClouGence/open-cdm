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
package com.clougence.clouddm.console.web.component.execute.rollback.impl;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.*;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.console.rollback.RollbackArtifactDTO;
import com.clougence.clouddm.api.console.rollback.RollbackCheckpoint;
import com.clougence.clouddm.api.console.rollback.RollbackChunkDTO;
import com.clougence.clouddm.api.console.rollback.RollbackOutcomeDTO;
import com.clougence.clouddm.console.web.component.config.DataRollbackPluginConfigService;
import com.clougence.clouddm.console.web.component.execute.model.RollbackTicketFileMO;
import com.clougence.clouddm.console.web.component.execute.rollback.DataRollbackConsoleService;
import com.clougence.clouddm.console.web.component.execute.rollback.RollbackBackupService;
import com.clougence.clouddm.console.web.component.file.ConsoleFileStore;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.model.fo.ticket.DmAddTicketFO;
import com.clougence.clouddm.console.web.model.fo.ticket.DmListRollbackBackupFO;
import com.clougence.clouddm.console.web.model.vo.DmPageVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmTicketResultVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmTicketRollbackBackupVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmTicketRollbackPreviewVO;
import com.clougence.clouddm.console.web.service.approval.ApprovalControlService;
import com.clougence.clouddm.platform.dal.access.*;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.execution.BackupStatus;
import com.clougence.clouddm.platform.dal.model.execution.DmExecAutoJobDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecRollbackBackupDO;
import com.clougence.clouddm.platform.dal.model.execution.RollbackCaptureState;
import com.clougence.clouddm.platform.dal.model.execution.RsExecAutoJobConfigObj;
import com.clougence.clouddm.platform.dal.model.monitor.DmMonBizLogDO;
import com.clougence.clouddm.platform.dal.model.monitor.LogDependBizType;
import com.clougence.clouddm.platform.dal.model.monitor.Loglevel;
import com.clougence.clouddm.platform.dal.model.system.DmSysAttachmentDO;
import com.clougence.clouddm.platform.dal.util.PageUtils;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.rollback.DataRollbackSpi;
import com.clougence.clouddm.sdk.rollback.RollbackPolicyConfig;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.DateTimeUtils;
import com.clougence.utils.JsonUtils;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class DataRollbackConsoleServiceImpl implements DataRollbackConsoleService {

    private static final int                PREVIEW_MAX_CHARS = 256 * 1024;

    private static final Set<BackupStatus>  PUBLISHED_STATES  = Set.of(BackupStatus.COMMITTED, BackupStatus.EXPIRED, BackupStatus.DELETED);

    @Resource
    private ConsoleFileStore                consoleFiles;

    @Resource
    private SystemDal                       systemDal;

    @Resource
    private ExecutionDal                    executionDal;

    @Resource
    private RollbackBackupService           rollbackBackupService;

    @Resource
    private ApprovalDal                     approvalDal;

    @Resource
    private MonitorDal                      monitorDal;

    @Resource
    private DataSourceDal                   dataSourceDal;

    @Resource
    private DataRollbackPluginConfigService configService;

    @Lazy
    @Resource
    private ApprovalControlService          approvalControlService;

    @Override
    public DataRollbackSpi requirePlugin() {
        DataRollbackSpi spi = PluginManager.findSpi(DataRollbackSpi.class, DataRollbackSpi.NAME);
        if (!PluginManager.isReady() || spi == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.DATA_ROLLBACK_PLUGIN_UNAVAILABLE));
        }
        return spi;
    }

    @Override
    public RollbackPolicyConfig requireEnabledPolicy(String primaryUid) {
        return configService.findEnabledConfig(primaryUid).orElseThrow(() -> new ErrorMessageException("Data rollback backup is disabled or plugin is unavailable."));
    }

    @Override
    public boolean prepareCaptureCommit(DmExecAutoJobDO job, String checkpoint) {
        RollbackCaptureState capture = job.getConfig().getCapture();
        if (capture == null || capture.getStatus() != BackupStatus.PREPARING) {
            return false;
        }

        RollbackCheckpoint payload = parseCheckpoint(checkpoint);
        if (payload.getStart() == null || payload.getEnd() != null) {
            throw new IllegalArgumentException("Invalid rollback commit checkpoint.");
        }

        Date expires = DateTimeUtils.plusHourDate(DmTime.now(), job.getConfig().requireRollbackPolicy().getTtlHours());
        DmApprovalDO ticket = approvalDal.approvalMapper().queryByBizIdWithoutRawSql(job.getDependOnBizId());
        if (ticket == null) {
            throw new IllegalStateException("Missing source ticket for job " + job.getId());
        }

        DmExecRollbackBackupDO record = new DmExecRollbackBackupDO();
        record.setTicketId(ticket.getId());
        record.setJobId(job.getId());
        record.setStatus(BackupStatus.PREPARING);
        record.setCheckpoint(checkpoint);
        record.setExpireTime(expires);
        if (executionDal.rollbackBackupMapper().insert(record) != 1) {
            throw new IllegalStateException("Cannot persist rollback checkpoint for job " + job.getId());
        }

        capture.setStatus(BackupStatus.COMMIT_PENDING);
        capture.setExpiresAt(expires.getTime());
        return true;
    }

    @Override
    public String readCheckpoint(DmExecAutoJobDO job) {
        return requireCheckpoint(executionDal.rollbackBackupMapper().queryByJobId(job.getId()));
    }

    private String requireCheckpoint(DmExecRollbackBackupDO backup) {
        if (backup == null || StringUtils.isBlank(backup.getCheckpoint())) {
            throw new IllegalStateException("Missing pending rollback checkpoint.");
        }

        if (!backup.hasPendingCheckpoint()) {
            throw new IllegalStateException("Rollback checkpoint is no longer pending.");
        }
        return backup.getCheckpoint();
    }

    private RollbackCheckpoint parseCheckpoint(String json) {
        RollbackCheckpoint checkpoint;
        try {
            checkpoint = JsonUtils.toObjStrict(json, RollbackCheckpoint.class);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid rollback checkpoint.", e);
        }

        if (checkpoint == null) {
            throw new IllegalArgumentException("Missing rollback checkpoint.");
        }
        return checkpoint;
    }

    private void saveCommittedCheckpoint(DmExecAutoJobDO job, String checkpoint) {
        RollbackCheckpoint committed = parseCheckpoint(checkpoint);
        if (committed.getEnd() == null) {
            throw new IllegalArgumentException("Missing final capture position.");
        }

        // Only the end position may change after commit.
        String saved = requireCheckpoint(executionDal.rollbackBackupMapper().queryByJobIdForUpdate(job.getId()));
        RollbackCheckpoint intent = parseCheckpoint(saved);
        boolean sameCounts = Objects.equals(intent.getStatements(), committed.getStatements()) && Objects.equals(intent.getAffectedRows(), committed.getAffectedRows());
        if (!sameCounts || !Objects.equals(intent.getStart(), committed.getStart())) {
            throw new IllegalArgumentException("Rollback checkpoint differs from the recorded commit intent.");
        }

        if (executionDal.rollbackBackupMapper().updateCheckpoint(job.getId(), checkpoint) != 1) {
            throw new IllegalStateException("Cannot update rollback checkpoint for job " + job.getId());
        }
    }

    @Override
    public void confirmCaptureCommit(DmExecAutoJobDO job) {
        RollbackCaptureState capture = job.getConfig().getCapture();
        if (capture != null && capture.getStatus() == BackupStatus.COMMIT_PENDING) {
            capture.setStatus(BackupStatus.COMMITTED_PENDING);
            capture.setRetryAt(DateTimeUtils.plusMinuteDate(DmTime.now(), 5).getTime());
        }
    }

    @Override
    public void saveCaptureState(DmExecAutoJobDO job) {
        RollbackCaptureState capture = job.getConfig().getCapture();
        if (capture.getStatus() == BackupStatus.CAPTURE_FAILED && capture.retriesExhausted()) {
            executionDal.rollbackBackupMapper().markCaptureFailed(job.getId());
        }

        DmExecAutoJobDO update = new DmExecAutoJobDO();
        update.setId(job.getId());
        update.setConfig(job.getConfig());
        if (executionDal.autoJobMapper().updateById(update) != 1) {
            throw new IllegalStateException("Cannot persist rollback capture state for job " + job.getId());
        }
    }

    @Override
    public void uploadChunk(DmExecAutoJobDO job, RollbackChunkDTO chunk) {
        requirePlugin();
        if (chunk == null || chunk.getData() == null || StringUtils.isBlank(chunk.getUploadId())) {
            throw new IllegalArgumentException("Invalid rollback chunk payload.");
        }

        Long offset = chunk.getOffset();
        if (offset == null || offset < 0) {
            throw new IllegalArgumentException("Invalid rollback chunk offset.");
        }

        Path stagingFile = consoleFiles.stagingPath(job.getId(), chunk.getUploadId());
        try {
            Files.createDirectories(stagingFile.getParent());
            try (FileChannel channel = FileChannel.open(stagingFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                channel.position(offset);
                ByteBuffer buf = ByteBuffer.wrap(chunk.getData());
                while (buf.hasRemaining()) {
                    channel.write(buf);
                }
            }
        } catch (IOException e) {
            String msg = "[Data Rollback Console] Write rollback chunk failed, jobId=" + job.getId() + ", err=" + ExceptionUtils.getRootCauseMessage(e);
            log.error(msg, e);
            throw new IllegalStateException(msg, e);
        }
    }

    @Override
    public void finishArtifact(DmExecAutoJobDO job, RollbackArtifactDTO artifact) {
        requirePlugin();
        Long attemptId = artifact.getAttachmentId();
        Long expectedAttempt = job.getConfig().getRollbackAttemptId();
        if (attemptId == null || !attemptId.equals(expectedAttempt)) {
            throw new IllegalStateException("Rollback upload does not belong to the active task package.");
        }

        Path stagingFile = consoleFiles.stagingPath(job.getId(), artifact.getUploadId());
        try {
            DmExecRollbackBackupDO pending = executionDal.rollbackBackupMapper().queryByJobId(job.getId());
            if (pending != null && pending.hasPublishedArtifact()) {
                consoleFiles.verifyPublishedBackup(pending, artifact);
                return;
            }

            if (artifact.getFileSize() == null || artifact.getBackupRows() == null || artifact.getStatementCount() == null) {
                throw new IllegalArgumentException("Missing rollback SQL size or row counts.");
            }

            String actualSha256 = consoleFiles.verifyUpload(stagingFile, artifact.getFileSize(), artifact.getFileSha256());
            String checkpoint = requireCheckpoint(pending);
            RollbackPolicyConfig policy = job.getConfig().requireRollbackPolicy();
            long maxBytes = policy.getMaxPayloadMb() * 1024L * 1024L;
            boolean invalidRows = artifact.getStatementCount() <= 0 || artifact.getBackupRows() < artifact.getStatementCount();
            if (invalidRows || artifact.getFileSize() <= 0 || artifact.getFileSize() > maxBytes) {
                throw new IllegalArgumentException("Invalid rollback SQL size or row counts.");
            }

            Date expireTime = DateTimeUtils.plusHourDate(DmTime.now(), policy.getTtlHours());
            rollbackBackupService.publish(job, artifact, stagingFile, actualSha256, checkpoint, expireTime);
        } catch (Exception e) {
            String msg = "[Data Rollback Console] Finish rollback artifact failed, jobId=" + job.getId() + ", err=" + ExceptionUtils.getRootCauseMessage(e);
            log.error(msg, e);
            throw new IllegalStateException(msg, e);
        } finally {
            try {
                Files.deleteIfExists(stagingFile);
            } catch (IOException ignored) {
                // Temporary file cleanup must not mask the original result.
            }
        }
    }

    @Override
    public void reportOutcome(DmExecAutoJobDO job, RollbackOutcomeDTO outcome) {
        if (outcome == null || StringUtils.isBlank(outcome.getStatus())) {
            return;
        }

        BackupStatus status;
        try {
            status = BackupStatus.valueOf(outcome.getStatus().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            log.warn("[Data Rollback Console] Unknown rollback status: {}", outcome.getStatus());
            return;
        }

        RollbackCaptureState capture = job.getConfig().getCapture();
        if (capture == null) {
            throw new IllegalStateException("Missing rollback capture for job " + job.getId());
        }

        BackupStatus previous = capture.getStatus();
        if (previous == BackupStatus.COMMITTED || previous == BackupStatus.NO_CHANGES || previous == status) {
            return;
        }

        // Late success still applies to the same checkpoint, but a failure belongs only to its own attempt.
        if (status == BackupStatus.CAPTURE_FAILED && !Objects.equals(outcome.getCaptureAttempt(), capture.getAttempts())) {
            return;
        }

        if (previous == BackupStatus.CAPTURE_FAILED && status == BackupStatus.COMMITTED_PENDING) {
            return;
        }

        boolean unconfirmed = previous == BackupStatus.UNKNOWN && !Boolean.TRUE.equals(job.getConfig().getRollbackCommitPending());
        if (previous == BackupStatus.PREPARING || previous == BackupStatus.DISCARDED || unconfirmed) {
            if (previous != BackupStatus.PREPARING || (status != BackupStatus.DISCARDED && status != BackupStatus.UNKNOWN)) {
                throw new IllegalStateException("Cannot confirm a captured transaction without its checkpoint.");
            }

            capture.finish(status);
        } else if (status == BackupStatus.UNKNOWN && previous != BackupStatus.COMMIT_PENDING) {
            return;
        } else {
            applyCaptureOutcome(job, outcome, capture, status);
        }

        String error = outcome.getErrorMessage();
        capture.setErrorMessage(error == null ? null : error.substring(0, Math.min(error.length(), 2048)));
        saveCaptureState(job);
    }

    private void applyCaptureOutcome(DmExecAutoJobDO job, RollbackOutcomeDTO outcome, RollbackCaptureState capture, BackupStatus status) {
        switch (status) {
            case COMMITTED_PENDING -> {
                saveCommittedCheckpoint(job, outcome.getCheckpoint());
                capture.setStatus(status);
                capture.setRetryAt(DateTimeUtils.plusMinuteDate(DmTime.now(), 5).getTime());
            }
            case CAPTURE_FAILED -> {
                capture.setStatus(status);
                capture.setRetryAt(capture.retriesExhausted() ? null : DateTimeUtils.plusMinuteDate(DmTime.now(), 1).getTime());
            }
            // A non-empty artifact is already registered atomically before this acknowledgement.
            case COMMITTED -> {
                if (executionDal.rollbackBackupMapper().deletePending(job.getId()) != 1) {
                    throw new IllegalStateException("Missing pending rollback backup for job " + job.getId());
                }

                capture.finish(BackupStatus.NO_CHANGES);
            }
            case UNKNOWN -> {
                capture.setStatus(status);
            }
            default -> throw new IllegalArgumentException("Invalid rollback capture outcome: " + status);
        }
    }

    private DmExecRollbackBackupDO loadBackupDetails(DmExecRollbackBackupDO backup) {
        if (backup == null) {
            return null;
        }

        List<DmExecRollbackBackupDO> rows = loadBackupDetails(List.of(backup));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<DmExecRollbackBackupDO> loadBackupDetails(List<DmExecRollbackBackupDO> backups) {
        if (backups.isEmpty()) {
            return backups;
        }

        Set<Long> ticketIds = new HashSet<>();
        Set<Long> jobIds = new HashSet<>();
        Set<Long> attachmentIds = new HashSet<>();
        for (DmExecRollbackBackupDO backup : backups) {
            ticketIds.add(backup.getTicketId());
            jobIds.add(backup.getJobId());
            if (backup.getRollbackTicketId() != null) {
                ticketIds.add(backup.getRollbackTicketId());
            }

            if (backup.getAttachmentId() != null) {
                attachmentIds.add(backup.getAttachmentId());
            }
        }

        Map<Long, DmApprovalDO> tickets = CollectionUtils.indexBy(approvalDal.approvalMapper().queryTicketInfoByIds(ticketIds), DmApprovalDO::getId);
        Map<Long, DmExecAutoJobDO> jobs = CollectionUtils.indexBy(executionDal.autoJobMapper().queryJobInfoByIds(jobIds), DmExecAutoJobDO::getId);
        Map<Long, DmSysAttachmentDO> files = Map.of();
        if (!attachmentIds.isEmpty()) {
            files = CollectionUtils.indexBy(systemDal.attachmentMapper().queryRollbackFilesByIds(attachmentIds), DmSysAttachmentDO::getId);
        }

        List<DmExecRollbackBackupDO> rows = new ArrayList<>(backups.size());
        for (DmExecRollbackBackupDO backup : backups) {
            DmApprovalDO ticket = tickets.get(backup.getTicketId());
            DmExecAutoJobDO job = jobs.get(backup.getJobId());
            if (ticket == null || job == null) {
                continue;
            }

            backup.setTicketBizId(ticket.getBizId());
            backup.setTicketTitle(ticket.getTicketTitle());
            backup.setOwnerUid(ticket.getOwnerUid());
            backup.setJobBizId(job.getBizId());
            backup.setDataSourceId(job.getDataSourceId());
            DmApprovalDO rollback = backup.getRollbackTicketId() == null ? null : tickets.get(backup.getRollbackTicketId());
            if (rollback != null && ticket.getPrimaryUid().equals(rollback.getPrimaryUid())) {
                backup.setRollbackTicketBizId(rollback.getBizId());
                backup.setRollbackTicketStatus(rollback.getTicketStatus());
            }

            DmSysAttachmentDO file = backup.getAttachmentId() == null ? null : files.get(backup.getAttachmentId());
            if (file != null) {
                backup.setFileSize(file.getFileSize());
                backup.setFileSha256(file.getFileHash());
            }

            applyPendingCaptureState(backup, job);
            rows.add(backup);
        }
        return rows;
    }

    private void applyPendingCaptureState(DmExecRollbackBackupDO backup, DmExecAutoJobDO job) {
        if (!backup.hasPendingCheckpoint() || job.getConfig() == null || job.getConfig().getCapture() == null) {
            return;
        }

        RollbackCaptureState capture = job.getConfig().getCapture();
        backup.setErrorMessage(capture.getErrorMessage());
        if (capture.getStatus() == BackupStatus.CAPTURE_FAILED) {
            backup.setStatus(BackupStatus.CAPTURE_FAILED);
        }
    }

    @Override
    public DmPageVO<DmTicketRollbackBackupVO> listBackups(String primaryUid, String uid, DmListRollbackBackupFO query) {
        requirePlugin();
        Page<?> page = PageUtils.startPage(query.getPage());
        String owner = primaryUid.equals(uid) ? null : uid;
        String keyword = query.getKeyword();
        Set<Long> ticketIds = new HashSet<>();
        Set<Long> jobIds = new HashSet<>();
        List<DmApprovalDO> tickets = approvalDal.approvalMapper().listBackupTickets(primaryUid, owner, keyword);
        collectBackupIds(tickets, List.of(), ticketIds, jobIds);
        if (keyword != null && !keyword.isEmpty()) {
            List<Long> dsIds = dataSourceDal.dsMapper().listIdsByName(primaryUid, keyword);
            if (!dsIds.isEmpty()) {
                List<DmApprovalDO> visible = approvalDal.approvalMapper().listBackupTickets(primaryUid, owner, null);
                collectBackupIds(visible, dsIds, ticketIds, jobIds);
            }
        }

        if (jobIds.isEmpty()) {
            return new DmPageVO<>(page);
        }

        IPage<DmExecRollbackBackupDO> backups = executionDal.rollbackBackupMapper().listBackups(page, ticketIds, jobIds);
        DmPageVO<DmTicketRollbackBackupVO> result = new DmPageVO<>(backups);
        List<DmExecRollbackBackupDO> rows = loadBackupDetails(backups.getRecords());
        if (rows.isEmpty()) {
            return result;
        }

        fillBackupDataSources(primaryUid, rows);
        Date now = DmTime.now();
        boolean enabled = configService.isEnabledForOwner(primaryUid);
        for (DmExecRollbackBackupDO backup : rows) {
            result.getRecords().add(DmTicketRollbackBackupVO.fromDO(backup, enabled, now));
        }
        return result;
    }

    private void collectBackupIds(List<DmApprovalDO> tickets, List<Long> dsIds, Set<Long> ticketIds, Set<Long> jobIds) {
        if (tickets.isEmpty()) {
            return;
        }

        List<String> bizIds = new ArrayList<>(tickets.size());
        for (DmApprovalDO ticket : tickets) {
            ticketIds.add(ticket.getId());
            bizIds.add(ticket.getBizId());
        }

        jobIds.addAll(executionDal.autoJobMapper().listIdsByTicketBizIds(bizIds, dsIds));
    }

    private void fillBackupDataSources(String primaryUid, List<DmExecRollbackBackupDO> rows) {
        Set<Long> sourceIds = new HashSet<>();
        for (DmExecRollbackBackupDO backup : rows) {
            sourceIds.add(backup.getDataSourceId());
        }

        Map<Long, DmDsDO> sources = CollectionUtils.indexBy(dataSourceDal.dsMapper().queryDsInfoByOwnerAndIds(primaryUid, sourceIds), DmDsDO::getId);
        for (DmExecRollbackBackupDO backup : rows) {
            DmDsDO source = sources.get(backup.getDataSourceId());
            if (source != null) {
                backup.setDataSourceName(source.getInstanceDesc());
                backup.setDataSourceType(source.getDataSourceType());
            }
        }
    }

    @Override
    public DmTicketRollbackBackupVO queryBackupDetail(DmApprovalDO ticket) {
        if (!this.configService.isPluginAvailable()) {
            DmTicketRollbackBackupVO detail = new DmTicketRollbackBackupVO();
            detail.setPluginAvailable(false);
            detail.setSupported(false);
            detail.setEnabled(false);
            detail.setCanCreateRollbackTicket(false);
            detail.setCanDownload(false);
            return detail;
        }

        long ticketId = ticket.getId();
        DmExecRollbackBackupDO latest = executionDal.rollbackBackupMapper().queryLatestByTicketId(ticketId);
        boolean published = latest != null && PUBLISHED_STATES.contains(latest.getStatus());
        DmExecRollbackBackupDO backup = published ? loadBackupDetails(latest) : null;
        Date now = DmTime.now();
        DmTicketRollbackBackupVO detail = DmTicketRollbackBackupVO.fromDO(backup, configService.isEnabledForOwner(ticket.getPrimaryUid()), now);
        detail.setSupported(false);
        if (ticket.getBindDsId() != null) {
            DmDsDO source = dataSourceDal.dsMapper().queryDsIdentityById(ticket.getBindDsId());
            detail.setSupported(source != null && source.getDataSourceType() != null && requirePlugin().supports(source.getDataSourceType()));
        }

        if (published) {
            return detail;
        }

        if (latest != null) {
            detail.setId(latest.getId());
            detail.setTicketBizId(ticket.getBizId());
        }

        DmExecAutoJobDO job;
        if (latest == null) {
            job = executionDal.autoJobMapper().queryByDependOnBizId(ticket.getBizId());
        } else {
            job = executionDal.autoJobMapper().queryById(latest.getJobId());
        }

        if (job == null || job.getConfig() == null) {
            return detail;
        }

        RollbackCaptureState capture = job.getConfig().getCapture();
        if (capture != null) {
            detail.setJobId(job.getId());
            detail.setTicketId(ticketId);
            BackupStatus status = capture.getStatus();
            detail.setCaptureRetryScheduled(capture.retryScheduled(now));
            if (status == BackupStatus.COMMITTED_PENDING && !capture.canCapture(now)) {
                status = BackupStatus.EXPIRED;
            }

            detail.setStatus(status);
            detail.setErrorMessage(capture.getErrorMessage());
        }
        return detail;
    }

    @Override
    public DmTicketRollbackPreviewVO previewRollbackSql(long ticketId, Long backupId) {
        DmExecRollbackBackupDO backupDO = requireReadyBackup(ticketId, backupId);
        try (Reader reader = new InputStreamReader(consoleFiles.openBackup(backupDO), StandardCharsets.UTF_8)) {
            char[] preview = new char[PREVIEW_MAX_CHARS + 1];
            int length = 0;
            while (length < preview.length) {
                int read = reader.read(preview, length, preview.length - length);
                if (read < 0) {
                    break;
                }

                length += read;
            }

            DmTicketRollbackPreviewVO vo = new DmTicketRollbackPreviewVO();
            vo.setContent(new String(preview, 0, Math.min(length, PREVIEW_MAX_CHARS)));
            vo.setTruncated(length > PREVIEW_MAX_CHARS);
            vo.setFileSize(backupDO.getFileSize() != null ? backupDO.getFileSize() : 0L);
            return vo;
        } catch (IOException e) {
            String msg = "[Data Rollback Console] Preview rollback SQL failed, ticketId=" + ticketId + ", err=" + ExceptionUtils.getRootCauseMessage(e);
            log.error(msg, e);
            throw new ErrorMessageException(msg);
        }
    }

    @Override
    public void writeRollbackSqlToStream(DmExecRollbackBackupDO backupDO, OutputStream outputStream) {
        long ticketId = backupDO.getTicketId();
        try (InputStream input = consoleFiles.openBackup(backupDO)) {
            input.transferTo(outputStream);
            outputStream.flush();
        } catch (IOException e) {
            String msg = "[Data Rollback Console] Stream rollback SQL failed, ticketId=" + ticketId + ", err=" + ExceptionUtils.getRootCauseMessage(e);
            log.error(msg, e);
            throw new ErrorMessageException(msg);
        }
    }

    @Override
    public boolean isRollbackReplay(Long backupId, Long dataSourceId) {
        if (backupId == null) {
            return false;
        }

        DmExecRollbackBackupDO source = loadBackupDetails(executionDal.rollbackBackupMapper().queryById(backupId));
        if (source == null || !Objects.equals(source.getDataSourceId(), dataSourceId)) {
            throw new ErrorMessageException("Rollback datasource no longer matches the source ticket.");
        }

        if (!source.isAvailable(DmTime.now())) {
            throw new ErrorMessageException("Rollback backup is unavailable or expired.");
        }
        return true;
    }

    @Override
    public DmTicketResultVO createRollbackTicket(String puid, String uid, long sourceTicketId, Long backupId) {
        DmExecRollbackBackupDO backupDO = requireReadyBackup(sourceTicketId, backupId);
        if (backupDO.getRollbackTicketId() != null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.DATA_ROLLBACK_BACKUP_UNAVAILABLE));
        }

        DmApprovalDO sourceTicket = this.approvalDal.approvalMapper().selectById(sourceTicketId);
        if (sourceTicket == null) {
            throw new ErrorMessageException("Source ticket does not exist.");
        }

        DmDsDO dsDO = this.dataSourceDal.dsMapper().queryDsIdentityById(sourceTicket.getBindDsId());
        if (dsDO == null || !Objects.equals(dsDO.getId(), backupDO.getDataSourceId())) {
            throw new ErrorMessageException("Rollback datasource no longer matches the source ticket.");
        }

        Path generatedSqlFile = Paths.get(GlobalConfUtils.getTempDataHome(), "upload", "rollback-ticket-" + sourceTicketId + "-" + UUID.randomUUID() + ".sql");
        try {
            Files.createDirectories(generatedSqlFile.getParent());
            try (InputStream sql = consoleFiles.openBackup(backupDO)) {
                Files.copy(sql, generatedSqlFile);
            }

            List<String> dbLevels = new ArrayList<>();
            dbLevels.add(String.valueOf(dsDO.getDsEnvId()));
            dbLevels.add(String.valueOf(dsDO.getId()));
            if (sourceTicket.getLevels() != null) {
                dbLevels.addAll(sourceTicket.getLevels());
            }

            DmAddTicketFO fo = new DmAddTicketFO();
            fo.setDbLevels(dbLevels);
            fo.setTicketTitle("[Rollback] " + sourceTicket.getTicketTitle());
            fo.setDescription("Auto-generated data rollback ticket for source ticket #" + sourceTicket.getId() + " (" + sourceTicket.getBizId() + ")");

            String fileName = "rollback-" + sourceTicket.getBizId() + ".sql";
            RollbackTicketFileMO rollbackFile = new RollbackTicketFileMO(backupDO.getId(), generatedSqlFile, fileName);
            return this.approvalControlService.createSqlTicket(puid, uid, fo, rollbackFile);
        } catch (ErrorMessageException e) {
            throw e;
        } catch (Exception e) {
            String msg = "[Data Rollback Console] Create rollback ticket failed, sourceTicketId=" + sourceTicketId + ", err=" + ExceptionUtils.getRootCauseMessage(e);
            log.error(msg, e);
            throw new ErrorMessageException(msg);
        } finally {
            try {
                Files.deleteIfExists(generatedSqlFile);
            } catch (IOException ignored) {
                // Temporary file cleanup must not mask the original result.
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void deleteBackup(long ticketId, long backupId, String uid) {
        requirePlugin();
        DmExecRollbackBackupDO backup = loadBackupDetails(executionDal.rollbackBackupMapper().queryById(backupId));
        Date now = DmTime.now();
        if (backup == null || !Objects.equals(backup.getTicketId(), ticketId) || !backup.canDelete(now)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.DATA_ROLLBACK_DELETE_UNAVAILABLE));
        }

        if (executionDal.rollbackBackupMapper().markDeleted(backup, now) != 1) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.DATA_ROLLBACK_DELETE_UNAVAILABLE));
        }

        consoleFiles.deleteBackup(backup.getAttachmentId());
        String message = DmI18nUtils.getMessage(I18nDmMsgKeys.DATA_ROLLBACK_BACKUP_DELETED, uid, String.valueOf(backupId));
        monitorDal.bizLogMapper().insert(new DmMonBizLogDO(Loglevel.INFO, message, LogDependBizType.AUTO_EXEC_JOB, backup.getJobBizId()));
    }

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void retryCapture(long ticketId, long backupId, String uid) {
        requirePlugin();
        DmExecRollbackBackupDO initial = executionDal.rollbackBackupMapper().queryById(backupId);
        if (initial == null || !Objects.equals(initial.getTicketId(), ticketId)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.DATA_ROLLBACK_RETRY_UNAVAILABLE));
        }

        DmExecAutoJobDO job = executionDal.autoJobMapper().queryByIdForUpdate(initial.getJobId());
        DmExecRollbackBackupDO backup = executionDal.rollbackBackupMapper().queryByJobIdForUpdate(initial.getJobId());
        Date now = DmTime.now();
        requireRetryableBackup(backup, ticketId, backupId, now);
        RollbackCaptureState capture = requireFailedCapture(job, now);
        if (executionDal.rollbackBackupMapper().reopenForCapture(backupId) != 1) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.DATA_ROLLBACK_RETRY_UNAVAILABLE));
        }

        capture.scheduleManualRetry(now.getTime());
        saveCaptureState(job);
        String message = DmI18nUtils.getMessage(I18nDmMsgKeys.DATA_ROLLBACK_CAPTURE_RETRIED, uid, String.valueOf(backupId));
        monitorDal.bizLogMapper().insert(new DmMonBizLogDO(Loglevel.INFO, message, LogDependBizType.AUTO_EXEC_JOB, job.getBizId()));
    }

    private void requireRetryableBackup(DmExecRollbackBackupDO backup, long ticketId, long backupId, Date now) {
        if (backup == null || !Objects.equals(backup.getId(), backupId) || !Objects.equals(backup.getTicketId(), ticketId)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.DATA_ROLLBACK_RETRY_UNAVAILABLE));
        }

        if (!backup.hasPendingCheckpoint() || backup.getAttachmentId() != null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.DATA_ROLLBACK_RETRY_UNAVAILABLE));
        }

        if (StringUtils.isBlank(backup.getCheckpoint()) || backup.isExpired(now)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.DATA_ROLLBACK_RETRY_UNAVAILABLE));
        }
    }

    private RollbackCaptureState requireFailedCapture(DmExecAutoJobDO job, Date now) {
        if (job == null || job.getConfig() == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.DATA_ROLLBACK_RETRY_UNAVAILABLE));
        }

        RsExecAutoJobConfigObj config = job.getConfig();
        RollbackCaptureState capture = Boolean.TRUE.equals(config.getEnableRollbackBackup()) ? config.getCapture() : null;
        if (capture == null || capture.getStatus() != BackupStatus.CAPTURE_FAILED || !capture.canCapture(now)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.DATA_ROLLBACK_RETRY_UNAVAILABLE));
        }
        return capture;
    }

    @Override
    public DmExecRollbackBackupDO requireReadyBackup(long ticketId, Long backupId) {
        requirePlugin();
        if (backupId == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.DATA_ROLLBACK_BACKUP_UNAVAILABLE));
        }

        DmExecRollbackBackupDO backupDO = loadBackupDetails(executionDal.rollbackBackupMapper().queryById(backupId));
        if (backupDO == null || !Objects.equals(backupDO.getTicketId(), ticketId)) {
            throw new ErrorMessageException("No committed rollback backup is available for this ticket.");
        }

        Date now = DmTime.now();
        if (backupDO.effectiveStatus(now) == BackupStatus.EXPIRED) {
            throw new ErrorMessageException("Rollback backup has expired.");
        }

        if (!backupDO.isAvailable(now)) {
            throw new ErrorMessageException("No committed rollback backup is available for this ticket.");
        }
        return backupDO;
    }
}
