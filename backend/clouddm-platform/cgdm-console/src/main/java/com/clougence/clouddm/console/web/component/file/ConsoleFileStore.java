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
package com.clougence.clouddm.console.web.component.file;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.*;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.console.rollback.RollbackArtifactDTO;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.model.execution.DmExecRollbackBackupDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysAttachmentDO;
import com.clougence.clouddm.platform.dal.model.system.SysAttachmentStatus;
import com.clougence.clouddm.platform.dal.model.system.SysAttachmentType;

import jakarta.annotation.Resource;

@Service
public class ConsoleFileStore {

    @Resource
    private SystemDal systemDal;

    public Path stagingPath(long jobId, String uploadId) {
        String safeUploadId = uploadId.replaceAll("[^a-zA-Z0-9_-]", "_");
        return Paths.get(GlobalConfUtils.getTempDataHome(), "rollback-staging", "job-" + jobId + "-" + safeUploadId + ".sql");
    }

    public String verifyUpload(Path file, long size, String hash) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("Rollback artifact staging file does not exist.");
        }

        long actualSize = Files.size(file);
        if (actualSize != size) {
            throw new IllegalStateException("Rollback artifact size mismatch, expected=" + size + ", actual=" + actualSize);
        }

        String actual = sha256(file, LinkOption.NOFOLLOW_LINKS);
        if (!actual.equalsIgnoreCase(hash)) {
            throw new IllegalStateException("Rollback artifact SHA-256 mismatch.");
        }
        return actual;
    }

    public void verifyPublishedBackup(DmExecRollbackBackupDO backup, RollbackArtifactDTO artifact) {
        boolean sameCounts = Objects.equals(backup.getBackupRows(), artifact.getBackupRows()) && Objects.equals(backup.getStatementCount(), artifact.getStatementCount());
        Long attachmentId = backup.getAttachmentId();
        List<DmSysAttachmentDO> files = systemDal.attachmentMapper().queryRollbackFilesByIds(List.of(attachmentId));
        DmSysAttachmentDO file = files.isEmpty() ? null : files.get(0);
        boolean sameSize = file != null && Objects.equals(file.getFileSize(), artifact.getFileSize());
        boolean sameFile = sameSize && file.getFileHash() != null && file.getFileHash().equalsIgnoreCase(artifact.getFileSha256());

        if (!sameCounts || !sameFile) {
            throw new IllegalStateException("Different rollback artifact already published for job " + backup.getJobId());
        }
    }

    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.MANDATORY)
    public long storeBackup(DmExecRollbackBackupDO backup, Path file, long size, String hash) {
        DmSysAttachmentDO attachment = new DmSysAttachmentDO();
        attachment.setAttachmentType(SysAttachmentType.ROLLBACK_BACKUP);
        attachment.setAttachmentStatus(SysAttachmentStatus.CONFIRMED);
        attachment.setOwnerUid(backup.getOwnerUid());
        attachment.setFileName("job-" + backup.getJobId() + ".sql");
        attachment.setFileSize(size);
        attachment.setFileHash(hash);
        systemDal.attachmentMapper().insert(attachment);
        MessageDigest digest = sha256();
        try (InputStream input = new DigestInputStream(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS), digest)) {
            systemDal.writeAttachment(attachment.getId(), input, size);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot store rollback backup", e);
        }

        String actualHash = HexFormat.of().formatHex(digest.digest());
        if (!hash.equalsIgnoreCase(actualHash)) {
            throw new IllegalStateException("Rollback upload changed during storage.");
        }
        return attachment.getId();
    }

    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.MANDATORY)
    public void deleteBackup(Long attachmentId) {
        if (attachmentId != null && systemDal.attachmentMapper().deleteRollbackBackup(attachmentId) != 1) {
            throw new IllegalStateException("Missing rollback attachment " + attachmentId);
        }
    }

    public InputStream openBackup(DmExecRollbackBackupDO backup) throws IOException {
        if (!backup.isAvailable(DmTime.now())) {
            throw new ErrorMessageException("Rollback backup is unavailable or expired.");
        }

        Path directory = Paths.get(GlobalConfUtils.getTempDataHome(), "rollback-staging");
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, "read-", ".sql");
        try {
            MessageDigest digest = sha256();
            try (DigestOutputStream output = new DigestOutputStream(Files.newOutputStream(temp), digest)) {
                if (!systemDal.readAttachment(backup.getAttachmentId(), output)) {
                    throw new ErrorMessageException("Rollback backup attachment is missing or incomplete.");
                }
            }

            String actualHash = HexFormat.of().formatHex(digest.digest());
            if (backup.getFileSize() == null || Files.size(temp) != backup.getFileSize() || !actualHash.equalsIgnoreCase(backup.getFileSha256())) {
                throw new ErrorMessageException("Rollback backup failed its checksum.");
            }
            return Files.newInputStream(temp, StandardOpenOption.DELETE_ON_CLOSE);
        } catch (Exception e) {
            Files.deleteIfExists(temp);
            throw e;
        }
    }

    public static String sha256(Path file, OpenOption... options) throws IOException {
        MessageDigest digest = sha256();
        try (InputStream input = new DigestInputStream(Files.newInputStream(file, options), digest)) {
            input.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
