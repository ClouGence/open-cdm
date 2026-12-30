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
package com.clougence.clouddm.console.web.component.file.impl;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.*;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.commons.lang3.function.FailableBiFunction;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.common.boot.UnifiedPostConstruct;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.console.web.component.file.ConsoleFileStore;
import com.clougence.clouddm.console.web.component.file.LocalFileService;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.model.system.DmSysAttachmentDO;
import com.clougence.clouddm.platform.dal.model.system.SysAttachmentStatus;
import com.clougence.clouddm.platform.dal.model.system.SysAttachmentType;
import com.clougence.utils.StringUtils;
import com.clougence.utils.ThreadUtils;
import com.clougence.utils.function.EFunction;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class LocalFileServiceImpl implements LocalFileService, UnifiedPostConstruct {

    private static final long           LOCAL_FILE_TTL_MS = TimeUnit.HOURS.toMillis(1);

    private static final int            CLEAN_BATCH       = 500;

    private final Object[]              restoreLocks      = new Object[64];

    @Resource
    private SystemDal                   systemDal;

    private ScheduledThreadPoolExecutor cleanExecutor;

    public LocalFileServiceImpl(){
        for (int i = 0; i < this.restoreLocks.length; i++) {
            this.restoreLocks[i] = new Object();
        }
    }

    @Override
    public void init() {
        ThreadFactory factory = ThreadUtils.daemonThreadFactory(this.getClass().getClassLoader(), "LocalFileClear-%s");
        this.cleanExecutor = new ScheduledThreadPoolExecutor(1, factory);
        this.cleanExecutor.scheduleWithFixedDelay(this::cleanExpiredFiles, 10, 10, TimeUnit.MINUTES);
    }

    private void cleanExpiredFiles() {
        try {
            cleanExpiredAttachments();
            long before = DmTime.millis() - LOCAL_FILE_TTL_MS;
            cleanUploadDirectory(before);
            cleanExecutionDirectory(before);
            cleanSqlCache(before);
        } catch (Throwable e) {
            log.error("Failed to clean expired local files, msg:{}", ExceptionUtils.getRootCauseMessage(e), e);
        }
    }

    private void cleanExpiredAttachments() {
        while (true) {
            List<DmSysAttachmentDO> attachments = this.systemDal.attachmentMapper().listExpiredEditing(CLEAN_BATCH);
            if (attachments.isEmpty()) {
                break;
            }

            removeAttachments(attachments, systemDal.attachmentMapper()::deleteExpiredEditing);
        }
    }

    private void removeAttachments(List<DmSysAttachmentDO> attachments, ToIntFunction<Long> delete) {
        for (DmSysAttachmentDO attachment : attachments) {
            if (delete.applyAsInt(attachment.getId()) == 1) {
                deleteTemporaryFile(attachment);
            }
        }
    }

    private void cleanUploadDirectory(long before) throws IOException {
        Path directory = uploadDir();
        if (!Files.isDirectory(directory)) {
            return;
        }

        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory)) {
            for (Path file : files) {
                if (Files.isRegularFile(file) && Files.getLastModifiedTime(file).toMillis() <= before) {
                    cleanUploadFile(file);
                }
            }
        }
    }

    private void cleanUploadFile(Path file) {
        String fileName = file.getFileName().toString();
        if (fileName.startsWith(".uploading-") || fileName.endsWith(".tmp")) {
            deleteQuietly(file);
            return;
        }

        int extensionIndex = fileName.lastIndexOf('.');
        if (extensionIndex <= 0) {
            return;
        }

        try {
            long fileId = Long.parseLong(fileName.substring(0, extensionIndex));
            DmSysAttachmentDO attachment = this.systemDal.attachmentMapper().selectById(fileId);
            if (attachment == null || attachment.getAttachmentStatus() != SysAttachmentStatus.EDITING || !file.equals(uploadFile(attachment))) {
                deleteQuietly(file);
            }
        } catch (NumberFormatException ignored) {
            // The upload directory only owns numeric resource files and upload staging files.
        }
    }

    private void cleanExecutionDirectory(long before) throws IOException {
        Path directory = execDir();
        if (!Files.isDirectory(directory)) {
            return;
        }

        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.tmp")) {
            for (Path file : files) {
                if (Files.isRegularFile(file) && Files.getLastModifiedTime(file).toMillis() <= before) {
                    deleteQuietly(file);
                }
            }
        }
    }

    private void cleanSqlCache(long before) throws IOException {
        Path directory = sqlFileCacheDir();
        if (!Files.isDirectory(directory)) {
            return;
        }

        // Delete children before attempting to remove their parent directories.
        try (Stream<Path> paths = Files.walk(directory)) {
            Iterator<Path> iterator = paths.sorted(Comparator.reverseOrder()).iterator();
            while (iterator.hasNext()) {
                Path path = iterator.next();
                try {
                    if (directory.equals(path) || (Files.isRegularFile(path) && Files.getLastModifiedTime(path).toMillis() > before)) {
                        continue;
                    }

                    Files.deleteIfExists(path);
                } catch (DirectoryNotEmptyException ignored) {
                    // Keep directories that still contain live cache files.
                } catch (IOException e) {
                    log.warn("Delete expired SQL file cache failed: {}", path, e);
                }
            }
        }
    }

    @Override
    public void stop() {
        if (this.cleanExecutor != null) {
            this.cleanExecutor.shutdown();
        }
    }

    @Override
    public void invalidateCache(Path cacheFile) {
        Path cacheDirectory = sqlFileCacheDir();
        Path localFile = cacheFile.toAbsolutePath().normalize();
        if (cacheDirectory.equals(localFile) || !localFile.startsWith(cacheDirectory)) {
            throw new IllegalArgumentException("Cache file must be under the CloudDM SQL file cache directory");
        }

        try {
            Files.deleteIfExists(localFile);
        } catch (IOException e) {
            throw new IllegalStateException("Invalidate local file cache failed: " + localFile, e);
        }
    }

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public DmSysAttachmentDO addAsEditing(String userUid, Path temporaryFile, String fileName, SysAttachmentType attachmentType) {
        return storeFile(userUid, temporaryFile, fileName, attachmentType, null);
    }

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.MANDATORY)
    public long addAsConfirmed(String userUid, Path sourceFile, String fileName, SysAttachmentType attachmentType, long approvalId) {
        return storeFile(userUid, sourceFile, fileName, attachmentType, approvalId).getId();
    }

    private DmSysAttachmentDO storeFile(String userUid, Path sourceFile, String fileName, SysAttachmentType attachmentType, Long approvalId) {
        if (StringUtils.isBlank(userUid)) {
            throw new IllegalArgumentException("Parameter userUid cannot be blank");
        }

        if (attachmentType == null) {
            throw new IllegalArgumentException("Parameter attachmentType cannot be null");
        }

        Path source = sourceFile.toAbsolutePath().normalize();
        validateSource(source, attachmentType, approvalId);

        Path target = null;
        try {
            DmSysAttachmentDO attachment = storeAttachment(userUid, source, fileName, attachmentType, approvalId);

            if (approvalId != null) {
                return attachment;
            }

            target = uploadFile(attachment);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        deleteQuietly(uploadFile(attachment));
                    }
                }
            });

            Files.createDirectories(target.getParent());
            move(source, target);
            return attachment;
        } catch (Exception e) {
            deleteQuietly(target);
            if (e instanceof ErrorMessageException error) {
                throw error;
            }

            log.error("Store local file failed: {}", source, e);
            if (attachmentType == SysAttachmentType.IMPORT_FILE) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_SAVE.name()));
            }

            I18nDmMsgKeys messageKey = attachmentType == SysAttachmentType.CERTIFICATE_FILE ? I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_SAVE_FAILED_ERROR : I18nDmMsgKeys.TICKET_SQL_FILE_SAVE_FAILED_ERROR;
            throw new ErrorMessageException(DmI18nUtils.getMessage(messageKey.name(), e.getMessage()));
        }
    }

    private void validateSource(Path source, SysAttachmentType attachmentType, Long approvalId) {
        Path staging = uploadDir();
        if (attachmentType == SysAttachmentType.SQL_FILE_TASK) {
            staging = execDir();
        }

        boolean staged = staging.toAbsolutePath().normalize().equals(source.getParent());
        // Cached SQL can be copied into a ticket, but must never be moved out of the cache.
        boolean cachedSql = approvalId != null && attachmentType == SysAttachmentType.SQL_FILE && source.startsWith(sqlFileCacheDir());
        if (!Files.isRegularFile(source) || (!staged && !cachedSql)) {
            throw new IllegalArgumentException("Temporary file is outside its managed directory");
        }
    }

    private DmSysAttachmentDO storeAttachment(String userUid, Path source, String fileName, SysAttachmentType attachmentType, Long approvalId) throws Exception {
        long fileSize = Files.size(source);
        String fileHash = ConsoleFileStore.sha256(source);

        if (approvalId == null && attachmentType == SysAttachmentType.SQL_FILE_TASK) {
            List<DmSysAttachmentDO> oldPackages = this.systemDal.attachmentMapper().listEditingByTypeAndFileName(attachmentType, fileName);
            removeAttachments(oldPackages, systemDal.attachmentMapper()::deleteById);
        }

        DmSysAttachmentDO attachment = new DmSysAttachmentDO();
        attachment.setOwnerUid(userUid);
        attachment.setAttachmentType(attachmentType);
        attachment.setApprovalId(approvalId);
        attachment.setAttachmentStatus(approvalId == null ? SysAttachmentStatus.EDITING : SysAttachmentStatus.CONFIRMED);
        attachment.setFileName(fileName);
        attachment.setFileSize(fileSize);
        attachment.setFileHash(fileHash);
        this.systemDal.attachmentMapper().insert(attachment);
        try (InputStream input = Files.newInputStream(source)) {
            this.systemDal.writeAttachment(attachment.getId(), input, fileSize);
        }
        return attachment;
    }

    @Override
    public boolean exists(long fileId) {
        DmSysAttachmentDO attachment = this.systemDal.attachmentMapper().selectByIdWithExpiry(fileId);
        if (attachment == null) {
            return false;
        }

        if (attachment.getAttachmentStatus() == SysAttachmentStatus.EDITING) {
            return !attachment.isEditingExpired();
        }
        return attachment.getAttachmentStatus() == SysAttachmentStatus.CONFIRMED;
    }

    @Override
    public <T> T consumeLocked(DmSysAttachmentDO attachment, Path cacheFile, EFunction<Path, T, Exception> visitor) {
        if (attachment == null || attachment.getAttachmentStatus() != SysAttachmentStatus.CONFIRMED) {
            throw fileNotFound();
        }

        Path temporaryDirectory = Paths.get(GlobalConfUtils.getTempDataHome()).toAbsolutePath().normalize();
        Path localFile = cacheFile.toAbsolutePath().normalize();
        if (temporaryDirectory.equals(localFile) || !localFile.startsWith(temporaryDirectory)) {
            throw new IllegalArgumentException("Cache file must be under the CloudDM temporary directory");
        }

        this.restoreFile(attachment, localFile);

        try {
            return visitor.eApply(localFile);
        } catch (ErrorMessageException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Consume local file failed, fileId: " + attachment.getId(), e);
        }
    }

    @Override
    public <T> T consumeEditing(String userUid, long fileId, SysAttachmentType expectedType, EFunction<Path, T, Exception> visitor) {
        return consumeEditing(userUid, fileId, expectedType, (attachment, path) -> visitor.eApply(path));
    }

    @Override
    public <T> T consumeEditing(String userUid, long fileId, SysAttachmentType expectedType, FailableBiFunction<DmSysAttachmentDO, Path, T, Exception> visitor) {
        DmSysAttachmentDO attachment = this.systemDal.attachmentMapper().selectByIdWithExpiry(fileId);
        if (isEditingDenied(attachment, userUid) || attachment.getAttachmentType() != expectedType) {
            throw fileNotFound(expectedType);
        }

        Path localFile = this.requireEditingFile(attachment);
        try {
            return visitor.apply(attachment, localFile);
        } catch (ErrorMessageException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Consume editing local file failed, fileId: " + fileId, e);
        }
    }

    @Override
    public void renewEditing(String userUid, long fileId) {
        if (this.systemDal.attachmentMapper().touchEditing(fileId, userUid) != 1) {
            throw fileNotFound();
        }
    }

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void lockEditing(String userUid, long fileId, long approvalId) {
        DmSysAttachmentDO attachment = this.systemDal.attachmentMapper().selectByIdForUpdate(fileId);
        boolean matchingType = attachment != null && attachment.getAttachmentType() == SysAttachmentType.SQL_FILE;
        boolean confirmed = matchingType && attachment.getAttachmentStatus() == SysAttachmentStatus.CONFIRMED;
        if (confirmed && Objects.equals(attachment.getApprovalId(), approvalId)) {
            return;
        }

        if (!matchingType || isEditingDenied(attachment, userUid)) {
            throw fileNotFound();
        }

        this.requireEditingFile(attachment);

        if (this.systemDal.attachmentMapper().lock(fileId, approvalId, userUid) != 1) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_SQL_FILE_EXPIRED_ERROR.name()));
        }

        deleteTemporaryFile(attachment);
    }

    @Override
    public void deleteRecord(long fileId) {
        DmSysAttachmentDO attachment = this.systemDal.attachmentMapper().selectById(fileId);
        if (attachment == null || attachment.getAttachmentType() == SysAttachmentType.ROLLBACK_BACKUP) {
            return;
        }

        if (this.systemDal.attachmentMapper().deleteById(fileId) == 1 && attachment.getAttachmentStatus() == SysAttachmentStatus.EDITING) {
            deleteTemporaryFile(attachment);
        }
    }

    private static boolean isEditingDenied(DmSysAttachmentDO attachment, String ownerUid) {
        if (attachment == null || attachment.getAttachmentStatus() != SysAttachmentStatus.EDITING) {
            return true;
        }
        return StringUtils.isBlank(ownerUid) || !ownerUid.equals(attachment.getOwnerUid());
    }

    private Path requireEditingFile(DmSysAttachmentDO attachment) {
        if (attachment.isEditingExpired()) {
            if (attachment.getAttachmentType() == SysAttachmentType.CERTIFICATE_FILE || attachment.getAttachmentType() == SysAttachmentType.IMPORT_FILE) {
                throw fileNotFound(attachment.getAttachmentType());
            }

            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_SQL_FILE_EXPIRED_ERROR.name()));
        }

        Path file = uploadFile(attachment);
        this.restoreFile(attachment, file);
        return file;
    }

    private void restoreFile(DmSysAttachmentDO attachment, Path localFile) {
        synchronized (this.restoreLocks[Math.floorMod(attachment.getId().hashCode(), this.restoreLocks.length)]) {
            if (Files.isRegularFile(localFile)) {
                return;
            }

            try {
                Files.createDirectories(localFile.getParent());
                Path writingDirectory = localFile.getParent().resolveSibling(".writing");
                Files.createDirectories(writingDirectory);
                Path staging = Files.createTempFile(writingDirectory, localFile.getFileName() + ".writing-", "");
                try {
                    MessageDigest digest = MessageDigest.getInstance("SHA-256");
                    try (OutputStream output = new DigestOutputStream(Files.newOutputStream(staging), digest)) {
                        if (!this.systemDal.readAttachment(attachment.getId(), output)) {
                            throw fileNotFound();
                        }
                    } catch (Exception e) {
                        throw new IllegalStateException("Restore local file content failed", e);
                    }

                    String fileHash = HexFormat.of().formatHex(digest.digest());
                    if (Files.size(staging) != attachment.getFileSize() || !fileHash.equals(attachment.getFileHash())) {
                        throw new IllegalStateException("Local file checksum mismatch");
                    }

                    move(staging, localFile);
                } finally {
                    Files.deleteIfExists(staging);
                }
            } catch (Exception e) {
                log.error("Restore local file failed, fileId: {}", attachment.getId(), e);
                throw new IllegalStateException("Restore local file failed, fileId: " + attachment.getId(), e);
            }
        }
    }

    private static Path uploadDir() {
        return Paths.get(GlobalConfUtils.getTempDataHome(), "upload");
    }

    private static Path execDir() {
        return Paths.get(GlobalConfUtils.getTempDataHome(), "exec");
    }

    private static Path sqlFileCacheDir() {
        return Paths.get(GlobalConfUtils.getTempDataHome(), "sqlfile").toAbsolutePath().normalize();
    }

    private static Path uploadFile(DmSysAttachmentDO attachment) {
        if (attachment.getAttachmentType() == SysAttachmentType.SQL_FILE_TASK) {
            return sqlFileCacheDir().resolve("tasks").resolve(attachment.getId() + ".zip");
        }

        String extension;
        if (attachment.getAttachmentType() == SysAttachmentType.SQL_FILE) {
            extension = ".sql";
        } else {
            String fileName = attachment.getFileName();
            int index = fileName == null ? -1 : fileName.lastIndexOf('.');
            if (index < 0 || index == fileName.length() - 1) {
                extension = ".cert";
            } else {
                String fileExtension = fileName.substring(index + 1).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
                extension = fileExtension.isEmpty() ? ".cert" : "." + fileExtension;
            }
        }
        return uploadDir().resolve(attachment.getId() + extension);
    }

    private static void move(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target);
        }
    }

    private void deleteTemporaryFile(DmSysAttachmentDO attachment) {
        Path path = uploadFile(attachment);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            deleteQuietly(path);
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deleteQuietly(path);
            }
        });
    }

    private static void deleteQuietly(Path file) {
        if (file == null) {
            return;
        }

        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("Delete temporary file failed: {}", file, e);
        }
    }

    private static ErrorMessageException fileNotFound() {
        return new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_SQL_FILE_NOT_FOUND_ERROR.name()));
    }

    private static ErrorMessageException fileNotFound(SysAttachmentType attachmentType) {
        I18nDmMsgKeys messageKey = switch (attachmentType) {
            case CERTIFICATE_FILE -> I18nDmMsgKeys.CONSOLE_UPLOAD_CERT_FILE_NOT_FOUND_ERROR;
            case IMPORT_FILE -> I18nDmMsgKeys.TICKET_IMPORT_INVALID;
            default -> I18nDmMsgKeys.TICKET_SQL_FILE_NOT_FOUND_ERROR;
        };

        return new ErrorMessageException(DmI18nUtils.getMessage(messageKey.name()));
    }
}
