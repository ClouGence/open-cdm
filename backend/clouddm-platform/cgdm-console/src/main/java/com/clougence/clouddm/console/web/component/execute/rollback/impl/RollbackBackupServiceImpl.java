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

import java.nio.file.Path;
import java.util.Date;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.api.console.rollback.RollbackArtifactDTO;
import com.clougence.clouddm.console.web.component.execute.rollback.RollbackBackupService;
import com.clougence.clouddm.console.web.component.file.ConsoleFileStore;
import com.clougence.clouddm.platform.dal.access.ApprovalDal;
import com.clougence.clouddm.platform.dal.access.ExecutionDal;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;
import com.clougence.clouddm.platform.dal.model.execution.BackupStatus;
import com.clougence.clouddm.platform.dal.model.execution.DmExecAutoJobDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecRollbackBackupDO;
import com.clougence.clouddm.platform.dal.model.execution.RollbackCaptureState;

@Service
public class RollbackBackupServiceImpl implements RollbackBackupService {

    private final ExecutionDal     executionDal;

    private final ApprovalDal      approvalDal;

    private final ConsoleFileStore consoleFiles;

    public RollbackBackupServiceImpl(ExecutionDal executionDal, ApprovalDal approvalDal, ConsoleFileStore consoleFiles){
        this.executionDal = executionDal;
        this.approvalDal = approvalDal;
        this.consoleFiles = consoleFiles;
    }

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void publish(DmExecAutoJobDO job, RollbackArtifactDTO artifact, Path stagingFile, String actualSha256, String checkpoint, Date expireTime) {
        DmExecAutoJobDO current = executionDal.autoJobMapper().queryByIdForUpdate(job.getId());
        if (current == null || current.getConfig() == null) {
            throw new IllegalStateException("Rollback upload does not belong to the active task package.");
        }

        Long currentAttempt = current.getConfig().getRollbackAttemptId();
        if (!artifact.getAttachmentId().equals(currentAttempt) || !Objects.equals(current.getWorkerSeqNumber(), job.getWorkerSeqNumber())) {
            throw new IllegalStateException("Rollback upload does not belong to the active task package.");
        }

        DmExecRollbackBackupDO existing = executionDal.rollbackBackupMapper().queryByJobIdForUpdate(job.getId());
        if (existing != null && existing.hasPublishedArtifact()) {
            consoleFiles.verifyPublishedBackup(existing, artifact);
            return;
        }

        RollbackCaptureState capture = current.getConfig().getCapture();
        boolean sameCheckpoint = existing != null && existing.hasPendingCheckpoint() && checkpoint.equals(existing.getCheckpoint());
        if (!sameCheckpoint || capture == null || !capture.canCapture(DmTime.now())) {
            throw new IllegalStateException("Rollback capture requires a confirmed commit.");
        }

        DmApprovalDO ticket = approvalDal.approvalMapper().queryByBizIdWithoutRawSql(current.getDependOnBizId());
        if (ticket == null) {
            throw new IllegalStateException("Missing source ticket for job " + current.getId());
        }

        if (!ticket.getId().equals(existing.getTicketId())) {
            throw new IllegalStateException("Rollback backup does not belong to the source ticket.");
        }

        existing.setOwnerUid(ticket.getOwnerUid());
        existing.setAttachmentId(consoleFiles.storeBackup(existing, stagingFile, artifact.getFileSize(), actualSha256));
        existing.setStatus(BackupStatus.COMMITTED);
        existing.setBackupRows(artifact.getBackupRows());
        existing.setStatementCount(artifact.getStatementCount());
        existing.setFileSize(artifact.getFileSize());
        existing.setFileSha256(actualSha256);
        existing.setExpireTime(expireTime);
        if (executionDal.rollbackBackupMapper().publish(existing) != 1) {
            throw new IllegalStateException("Rollback artifact was not accepted for job " + job.getId());
        }

        capture.finish(BackupStatus.COMMITTED);
        DmExecAutoJobDO update = new DmExecAutoJobDO();
        update.setId(current.getId());
        update.setConfig(current.getConfig());
        if (executionDal.autoJobMapper().updateById(update) != 1) {
            throw new IllegalStateException("Cannot persist rollback capture state for job " + current.getId());
        }
    }

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void expire(DmExecRollbackBackupDO item, Date now) {
        if (executionDal.rollbackBackupMapper().markExpired(item, now) == 1) {
            consoleFiles.deleteBackup(item.getAttachmentId());
        }
    }
}
