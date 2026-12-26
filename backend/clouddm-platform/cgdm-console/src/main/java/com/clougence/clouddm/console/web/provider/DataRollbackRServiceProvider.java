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
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.clougence.clouddm.api.console.rollback.DataRollbackRService;
import com.clougence.clouddm.api.console.rollback.RollbackArtifactDTO;
import com.clougence.clouddm.api.console.rollback.RollbackCaptureDTO;
import com.clougence.clouddm.api.console.rollback.RollbackChunkDTO;
import com.clougence.clouddm.api.console.rollback.RollbackOutcomeDTO;
import com.clougence.clouddm.comm.RSocketApiClass;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;
import com.clougence.clouddm.console.web.component.execute.AutoExecService;
import com.clougence.clouddm.console.web.component.execute.rollback.DataRollbackConsoleService;
import com.clougence.clouddm.platform.dal.access.ExecutionDal;
import com.clougence.clouddm.platform.dal.model.execution.AutoExecJobStatus;
import com.clougence.clouddm.platform.dal.model.execution.DmExecAutoJobDO;
import com.clougence.clouddm.platform.dal.model.execution.RsExecAutoJobConfigObj;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;

@Service
@RSocketApiClass
public class DataRollbackRServiceProvider extends AbstractBasicProvider implements DataRollbackRService {

    @Resource
    private ExecutionDal               execDal;

    @Resource
    private AutoExecService            autoExecService;

    @Resource
    private DataRollbackConsoleService dataRollbackConsoleService;

    @Override
    public void uploadChunk(WorkerIdentity identity, RollbackChunkDTO chunk) {
        if (!checkAccessKey(identity)) {
            throw new IllegalStateException("Worker authentication failed.");
        }

        DmExecAutoJobDO job = requireRollbackUploadJob(identity, chunk != null ? chunk.getJobId() : null);
        this.dataRollbackConsoleService.uploadChunk(job, chunk);
    }

    @Override
    public void finishArtifact(WorkerIdentity identity, RollbackArtifactDTO artifact) {
        if (!checkAccessKey(identity)) {
            throw new IllegalStateException("Worker authentication failed.");
        }

        DmExecAutoJobDO job = requireRollbackUploadJob(identity, artifact != null ? artifact.getJobId() : null);
        this.dataRollbackConsoleService.finishArtifact(job, artifact);
    }

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public boolean prepareCommit(WorkerIdentity identity, Long jobId, Long attachmentId, String checkpoint) {
        if (!checkAccessKey(identity) || jobId == null || attachmentId == null) {
            return false;
        }

        DmExecAutoJobDO job = execDal.autoJobMapper().queryByIdForUpdate(jobId);
        if (job == null || job.getStatus() != AutoExecJobStatus.EXECUTING || !Objects.equals(job.getWorkerSeqNumber(), identity.getWorkerSeqNumber())) {
            return false;
        }

        RsExecAutoJobConfigObj config = job.getConfig();
        if (config == null || !config.requiresCompleteExecution() || Boolean.TRUE.equals(config.getRollbackCommitPending())) {
            return false;
        }

        if (!attachmentId.equals(config.getRollbackAttemptId())) {
            return false;
        }

        if (Boolean.TRUE.equals(config.getEnableRollbackBackup())) {
            if (StringUtils.isBlank(checkpoint) || !dataRollbackConsoleService.prepareCaptureCommit(job, checkpoint)) {
                return false;
            }
        } else if (checkpoint != null || !Boolean.TRUE.equals(config.getRollbackReplay())) {
            return false;
        }

        config.setRollbackCommitPending(true);
        updateRollbackConfig(job);
        return true;
    }

    @Override
    public RollbackCaptureDTO pollCapture(WorkerIdentity identity, List<Long> runningJobIds) {
        if (!checkAccessKey(identity)) {
            throw new IllegalStateException("Worker authentication failed.");
        }
        return autoExecService.pollRollbackCapture(identity.getWorkerSeqNumber(), runningJobIds);
    }

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void reportOutcome(WorkerIdentity identity, RollbackOutcomeDTO outcome) {
        if (!checkAccessKey(identity) || outcome == null || outcome.getJobId() == null) {
            return;
        }

        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryByIdForUpdate(outcome.getJobId());
        if (job == null || !Objects.equals(job.getWorkerSeqNumber(), identity.getWorkerSeqNumber())) {
            return;
        }

        RsExecAutoJobConfigObj config = job.getConfig();
        if (config == null || !Boolean.TRUE.equals(config.getEnableRollbackBackup()) || outcome.getAttachmentId() == null) {
            return;
        }

        if (!outcome.getAttachmentId().equals(config.getRollbackAttemptId())) {
            return;
        }

        this.dataRollbackConsoleService.reportOutcome(job, outcome);
    }

    private DmExecAutoJobDO requireRollbackUploadJob(WorkerIdentity identity, Long jobId) {
        if (jobId == null) {
            throw new IllegalArgumentException("Auto execution jobId is required.");
        }

        DmExecAutoJobDO job = this.execDal.autoJobMapper().queryById(jobId);
        boolean owned = job != null && Objects.equals(job.getWorkerSeqNumber(), identity.getWorkerSeqNumber());
        RsExecAutoJobConfigObj config = owned ? job.getConfig() : null;
        if (config == null || !Boolean.TRUE.equals(config.getEnableRollbackBackup())) {
            throw new IllegalStateException("Rollback upload not authorized for jobId: " + jobId);
        }
        return job;
    }

    private void updateRollbackConfig(DmExecAutoJobDO job) {
        DmExecAutoJobDO update = new DmExecAutoJobDO();
        update.setId(job.getId());
        update.setConfig(job.getConfig());
        if (execDal.autoJobMapper().updateById(update) != 1) {
            throw new IllegalStateException("Failed to persist rollback commit state.");
        }
    }

}
