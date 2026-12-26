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
package com.clougence.clouddm.worker.component.autoexec;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.clougence.clouddm.api.console.rollback.DataRollbackRService;
import com.clougence.clouddm.api.console.rollback.RollbackArtifactDTO;
import com.clougence.clouddm.api.console.rollback.RollbackChunkDTO;
import com.clougence.clouddm.api.console.rollback.RollbackOutcomeDTO;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;
import com.clougence.clouddm.sdk.rollback.DataRollbackSpi;
import com.clougence.clouddm.sdk.rollback.RollbackPolicyConfig;
import com.clougence.clouddm.sdk.rollback.RollbackRequest;
import com.clougence.clouddm.sdk.rollback.RollbackResult;
import com.clougence.utils.ThreadUtils;
import com.clougence.utils.io.FileUtils;

/** Generates and uploads reverse SQL for both first capture and recovery. */
public class RollbackTransfer {

    private static final int           UPLOAD_CHUNK_SIZE = 1024 * 1024;

    private static final Logger        log               = LoggerFactory.getLogger("sql-audit");

    private final DataRollbackRService dataRollbackRService;

    private final long                 jobId;

    private final long                 attachmentId;

    private final Integer              captureAttempt;

    private final Path                 execDir;

    public RollbackTransfer(DataRollbackRService dataRollbackRService, long jobId, long attachmentId, Integer captureAttempt, Path execDir){
        this.dataRollbackRService = dataRollbackRService;
        this.jobId = jobId;
        this.attachmentId = attachmentId;
        this.captureAttempt = captureAttempt;
        this.execDir = execDir;
    }

    public void generate(WorkerIdentity identity, DataRollbackSpi plugin, DataSourceConfig config, String checkpoint, RollbackPolicyConfig policy,
                         ConnectionScope scope) throws Exception {
        if (!plugin.supports(config.getDataSourceType())) {
            throw new IllegalStateException("Rollback capture is unavailable for this task.");
        }

        Files.createDirectories(execDir);
        Path workDir = Files.createTempDirectory(execDir, "rollback-" + jobId + "-");
        try {
            RollbackRequest request = new RollbackRequest(config, jobId, attachmentId, checkpoint, workDir, policy.getMaxPayloadMb() * 1024L * 1024L);
            Path file = workDir.resolve("rollback.sql");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            RollbackResult result;
            try (OutputStream sql = new BufferedOutputStream(new DigestOutputStream(Files.newOutputStream(file), digest))) {
                result = scope.execute(connection -> plugin.generate(request, connection, sql));
            }

            long size = Files.size(file);
            if (size > request.maxBytes() || (size == 0) != (result.rows() == 0)) {
                throw new IOException("Invalid rollback SQL size or row count.");
            }

            if (size > 0) {
                upload(identity, file, size, HexFormat.of().formatHex(digest.digest()), result);
            }

            reportOutcome(identity, "COMMITTED", null);
        } finally {
            try {
                FileUtils.deleteDirectory(workDir.toFile());
            } catch (IOException e) {
                log.warn("Failed to clean up rollback capture directory {}", workDir, e);
            }
        }
    }

    private void upload(WorkerIdentity identity, Path file, long size, String sha256, RollbackResult result) throws Exception {
        String uploadId = UUID.randomUUID().toString();
        byte[] chunkBuffer = new byte[UPLOAD_CHUNK_SIZE];
        long offset = 0L;
        try (InputStream input = Files.newInputStream(file)) {
            int read;
            while ((read = input.read(chunkBuffer)) >= 0) {
                if (read == 0) {
                    continue;
                }

                RollbackChunkDTO chunk = new RollbackChunkDTO();
                chunk.setJobId(jobId);
                chunk.setUploadId(uploadId);
                chunk.setOffset(offset);
                chunk.setData(read == chunkBuffer.length ? chunkBuffer.clone() : Arrays.copyOf(chunkBuffer, read));
                dataRollbackRService.uploadChunk(identity, chunk);
                offset += read;
            }
        }

        RollbackArtifactDTO dto = new RollbackArtifactDTO();
        dto.setJobId(jobId);
        dto.setAttachmentId(attachmentId);
        dto.setUploadId(uploadId);
        dto.setFileSize(size);
        dto.setFileSha256(sha256);
        dto.setBackupRows(result.rows());
        dto.setStatementCount(result.statements());
        dataRollbackRService.finishArtifact(identity, dto);
    }

    public void reportOutcome(WorkerIdentity identity, String status, String errorMessage) {
        reportOutcome(identity, status, errorMessage, null);
    }

    public boolean reportOutcome(WorkerIdentity identity, String status, String errorMessage, String checkpoint) {
        RollbackOutcomeDTO outcome = new RollbackOutcomeDTO();
        outcome.setJobId(jobId);
        outcome.setAttachmentId(attachmentId);
        outcome.setCaptureAttempt(captureAttempt);
        outcome.setStatus(status);
        outcome.setErrorMessage(errorMessage);
        outcome.setCheckpoint(checkpoint);
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                dataRollbackRService.reportOutcome(identity, outcome);
                return true;
            } catch (Exception e) {
                log.error("Report rollback outcome failed, jobId: {}, status: {}, attempt: {}", jobId, status, attempt, e);
                if (attempt < 3) {
                    ThreadUtils.safeSleep(1000L * attempt);
                }
            }
        }
        return false;
    }
}
