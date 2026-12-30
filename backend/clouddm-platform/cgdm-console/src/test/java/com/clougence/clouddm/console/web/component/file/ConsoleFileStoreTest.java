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

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.console.rollback.RollbackArtifactDTO;
import com.clougence.clouddm.api.console.rollback.RollbackChunkDTO;
import com.clougence.clouddm.console.web.component.config.UserConfigService;
import com.clougence.clouddm.console.web.component.execute.model.RollbackTicketFileMO;
import com.clougence.clouddm.console.web.component.execute.rollback.DataRollbackConsoleService;
import com.clougence.clouddm.console.web.component.execute.rollback.impl.DataRollbackConsoleServiceImpl;
import com.clougence.clouddm.console.web.component.file.impl.LocalFileServiceImpl;
import com.clougence.clouddm.console.web.controller.approval.DataRollbackController;
import com.clougence.clouddm.console.web.model.fo.ticket.DmQueryTicketDetailFO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmTicketResultVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmTicketRollbackBackupVO;
import com.clougence.clouddm.console.web.service.approval.ApprovalControlService;
import com.clougence.clouddm.console.web.service.auth.RdpUserService;
import com.clougence.clouddm.console.web.service.upload.impl.UploadService4SqlFileImpl;
import com.clougence.clouddm.platform.dal.access.*;
import com.clougence.clouddm.platform.dal.mapper.execution.DmExecRollbackBackupMapper;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysAttachmentMapper;
import com.clougence.clouddm.platform.dal.model.approval.ApprovalStatus;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.execution.BackupStatus;
import com.clougence.clouddm.platform.dal.model.execution.DmExecAutoJobDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecRollbackBackupDO;
import com.clougence.clouddm.platform.dal.model.execution.RsExecAutoJobConfigObj;
import com.clougence.clouddm.platform.dal.model.monitor.DmMonBizLogDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysAttachmentDO;
import com.clougence.clouddm.platform.dal.model.system.SysAttachmentStatus;
import com.clougence.clouddm.platform.dal.model.system.SysAttachmentType;
import com.clougence.clouddm.sdk.rollback.DataRollbackSpi;

public class ConsoleFileStoreTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void genericFileCleanupLeavesRollbackAttachmentsToTheirOwner() {
        SystemDal dal = mock(SystemDal.class);
        DmSysAttachmentMapper mapper = mock(DmSysAttachmentMapper.class);
        when(dal.attachmentMapper()).thenReturn(mapper);
        LocalFileServiceImpl files = new LocalFileServiceImpl();
        setField(files, "systemDal", dal);
        DmSysAttachmentDO attachment = new DmSysAttachmentDO();
        when(mapper.selectById(7L)).thenReturn(attachment);
        attachment.setAttachmentType(SysAttachmentType.ROLLBACK_BACKUP);
        files.deleteRecord(7L);
        verify(mapper, never()).deleteById(7L);
    }

    @Test
    public void rollbackUploadRejectsMissingOrNegativeOffsetsBeforeWriting() {
        DataRollbackConsoleService service = spy(new DataRollbackConsoleServiceImpl());
        doReturn(mock(DataRollbackSpi.class)).when(service).requirePlugin();
        ConsoleFileStore files = mock(ConsoleFileStore.class);
        setField(service, "consoleFiles", files);
        DmExecAutoJobDO job = new DmExecAutoJobDO();
        job.setId(7L);
        RollbackChunkDTO chunk = new RollbackChunkDTO();
        chunk.setUploadId("upload");
        chunk.setData(new byte[] { 1 });
        for (Long offset : new Long[] { null, -1L }) {
            chunk.setOffset(offset);
            try {
                service.uploadChunk(job, chunk);
                fail("Accepted invalid rollback chunk offset " + offset);
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("offset"));
            }
        }

        verifyNoInteractions(files);
    }

    @Test
    public void rollbackUploadRequiresMatchingSenderDigest() {
        DataRollbackConsoleService service = spy(new DataRollbackConsoleServiceImpl());
        setField(service, "consoleFiles", new ConsoleFileStore());
        ExecutionDal dal = mock(ExecutionDal.class);
        when(dal.rollbackBackupMapper()).thenReturn(mock(DmExecRollbackBackupMapper.class));
        setField(service, "executionDal", dal);
        doReturn(mock(DataRollbackSpi.class)).when(service).requirePlugin();
        DmExecAutoJobDO job = new DmExecAutoJobDO();
        job.setId(7L);
        job.setConfig(new RsExecAutoJobConfigObj());
        job.getConfig().setRollbackAttemptId(42L);
        RollbackChunkDTO chunk = new RollbackChunkDTO();
        chunk.setUploadId("upload");
        chunk.setOffset(0L);
        chunk.setData(new byte[] { 1, 2, 3 });
        RollbackArtifactDTO artifact = new RollbackArtifactDTO();
        artifact.setAttachmentId(42L);
        artifact.setUploadId(chunk.getUploadId());
        artifact.setFileSize((long) chunk.getData().length);
        artifact.setBackupRows(1L);
        artifact.setStatementCount(1);
        try (var config = mockStatic(GlobalConfUtils.class)) {
            config.when(GlobalConfUtils::getTempDataHome).thenReturn(folder.getRoot().getAbsolutePath());
            for (String digest : new String[] { null, "", " ", "0".repeat(64) }) {
                service.uploadChunk(job, chunk);
                artifact.setFileSha256(digest);
                try {
                    service.finishArtifact(job, artifact);
                    fail("Accepted a missing or mismatched backup digest");
                } catch (IllegalStateException expected) {
                    assertTrue(expected.getMessage().contains("SHA-256 mismatch"));
                }
            }
        }
    }

    @Test
    public void backupAvailabilityUsesTheSameDeadlineAsListFiltering() {
        Date now = new Date(1000);
        DmExecRollbackBackupDO backup = new DmExecRollbackBackupDO();
        backup.setStatus(BackupStatus.COMMITTED);
        backup.setAttachmentId(17L);
        assertTrue(backup.isAvailable(now));
        backup.setExpireTime(new Date(1001));
        assertTrue(DmTicketRollbackBackupVO.fromDO(backup, true, now).getCanCreateRollbackTicket());
        backup.setRollbackTicketId(9L);
        assertTrue(DmTicketRollbackBackupVO.fromDO(backup, true, now).getCanDownload());
        assertFalse(DmTicketRollbackBackupVO.fromDO(backup, true, now).getCanCreateRollbackTicket());
        backup.setRollbackTicketId(null);

        backup.setExpireTime(now);
        DmTicketRollbackBackupVO expired = DmTicketRollbackBackupVO.fromDO(backup, true, now);
        assertEquals(BackupStatus.EXPIRED, expired.getStatus());
        assertFalse(expired.getCanDownload());
        assertFalse(expired.getCanCreateRollbackTicket());
        assertFalse(backup.isAvailable(now));
        assertEquals(BackupStatus.COMMITTED, backup.getStatus());

        backup.setStatus(BackupStatus.COMMIT_PENDING);
        assertEquals(BackupStatus.COMMIT_PENDING, backup.effectiveStatus(now));
        backup.setExpireTime(null);
        assertFalse(backup.isAvailable(now));
        backup.setStatus(BackupStatus.COMMITTED);
        backup.setAttachmentId(null);
        assertFalse(backup.isAvailable(now));
    }

    private void assertDeletionRejected(Runnable deletion) {
        try {
            deletion.run();
            fail("Expected backup deletion to be rejected");
        } catch (ErrorMessageException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test
    public void onlyPrimaryAccountOrTicketOwnerCanDeleteWithinTheTenant() {
        DataRollbackController controller = new DataRollbackController();
        ApprovalDal approval = mock(ApprovalDal.class, RETURNS_DEEP_STUBS);
        DataRollbackConsoleService service = mock(DataRollbackConsoleService.class);
        setField(controller, "approvalDal", approval);
        setField(controller, "dataRollbackConsoleService", service);
        DmApprovalDO ticket = new DmApprovalDO();
        ticket.setPrimaryUid("team");
        ticket.setOwnerUid("owner");
        when(approval.approvalMapper().queryById(7L)).thenReturn(ticket);

        DmQueryTicketDetailFO fo = new DmQueryTicketDetailFO();
        fo.setTicketId(7L);
        fo.setBackupId(11L);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(RdpUserService.PUID, "other");
        request.setAttribute(RdpUserService.UID, "other");
        assertDeletionRejected(() -> controller.deleteRollbackBackup(fo, request));
        request.setAttribute(RdpUserService.PUID, "team");
        assertDeletionRejected(() -> controller.deleteRollbackBackup(fo, request));
        verifyNoInteractions(service);

        for (String uid : new String[] { "team", "owner" }) {
            request.setAttribute(RdpUserService.UID, uid);
            controller.deleteRollbackBackup(fo, request);
            verify(service).deleteBackup(7L, 11L, uid);
        }
    }

    @Test
    public void deletionRequiresAnAvailableBackupAndNoActiveTicket() {
        DataRollbackConsoleService service = spy(new DataRollbackConsoleServiceImpl());
        doReturn(mock(DataRollbackSpi.class)).when(service).requirePlugin();
        ExecutionDal execution = mock(ExecutionDal.class, RETURNS_DEEP_STUBS);
        DmExecRollbackBackupMapper mapper = execution.rollbackBackupMapper();
        MonitorDal monitor = mock(MonitorDal.class, RETURNS_DEEP_STUBS);
        ConsoleFileStore store = mock(ConsoleFileStore.class);
        setField(service, "executionDal", execution);
        setField(service, "monitorDal", monitor);
        setField(service, "consoleFiles", store);

        DmExecRollbackBackupDO backup = new DmExecRollbackBackupDO();
        backup.setId(11L);
        backup.setTicketId(7L);
        backup.setJobId(6L);
        DmExecAutoJobDO job = new DmExecAutoJobDO();
        job.setId(6L);
        job.setBizId("job7");
        when(execution.autoJobMapper().queryJobInfoByIds(Set.of(6L))).thenReturn(List.of(job));
        DmApprovalDO source = new DmApprovalDO();
        source.setId(7L);
        source.setPrimaryUid("team");
        DmApprovalDO rollback = new DmApprovalDO();
        rollback.setId(19L);
        rollback.setPrimaryUid("team");
        ApprovalDal tickets = mock(ApprovalDal.class, RETURNS_DEEP_STUBS);
        when(tickets.approvalMapper().queryTicketInfoByIds(Set.of(7L))).thenReturn(List.of(source));
        when(tickets.approvalMapper().queryTicketInfoByIds(Set.of(7L, 19L))).thenReturn(List.of(rollback, source));
        setField(service, "approvalDal", tickets);
        setField(service, "systemDal", mock(SystemDal.class, RETURNS_DEEP_STUBS));

        backup.setStatus(BackupStatus.COMMITTED);
        backup.setAttachmentId(17L);
        when(mapper.queryById(11L)).thenReturn(backup);
        assertTrue(backup.canDelete(new Date()));
        assertDeletionRejected(() -> service.deleteBackup(8L, 11L, "owner"));
        backup.setExpireTime(new Date(0));
        assertDeletionRejected(() -> service.deleteBackup(7L, 11L, "owner"));
        backup.setExpireTime(null);
        backup.setRollbackTicketId(19L);
        rollback.setTicketStatus(ApprovalStatus.WAIT_EXEC);
        assertDeletionRejected(() -> service.deleteBackup(7L, 11L, "owner"));
        verify(mapper, never()).markDeleted(any(), any());

        rollback.setTicketStatus(ApprovalStatus.FINISHED);
        when(mapper.markDeleted(eq(backup), any())).thenReturn(0, 1);
        assertDeletionRejected(() -> service.deleteBackup(7L, 11L, "owner"));
        verifyNoInteractions(store, monitor);
        service.deleteBackup(7L, 11L, "owner");
        verify(store).deleteBackup(17L);
        verify(monitor.bizLogMapper()).insert(argThat((DmMonBizLogDO log) -> "job7".equals(log.getDependOnBizId()) && log.getContent().contains("owner")));

        backup.setStatus(BackupStatus.DELETED);
        backup.setAttachmentId(null);
        assertDeletionRejected(() -> service.deleteBackup(7L, 11L, "owner"));
        verifyNoMoreInteractions(store);
    }

    @Test
    public void previewDownloadAndTicketShareTheVerifiedSql() throws Exception {
        String sql = "-- Rollback for statement #1 (INSERT)\nDELETE FROM `db`.`t` WHERE `v` = 9 LIMIT 1;\n";
        byte[] bytes = sql.getBytes(StandardCharsets.UTF_8);
        DmExecRollbackBackupDO backup = new DmExecRollbackBackupDO();
        backup.setId(11L);
        backup.setTicketId(7L);
        backup.setJobId(6L);
        backup.setStatus(BackupStatus.COMMITTED);
        backup.setAttachmentId(17L);
        DmSysAttachmentDO attachment = new DmSysAttachmentDO();
        attachment.setId(17L);
        attachment.setFileSize((long) bytes.length);
        attachment.setFileHash(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));

        SystemDal dal = mock(SystemDal.class);
        ConsoleFileStore store = new ConsoleFileStore();
        setField(store, "systemDal", dal);
        when(dal.readAttachment(eq(17L), any())).thenAnswer(call -> {
            call.getArgument(1, OutputStream.class).write(bytes);
            return true;
        });

        DataRollbackConsoleService service = spy(new DataRollbackConsoleServiceImpl());
        doReturn(mock(DataRollbackSpi.class)).when(service).requirePlugin();
        setField(service, "consoleFiles", store);
        setField(service, "systemDal", dal);
        DmSysAttachmentMapper attachments = mock(DmSysAttachmentMapper.class);
        when(dal.attachmentMapper()).thenReturn(attachments);
        when(attachments.queryRollbackFilesByIds(Set.of(17L))).thenReturn(List.of(attachment));
        ExecutionDal execution = mock(ExecutionDal.class, RETURNS_DEEP_STUBS);
        when(execution.rollbackBackupMapper().queryById(11L)).thenReturn(backup);
        DmExecAutoJobDO job = new DmExecAutoJobDO();
        job.setId(6L);
        job.setDataSourceId(4L);
        when(execution.autoJobMapper().queryJobInfoByIds(Set.of(6L))).thenReturn(List.of(job));
        setField(service, "executionDal", execution);
        DmApprovalDO source = new DmApprovalDO();
        source.setId(7L);
        source.setBizId("ABC");
        source.setBindDsId(4L);
        ApprovalDal tickets = mock(ApprovalDal.class, RETURNS_DEEP_STUBS);
        when(tickets.approvalMapper().queryTicketInfoByIds(Set.of(7L))).thenReturn(List.of(source));
        when(tickets.approvalMapper().selectById(7L)).thenReturn(source);
        setField(service, "approvalDal", tickets);
        DmDsDO ds = new DmDsDO();
        ds.setId(4L);
        ds.setDsEnvId(1L);
        DataSourceDal sources = mock(DataSourceDal.class, RETURNS_DEEP_STUBS);
        when(sources.dsMapper().queryDsIdentityById(4L)).thenReturn(ds);
        setField(service, "dataSourceDal", sources);
        ApprovalControlService approval = mock(ApprovalControlService.class);
        setField(service, "approvalControlService", approval);
        DmTicketResultVO ticket = mock(DmTicketResultVO.class);
        when(approval.createSqlTicket(eq("team"), eq("owner"), any(), any(RollbackTicketFileMO.class))).thenAnswer(call -> {
            RollbackTicketFileMO file = call.getArgument(3);
            assertEquals(11L, file.getBackupId());
            assertEquals("rollback-ABC.sql", file.getFileName());
            assertArrayEquals(bytes, Files.readAllBytes(file.getPath()));
            return ticket;
        });

        try (var paths = mockStatic(GlobalConfUtils.class)) {
            paths.when(GlobalConfUtils::getTempDataHome).thenReturn(folder.getRoot().getAbsolutePath());
            try {
                service.createRollbackTicket("team", "owner", 7L, null);
                fail("Expected a missing backup ID to be rejected.");
            } catch (ErrorMessageException expected) {
                verify(execution.rollbackBackupMapper(), never()).queryLatestByTicketId(anyLong());
            }

            assertEquals(sql, service.previewRollbackSql(7L, 11L).getContent());
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            service.writeRollbackSqlToStream(backup, output);
            assertArrayEquals(bytes, output.toByteArray());
            assertSame(ticket, service.createRollbackTicket("team", "owner", 7L, 11L));
            try (var files = Files.walk(folder.getRoot().toPath())) {
                assertFalse(files.anyMatch(Files::isRegularFile));
            }
        }
    }

    @Test
    public void rollbackSqlIsReadFromDatabaseAndDeletedAfterUse() throws Exception {
        Path root = folder.getRoot().toPath();
        byte[] archive = "SELECT 1;".getBytes(StandardCharsets.UTF_8);
        SystemDal dal = mock(SystemDal.class);
        ConsoleFileStore store = new ConsoleFileStore();
        setField(store, "systemDal", dal);
        DmExecRollbackBackupDO backup = new DmExecRollbackBackupDO();
        backup.setTicketId(7L);
        backup.setStatus(BackupStatus.COMMITTED);
        backup.setAttachmentId(17L);
        backup.setFileSize((long) archive.length);
        backup.setFileSha256(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(archive)));
        when(dal.readAttachment(eq(17L), any())).thenAnswer(call -> {
            call.getArgument(1, OutputStream.class).write(archive);
            return true;
        });

        try (var paths = mockStatic(GlobalConfUtils.class)) {
            paths.when(GlobalConfUtils::getTempDataHome).thenReturn(root.toString());
            DataRollbackConsoleService service = new DataRollbackConsoleServiceImpl();
            setField(service, "consoleFiles", store);
            ByteArrayOutputStream sql = new ByteArrayOutputStream();
            service.writeRollbackSqlToStream(backup, sql);
            assertEquals("SELECT 1;", sql.toString(StandardCharsets.UTF_8));
            archive[0] ^= 1;
            try (var ignored = store.openBackup(backup)) {
                fail("Unexpected backup access");
            } catch (ErrorMessageException expected) {
                assertTrue(expected.getMessage().contains("checksum"));
            }

            try (var files = Files.list(root.resolve("rollback-staging"))) {
                assertEquals(0L, files.count());
            }

            backup.setExpireTime(new Date(0));
            try (var ignored = store.openBackup(backup)) {
                fail("Unexpected backup access");
            } catch (ErrorMessageException expected) {
                assertTrue(expected.getMessage().contains("expired"));
            }

            verify(dal, times(2)).readAttachment(eq(17L), any());
        }
    }

    @Test
    public void rollbackAttachmentRequiresItsOwnTypeAndVerifiedContent() throws Exception {
        SystemDal dal = mock(SystemDal.class);
        DmSysAttachmentMapper mapper = mock(DmSysAttachmentMapper.class);
        when(dal.attachmentMapper()).thenReturn(mapper);
        ConsoleFileStore store = new ConsoleFileStore();
        setField(store, "systemDal", dal);
        DmExecRollbackBackupDO backup = new DmExecRollbackBackupDO();
        backup.setJobId(7L);
        backup.setOwnerUid("owner");
        Path file = Files.writeString(folder.getRoot().toPath().resolve("test.sql"), "sql");
        when(mapper.insert(any(DmSysAttachmentDO.class))).thenAnswer(call -> {
            DmSysAttachmentDO attachment = call.getArgument(0);
            assertEquals(SysAttachmentType.ROLLBACK_BACKUP, attachment.getAttachmentType());
            assertEquals(SysAttachmentStatus.CONFIRMED, attachment.getAttachmentStatus());
            assertNull(attachment.getApprovalId());
            assertEquals("owner", attachment.getOwnerUid());
            attachment.setId(17L);
            return 1;
        });

        doAnswer(call -> call.getArgument(1, InputStream.class).transferTo(OutputStream.nullOutputStream())).when(dal).writeAttachment(eq(17L), any(), eq(3L));
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        assertEquals(17L, store.storeBackup(backup, file, 3L, hash));
        try {
            store.storeBackup(backup, file, 3L, "0".repeat(64));
            fail("Accepted modified rollback SQL");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("changed"));
        }

        when(mapper.deleteRollbackBackup(17L)).thenReturn(1);
        store.deleteBackup(17L);
        verify(mapper).deleteRollbackBackup(17L);
    }

    @Test
    public void usesDatabaseExpiryForEditingAttachments() {
        LocalFileServiceImpl service = new LocalFileServiceImpl();
        SystemDal dal = mock(SystemDal.class);
        DmSysAttachmentMapper mapper = mock(DmSysAttachmentMapper.class);
        when(dal.attachmentMapper()).thenReturn(mapper);
        setField(service, "systemDal", dal);

        DmSysAttachmentDO attachment = new DmSysAttachmentDO();
        attachment.setAttachmentStatus(SysAttachmentStatus.EDITING);
        attachment.setAttachmentType(SysAttachmentType.SQL_FILE);
        attachment.setOwnerUid("user");
        when(mapper.selectByIdWithExpiry(1L)).thenReturn(attachment);
        when(mapper.selectByIdForUpdate(1L)).thenReturn(attachment);

        attachment.setGmtModified(new Date(0));
        assertTrue(service.exists(1L));

        attachment.setGmtModified(new Date());
        attachment.setEditingExpired(true);
        assertFalse(service.exists(1L));
        try {
            service.lockEditing("user", 1L, 2L);
            fail("expired upload accepted");
        } catch (ErrorMessageException expected) {
            verify(mapper, never()).lock(anyLong(), anyLong(), anyString());
        }
    }

    @Test
    public void sqlUploadsRestorePreviewFromDatabaseWithoutLocalCache() throws Exception {
        Path root = folder.getRoot().toPath();
        try (var paths = mockStatic(GlobalConfUtils.class)) {
            paths.when(GlobalConfUtils::getAppDataHome).thenReturn(root.toString());
            paths.when(GlobalConfUtils::getTempDataHome).thenReturn(root.resolve("temporary").toString());
            UserConfigService config = mock(UserConfigService.class);
            when(config.sqlFileMaxSize()).thenReturn(8);
            SystemDal dal = mock(SystemDal.class);
            DmSysAttachmentMapper mapper = mock(DmSysAttachmentMapper.class);
            when(dal.attachmentMapper()).thenReturn(mapper);
            when(mapper.insert(any(DmSysAttachmentDO.class))).thenAnswer(call -> {
                DmSysAttachmentDO attachment = call.getArgument(0);
                attachment.setId(attachment.getFileSize());
                when(mapper.selectByIdWithExpiry(attachment.getId())).thenReturn(attachment);
                return 1;
            });

            LocalFileServiceImpl service = new LocalFileServiceImpl();
            setField(service, "systemDal", dal);
            UploadService4SqlFileImpl uploads = new UploadService4SqlFileImpl();
            setField(uploads, "userConfigService", config);
            setField(uploads, "localFileService", service);

            TransactionSynchronizationManager.initSynchronization();
            try {
                byte[] sql = new byte[4 * 1024 * 1024 + 1];
                Arrays.fill(sql, (byte) ' ');
                byte[] statement = "SELECT 1;\n".getBytes(StandardCharsets.UTF_8);
                System.arraycopy(statement, 0, sql, 0, statement.length);
                long id = uploads.upload("user", new MockMultipartFile("file", "large.sql", "text/plain", sql)).getAttachmentId();
                verify(dal).writeAttachment(eq(id), any(InputStream.class), eq((long) sql.length));
                Path cache = root.resolve("temporary/upload/" + id + ".sql");
                Files.delete(cache);
                when(dal.readAttachment(eq(id), any(OutputStream.class))).thenAnswer(call -> {
                    OutputStream output = call.getArgument(1);
                    output.write(sql);
                    return true;
                });

                assertEquals("SELECT 1;", uploads.preview("user", id, 1, 1).getContent());
                assertArrayEquals(sql, Files.readAllBytes(cache));
            } finally {
                TransactionSynchronizationManager.clearSynchronization();
            }
        }
    }

    @Test
    public void confirmedFilesAndTaskPackagesUseDatabaseStorage() throws Exception {
        Path root = folder.getRoot().toPath();
        try (var paths = mockStatic(GlobalConfUtils.class)) {
            paths.when(GlobalConfUtils::getTempDataHome).thenReturn(root.resolve("temporary").toString());
            LocalFileServiceImpl service = new LocalFileServiceImpl();
            SystemDal dal = mock(SystemDal.class);
            DmSysAttachmentMapper mapper = mock(DmSysAttachmentMapper.class);
            when(dal.attachmentMapper()).thenReturn(mapper);
            when(mapper.insert(any(DmSysAttachmentDO.class))).thenAnswer(call -> {
                DmSysAttachmentDO attachment = call.getArgument(0);
                attachment.setId(attachment.getFileSize());
                when(mapper.selectById(attachment.getId())).thenReturn(attachment);
                return 1;
            });

            setField(service, "systemDal", dal);
            Path upload = folder.newFolder("temporary", "upload").toPath();
            Path cache = Files.createDirectories(upload.resolveSibling("sqlfile").resolve("20261222")).resolve("change.sql");
            Path exec = Files.createDirectories(upload.resolveSibling("exec"));
            byte[] sql = new byte[4 * 1024 * 1024 + 1];
            long id = service.addAsConfirmed("user", Files.write(upload.resolve("generated"), sql), "generated.sql", SysAttachmentType.SQL_FILE, 21L);
            assertEquals(SysAttachmentStatus.CONFIRMED, mapper.selectById(id).getAttachmentStatus());
            assertEquals(Long.valueOf(21L), mapper.selectById(id).getApprovalId());
            verify(dal).writeAttachment(eq(id), any(InputStream.class), eq((long) sql.length));
            assertFalse(Files.exists(upload.resolve(id + ".sql")));

            long change = service.addAsConfirmed("user", Files.writeString(cache, "SELECT 1;"), "change.sql", SysAttachmentType.SQL_FILE, 22L);
            assertEquals("SELECT 1;", Files.readString(cache));
            verify(dal).writeAttachment(eq(change), any(InputStream.class), eq(9L));

            TransactionSynchronizationManager.initSynchronization();
            try {
                byte[] data = new byte[4 * 1024 * 1024 + 2];
                long task = service.addAsEditing("user", Files.write(exec.resolve("package.tmp"), data), "job.zip", SysAttachmentType.SQL_FILE_TASK);
                assertEquals(SysAttachmentStatus.EDITING, mapper.selectById(task).getAttachmentStatus());
                assertNull(mapper.selectById(task).getApprovalId());
                verify(dal).writeAttachment(eq(task), any(InputStream.class), eq((long) data.length));
                Path taskCache = root.resolve("temporary/sqlfile/tasks/" + task + ".zip");
                assertArrayEquals(data, Files.readAllBytes(taskCache));
                for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
                    sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
                }

                assertFalse(Files.exists(taskCache));
            } finally {
                TransactionSynchronizationManager.clearSynchronization();
            }
        }
    }
}
