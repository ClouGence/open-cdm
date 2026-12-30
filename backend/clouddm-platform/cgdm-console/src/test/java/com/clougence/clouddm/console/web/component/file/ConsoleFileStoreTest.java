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

import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.console.autoexec.SqlTicketPurpose;
import com.clougence.clouddm.api.console.rollback.RollbackArtifactDTO;
import com.clougence.clouddm.api.console.rollback.RollbackChunkDTO;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.component.dataimport.convert.ImportValues;
import com.clougence.clouddm.component.dataimport.exception.DataImportException;
import com.clougence.clouddm.component.dataimport.exception.ImportErrorCode;
import com.clougence.clouddm.component.dataimport.metadata.ImportTarget;
import com.clougence.clouddm.component.dataimport.model.ImportColumnMO;
import com.clougence.clouddm.component.dataimport.model.ImportOptionsMO;
import com.clougence.clouddm.component.dataimport.model.ImportReportMO;
import com.clougence.clouddm.component.dataimport.reader.ImportFormat;
import com.clougence.clouddm.component.dataimport.reader.ImportReader;
import com.clougence.clouddm.component.dataimport.reader.json.NestedJson;
import com.clougence.clouddm.component.dataimport.reader.xlsx.XlsxUploadValidator;
import com.clougence.clouddm.component.dataimport.sql.ImportSqlBuilder;
import com.clougence.clouddm.console.web.component.approval.model.ApprovalMO;
import com.clougence.clouddm.console.web.component.config.ConsoleConfig;
import com.clougence.clouddm.console.web.component.config.UserConfigService;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsLevels;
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
import com.clougence.clouddm.console.web.service.browse.BrowseService;
import com.clougence.clouddm.console.web.service.browse.model.rdb.BrowseColumnMO;
import com.clougence.clouddm.console.web.service.browse.model.rdb.BrowseTableMO;
import com.clougence.clouddm.console.web.service.upload.impl.ImportDraftService;
import com.clougence.clouddm.console.web.service.upload.impl.ImportTicketService;
import com.clougence.clouddm.console.web.service.upload.impl.SqlFilePreviewReader;
import com.clougence.clouddm.console.web.service.upload.impl.UploadService4SqlFileImpl;
import com.clougence.clouddm.console.web.service.upload.model.ImportSpecFO;
import com.clougence.clouddm.dsfamily.mysql.dialect.MySqlDialect;
import com.clougence.clouddm.dsfamily.oracle.dialect.OracleDialect;
import com.clougence.clouddm.dsfamily.postgres.dialect.PostgreDialect;
import com.clougence.clouddm.dsfamily.sqlserver.dialect.SqlServerDialect;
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
import com.clougence.clouddm.platform.plugin.DsPluginInfo;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultType;
import com.clougence.clouddm.sdk.rollback.DataRollbackSpi;
import com.clougence.clouddm.sdk.sql.value.ValueHandler;
import com.clougence.schema.dialect.Dialect;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.utils.JsonUtils;

public class ConsoleFileStoreTest {

    private final ValueHandler mysqlValues     = ValueHandler.forType(DataSourceType.MySQL);

    private final ValueHandler postgresValues  = ValueHandler.forType(DataSourceType.PostgreSQL);

    private final ValueHandler oracleValues    = ValueHandler.forType(DataSourceType.Oracle);

    private final ValueHandler sqlServerValues = ValueHandler.forType(DataSourceType.SQLServer);

    @Rule
    public TemporaryFolder     folder          = new TemporaryFolder();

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

    private void assertAccessRejected(Runnable action) {
        try {
            action.run();
            fail("Expected access to be rejected");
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
        assertAccessRejected(() -> controller.deleteRollbackBackup(fo, request));
        request.setAttribute(RdpUserService.PUID, "team");
        assertAccessRejected(() -> controller.deleteRollbackBackup(fo, request));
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
        assertAccessRejected(() -> service.deleteBackup(8L, 11L, "owner"));
        backup.setExpireTime(new Date(0));
        assertAccessRejected(() -> service.deleteBackup(7L, 11L, "owner"));
        backup.setExpireTime(null);
        backup.setRollbackTicketId(19L);
        rollback.setTicketStatus(ApprovalStatus.WAIT_EXEC);
        assertAccessRejected(() -> service.deleteBackup(7L, 11L, "owner"));
        verify(mapper, never()).markDeleted(any(), any());

        rollback.setTicketStatus(ApprovalStatus.FINISHED);
        when(mapper.markDeleted(eq(backup), any())).thenReturn(0, 1);
        assertAccessRejected(() -> service.deleteBackup(7L, 11L, "owner"));
        verifyNoInteractions(store, monitor);
        service.deleteBackup(7L, 11L, "owner");
        verify(store).deleteBackup(17L);
        verify(monitor.bizLogMapper()).insert(argThat((DmMonBizLogDO log) -> "job7".equals(log.getDependOnBizId()) && log.getContent().contains("owner")));

        backup.setStatus(BackupStatus.DELETED);
        backup.setAttachmentId(null);
        assertAccessRejected(() -> service.deleteBackup(7L, 11L, "owner"));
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
    public void onlyOwnedSqlFilesCanBeBoundToTickets() throws Exception {
        Path root = folder.getRoot().toPath();
        try (var paths = mockStatic(GlobalConfUtils.class)) {
            paths.when(GlobalConfUtils::getTempDataHome).thenReturn(root.toString());
            LocalFileServiceImpl service = new LocalFileServiceImpl();
            SystemDal dal = mock(SystemDal.class);
            DmSysAttachmentMapper mapper = mock(DmSysAttachmentMapper.class);
            when(dal.attachmentMapper()).thenReturn(mapper);
            setField(service, "systemDal", dal);

            DmSysAttachmentDO attachment = new DmSysAttachmentDO();
            attachment.setId(11L);
            attachment.setFileName("rows.csv");
            attachment.setAttachmentStatus(SysAttachmentStatus.EDITING);
            attachment.setAttachmentType(SysAttachmentType.IMPORT_FILE);
            attachment.setOwnerUid("user");
            attachment.setFileHash("approved");
            when(mapper.selectByIdForUpdate(11L)).thenReturn(attachment);
            when(mapper.lock(11L, 2L, "user")).thenReturn(1);

            Runnable bind = () -> service.lockEditing("user", 11L, 2L);
            assertAccessRejected(bind);
            attachment.setAttachmentType(SysAttachmentType.SQL_FILE);
            attachment.setFileName("rows.sql");
            assertAccessRejected(() -> service.lockEditing("other", 11L, 2L));
            attachment.setEditingExpired(true);
            assertAccessRejected(bind);
            attachment.setEditingExpired(false);
            verify(mapper, never()).lock(anyLong(), anyLong(), anyString());

            Files.createDirectories(root.resolve("upload"));
            Files.writeString(root.resolve("upload/11.sql"), "SELECT 1;");
            clearInvocations(mapper);
            bind.run();
            verify(mapper).selectByIdForUpdate(11L);
            verify(mapper).lock(11L, 2L, "user");
        }
    }

    @Test
    public void importDraftChecksOwnerTypeExpiryAndContentBeforeReuse() throws Exception {
        Path root = folder.getRoot().toPath();
        try (var paths = mockStatic(GlobalConfUtils.class)) {
            paths.when(GlobalConfUtils::getTempDataHome).thenReturn(root.toString());
            UserConfigService config = mock(UserConfigService.class);
            when(config.sqlFileMaxSize()).thenReturn(8);
            SystemDal dal = mock(SystemDal.class);
            DmSysAttachmentMapper mapper = mock(DmSysAttachmentMapper.class);
            when(dal.attachmentMapper()).thenReturn(mapper);
            when(mapper.insert(any(DmSysAttachmentDO.class))).thenAnswer(call -> {
                DmSysAttachmentDO attachment = call.getArgument(0);
                attachment.setId(11L);
                when(mapper.selectByIdWithExpiry(11L)).thenReturn(attachment);
                return 1;
            });

            when(mapper.touchEditing(11L, "user")).thenReturn(1);

            LocalFileServiceImpl service = new LocalFileServiceImpl();
            setField(service, "systemDal", dal);
            ImportDraftService importDraftService = new ImportDraftService();
            setField(importDraftService, "userConfigService", config);
            setField(importDraftService, "localFileService", service);
            ImportOptionsMO options = new ImportOptionsMO(ImportFormat.CSV, Map.of());
            byte[] bytes = "id\n1\n2\n".getBytes(StandardCharsets.UTF_8);
            MockMultipartFile file = new MockMultipartFile("file", "rows.csv", "text/plain", bytes);
            MockMultipartFile sql = new MockMultipartFile("file", "rows.sql", "text/plain", "INSERT INTO t VALUES (1)".getBytes(StandardCharsets.UTF_8));
            assertAccessRejected(() -> importDraftService.upload("user", sql, options));
            assertAccessRejected(() -> importDraftService.upload("user", sql, new ImportOptionsMO(ImportFormat.SQL, Map.of())));

            TransactionSynchronizationManager.initSynchronization();
            try {
                var draft = importDraftService.upload("user", file, options);
                assertEquals(2, draft.getReport().getRowCount());
                verify(mapper, never()).selectByIdWithExpiry(11L);
                var inspected = importDraftService.inspectDraft("user", 11L, options);
                assertEquals(draft.getAttachmentId(), inspected.getAttachmentId());
                assertEquals(draft.getFileHash(), inspected.getFileHash());
                assertEquals(draft.getOptions().getFormat(), inspected.getOptions().getFormat());
                assertEquals(draft.getOptions().getSheetHeaders(), inspected.getOptions().getSheetHeaders());
                assertReportEquals(draft.getReport(), inspected.getReport());
                verify(mapper).selectByIdWithExpiry(11L);
                assertAccessRejected(() -> importDraftService.inspectDraft("other", 11L, options));
                assertAccessRejected(() -> service.consumeEditing("user", 11L, SysAttachmentType.SQL_FILE, path -> path));
                DmSysAttachmentDO attachment = mapper.selectByIdWithExpiry(11L);
                attachment.setEditingExpired(true);
                assertAccessRejected(() -> importDraftService.inspectDraft("user", 11L, options));
                attachment.setEditingExpired(false);
                bytes[bytes.length - 3] = '3';
                Files.write(root.resolve("upload/11.csv"), bytes);
                assertAccessRejected(() -> importDraftService.inspectDraft("user", 11L, options));
                verify(mapper).touchEditing(11L, "user");
            } finally {
                TransactionSynchronizationManager.clearSynchronization();
            }
        }
    }

    @Test
    public void importUsesVisibleMetadataAndTheRegisteredDialect() {
        DmDsDO ds = new DmDsDO();
        ds.setDataSourceType(DataSourceType.Dameng);
        ds.setDsEnvId(1L);
        DsLevels levels = new DsLevels("1", ds, List.of("db"), List.of("db"), List.of(UmiTypes.Schema), Map.of());
        BrowseColumnMO visible = new BrowseColumnMO();
        visible.setName("v");
        visible.setDbType("VENDOR_TYPE");
        BrowseTableMO table = new BrowseTableMO();
        table.setName("t");
        table.setColumns(List.of(visible));
        BrowseService browse = mock(BrowseService.class);
        when(browse.rdbObjectDetail("tenant", "user", levels, UmiTypes.Table, "t", true)).thenReturn(table);
        ImportDraftService importDraftService = mock(ImportDraftService.class);
        ImportTicketService service = new ImportTicketService();
        setField(service, "browseService", browse);
        setField(service, "importDraftService", importDraftService);

        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.CSV, Map.of());
        ImportSpecFO spec = new ImportSpecFO("t", options, Map.of("key", "v"));
        try (var plugins = mockStatic(PluginManager.class, CALLS_REAL_METHODS)) {
            assertAccessRejected(() -> service.convertToSql("tenant", "user", levels, 5L, spec));
            DsPluginInfo plugin = mock(DsPluginInfo.class);
            when(plugin.getDsDialect()).thenReturn(OracleDialect.INSTANCE);
            plugins.when(() -> PluginManager.findDsPlugin(DataSourceType.Dameng)).thenReturn(plugin);
            ImportSpecFO hidden = new ImportSpecFO("t", options, Map.of("key", "hidden"));
            ImportSpecFO repeated = new ImportSpecFO("t", options, Map.of("key", "v", "other", "v"));
            assertAccessRejected(() -> service.convertToSql("tenant", "user", levels, 5L, hidden));
            assertAccessRejected(() -> service.convertToSql("tenant", "user", levels, 5L, repeated));
            verifyNoInteractions(importDraftService);
            service.convertToSql("tenant", "user", levels, 5L, spec);
            verify(importDraftService).convertToSql(eq("user"), eq(5L), eq(options), eq(List.of("db")), any(), eq(OracleDialect.INSTANCE), any(ValueHandler.class));
        }
    }

    @Test
    public void importConvertsTheOwnersDraftToSql() throws Exception {
        Path root = folder.getRoot().toPath();
        try (var paths = mockStatic(GlobalConfUtils.class)) {
            paths.when(GlobalConfUtils::getTempDataHome).thenReturn(root.toString());

            SystemDal dal = mock(SystemDal.class);
            DmSysAttachmentMapper mapper = mock(DmSysAttachmentMapper.class);
            when(dal.attachmentMapper()).thenReturn(mapper);
            when(mapper.insert(any(DmSysAttachmentDO.class))).thenAnswer(call -> {
                DmSysAttachmentDO file = call.getArgument(0);
                long id = file.getAttachmentType() == SysAttachmentType.IMPORT_FILE ? 2L : 3L;
                file.setId(id);
                when(mapper.selectByIdWithExpiry(id)).thenReturn(file);
                return 1;
            });

            LocalFileServiceImpl files = new LocalFileServiceImpl();
            setField(files, "systemDal", dal);
            ImportDraftService importDraftService = new ImportDraftService();
            setField(importDraftService, "localFileService", files);
            ConsoleConfig consoleConfig = new ConsoleConfig();
            consoleConfig.setImportRowsPerStatement(200);
            setField(importDraftService, "consoleConfig", consoleConfig);
            UserConfigService config = mock(UserConfigService.class);
            when(config.sqlFileMaxSize()).thenReturn(20);
            setField(importDraftService, "userConfigService", config);
            ImportColumnMO column = new ImportColumnMO("v", "INT");
            ImportTarget target = new ImportTarget("t", List.of(column), Map.of("v", "v"));
            ImportOptionsMO options = new ImportOptionsMO(ImportFormat.CSV, Map.of());
            Path source = Files.createDirectories(root.resolve("upload")).resolve("rows.csv");
            Files.writeString(source, "v\n" + "42\n".repeat(200) + "43\n");
            TransactionSynchronizationManager.initSynchronization();
            try {
                files.addAsEditing("user", source, "rows.csv", SysAttachmentType.IMPORT_FILE);
                assertEquals(3L, importDraftService.convertToSql("user", 2L, options, List.of("db"), target, MySqlDialect.INSTANCE, mysqlValues));
                assertEquals("rows.sql", mapper.selectByIdWithExpiry(3L).getFileName());
                Path sql = root.resolve("upload/3.sql");
                String prefix = "INSERT INTO `db`.`t` (`v`) VALUES\n";
                assertEquals(prefix + "(42),\n".repeat(199) + "(42);\n" + prefix + "(43);\n", Files.readString(sql));
                assertEquals(Files.size(sql), mapper.selectByIdWithExpiry(3L).getFileSize().longValue());
                assertAccessRejected(() -> importDraftService.convertToSql("other", 2L, options, List.of("db"), target, MySqlDialect.INSTANCE, mysqlValues));
            } finally {
                TransactionSynchronizationManager.clearSynchronization();
            }
        }
    }

    private void assertReportEquals(ImportReportMO expected, ImportReportMO actual) {
        assertEquals(expected.getColumns(), actual.getColumns());
        assertEquals(expected.getRowCount(), actual.getRowCount());
        assertEquals(expected.getSheetRows(), actual.getSheetRows());
        assertEquals(expected.getHiddenSheets(), actual.getHiddenSheets());
        assertEquals(expected.getHiddenRows(), actual.getHiddenRows());
    }

    private ImportReader importReader() {
        return new ImportReader(20 * 1024 * 1024);
    }

    private DataImportException assertInvalidImport(Path file, ImportOptionsMO options) throws IOException {
        return assertInvalidImport(importReader(), file, options);
    }

    private DataImportException assertInvalidImport(ImportReader reader, Path file, ImportOptionsMO options) throws IOException {
        try {
            reader.scan(file, options, null);
        } catch (DataImportException expected) {
            return expected;
        }

        throw new AssertionError("Invalid import accepted");
    }

    @Test
    public void importReadersPreserveNullEmptyPrecisionAndRejectSqlFiles() throws Exception {
        Path file = folder.newFile().toPath();
        List<Map<String, Object>> rows = new ArrayList<>();
        ImportOptionsMO csv = new ImportOptionsMO(ImportFormat.CSV, Map.of());
        Files.writeString(file, "\ufeffid,a,b\r\n1,,\"\"\r\n2,\"a\r\nb\",x");
        ImportReportMO csvReport = importReader().scan(file, csv, (row, sourceRow, values) -> rows.add(values));
        assertReportEquals(csvReport, importReader().scan(file, csv, null));
        assertEquals(2, csvReport.getRowCount());
        assertNull(rows.get(0).get("a"));
        assertEquals("", rows.get(0).get("b"));
        assertEquals("a\r\nb", rows.get(1).get("a"));
        Files.writeString(file, "id\n\"bad");
        assertEquals(ImportErrorCode.CSV, assertInvalidImport(file, csv).getCode());

        Files.writeString(file, "id\n");
        assertEquals(ImportErrorCode.EMPTY, assertInvalidImport(file, csv).getCode());

        rows.clear();
        ImportOptionsMO json = new ImportOptionsMO(ImportFormat.JSON, Map.of());
        Files.writeString(file, "[{\"id\":9007199254740993},{\"s\":null,\"id\":2}]");
        var report = importReader().scan(file, json, (row, sourceRow, values) -> rows.add(values));
        assertEquals(List.of("id", "s"), report.getColumns());
        assertEquals("9007199254740993", rows.get(0).get("id").toString());
        assertFalse(rows.get(0).containsKey("s"));
        assertTrue(rows.get(1).containsKey("s"));
        Files.writeString(file, "[{\"id\":1,\"id\":2}]");
        assertEquals(ImportErrorCode.JSON, assertInvalidImport(file, json).getCode());

        Files.writeString(file, "INSERT INTO t VALUES (1)");
        assertEquals(ImportErrorCode.JSON, assertInvalidImport(file, json).getCode());
    }

    @Test
    public void jsonPreservesNestedObjects() throws Exception {
        Path file = folder.newFile().toPath();
        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.JSON, Map.of());
        String item = "{\"a\":1,\"b\":2,\"c\":3,\"d\":4,\"e\":5,\"f\":6}";
        String data = "[" + String.join(",", Collections.nCopies(100, item)) + "]";
        Files.writeString(file, "[{\"data\":" + data + "}]");
        ImportReportMO report = importReader().scan(file, options, (row, position, values) -> assertEquals(data, ((NestedJson) values.get("data")).text()));
        assertEquals(List.of("data"), report.getColumns());
    }

    @Test
    public void csvAndJsonPreserveColumnsBeyondExcelWidth() throws Exception {
        Path file = folder.newFile().toPath();
        Map<String, String> columns = new LinkedHashMap<>();
        for (int i = 0; i < 16_384; i++) {
            columns.put("c" + i, "v" + i);
        }

        columns.put("x".repeat(300), "last");
        List<String> names = List.copyOf(columns.keySet());
        Files.writeString(file, String.join(",", names) + "\n" + String.join(",", columns.values()));
        ImportOptionsMO csv = new ImportOptionsMO(ImportFormat.CSV, Map.of());
        ImportReportMO csvReport = importReader().scan(file, csv, (row, position, values) -> assertEquals(columns, values));
        assertEquals(names, csvReport.getColumns());

        Files.writeString(file, JsonUtils.toJson(List.of(columns)));
        ImportOptionsMO json = new ImportOptionsMO(ImportFormat.JSON, Map.of());
        ImportReportMO jsonReport = importReader().scan(file, json, (row, position, values) -> assertEquals(columns, values));
        assertEquals(names, jsonReport.getColumns());
    }

    @Test
    public void recordLimitDoesNotLimitRowCount() throws IOException {
        Path file = folder.newFile().toPath();
        Files.writeString(file, "a\n123\n456\n");
        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.CSV, Map.of());
        assertInvalidImport(new ImportReader(2), file, options);
        assertEquals(2, importReader().scan(file, options, null).getRowCount());
    }

    @Test
    public void sqlAttachmentsUseOrdinaryTicketProcessingAndKeepImportPurpose() {
        ApprovalMO info = new ApprovalMO();
        info.setPurpose(SqlTicketPurpose.IMPORT);
        assertEquals(ImportFormat.SQL, info.getImportFormat());
        assertEquals("SQL", JsonUtils.toMap(JsonUtils.toJson(info)).get("importFormat"));
        ApprovalMO parsed = ApprovalMO.fromTicketInfo(JsonUtils.toJson(info));
        assertEquals(SqlTicketPurpose.IMPORT, parsed.getPurpose());
        assertEquals(ImportFormat.SQL, parsed.getImportFormat());

        info.setImportFormat(ImportFormat.JSON);
        String json = JsonUtils.toJson(info);
        assertFalse(json.contains("importPreview"));
        assertEquals(ImportFormat.JSON, ApprovalMO.fromTicketInfo(json).getImportFormat());
        info.setPurpose(SqlTicketPurpose.EXECUTE);
        assertNull(info.getImportFormat());
        info.setPurpose(SqlTicketPurpose.EXPORT);
        assertNull(info.getImportFormat());
    }

    @Test
    public void mysqlBitValuesAreConvertedToNumbersAndFlags() throws Exception {
        Path file = folder.newFile().toPath();
        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.CSV, Map.of());
        Files.writeString(file, "v\n101\n1\n");
        List<Object> values = convertImportColumn(file, options, DataSourceType.MySQL, "bit");
        assertEquals("5", values.get(0).toString());
        assertEquals(Boolean.TRUE, values.get(1));
    }

    @Test
    public void importAndExportUseTheSameValueHandler() throws IOException {
        assertEquals("5", mysqlValues.convertImportValue("BIT", "101").toString());
        assertEquals("b'101'", mysqlValues.fmtLiteral(ResultType.String, "101", "BIT"));
        assertEquals("'101'", mysqlValues.fmtLiteral(ResultType.String, "101", null));
        assertEquals("decode('fe','hex')", postgresValues.fmtLiteral(ResultType.Bytes, "fe", null));
        assertEquals(postgresValues.fmtLiteral(new byte[] { -2 }), postgresValues.fmtLiteral(ResultType.Bytes, "fe", null));
        assertEquals("N'雪''花'", sqlServerValues.fmtLiteral(ResultType.String, "雪'花", null));
        assertEquals("DATE '2024-02-29'", oracleValues.fmtLiteral(ResultType.Date, "2024-02-29", null));
    }

    @Test
    public void importValueHandlersPreserveNullAndEscaping() {
        assertEquals("NULL", mysqlValues.fmtLiteral(null));
        assertEquals("'O''Brien\\\\temp\\0'", mysqlValues.fmtLiteral("O'Brien\\temp\0"));
        assertEquals("E'O''Brien\\\\temp'", postgresValues.fmtLiteral("O'Brien\\temp"));
        assertEquals("TRUE", postgresValues.fmtLiteral(true));
        assertEquals("1", mysqlValues.fmtLiteral(true));
        assertEquals("'  '", oracleValues.fmtLiteral("  "));
    }

    @Test
    public void nativeImportValuesUseTheDataSourceHandler() {
        String duration = "-838:59:59.123456";
        assertEquals(duration, mysqlValues.convertImportValue("TIME", duration));
        assertEquals("2024-02-29T11:20:01", oracleValues.convertImportValue("DATE", "2024-02-29 11:20:01").toString());
        assertNull(oracleValues.convertImportValue("DATE", "2024-02-29"));
        UUID uuid = UUID.randomUUID();
        assertEquals(uuid, postgresValues.convertImportValue("UUID", uuid.toString()));
        assertNull(sqlServerValues.convertImportValue("UNIQUEIDENTIFIER", uuid.toString()));
    }

    @Test
    public void binaryValuesKeepDuplicateRows() throws Exception {
        Path file = folder.newFile().toPath();
        Files.writeString(file, "v\n4142\n4142\n");
        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.CSV, Map.of());
        ImportColumnMO key = new ImportColumnMO("v", "VARBINARY");
        ImportTarget target = new ImportTarget("t", List.of(key), Map.of("v", "v"));
        ImportReportMO report = ImportValues.convert(importReader(), file, options, target, mysqlValues, (row, line, values) -> {
            assertArrayEquals(new byte[] { 65, 66 }, (byte[]) values.get("v"));
        });

        assertEquals(2, report.getRowCount());
    }

    @Test
    public void importKeepsPostgresSpecialNumbersAndDorisDatePrecision() throws Exception {
        Path file = folder.newFile().toPath();
        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.CSV, Map.of());
        Files.writeString(file, "v\nNaN\nInfinity\n-Infinity\n");
        for (String type : List.of("float4", "float8", "double precision", "numeric")) {
            assertEquals(List.of("NaN", "Infinity", "-Infinity"), convertImportColumn(file, options, DataSourceType.PostgreSQL, type));
        }

        try {
            convertImportColumn(file, options, DataSourceType.MySQL, "double");
            fail("Invalid MySQL double accepted");
        } catch (DataImportException expected) {
            assertEquals(ImportErrorCode.TYPE, expected.getCode());
        }

        Files.writeString(file, "v\n2024-02-29\n");
        assertEquals("2024-02-29", convertImportColumn(file, options, DataSourceType.Doris, "DATEV2").get(0).toString());
        Files.writeString(file, "v\n2024-02-29 11:20:01.012345\n");
        assertEquals("2024-02-29T11:20:01.012345", convertImportColumn(file, options, DataSourceType.SelectDB, "DATETIMEV2").get(0).toString());
    }

    @Test
    public void postgresImportsPreserveNativeValuesAndDeferSmallSerialBounds() throws Exception {
        Path file = folder.newFile().toPath();
        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.CSV, Map.of());
        Files.writeString(file, "v\n-32768\n32767");
        List<Object> serials = convertImportColumn(file, options, DataSourceType.PostgreSQL, "smallserial");
        assertEquals("-32768", serials.get(0).toString());
        assertEquals("32767", serials.get(1).toString());
        Files.writeString(file, "v\n32768");
        assertEquals(List.of(new BigDecimal("32768")), convertImportColumn(file, options, DataSourceType.PostgreSQL, "smallserial"));

        Map<String, String> samples = Map.of("text[]", "[0:2]={\"a,b\",NULL,\"NULL\"}", "interval", "1 year 2 mons 3 days", "bit varying", "0010", "inet", "192.0.2.7");
        for (Map.Entry<String, String> sample : samples.entrySet()) {
            Files.writeString(file, "v\n\"" + sample.getValue().replace("\"", "\"\"") + "\"\n\n");
            List<Object> values = convertImportColumn(file, options, DataSourceType.PostgreSQL, sample.getKey());
            assertEquals(sample.getValue(), values.get(0));
            assertNull(values.get(1));
        }
    }

    @Test
    public void postgresLegacyArraysDistinguishNullFromTextAndRejectTruncation() throws Exception {
        Path file = folder.newFile().toPath();
        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.CSV, Map.of());
        String cells = "[{\"m\":\"V\",\"v\":\"NULL\",\"t\":\"F\"},{\"m\":\"V\",\"v\":null,\"t\":\"F\"}]";
        String csv = "v\n\"" + cells.replace("\"", "\"\"") + "\"\n";
        Files.writeString(file, csv);
        assertEquals(List.of("{\"NULL\",NULL}"), convertImportColumn(file, options, DataSourceType.PostgreSQL, "text[]"));
        Files.writeString(file, csv.replace("\"F\"", "\"T\""));
        try {
            convertImportColumn(file, options, DataSourceType.PostgreSQL, "text[]");
            fail("Truncated array accepted");
        } catch (DataImportException expected) {
            assertEquals(ImportErrorCode.TYPE, expected.getCode());
        }
    }

    private List<Object> convertImportColumn(Path file, ImportOptionsMO options, DataSourceType type, String columnType) throws IOException {
        ImportColumnMO column = new ImportColumnMO("v", columnType);
        ImportTarget target = new ImportTarget("t", List.of(column), Map.of("v", "v"));
        List<Object> values = new ArrayList<>();
        ValueHandler handler = type == DataSourceType.PostgreSQL ? postgresValues : mysqlValues;
        ImportValues.convert(importReader(), file, options, target, handler, (row, sourceRow, data) -> values.add(data.get("v")));
        return values;
    }

    @Test
    public void importSqlUsesCatalogForMultiCatalogDataSources() throws IOException {
        DataSourceType[] types = { DataSourceType.Doris, DataSourceType.SelectDB, DataSourceType.StarRocks, DataSourceType.AdbForMySQL, DataSourceType.MySQL,
                                   DataSourceType.PolarDbMySQL, DataSourceType.PostgreSQL };

        for (DataSourceType type : types) {
            boolean catalog = type == DataSourceType.Doris || type == DataSourceType.SelectDB || type == DataSourceType.StarRocks;
            String name = "external_catalog";
            List<String> levels = catalog ? List.of(name, "db") : List.of("db");
            String table = type == DataSourceType.PostgreSQL ? "\"db\".\"t\"" : "`db`.`t`";
            Dialect dialect = type == DataSourceType.PostgreSQL ? PostgreDialect.INSTANCE : MySqlDialect.INSTANCE;
            ValueHandler handler = type == DataSourceType.PostgreSQL ? postgresValues : mysqlValues;
            String sql = renderInsert(levels, dialect, handler, Map.of("id", 1));
            assertTrue(sql.startsWith("INSERT INTO " + (catalog ? "`" + name + "`." : "") + table + " ("));
        }
    }

    @Test
    public void unknownTypesAndNestedJsonUseQuotedText() throws Exception {
        Path file = folder.newFile().toPath();
        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.JSON, Map.of());
        Files.writeString(file, "[{\"v\":{\"name\":\"O'Brien\"}},{\"v\":[1,2]}]");
        for (String type : List.of("TEXT", "JSONB", "VENDOR_TYPE")) {
            List<Object> values = convertImportColumn(file, options, DataSourceType.MySQL, type);
            assertEquals(List.of("{\"name\":\"O'Brien\"}", "[1,2]"), values);
            assertEquals("'{\"name\":\"O''Brien\"}'", mysqlValues.fmtLiteral(values.get(0)));
        }
    }

    @Test
    public void importDialectsPreserveQuotingAndBinaryLiterals() throws IOException {
        assertImportSql(DataSourceType.MySQL, MySqlDialect.INSTANCE, mysqlValues, "`db`.`t`", "(X'01')");
        assertImportSql(DataSourceType.PostgreSQL, PostgreDialect.INSTANCE, postgresValues, "\"db\".\"t\"", "(decode('01','hex'))");
        assertEquals("0x01", sqlServerValues.fmtLiteral(new byte[] { 1 }));
        assertEquals("HEXTORAW('01')", oracleValues.fmtLiteral(new byte[] { 1 }));
    }

    @Test
    public void sqlLiteralsAndIdentifiersUseTheTargetSyntax() throws IOException {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", "a'b\\c");
        row.put("enabled", true);
        row.put("missing", null);
        String mysql = renderInsert(List.of("d`b"), MySqlDialect.INSTANCE, mysqlValues, row);
        assertEquals("INSERT INTO `d``b`.`t` (`name`, `enabled`, `missing`) VALUES\n('a''b\\\\c', 1, NULL)", mysql);
        String postgres = renderInsert(List.of("catalog", "d\"b"), PostgreDialect.INSTANCE, postgresValues, row);
        assertTrue(postgres.startsWith("INSERT INTO \"d\"\"b\".\"t\""));
        assertTrue(postgres.endsWith("(E'a''b\\\\c', TRUE, NULL)"));
        assertEquals("N'雪''花'", sqlServerValues.fmtLiteral("雪'花"));
        assertEquals("DATE '2024-02-29'", oracleValues.fmtLiteral(LocalDate.parse("2024-02-29")));
        assertEquals("TIMESTAMP '2024-02-29 11:20:00'", oracleValues.fmtLiteral(LocalDateTime.parse("2024-02-29T11:20")));
        assertEquals("TIMESTAMP '2024-02-29 11:20:01.123 +00:00'", oracleValues.fmtLiteral(OffsetDateTime.parse("2024-02-29T11:20:01.123Z")));
        assertTrue(renderInsert(List.of("catalog", "d]b"), SqlServerDialect.INSTANCE, sqlServerValues, row).startsWith("INSERT INTO [d]]b].[t]"));
        assertTrue(renderInsert(List.of("db"), MySqlDialect.INSTANCE, mysqlValues, Map.of("v", "\0")).endsWith("('\\0')"));
    }

    private String renderInsert(List<String> levels, Dialect dialect, ValueHandler handler, Map<String, Object> values) throws IOException {
        StringWriter writer = new StringWriter();
        new ImportSqlBuilder(levels, "t", dialect, handler, writer, 512).accept(1, 1, values);
        return writer.toString();
    }

    @Test
    public void oracleWritesOneInsertPerRow() throws IOException {
        StringWriter writer = new StringWriter();
        ImportSqlBuilder sql = new ImportSqlBuilder(List.of("db"), "t", OracleDialect.INSTANCE, oracleValues, writer, 512);
        for (int i = 1; i <= 513; i++) {
            sql.accept(i, i, Map.of("v", i));
        }

        String[] statements = writer.toString().split(";\n", -1);
        assertEquals(513, statements.length);
        for (int i = 0; i < statements.length; i++) {
            assertEquals("INSERT INTO \"db\".\"t\" (\"v\") VALUES (" + (i + 1) + ")", statements[i]);
        }
    }

    @Test
    public void batchesUseOnlyRowCountsAcrossDialects() throws IOException {
        assertBatchRows(MySqlDialect.INSTANCE, mysqlValues);
        assertBatchRows(PostgreDialect.INSTANCE, postgresValues);
    }

    private void assertBatchRows(Dialect dialect, ValueHandler handler) throws IOException {
        StringWriter writer = new StringWriter();
        ImportSqlBuilder sql = new ImportSqlBuilder(List.of("db"), "t", dialect, handler, writer, 512);
        for (int i = 1; i <= 1025; i++) {
            sql.accept(i, i, Map.of("v", i));
        }

        String[] statements = writer.toString().split(";\n");
        assertEquals(3, statements.length);
        assertEquals(513, statements[0].lines().count());
        assertEquals(513, statements[1].lines().count());
        assertEquals(2, statements[2].lines().count());
        assertTrue(statements[2].contains("1025"));
    }

    @Test
    public void largeRowsStayInTheSameStatement() throws IOException {
        StringWriter writer = new StringWriter();
        ImportSqlBuilder sql = new ImportSqlBuilder(List.of("db"), "t", MySqlDialect.INSTANCE, mysqlValues, writer, 2);
        String large = "雪".repeat(400000);
        sql.accept(1, 1, Map.of("v", large));
        sql.accept(2, 2, Map.of("v", "b"));
        sql.accept(3, 3, Map.of("v", "c"));
        String prefix = "INSERT INTO `db`.`t` (`v`) VALUES\n";
        assertEquals(prefix + "('" + large + "'),\n('b');\n" + prefix + "('c')", writer.toString());
    }

    @Test
    public void sqlServerWritesOneInsertPerRow() throws IOException {
        for (int batchSize : List.of(512, 1001)) {
            StringWriter writer = new StringWriter();
            ImportSqlBuilder sql = new ImportSqlBuilder(List.of("catalog", "db"), "t", SqlServerDialect.INSTANCE, sqlServerValues, writer, batchSize);
            for (int row = 1; row <= 1002; row++) {
                sql.accept(row, row, Map.of("v", "雪'" + row));
            }

            String[] statements = writer.toString().split(";\n", -1);
            assertEquals(1002, statements.length);
            for (int i = 0; i < statements.length; i++) {
                assertEquals("INSERT INTO [db].[t] ([v]) VALUES (N'雪''" + (i + 1) + "')", statements[i]);
            }
        }
    }

    private void assertImportSql(DataSourceType type, Dialect sqlDialect, ValueHandler handler, String table, String literal) throws IOException {
        boolean database = type == DataSourceType.PostgreSQL;
        List<String> levels = database ? List.of("catalog", "db") : List.of("db");
        StringWriter writer = new StringWriter();
        ImportSqlBuilder sql = new ImportSqlBuilder(levels, "t", sqlDialect, handler, writer, 512);
        Map<String, Object> values = Map.of("v", new byte[] { 1 });
        sql.accept(1, 1, values);
        sql.accept(2, 2, values);
        assertTrue(writer.toString().startsWith("INSERT INTO " + table + " ("));
        assertTrue(writer.toString().endsWith(literal));
        assertEquals(1, writer.toString().split("INSERT INTO").length - 1);
    }

    @Test
    public void importMappingPreservesSourceOrderAndDefersTableConstraints() throws Exception {
        Path file = folder.newFile().toPath();
        String header = "caption,unused,key\n";
        Files.writeString(file, header + "A,ignore,1\nB,ignore,2\n");
        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.CSV, Map.of());
        ImportReportMO report = importReader().scan(file, options, null);
        List<ImportColumnMO> columns = List.of(new ImportColumnMO("id", "INT"), new ImportColumnMO("name", "VARCHAR"));
        ImportTarget target = new ImportTarget("t`1", columns, Map.of("key", "id", "caption", "name", "unused", ""));
        List<Map<String, Object>> rows = new ArrayList<>();
        StringWriter writer = new StringWriter();
        ImportSqlBuilder sql = new ImportSqlBuilder(List.of("db"), target.getTable(), MySqlDialect.INSTANCE, mysqlValues, writer, 512);
        ImportReportMO actual = ImportValues.convert(importReader(), file, options, target, mysqlValues, (row, sourceRow, values) -> {
            rows.add(values);
            sql.accept(row, sourceRow, values);
        });

        assertReportEquals(report, actual);
        assertEquals("INSERT INTO `db`.`t``1` (`name`, `id`) VALUES\n('A', 1),\n('B', 2)", writer.toString());
        assertEquals(Map.of("name", "B", "id", BigDecimal.valueOf(2)), rows.get(1));
        Files.writeString(file, header + "long,x,1\nB,x,1\nC,x,2147483648\nD,x,3.14000\nE,x,\n");
        rows.clear();
        ImportValues.convert(importReader(), file, options, target, mysqlValues, (row, sourceRow, values) -> rows.add(values));
        assertEquals(5, rows.size());
        assertEquals("long", rows.get(0).get("name"));
        assertEquals(rows.get(0).get("id"), rows.get(1).get("id"));
        assertEquals(new BigDecimal("2147483648"), rows.get(2).get("id"));
        assertEquals(new BigDecimal("3.14000"), rows.get(3).get("id"));
        assertNull(rows.get(4).get("id"));
        Files.writeString(file, header + "A,x,1\nB,x,bad\n");
        assertEquals(ImportErrorCode.TYPE, conversionFailure(file, options, target).getCode());
    }

    @Test
    public void conversionDoesNotMaskHandlerFailures() throws IOException {
        Path file = folder.newFile().toPath();
        Files.writeString(file, "id\n1\n");
        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.CSV, Map.of());
        ImportTarget target = new ImportTarget("t", List.of(new ImportColumnMO("id", "INT")), Map.of("id", "id"));
        ValueHandler handler = mock(ValueHandler.class);
        IllegalStateException failure = new IllegalStateException("Value handler unavailable");
        when(handler.convertImportValue(eq("INT"), any())).thenThrow(failure);
        try {
            ImportValues.convert(importReader(), file, options, target, handler, (row, position, values) -> fail());
            fail("Expected value handler failure");
        } catch (IllegalStateException e) {
            assertSame(failure, e);
        }
    }

    private DataImportException conversionFailure(Path file, ImportOptionsMO options, ImportTarget target) throws IOException {
        try {
            ImportValues.convert(importReader(), file, options, target, mysqlValues, (row, line, values) -> {
            });
        } catch (DataImportException failure) {
            return failure;
        }

        throw new AssertionError("Invalid conversion accepted");
    }

    @Test
    public void conversionPreservesJsonColumnOrderAndReportsStructuralErrorsFirst() throws Exception {
        Path file = folder.newFile().toPath();
        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.JSON, Map.of());
        ImportColumnMO key = new ImportColumnMO("id", "INT");
        ImportColumnMO text = new ImportColumnMO("name", "VARCHAR");
        Map<String, String> mapping = new TreeMap<>(Map.of("a", "id", "b", "name", "note", ""));
        ImportTarget target = new ImportTarget("t", List.of(key, text), mapping);
        Files.writeString(file, """
                [{"b":"first","a":1},{"a":2,"b":null,"note":"ignored"}]
                """);

        ImportReportMO report = ImportValues.convert(importReader(), file, options, target, mysqlValues, (row, sourceRow, values) -> {
            assertEquals(List.of("name", "id"), List.copyOf(values.keySet()));
            assertEquals(BigDecimal.valueOf(row), values.get("id"));
            assertEquals(row == 1 ? "first" : null, values.get("name"));
        });

        assertReportEquals(importReader().scan(file, options, null), report);
        assertEquals(List.of("b", "a", "note"), report.getColumns());
        Files.writeString(file, """
                [{"b":"first"},{"a":2,"b":null,"note":1}]
                """);

        DataImportException missing = conversionFailure(file, options, target);
        assertEquals(ImportErrorCode.MISSING_KEY, missing.getCode());
        assertEquals(1, missing.getRow());
        assertEquals(2, missing.getColumn());

        Files.writeString(file, """
                [{"b":"first","a":"bad"},{"b":null,"a":1,"note":1,"extra":2}]
                """);

        DataImportException invalid = conversionFailure(file, options, target);
        assertEquals(ImportErrorCode.MAPPING, invalid.getCode());
    }

    @Test
    public void workbookUsesCoordinatesAndRejectsFormulasEvenWithCachedValues() throws Exception {
        Path file = folder.newFile().toPath();
        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.XLSX, Map.of("ResultSet", 1));
        List<Map<String, Object>> rows = new ArrayList<>();
        writeWorkbook(file, "<c r='C2' t='inlineStr'><is><t></t></is></c>");
        var report = importReader().scan(file, options, (row, sourceRow, values) -> rows.add(values));
        assertReportEquals(report, importReader().scan(file, options, null));
        assertEquals(1, report.getHiddenRows());
        assertEquals(Map.of("ResultSet", 1L), report.getSheetRows());
        assertEquals("00123", rows.get(0).get("id"));
        assertNull(rows.get(0).get("a"));
        assertEquals("", rows.get(0).get("b"));
        assertEquals(ImportErrorCode.SHEETS, assertInvalidImport(file, new ImportOptionsMO(ImportFormat.XLSX, Map.of("Other", 1))).getCode());
        writeWorkbook(file, "<c r='C2'><f>1+1</f><v>2</v></c>");
        assertInvalidImport(file, options);
    }

    @Test
    public void workbookKeepsPlainStringsAndDecodesExcelEscapesOnce() throws Exception {
        Path file = folder.newFile().toPath();
        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.XLSX, Map.of());
        writeWorkbook(file, "<c r='B2' t='str'><v>_x005F_x0041_</v></c><c r='C2' t='inlineStr'><is><t>a_x000D_b</t></is></c>");
        XlsxUploadValidator.validate(file);
        assertEquals(Map.of("ResultSet", 0L), importReader().listSheets(file).getSheetRows());
        List<Map<String, Object>> rows = new ArrayList<>();
        importReader().scan(file, options, (row, line, values) -> rows.add(values));
        assertEquals("_x0041_", rows.get(0).get("a"));
        assertEquals("a\rb", rows.get(0).get("b"));
        writeWorkbook(file, "<c r='C2' t='str'><f>UPPER(A2)</f><v>00123</v></c>");
        assertInvalidImport(file, options);
        writeWorkbook(file, "<c r='C2' t='e'><v>#REF!</v></c>");
        assertInvalidImport(file, options);
        writeWorkbook(file, "<c r='A2'><v>1</v></c>");
        assertInvalidImport(file, options);
    }

    @Test
    public void workbookUploadRejectsUnsafeCoordinatesAndCachedSharedFormulas() throws Exception {
        Path file = folder.newFile().toPath();
        for (String cell : List.of("<c r='ZZZZ2'><v>1</v></c>", "<c r='B2' t='s'><f>A1</f><v>0</v></c>")) {
            writeWorkbook(file, cell);
            try {
                XlsxUploadValidator.validate(file);
                fail("Invalid workbook accepted");
            } catch (DataImportException expected) {
                assertEquals(ImportErrorCode.WORKBOOK, expected.getCode());
            }
        }
    }

    @Test
    public void workbookReadsDatesTimesPercentagesGapsAndComments() throws Exception {
        Path file = folder.newFile().toPath();
        writeWorkbook(file, "<c r='B2' s='1'><v>42.5</v></c>", true);
        XlsxUploadValidator.validate(file);
        assertEquals(Map.of("ResultSet", 0L, "Dates", 0L), importReader().listSheets(file).getSheetRows());

        ImportOptionsMO options = new ImportOptionsMO(ImportFormat.XLSX, Map.of("ResultSet", 1));
        List<Map<String, Object>> rows = new ArrayList<>();
        importReader().scan(file, options, (row, line, values) -> rows.add(values));
        assertEquals(new BigDecimal("42.5"), rows.get(0).get("a"));

        rows.clear();
        ImportOptionsMO dates = new ImportOptionsMO(ImportFormat.XLSX, Map.of("Dates", 1));
        importReader().scan(file, dates, (row, line, values) -> rows.add(values));
        assertEquals(LocalDate.of(2024, 1, 1), rows.get(0).get("id"));
        assertEquals(LocalTime.NOON, rows.get(1).get("id"));
        assertEquals(new BigDecimal("0.125"), rows.get(2).get("id"));
        assertEquals(new BigDecimal("12345678901234567890.123"), rows.get(3).get("id"));
        assertEquals(4, rows.size());
    }

    private void writeWorkbook(Path path, String cell) throws Exception {
        writeWorkbook(path, cell, false);
    }

    private void writeWorkbook(Path path, String cell, boolean withStyles) throws Exception {
        Map<String, String> entries = new LinkedHashMap<>();
        String contentTypes = """
                <Types>
                    <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                    <Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/>
                </Types>
                """;

        String sheets = "<sheet name='ResultSet' r:id='s1'/>";
        String relationships = "<Relationship Id='s1' Target='worksheets/sheet1.xml'/>";
        if (withStyles) {
            String styles = "<Override PartName='/xl/styles.xml' ContentType='application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml'/>";
            contentTypes = contentTypes.replace("</Types>", styles + "</Types>");
            sheets += "<sheet name='Dates' r:id='s2'/>";
            relationships += "<Relationship Id='s2' Target='worksheets/sheet2.xml'/>";
            String formats = "<styleSheet><cellXfs><xf numFmtId='0'/><xf numFmtId='0'/><xf numFmtId='14'/><xf numFmtId='20'/><xf numFmtId='10'/></cellXfs></styleSheet>";
            entries.put("xl/styles.xml", formats);

            entries.put("xl/worksheets/sheet2.xml", "<worksheet><sheetData><row r='1'><c r='A1' t='s'><v>0</v></c></row>"
                                                    + "<row r='2'><c r='A2' s='2'><v>45292</v></c></row><row r='3'></row>" + "<row r='5'><c r='A5' s='3'><v>0.5</v></c></row>"
                                                    + "<row r='6'><c r='A6' s='4'><v>0.125</v></c></row>"
                                                    + "<row r='7'><c r='A7'><v>12345678901234567890.123</v></c></row></sheetData></worksheet>");

            entries.put("xl/comments1.xml", "<comments/>");
        }

        entries.put("[Content_Types].xml", contentTypes);
        String workbook = "<workbook xmlns:r='http://schemas.openxmlformats.org/officeDocument/2006/relationships'><sheets>" + sheets + "</sheets></workbook>";
        entries.put("xl/workbook.xml", workbook);
        entries.put("xl/_rels/workbook.xml.rels", "<Relationships>" + relationships + "</Relationships>");
        entries.put("xl/sharedStrings.xml", "<sst><si><t>id</t></si></sst>");
        entries.put("xl/worksheets/sheet1.xml", "<worksheet><sheetData><row r='1'><c r='A1' t='s'><v>0</v></c>"
                                                + "<c r='B1' t='inlineStr'><is><t>a</t></is></c><c r='C1' t='inlineStr'><is><t>b</t></is></c></row>"
                                                + "<row r='2' hidden='1'><c r='A2' t='inlineStr'><is><t>00123</t></is></c>" + cell + "</row></sheetData></worksheet>");

        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(path))) {
            for (var entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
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
                assertEquals(sql.length - statement.length, SqlFilePreviewReader.readCompleteLines(cache, 2, 1).content().length());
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
                long task = service.addAsEditing("user", Files.write(exec.resolve("package.tmp"), data), "job.zip", SysAttachmentType.SQL_FILE_TASK).getId();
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
