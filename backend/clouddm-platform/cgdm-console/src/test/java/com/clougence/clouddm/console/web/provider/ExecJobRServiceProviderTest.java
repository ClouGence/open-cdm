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

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.console.autoexec.AutoExecTaskPackageInfo;
import com.clougence.clouddm.api.console.autoexec.DdlExecType;
import com.clougence.clouddm.api.console.autoexec.ErrorStrategy;
import com.clougence.clouddm.api.console.autoexec.ExportStorageType;
import com.clougence.clouddm.api.console.rollback.RollbackArtifactDTO;
import com.clougence.clouddm.api.console.rollback.RollbackCaptureDTO;
import com.clougence.clouddm.api.console.rollback.RollbackCheckpoint;
import com.clougence.clouddm.api.console.rollback.RollbackOutcomeDTO;
import com.clougence.clouddm.api.sidecar.autoexec.*;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.comm.model.RSocketSendDTO;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;
import com.clougence.clouddm.console.web.component.approval.ApprovalStateService;
import com.clougence.clouddm.console.web.component.approval.CustomApprovalService;
import com.clougence.clouddm.console.web.component.cluster.ConsoleClusterService;
import com.clougence.clouddm.console.web.component.config.ConsoleConfig;
import com.clougence.clouddm.console.web.component.config.DataRollbackPluginConfigService;
import com.clougence.clouddm.console.web.component.config.RootUserConfig.Fields;
import com.clougence.clouddm.console.web.component.dsconfig.DmDsConfigService;
import com.clougence.clouddm.console.web.component.execute.AutoExecService;
import com.clougence.clouddm.console.web.component.execute.asyntask.*;
import com.clougence.clouddm.console.web.component.execute.control.ConsoleTaskRouter;
import com.clougence.clouddm.console.web.component.execute.impl.AutoExecScheduleService;
import com.clougence.clouddm.console.web.component.execute.impl.AutoExecServiceImpl;
import com.clougence.clouddm.console.web.component.execute.model.AutoExecCreateMO;
import com.clougence.clouddm.console.web.component.execute.model.ConsoleTaskControlAction;
import com.clougence.clouddm.console.web.component.execute.rollback.DataRollbackConsoleService;
import com.clougence.clouddm.console.web.component.execute.rollback.RollbackBackupService;
import com.clougence.clouddm.console.web.component.execute.rollback.impl.DataRollbackConsoleServiceImpl;
import com.clougence.clouddm.console.web.component.execute.rollback.impl.RollbackBackupServiceImpl;
import com.clougence.clouddm.console.web.component.file.ConsoleFileStore;
import com.clougence.clouddm.console.web.global.events.DmGlobalEventBus;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.model.fo.ticket.DmListRollbackBackupFO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmAutoExecExportFileVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmAutoExecJobVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmAutoExecProgressVO;
import com.clougence.clouddm.console.web.service.asyntask.AsyncTaskServiceServiceImpl;
import com.clougence.clouddm.console.web.service.cluster.WorkerServiceImpl;
import com.clougence.clouddm.console.web.service.faker.FakerService;
import com.clougence.clouddm.console.web.service.faker.asyntask.FakerAsyncTask;
import com.clougence.clouddm.platform.dal.access.*;
import com.clougence.clouddm.platform.dal.mapper.approval.DmApprovalMapper;
import com.clougence.clouddm.platform.dal.mapper.execution.*;
import com.clougence.clouddm.platform.dal.mapper.monitor.DmMonBizLogMapper;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysUserConfMapper;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysWorkerMapper;
import com.clougence.clouddm.platform.dal.model.approval.ApprovalStatus;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.execution.*;
import com.clougence.clouddm.platform.dal.model.monitor.DmMonBizLogDO;
import com.clougence.clouddm.platform.dal.model.monitor.LogDependBizType;
import com.clougence.clouddm.platform.dal.model.monitor.Loglevel;
import com.clougence.clouddm.platform.dal.model.system.DmSysAttachmentDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysUserConfDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysWorkerDO;
import com.clougence.clouddm.sdk.model.faker.FakerRunStatus;
import com.clougence.clouddm.sdk.model.faker.FakerStatusDTO;
import com.clougence.clouddm.sdk.rollback.DataRollbackSpi;
import com.clougence.clouddm.sdk.rollback.RollbackPolicyConfig;
import com.clougence.utils.JsonUtils;
import com.clougence.utils.ThreadUtils;
import com.clougence.utils.future.CgFutureObj;

public class ExecJobRServiceProviderTest {

    private DmExecAutoJobMapper          jobMapper;

    private DmExecRollbackBackupMapper   captureBackups;

    private DataRollbackConsoleService   captureService;

    private DmExecAutoTaskMapper         taskMapper;

    private DmMonBizLogMapper            bizLogMapper;

    private ApprovalStateService         approvalStateService;

    private ExecJobRServiceProvider      provider;

    private DataRollbackRServiceProvider rollbackProvider;

    private AutoExecServiceImpl          dispatchService;

    private CustomApprovalService        customApprovalService;

    private DmApprovalMapper             approvalMapper;

    private PlatformTransactionManager   txManager;

    private DmApprovalDO                 ticket;

    @Before
    public void setUp() {
        ExecutionDal executionDal = mock(ExecutionDal.class);
        jobMapper = mock(DmExecAutoJobMapper.class);
        taskMapper = mock(DmExecAutoTaskMapper.class);
        when(executionDal.autoJobMapper()).thenReturn(jobMapper);
        when(executionDal.autoTaskMapper()).thenReturn(taskMapper);

        MonitorDal monitorDal = mock(MonitorDal.class);
        bizLogMapper = mock(DmMonBizLogMapper.class);
        when(monitorDal.bizLogMapper()).thenReturn(bizLogMapper);

        approvalStateService = mock(ApprovalStateService.class);

        DmExecAutoJobDO job = new DmExecAutoJobDO();
        job.setId(6L);
        job.setBizId("ticket-job");
        job.setDependOnBizId("approval-biz");
        job.setUid("executor");
        job.setStatus(AutoExecJobStatus.EXECUTING);
        job.setNormal(true);
        job.setLastReportTime(new Date());
        job.setScheduleTime(new Date());
        job.setConfig(new RsExecAutoJobConfigObj());
        when(jobMapper.selectById(6L)).thenReturn(job);
        when(jobMapper.queryById(6L)).thenReturn(job);
        when(jobMapper.queryByDependOnBizId("approval-biz")).thenReturn(job);
        when(jobMapper.queryByIdForUpdate(6L)).thenReturn(job);

        DmExecAutoTaskDO task = new DmExecAutoTaskDO();
        task.setId(9L);
        task.setAutoExecJobId(6L);
        task.setBizId("ticket-task");
        task.setExecOrder(1);
        task.setExecSql("select 1");
        task.setQueryId("task-query");
        task.setStatus(AutoExecTaskStatus.EXECUTING);
        task.setExecCount(0);
        when(taskMapper.queryByQueryId("task-query")).thenReturn(task);
        when(jobMapper.markJobFailedIfActive(6L)).thenReturn(1);
        when(jobMapper.finishJobIfActive(6L)).thenReturn(1);
        when(jobMapper.pauseJobIfActive(6L)).thenReturn(1);

        AutoExecService autoExec = mock(AutoExecService.class);
        provider = new ExecJobRServiceProvider();
        ReflectionTestUtils.setField(provider, "execDal", executionDal);
        ReflectionTestUtils.setField(provider, "monitorDal", monitorDal);
        ReflectionTestUtils.setField(provider, "approvalStateService", approvalStateService);
        ReflectionTestUtils.setField(provider, "autoExecService", autoExec);

        rollbackProvider = new DataRollbackRServiceProvider();
        ReflectionTestUtils.setField(rollbackProvider, "execDal", executionDal);
        ReflectionTestUtils.setField(rollbackProvider, "autoExecService", autoExec);

        ApprovalDal approvalDal = mock(ApprovalDal.class);
        approvalMapper = mock(DmApprovalMapper.class);
        when(approvalDal.approvalMapper()).thenReturn(approvalMapper);
        ticket = new DmApprovalDO();
        ticket.setId(11L);
        ticket.setTicketStatus(ApprovalStatus.WAIT_EXEC);
        when(approvalMapper.queryByBizId("approval-biz")).thenReturn(ticket);
        when(approvalMapper.selectByIdForUpdate(11L)).thenReturn(ticket);

        customApprovalService = mock(CustomApprovalService.class);
        when(customApprovalService.isCustomApproval(ticket)).thenReturn(true);
        txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());

        dispatchService = spy(new AutoExecServiceImpl());
        ReflectionTestUtils.setField(dispatchService, "cluster", mock(ConsoleClusterService.class));
        ReflectionTestUtils.setField(dispatchService, "execDal", executionDal);
        ReflectionTestUtils.setField(dispatchService, "monitorDal", monitorDal);
        ReflectionTestUtils.setField(dispatchService, "approvalDal", approvalDal);
        ReflectionTestUtils.setField(dispatchService, "customApprovalService", customApprovalService);
        ReflectionTestUtils.setField(dispatchService, "approvalStateService", approvalStateService);
        ReflectionTestUtils.setField(dispatchService, "txManager", txManager);
    }

    private void assertOperationRejected(Runnable operation) {
        try {
            operation.run();
            fail("Expected rollback operation to be refused");
        } catch (ErrorMessageException expected) {
            // A rejected operation must leave the job and tasks intact.
        }
    }

    @Test
    public void capturePollSkipsJobLookupWhenNoBackupsArePending() {
        configureCapturePoll();
        assertNull(dispatchService.pollRollbackCapture("assigned", List.of()));
        verify(jobMapper, never()).listCaptureCandidates(anyString(), any(), anyList());
    }

    @Test
    public void capturePollUsesEarliestDueRetryAcrossPagesAndRechecksUnderLock() {
        configureCapturePoll();
        List<Long> firstPage = new ArrayList<>();
        for (long id = 1; id <= 100; id++) {
            firstPage.add(id);
        }

        DmExecAutoJobDO later = captureJob(1L, 2000L);
        later.getConfig().getCapture().setAttempts(3);
        DmExecAutoJobDO earlier = captureJob(101L, 1000L);
        DmExecAutoJobDO sameTime = captureJob(102L, 1000L);
        List<Long> secondPage = List.of(101L, 102L);
        when(captureBackups.listPendingCaptureJobIds(any(Date.class), eq(0L), eq(100))).thenReturn(firstPage);
        when(captureBackups.listPendingCaptureJobIds(any(Date.class), eq(100L), eq(100))).thenReturn(secondPage);
        when(jobMapper.listCaptureCandidates(eq("assigned"), any(Date.class), eq(firstPage))).thenReturn(List.of(later));
        when(jobMapper.listCaptureCandidates(eq("assigned"), any(Date.class), eq(secondPage))).thenReturn(List.of(earlier, sameTime));

        DmExecAutoJobDO claimed = captureJob(101L, Long.MAX_VALUE);
        when(jobMapper.queryByIdForUpdate(101L)).thenReturn(claimed);
        assertNull(dispatchService.pollRollbackCapture("assigned", List.of()));
        verify(jobMapper).queryByIdForUpdate(101L);
        verify(jobMapper, never()).updateById(any(DmExecAutoJobDO.class));
    }

    @Test
    public void capturePreparationFailuresAreBoundedWithoutConsumingWorkerAttempts() {
        DmExecAutoJobDO job = captureJob(1L, 1L);
        RollbackCaptureState capture = job.getConfig().getCapture();
        capture.setStatus(BackupStatus.COMMITTED_PENDING);
        DmDsConfigService sources = configureCapturePoll(job);
        when(sources.fetchDsConfigFromExists(9L)).thenThrow(new IllegalStateException("Missing data source"));

        for (int i = 1; i <= 3; i++) {
            capture.setRetryAt(1L);
            assertNull(dispatchService.pollRollbackCapture("assigned", List.of()));
            assertEquals(i, capture.getPreparationFailures().intValue());
            assertEquals(0, capture.getAttempts());
            assertEquals(BackupStatus.CAPTURE_FAILED, capture.getStatus());
            assertNotNull(capture.getErrorMessage());
        }

        assertNull(capture.getRetryAt());
        assertNull(dispatchService.pollRollbackCapture("assigned", List.of()));
        verify(captureBackups).markCaptureFailed(1L);
        verify(sources, times(3)).fetchDsConfigFromExists(9L);
        verify(jobMapper, times(3)).updateById(any(DmExecAutoJobDO.class));
    }

    @Test
    public void runningJobDoesNotConsumeRetryOrBlockAnotherJob() {
        DmExecAutoJobDO running = captureJob(1L, 1L);
        DmExecAutoJobDO next = captureJob(2L, 2L);
        configureCapturePoll(running, next);
        RollbackCaptureDTO task = dispatchService.pollRollbackCapture("assigned", List.of(1L));
        assertEquals(next.getId(), task.getJobId());
        assertEquals(0, running.getConfig().getCapture().getAttempts());
        assertEquals(1, next.getConfig().getCapture().getAttempts());
        verify(jobMapper, never()).queryByIdForUpdate(1L);
    }

    @Test
    public void captureCanRecoverFromCheckpointReadFailure() {
        DmExecAutoJobDO job = captureJob(1L, 1L);
        configureCapturePoll(job);
        doThrow(new IllegalStateException("Missing checkpoint")).doReturn(CHECKPOINT).when(captureService).readCheckpoint(job);
        RollbackCaptureState capture = job.getConfig().getCapture();
        assertNull(dispatchService.pollRollbackCapture("assigned", List.of()));
        assertEquals(0, capture.getAttempts());
        assertNotNull(capture.getRetryAt());
        capture.setRetryAt(1L);
        RollbackCaptureDTO task = dispatchService.pollRollbackCapture("assigned", List.of());
        assertEquals(CHECKPOINT, task.getCheckpoint());
        assertEquals(1, capture.getAttempts());
        assertNull(capture.getPreparationFailures());
        assertEquals(BackupStatus.COMMITTED_PENDING, capture.getStatus());
        assertNull(capture.getErrorMessage());
        assertNotNull(capture.getRetryAt());
        verify(captureBackups, never()).markCaptureFailed(anyLong());
    }

    @Test
    public void lateFailureCannotEndANewerCaptureButLateSuccessStillApplies() {
        DmExecAutoJobDO job = captureJob(1L, 1L);
        configureCapturePoll(job);
        RollbackCaptureState capture = job.getConfig().getCapture();
        capture.setAttempts(1);
        RollbackCaptureDTO previous = dispatchService.pollRollbackCapture("assigned", List.of());
        capture.setRetryAt(1L);
        RollbackCaptureDTO current = dispatchService.pollRollbackCapture("assigned", List.of());
        assertEquals(previous.getAttachmentId(), current.getAttachmentId());
        assertEquals(Integer.valueOf(2), previous.getCaptureAttempt());
        assertEquals(Integer.valueOf(3), current.getCaptureAttempt());
        Long deadline = capture.getRetryAt();

        RollbackOutcomeDTO outcome = new RollbackOutcomeDTO();
        outcome.setCaptureAttempt(previous.getCaptureAttempt());
        outcome.setStatus("CAPTURE_FAILED");
        outcome.setErrorMessage("Previous failure");
        captureService.reportOutcome(job, outcome);
        assertEquals(BackupStatus.COMMITTED_PENDING, capture.getStatus());
        assertEquals(deadline, capture.getRetryAt());
        assertNull(capture.getErrorMessage());
        verify(captureBackups, never()).markCaptureFailed(anyLong());

        when(captureBackups.deletePending(job.getId())).thenReturn(1);
        outcome.setStatus("COMMITTED");
        outcome.setErrorMessage(null);
        captureService.reportOutcome(job, outcome);
        assertEquals(BackupStatus.NO_CHANGES, capture.getStatus());
    }

    @Test
    public void finalWorkerFailureStopsPollingAndRetainsTheCheckpointForLateSuccess() {
        DmExecAutoJobDO job = captureJob(1L, 1L);
        configureCapturePoll(job);
        RollbackCaptureState capture = job.getConfig().getCapture();
        capture.setAttempts(2);
        capture.setErrorMessage("Previous failure");
        assertNotNull(dispatchService.pollRollbackCapture("assigned", List.of()));
        assertEquals(BackupStatus.COMMITTED_PENDING, capture.getStatus());
        assertNull(capture.getErrorMessage());
        verify(captureBackups, never()).markCaptureFailed(anyLong());

        RollbackOutcomeDTO outcome = new RollbackOutcomeDTO();
        outcome.setStatus("CAPTURE_FAILED");
        outcome.setCaptureAttempt(3);
        outcome.setErrorMessage("Final failure");
        captureService.reportOutcome(job, outcome);
        captureService.reportOutcome(job, outcome);
        assertFalse(capture.retryScheduled(new Date()));
        assertNull(capture.getRetryAt());
        assertEquals("Final failure", capture.getErrorMessage());
        verify(captureBackups).markCaptureFailed(job.getId());
        verify(captureBackups, never()).deletePending(anyLong());

        when(captureBackups.deletePending(job.getId())).thenReturn(1);
        outcome.setStatus("COMMITTED");
        outcome.setErrorMessage(null);
        captureService.reportOutcome(job, outcome);
        assertEquals(BackupStatus.NO_CHANGES, capture.getStatus());
        assertNull(capture.getErrorMessage());
    }

    @Test
    public void backupSupportUsesTheTicketSourceEvenBeforeTheFirstBackup() {
        configureCapturePoll();
        ticket.setPrimaryUid("owner");
        ticket.setBindDsId(9L);
        DataRollbackPluginConfigService config = mock(DataRollbackPluginConfigService.class);
        ReflectionTestUtils.setField(captureService, "configService", config);
        DataSourceDal sources = mock(DataSourceDal.class, RETURNS_DEEP_STUBS);
        ReflectionTestUtils.setField(captureService, "dataSourceDal", sources);
        DataRollbackSpi plugin = mock(DataRollbackSpi.class);
        doReturn(plugin).when(captureService).requirePlugin();
        when(plugin.supports(DataSourceType.MySQL)).thenReturn(true);

        assertFalse(captureService.queryBackupDetail(ticket).getSupported());
        verifyNoInteractions(sources, plugin);

        when(config.isPluginAvailable()).thenReturn(true);
        assertFalse(captureService.queryBackupDetail(ticket).getSupported());
        DmDsDO source = new DmDsDO();
        source.setDataSourceType(DataSourceType.MySQL);
        when(sources.dsMapper().queryDsIdentityById(9L)).thenReturn(source);
        assertTrue(captureService.queryBackupDetail(ticket).getSupported());

        DmExecRollbackBackupDO backup = new DmExecRollbackBackupDO();
        backup.setTicketId(11L);
        backup.setJobId(6L);
        when(approvalMapper.queryTicketInfoByIds(Set.of(11L))).thenReturn(List.of(ticket));
        DmExecAutoJobDO job = jobMapper.selectById(6L);
        when(jobMapper.queryJobInfoByIds(Set.of(6L))).thenReturn(List.of(job));
        when(captureBackups.queryLatestByTicketId(11L)).thenReturn(backup);
        for (BackupStatus status : List.of(BackupStatus.COMMITTED, BackupStatus.EXPIRED, BackupStatus.DELETED)) {
            backup.setStatus(status);
            var detail = captureService.queryBackupDetail(ticket);
            assertTrue(detail.getSupported());
            assertEquals(status, detail.getStatus());
            assertEquals(backup.getJobId(), detail.getJobId());
        }

        source.setDataSourceType(DataSourceType.PostgreSQL);
        assertFalse(captureService.queryBackupDetail(ticket).getSupported());
        verify(plugin).supports(DataSourceType.PostgreSQL);
    }

    @Test
    public void backupPageLoadsMetadataInBatchesAndChecksRollbackTicketOwnership() {
        configureCapturePoll();
        doReturn(mock(DataRollbackSpi.class)).when(captureService).requirePlugin();
        DataSourceDal sources = mock(DataSourceDal.class, RETURNS_DEEP_STUBS);
        SystemDal system = mock(SystemDal.class, RETURNS_DEEP_STUBS);
        ReflectionTestUtils.setField(captureService, "dataSourceDal", sources);
        ReflectionTestUtils.setField(captureService, "systemDal", system);
        ReflectionTestUtils.setField(captureService, "configService", mock(DataRollbackPluginConfigService.class));

        ticket.setPrimaryUid("owner");
        ticket.setTicketTitle("source");
        DmApprovalDO active = new DmApprovalDO();
        active.setId(12L);
        active.setPrimaryUid("owner");
        active.setBizId("active");
        active.setTicketStatus(ApprovalStatus.WAIT_EXEC);
        DmApprovalDO foreign = new DmApprovalDO();
        foreign.setId(13L);
        foreign.setPrimaryUid("other");
        foreign.setBizId("foreign");
        foreign.setTicketStatus(ApprovalStatus.FINISHED);
        when(approvalMapper.queryTicketInfoByIds(Set.of(11L, 12L, 13L))).thenReturn(List.of(foreign, ticket, active));

        DmExecAutoJobDO job = jobMapper.selectById(6L);
        job.setDataSourceId(9L);
        DmExecAutoJobDO second = new DmExecAutoJobDO();
        second.setId(7L);
        second.setDataSourceId(9L);
        when(jobMapper.queryJobInfoByIds(Set.of(6L, 7L))).thenReturn(List.of(second, job));
        DmDsDO source = new DmDsDO();
        source.setId(9L);
        source.setInstanceDesc("source-db");
        when(sources.dsMapper().queryDsInfoByOwnerAndIds("owner", Set.of(9L))).thenReturn(List.of(source));
        DmSysAttachmentDO file = new DmSysAttachmentDO();
        file.setId(16L);
        file.setFileSize(100L);
        DmSysAttachmentDO secondFile = new DmSysAttachmentDO();
        secondFile.setId(17L);
        secondFile.setFileSize(200L);
        when(system.attachmentMapper().queryRollbackFilesByIds(Set.of(16L, 17L))).thenReturn(List.of(secondFile, file));

        Page<DmExecRollbackBackupDO> page = new Page<>(1, 2, 7);
        page.setRecords(new ArrayList<>());
        for (long id : List.of(6L, 7L)) {
            DmExecRollbackBackupDO backup = new DmExecRollbackBackupDO();
            backup.setStatus(BackupStatus.COMMITTED);
            backup.setTicketId(11L);
            backup.setJobId(id);
            backup.setRollbackTicketId(id + 6);
            backup.setAttachmentId(id + 10);
            page.getRecords().add(backup);
        }

        ticket.setBizId("T11");
        when(approvalMapper.listBackupTickets("owner", "member", null)).thenReturn(List.of(ticket));
        when(jobMapper.listIdsByTicketBizIds(List.of("T11"), List.of())).thenReturn(List.of(6L, 7L));
        when(captureBackups.listBackups(any(), eq(Set.of(11L)), eq(Set.of(6L, 7L)))).thenReturn(page);
        var result = captureService.listBackups("owner", "member", new DmListRollbackBackupFO());
        assertEquals(7L, result.getTotal());
        assertEquals(2, result.getRecords().size());
        var first = result.getRecords().get(0);
        assertEquals("source", first.getTicketTitle());
        assertEquals("source-db", first.getDataSourceName());
        assertEquals(Long.valueOf(100L), first.getFileSize());
        assertEquals("active", first.getRollbackTicketBizId());
        assertFalse(first.isCanDelete());
        assertEquals(Long.valueOf(200L), result.getRecords().get(1).getFileSize());
        assertNull(result.getRecords().get(1).getRollbackTicketBizId());
        assertFalse(result.getRecords().get(1).isCanDelete());
        verify(approvalMapper).queryTicketInfoByIds(any());
        verify(jobMapper).queryJobInfoByIds(any());
        verify(sources.dsMapper()).queryDsInfoByOwnerAndIds(eq("owner"), any());
        verify(system.attachmentMapper()).queryRollbackFilesByIds(any());
    }

    @Test
    public void backupSearchScopesDataSourceMatchesToVisibleJobsBeforePaging() {
        configureCapturePoll();
        doReturn(mock(DataRollbackSpi.class)).when(captureService).requirePlugin();
        DataSourceDal sources = mock(DataSourceDal.class, RETURNS_DEEP_STUBS);
        ReflectionTestUtils.setField(captureService, "dataSourceDal", sources);
        when(sources.dsMapper().listIdsByName("owner", "db")).thenReturn(List.of(9L));
        DmListRollbackBackupFO query = new DmListRollbackBackupFO();
        query.setKeyword("db");

        var page = captureService.listBackups("owner", "owner", query);
        assertEquals(0L, page.getTotal());
        assertTrue(page.getRecords().isEmpty());
        verify(approvalMapper).listBackupTickets("owner", null, "db");
        verifyNoInteractions(captureBackups);

        ticket.setBizId("T11");
        when(approvalMapper.listBackupTickets("owner", null, null)).thenReturn(List.of(ticket));
        when(jobMapper.listIdsByTicketBizIds(List.of("T11"), List.of(9L))).thenReturn(List.of(7L));
        when(captureBackups.listBackups(any(), eq(Set.of(11L)), eq(Set.of(7L)))).thenReturn(new Page<>(2, 1, 1));
        var matching = captureService.listBackups("owner", "owner", query);
        assertEquals(1L, matching.getTotal());
        assertTrue(matching.getRecords().isEmpty());
    }

    @Test
    public void detailUsesTheLatestBackupJobWhileCaptureIsPendingOrFailed() {
        DmExecAutoJobDO job = captureJob(7L, Long.MAX_VALUE);
        configureCapturePoll(job);
        DataRollbackPluginConfigService config = mock(DataRollbackPluginConfigService.class);
        when(config.isPluginAvailable()).thenReturn(true);
        ReflectionTestUtils.setField(captureService, "configService", config);
        ticket.setPrimaryUid("owner");
        ticket.setBizId("approval-biz");
        DmExecRollbackBackupDO latest = new DmExecRollbackBackupDO();
        latest.setId(99L);
        latest.setTicketId(ticket.getId());
        latest.setJobId(job.getId());
        latest.setStatus(BackupStatus.PREPARING);
        when(captureBackups.queryLatestByTicketId(ticket.getId())).thenReturn(latest);
        when(jobMapper.queryById(7L)).thenReturn(job);

        RollbackCaptureState capture = job.getConfig().getCapture();
        capture.setStatus(BackupStatus.COMMITTED_PENDING);
        var pending = captureService.queryBackupDetail(ticket);
        assertEquals(Long.valueOf(99L), pending.getId());
        assertEquals(job.getId(), pending.getJobId());
        assertEquals(BackupStatus.COMMITTED_PENDING, pending.getStatus());
        assertFalse(pending.getCanDownload());
        assertFalse(pending.getCanCreateRollbackTicket());
        capture.setExpiresAt(1L);
        assertEquals(BackupStatus.EXPIRED, captureService.queryBackupDetail(ticket).getStatus());

        latest.setStatus(BackupStatus.CAPTURE_FAILED);
        capture.setStatus(BackupStatus.CAPTURE_FAILED);
        capture.setExpiresAt(Long.MAX_VALUE);
        capture.setAttempts(3);
        capture.setErrorMessage("Capture failed");
        var failed = captureService.queryBackupDetail(ticket);
        assertEquals(Long.valueOf(99L), failed.getId());
        assertEquals(BackupStatus.CAPTURE_FAILED, failed.getStatus());
        assertEquals(capture.getErrorMessage(), failed.getErrorMessage());
        assertEquals(Boolean.FALSE, failed.getCaptureRetryScheduled());
        verify(jobMapper, never()).queryByDependOnBizId(ticket.getBizId());
        verify(jobMapper, never()).queryJobInfoByIds(any());
    }

    @Test
    public void listBackupsExposesLiveCaptureErrorForPendingRows() {
        DmExecAutoJobDO job = captureJob(7L, Long.MAX_VALUE);
        job.setBizId("job-7");
        job.setDataSourceId(9L);
        job.getConfig().getCapture().setStatus(BackupStatus.CAPTURE_FAILED);
        job.getConfig().getCapture().setErrorMessage("Missing generate method");
        configureCapturePoll(job);
        doReturn(mock(DataRollbackSpi.class)).when(captureService).requirePlugin();
        DataRollbackPluginConfigService config = mock(DataRollbackPluginConfigService.class);
        ReflectionTestUtils.setField(captureService, "configService", config);
        DataSourceDal sources = mock(DataSourceDal.class, RETURNS_DEEP_STUBS);
        ReflectionTestUtils.setField(captureService, "dataSourceDal", sources);
        DmDsDO sourceDs = new DmDsDO();
        sourceDs.setId(9L);
        sourceDs.setInstanceDesc("source-db");
        when(sources.dsMapper().queryDsInfoByOwnerAndIds(eq("owner"), any())).thenReturn(List.of(sourceDs));

        ticket.setBizId("T11");
        ticket.setPrimaryUid("owner");
        ticket.setOwnerUid("owner");
        ticket.setTicketTitle("source");
        when(approvalMapper.listBackupTickets("owner", null, null)).thenReturn(List.of(ticket));
        when(approvalMapper.queryTicketInfoByIds(any())).thenReturn(List.of(ticket));
        when(jobMapper.listIdsByTicketBizIds(List.of("T11"), List.of())).thenReturn(List.of(7L));
        when(jobMapper.queryJobInfoByIds(any())).thenReturn(List.of(job));

        DmExecRollbackBackupDO backup = new DmExecRollbackBackupDO();
        backup.setId(42L);
        backup.setTicketId(ticket.getId());
        backup.setJobId(7L);
        backup.setStatus(BackupStatus.PREPARING);
        backup.setExpireTime(new Date(System.currentTimeMillis() + 3600_000L));
        Page<DmExecRollbackBackupDO> page = new Page<>(1, 20, 1);
        page.setRecords(List.of(backup));
        when(captureBackups.listBackups(any(), eq(Set.of(ticket.getId())), eq(Set.of(7L)))).thenReturn(page);

        var result = captureService.listBackups("owner", "owner", new DmListRollbackBackupFO());
        assertEquals(1, result.getRecords().size());
        assertEquals(BackupStatus.CAPTURE_FAILED, result.getRecords().get(0).getStatus());
        assertEquals("Missing generate method", result.getRecords().get(0).getErrorMessage());
        assertTrue(result.getRecords().get(0).isCanRetry());
    }

    @Test
    public void retryCaptureReopensExhaustedFailureAndSchedulesImmediatePoll() {
        DmExecAutoJobDO job = captureJob(7L, Long.MAX_VALUE);
        job.setBizId("job-7");
        RollbackCaptureState capture = job.getConfig().getCapture();
        capture.setStatus(BackupStatus.CAPTURE_FAILED);
        capture.setAttempts(3);
        capture.setErrorMessage("old plugin error");
        capture.setRetryAt(null);
        assertTrue(capture.retriesExhausted());
        configureCapturePoll(job);
        doReturn(mock(DataRollbackSpi.class)).when(captureService).requirePlugin();
        MonitorDal monitor = mock(MonitorDal.class, RETURNS_DEEP_STUBS);
        ReflectionTestUtils.setField(captureService, "monitorDal", monitor);

        DmExecRollbackBackupDO backup = new DmExecRollbackBackupDO();
        backup.setId(42L);
        backup.setTicketId(ticket.getId());
        backup.setJobId(7L);
        backup.setStatus(BackupStatus.CAPTURE_FAILED);
        backup.setCheckpoint(CHECKPOINT);
        backup.setExpireTime(new Date(System.currentTimeMillis() + 3600_000L));
        when(captureBackups.queryById(42L)).thenReturn(backup);
        when(captureBackups.queryByJobIdForUpdate(7L)).thenReturn(backup);
        when(captureBackups.reopenForCapture(42L)).thenReturn(1);
        when(jobMapper.queryByIdForUpdate(7L)).thenReturn(job);
        when(jobMapper.updateById(any(DmExecAutoJobDO.class))).thenReturn(1);

        try (MockedStatic<DmI18nUtils> i18n = mockStatic(DmI18nUtils.class)) {
            i18n.when(() -> DmI18nUtils.getMessage(any(I18nDmMsgKeys.class), any(), any())).thenReturn("retried");
            captureService.retryCapture(ticket.getId(), 42L, "owner");
        }

        verify(captureBackups).reopenForCapture(42L);
        assertEquals(BackupStatus.COMMITTED_PENDING, capture.getStatus());
        assertNull(capture.getErrorMessage());
        assertEquals(3, capture.getAttempts());
        assertEquals(Integer.valueOf(4), capture.getMaxAttempts());
        assertFalse(capture.retriesExhausted());
        assertTrue(capture.retryDue(new Date(System.currentTimeMillis() + 1000L)));
    }

    @Test
    public void detailDistinguishesScheduledAndExhaustedCaptureFailures() {
        DmExecAutoJobDO job = captureJob(1L, Long.MAX_VALUE);
        configureCapturePoll(job);
        DataRollbackPluginConfigService config = mock(DataRollbackPluginConfigService.class);
        when(config.isPluginAvailable()).thenReturn(true);
        ReflectionTestUtils.setField(captureService, "configService", config);
        ticket.setPrimaryUid("owner");
        ticket.setBizId("approval-biz");
        when(jobMapper.queryByDependOnBizId("approval-biz")).thenReturn(job);
        assertEquals(Boolean.TRUE, captureService.queryBackupDetail(ticket).getCaptureRetryScheduled());

        RollbackCaptureState capture = job.getConfig().getCapture();
        capture.setAttempts(3);
        assertEquals(Boolean.FALSE, captureService.queryBackupDetail(ticket).getCaptureRetryScheduled());
        capture.setAttempts(0);
        capture.setExpiresAt(1L);
        assertEquals(Boolean.FALSE, captureService.queryBackupDetail(ticket).getCaptureRetryScheduled());
    }

    @Test
    public void lostFinalCaptureReportDoesNotLeaveJobPending() {
        DmExecAutoJobDO job = captureJob(1L, 1L);
        RollbackCaptureState capture = job.getConfig().getCapture();
        capture.setStatus(BackupStatus.COMMITTED_PENDING);
        capture.setAttempts(3);
        DmDsConfigService sources = configureCapturePoll(job);
        assertNull(dispatchService.pollRollbackCapture("assigned", List.of()));
        assertEquals(BackupStatus.CAPTURE_FAILED, capture.getStatus());
        assertNotNull(capture.getErrorMessage());
        assertNull(capture.getRetryAt());
        verify(jobMapper).updateById(any(DmExecAutoJobDO.class));
        verify(captureBackups).markCaptureFailed(1L);
        verifyNoInteractions(sources);
    }

    private DmDsConfigService configureCapturePoll(DmExecAutoJobDO... jobs) {
        DmDsConfigService sources = mock(DmDsConfigService.class);
        ReflectionTestUtils.setField(dispatchService, "configService", sources);
        when(sources.fetchDsConfigFromExists(9L)).thenReturn(new DataSourceConfig());
        ExecutionDal dal = (ExecutionDal) ReflectionTestUtils.getField(dispatchService, "execDal");
        captureBackups = mock(DmExecRollbackBackupMapper.class);
        when(dal.rollbackBackupMapper()).thenReturn(captureBackups);
        captureService = spy(new DataRollbackConsoleServiceImpl());
        ReflectionTestUtils.setField(captureService, "executionDal", dal);
        ApprovalDal approval = (ApprovalDal) ReflectionTestUtils.getField(dispatchService, "approvalDal");
        ReflectionTestUtils.setField(captureService, "approvalDal", approval);
        ReflectionTestUtils.setField(dispatchService, "dataRollbackConsoleService", captureService);
        doReturn(CHECKPOINT).when(captureService).readCheckpoint(any());
        List<Long> jobIds = new ArrayList<>();
        for (DmExecAutoJobDO job : jobs) {
            jobIds.add(job.getId());
            when(jobMapper.queryByIdForUpdate(job.getId())).thenReturn(job);
        }

        when(captureBackups.listPendingCaptureJobIds(any(Date.class), eq(0L), eq(100))).thenReturn(jobIds);
        when(jobMapper.listCaptureCandidates(eq("assigned"), any(Date.class), eq(jobIds))).thenReturn(List.of(jobs));
        when(jobMapper.updateById(any(DmExecAutoJobDO.class))).thenReturn(1);
        return sources;
    }

    private DmExecAutoJobDO captureJob(long id, long retryAt) {
        RollbackCaptureState capture = new RollbackCaptureState();
        capture.setStatus(BackupStatus.CAPTURE_FAILED);
        capture.setExpiresAt(Long.MAX_VALUE);
        capture.setRetryAt(retryAt);

        RsExecAutoJobConfigObj config = new RsExecAutoJobConfigObj();
        config.setEnableRollbackBackup(true);
        config.setCapture(capture);
        config.setRollbackAttemptId(42L);
        config.setRollbackPolicy(new RollbackPolicyConfig(3, 24));

        DmExecAutoJobDO job = new DmExecAutoJobDO();
        job.setDataSourceId(9L);
        job.setId(id);
        job.setConfig(config);
        job.setWorkerSeqNumber("assigned");
        job.setStatus(AutoExecJobStatus.FINISH);
        return job;
    }

    @Test
    public void rollbackPolicyUsesOneConfigReadPerJob() {
        SystemDal dal = mock(SystemDal.class);
        DmSysUserConfMapper mapper = mock(DmSysUserConfMapper.class);
        when(dal.userConfMapper()).thenReturn(mapper);
        DataRollbackPluginConfigService config = spy(new DataRollbackPluginConfigService());
        doReturn(true).when(config).isPluginAvailable();
        ReflectionTestUtils.setField(config, "systemDal", dal);
        DataRollbackConsoleService service = new DataRollbackConsoleServiceImpl();
        ReflectionTestUtils.setField(service, "configService", config);

        DmSysUserConfDO enabled = new DmSysUserConfDO();
        enabled.setConfigName(Fields.dataRollbackEnabled);
        enabled.setConfigValue("true");

        DmSysUserConfDO ttl = new DmSysUserConfDO();
        ttl.setConfigName(Fields.dataRollbackTtlHours);
        ttl.setConfigValue("36");

        when(mapper.listByUidAndConfigNames(eq("owner"), anyList())).thenReturn(List.of(enabled, ttl));
        RollbackPolicyConfig policy = service.requireEnabledPolicy("owner");
        assertEquals(36, policy.getTtlHours());
        assertEquals(RollbackPolicyConfig.DEFAULT_MAX_PAYLOAD_MB, policy.getMaxPayloadMb());
        verify(mapper).listByUidAndConfigNames(eq("owner"), anyList());

        enabled.setConfigValue("false");
        try {
            service.requireEnabledPolicy("owner");
            fail("Accepted a disabled backup policy");
        } catch (ErrorMessageException expected) {
            assertTrue(expected.getMessage().contains("disabled"));
        }

        enabled.setConfigValue("true");
        DmSysUserConfDO payload = new DmSysUserConfDO();
        payload.setConfigName(Fields.dataRollbackMaxPayloadMb);
        payload.setConfigValue("2049");
        ttl.setConfigValue("8761");
        when(mapper.listByUidAndConfigNames(eq("owner"), anyList())).thenReturn(List.of(enabled, payload, ttl));
        RollbackPolicyConfig fallback = service.requireEnabledPolicy("owner");
        assertEquals(RollbackPolicyConfig.DEFAULT_MAX_PAYLOAD_MB, fallback.getMaxPayloadMb());
        assertEquals(RollbackPolicyConfig.DEFAULT_TTL_HOURS, fallback.getTtlHours());

        payload.setConfigValue("2048");
        ttl.setConfigValue("8760");
        RollbackPolicyConfig upperBound = service.requireEnabledPolicy("owner");
        assertEquals(2048, upperBound.getMaxPayloadMb());
        assertEquals(8760, upperBound.getTtlHours());
    }

    @Test
    public void replayCommitRequiresCurrentPackageAndBlocksRetryAfterLostReply() {
        WorkerIdentity worker = mock(WorkerIdentity.class);
        when(worker.getWorkerSeqNumber()).thenReturn("assigned");
        ExecJobRServiceProvider service = spy(provider);
        DataRollbackRServiceProvider rollback = spy(rollbackProvider);
        doReturn(true).when(service).checkAccessKey(worker);
        doReturn(true).when(rollback).checkAccessKey(worker);
        DmExecAutoJobDO job = jobMapper.queryById(6L);
        job.setWorkerSeqNumber("assigned");
        job.getConfig().setRollbackReplay(true);
        job.getConfig().setRollbackAttemptId(42L);
        when(jobMapper.updateById(any(DmExecAutoJobDO.class))).thenReturn(1);

        assertFalse(rollback.prepareCommit(worker, 6L, 41L, null));
        service.reportMessage(worker, List.of(AutoExecMessageDTO.jobFinishMessage(6L, 41L)));
        verify(jobMapper, never()).finishJobIfActive(6L);
        assertTrue(rollback.prepareCommit(worker, 6L, 42L, null));
        verifyConfigUpdates(job, 1);
        assertFalse(rollback.prepareCommit(worker, 6L, 42L, null));

        job.setStatus(AutoExecJobStatus.FAILED);
        assertOperationRejected(() -> dispatchService.retryJob("approval-biz"));
        verify(jobMapper, never()).retryJob(anyLong());
        verify(taskMapper, never()).retryTask(anyLong());
    }

    @Test
    public void onlyCurrentRollbackAttemptCanReportOutcomes() {
        DataRollbackConsoleService rollback = mock(DataRollbackConsoleService.class);
        ReflectionTestUtils.setField(rollbackProvider, "dataRollbackConsoleService", rollback);
        WorkerIdentity worker = mock(WorkerIdentity.class);
        when(worker.getWorkerSeqNumber()).thenReturn("assigned");
        DataRollbackRServiceProvider service = spy(rollbackProvider);
        doReturn(true).when(service).checkAccessKey(worker);
        DmExecAutoJobDO job = jobMapper.queryById(6L);
        job.setWorkerSeqNumber("assigned");
        job.getConfig().setEnableRollbackBackup(true);
        job.getConfig().setRollbackAttemptId(42L);
        assertFalse(service.prepareCommit(worker, 6L, 42L, null));
        assertFalse(service.prepareCommit(worker, 6L, 42L, ""));

        RollbackOutcomeDTO outcome = new RollbackOutcomeDTO();
        outcome.setJobId(6L);
        outcome.setStatus("COMMITTED");
        outcome.setAttachmentId(41L);
        service.reportOutcome(worker, outcome);
        verifyNoInteractions(rollback);
        outcome.setAttachmentId(42L);
        service.reportOutcome(worker, outcome);
        verify(rollback).reportOutcome(job, outcome);
    }

    private void verifyConfigUpdates(DmExecAutoJobDO job, int count) {
        ArgumentCaptor<DmExecAutoJobDO> updates = ArgumentCaptor.forClass(DmExecAutoJobDO.class);
        verify(jobMapper, times(count)).updateById(updates.capture());
        for (DmExecAutoJobDO update : updates.getAllValues()) {
            assertEquals(job.getId(), update.getId());
            assertSame(job.getConfig(), update.getConfig());
            assertNull(update.getStatus());
            assertNull(update.getWorkerSeqNumber());
            assertNull(update.getBizId());
        }
    }

    private DmExecAutoJobDO configureRollbackCapture(DataRollbackConsoleService rollback, ConsoleFileStore files, DmExecRollbackBackupMapper backups) {
        ExecutionDal dal = (ExecutionDal) ReflectionTestUtils.getField(provider, "execDal");
        when(dal.rollbackBackupMapper()).thenReturn(backups);
        when(jobMapper.updateById(any(DmExecAutoJobDO.class))).thenReturn(1);
        ApprovalDal approval = (ApprovalDal) ReflectionTestUtils.getField(dispatchService, "approvalDal");
        ReflectionTestUtils.setField(rollback, "approvalDal", approval);
        ReflectionTestUtils.setField(rollback, "rollbackBackupService", new RollbackBackupServiceImpl(dal, approval, files));
        ticket.setBizId("approval-biz");
        when(approvalMapper.queryByBizIdWithoutRawSql("approval-biz")).thenReturn(ticket);
        ReflectionTestUtils.setField(rollback, "executionDal", dal);
        ReflectionTestUtils.setField(rollback, "consoleFiles", files);
        ReflectionTestUtils.setField(provider, "dataRollbackConsoleService", rollback);
        ReflectionTestUtils.setField(rollbackProvider, "dataRollbackConsoleService", rollback);
        DmExecAutoJobDO job = jobMapper.queryById(6L);
        job.setWorkerSeqNumber("assigned");
        job.getConfig().setEnableRollbackBackup(true);
        job.getConfig().setRollbackPolicy(new RollbackPolicyConfig(37, 12));
        job.getConfig().setRollbackAttemptId(42L);
        RollbackCaptureState capture = new RollbackCaptureState();
        capture.setExpiresAt(System.currentTimeMillis() + TimeUnit.HOURS.toMillis(12));
        job.getConfig().setCapture(capture);
        return job;
    }

    @Test
    public void rollbackCommitPersistsCheckpointWithoutRetainingTaskPackage() {
        ConsoleFileStore files = mock(ConsoleFileStore.class);
        DmExecRollbackBackupMapper backups = mock(DmExecRollbackBackupMapper.class);
        DmExecAutoJobDO job = configureRollbackCapture(new DataRollbackConsoleServiceImpl(), files, backups);
        RollbackCaptureState capture = job.getConfig().getCapture();
        WorkerIdentity worker = mock(WorkerIdentity.class);
        when(worker.getWorkerSeqNumber()).thenReturn("assigned");
        ExecJobRServiceProvider service = spy(provider);
        DataRollbackRServiceProvider rollback = spy(rollbackProvider);
        doReturn(true).when(service).checkAccessKey(worker);
        doReturn(true).when(rollback).checkAccessKey(worker);

        String checkpoint = "{\"start\":720}";
        when(backups.insert(any(DmExecRollbackBackupDO.class))).thenReturn(1);
        assertFalse(rollback.prepareCommit(worker, 6L, 42L, null));
        assertFalse(rollback.prepareCommit(worker, 6L, 41L, checkpoint));
        capture.setStatus(BackupStatus.UNKNOWN);
        assertFalse(rollback.prepareCommit(worker, 6L, 42L, checkpoint));
        assertNull(job.getConfig().getRollbackCommitPending());
        verifyNoInteractions(files);
        capture.setStatus(BackupStatus.PREPARING);
        assertTrue(rollback.prepareCommit(worker, 6L, 42L, checkpoint));
        assertFalse(rollback.prepareCommit(worker, 6L, 42L, checkpoint));
        ArgumentCaptor<DmExecRollbackBackupDO> pending = ArgumentCaptor.forClass(DmExecRollbackBackupDO.class);
        verify(backups).insert(pending.capture());
        assertEquals(BackupStatus.PREPARING, pending.getValue().getStatus());
        assertEquals(checkpoint, pending.getValue().getCheckpoint());
        assertEquals(job.getId(), pending.getValue().getJobId());
        assertNull(pending.getValue().getAttachmentId());
        verifyNoInteractions(files);
        assertEquals(Boolean.TRUE, job.getConfig().getRollbackCommitPending());
        assertEquals(BackupStatus.COMMIT_PENDING, capture.getStatus());
        assertFalse(capture.canCapture(new Date()));

        RollbackOutcomeDTO outcome = new RollbackOutcomeDTO();
        outcome.setJobId(6L);
        outcome.setAttachmentId(42L);
        outcome.setStatus("CAPTURE_FAILED");
        outcome.setCaptureAttempt(0);
        outcome.setErrorMessage("end position unavailable");
        rollback.reportOutcome(worker, outcome);
        assertEquals(BackupStatus.CAPTURE_FAILED, capture.getStatus());
        assertEquals(outcome.getErrorMessage(), capture.getErrorMessage());
        assertTrue(capture.canCapture(new Date()));
        verifyConfigUpdates(job, 2);
        service.reportMessage(worker, List.of(AutoExecMessageDTO.jobFinishMessage(6L, 42L)));
        assertEquals(Boolean.FALSE, job.getConfig().getRollbackCommitPending());
        assertEquals(BackupStatus.CAPTURE_FAILED, capture.getStatus());
        AutoExecService exec = (AutoExecService) ReflectionTestUtils.getField(provider, "autoExecService");
        verify(exec).delete(42L);
        job.setStatus(AutoExecJobStatus.FINISH);
        try {
            service.readPackage(worker, 6L, 42L, 0, 256);
            fail("Finished jobs must not read the task package for recovery.");
        } catch (IllegalStateException expected) {
            verify(exec, never()).read(6L, 42L, 0, 256);
        }

        verify(backups, never()).publish(any());
    }

    @Test
    public void jobFinishConfirmsCaptureUnderLockWithoutPublishingBackup() {
        DmExecRollbackBackupMapper backups = mock(DmExecRollbackBackupMapper.class);
        DmExecAutoJobDO job = configureRollbackCapture(new DataRollbackConsoleServiceImpl(), mock(ConsoleFileStore.class), backups);
        job.getConfig().setRollbackCommitPending(true);
        RollbackCaptureState capture = job.getConfig().getCapture();
        capture.setStatus(BackupStatus.COMMIT_PENDING);

        ReflectionTestUtils.invokeMethod(provider, "jobFinish", AutoExecMessageDTO.jobFinishMessage(6L, 42L));

        var order = inOrder(jobMapper);
        order.verify(jobMapper).queryByIdForUpdate(6L);
        order.verify(jobMapper).finishJobIfActive(6L);
        ArgumentCaptor<DmExecAutoJobDO> confirmed = ArgumentCaptor.forClass(DmExecAutoJobDO.class);
        order.verify(jobMapper).updateById(confirmed.capture());
        assertEquals(job.getId(), confirmed.getValue().getId());
        assertNull(confirmed.getValue().getStatus());
        RsExecAutoJobConfigObj config = confirmed.getValue().getConfig();
        assertEquals(Boolean.FALSE, config.getRollbackCommitPending());
        assertEquals(BackupStatus.COMMITTED_PENDING, config.getCapture().getStatus());
        assertTrue(config.getCapture().canCapture(new Date()));
        verify(backups, never()).insert(any(DmExecRollbackBackupDO.class));
    }

    @Test
    public void captureReceiptCanOnlyAddTheEndPosition() {
        DmExecRollbackBackupMapper backups = mock(DmExecRollbackBackupMapper.class);
        DataRollbackConsoleService rollback = new DataRollbackConsoleServiceImpl();
        DmExecAutoJobDO job = configureRollbackCapture(rollback, mock(ConsoleFileStore.class), backups);
        RollbackCaptureState capture = job.getConfig().getCapture();
        capture.setStatus(BackupStatus.COMMIT_PENDING);
        job.getConfig().setRollbackCommitPending(true);

        RollbackCheckpoint checkpoint = new RollbackCheckpoint();
        checkpoint.setStatements(3);
        checkpoint.setAffectedRows(7L);
        checkpoint.setStart(Map.of("offset", Map.of("file", "log.000001", "position", 720)));
        String intent = JsonUtils.toJson(checkpoint);
        assertFalse(intent.contains("\"end\""));

        DmExecRollbackBackupDO pending = new DmExecRollbackBackupDO();
        pending.setStatus(BackupStatus.PREPARING);
        pending.setCheckpoint(intent);
        when(backups.queryByJobIdForUpdate(job.getId())).thenReturn(pending);

        RollbackOutcomeDTO outcome = new RollbackOutcomeDTO();
        outcome.setStatus("COMMITTED_PENDING");
        checkpoint.setEnd(Map.of("offset", Map.of("file", "log.000002", "position", 900)));
        String committed = JsonUtils.toJson(checkpoint);
        List<String> invalid = List.of( //
                intent, //
                committed + " {}", //
                committed.replace("720", "721"), //
                committed.replace("\"statements\":3", "\"statements\":4"), //
                committed.replace("\"affectedRows\":7", "\"affectedRows\":8"), //
                committed.replace("\"affectedRows\":7", "\"affectedRows\":\"7\""), //
                committed.replace("\"statements\":3", "\"statements\":3.5"), //
                committed.replace("\"statements\":3", "\"extra\":1,\"statements\":3") //
        );

        for (String receipt : invalid) {
            outcome.setCheckpoint(receipt);
            try {
                rollback.reportOutcome(job, outcome);
                fail("Accepted an invalid checkpoint receipt");
            } catch (IllegalArgumentException expected) {
                assertEquals(BackupStatus.COMMIT_PENDING, capture.getStatus());
            }
        }

        verify(backups, never()).updateCheckpoint(anyLong(), anyString());
        when(backups.updateCheckpoint(job.getId(), committed)).thenReturn(1);
        outcome.setCheckpoint(committed);
        rollback.reportOutcome(job, outcome);
        verify(backups).updateCheckpoint(job.getId(), committed);
        assertEquals(BackupStatus.COMMITTED_PENDING, capture.getStatus());
    }

    @Test
    public void rollbackUnknownAndNoChangesStayUnavailable() {
        ConsoleFileStore files = mock(ConsoleFileStore.class);
        DmExecRollbackBackupMapper backups = mock(DmExecRollbackBackupMapper.class);
        DataRollbackConsoleService rollback = new DataRollbackConsoleServiceImpl();
        DmExecAutoJobDO job = configureRollbackCapture(rollback, files, backups);
        RollbackCaptureState capture = job.getConfig().getCapture();
        capture.setStatus(BackupStatus.COMMIT_PENDING);
        job.getConfig().setRollbackCommitPending(true);
        RollbackOutcomeDTO outcome = new RollbackOutcomeDTO();
        outcome.setStatus("UNKNOWN");
        rollback.reportOutcome(job, outcome);
        assertEquals(BackupStatus.UNKNOWN, capture.getStatus());
        assertFalse(capture.canCapture(new Date()));

        DmExecRollbackBackupDO pending = new DmExecRollbackBackupDO();
        pending.setStatus(BackupStatus.PREPARING);
        pending.setCheckpoint("{\"start\":720}");
        when(backups.queryByJobIdForUpdate(6L)).thenReturn(pending);
        outcome.setStatus("COMMITTED_PENDING");
        outcome.setCheckpoint("{\"start\":721,\"end\":900}");
        try {
            rollback.reportOutcome(job, outcome);
            fail("Accepted a changed start position");
        } catch (IllegalArgumentException expected) {
            assertEquals(BackupStatus.UNKNOWN, capture.getStatus());
            verify(backups, never()).updateCheckpoint(anyLong(), anyString());
        }

        outcome.setCheckpoint("{\"start\":720,\"end\":900}");
        when(backups.updateCheckpoint(6L, outcome.getCheckpoint())).thenReturn(1);
        rollback.reportOutcome(job, outcome);
        verify(backups).updateCheckpoint(6L, outcome.getCheckpoint());
        assertEquals(BackupStatus.COMMITTED_PENDING, capture.getStatus());
        assertTrue(capture.canCapture(new Date()));

        when(backups.deletePending(6L)).thenReturn(1);
        outcome.setStatus("COMMITTED");
        outcome.setCheckpoint(null);
        rollback.reportOutcome(job, outcome);
        assertEquals(BackupStatus.NO_CHANGES, capture.getStatus());
        verify(backups).deletePending(6L);
        assertFalse(capture.canCapture(new Date()));
        verifyConfigUpdates(job, 3);
        verify(backups, never()).insert(any(DmExecRollbackBackupDO.class));
    }

    private static final String CHECKPOINT = """
            {"start":{"file":"log.000001","position":720},"end":{"file":"log.000001","position":900},
             "statements":3,"affectedRows":7}
            """;

    @Test
    public void rollbackRegistrationSurvivesLostAckAndRejectsReplacement() throws Exception {
        ConsoleFileStore files = mock(ConsoleFileStore.class);
        DmExecRollbackBackupMapper backups = mock(DmExecRollbackBackupMapper.class);
        DataRollbackConsoleService rollback = spy(new DataRollbackConsoleServiceImpl());
        doReturn(mock(DataRollbackSpi.class)).when(rollback).requirePlugin();
        DmExecAutoJobDO job = configureRollbackCapture(rollback, files, backups);
        job.setStatus(AutoExecJobStatus.FINISH);
        RollbackCaptureState capture = job.getConfig().getCapture();
        capture.setStatus(BackupStatus.CAPTURE_FAILED);

        RollbackArtifactDTO artifact = new RollbackArtifactDTO();
        artifact.setJobId(6L);
        artifact.setAttachmentId(42L);
        artifact.setUploadId("upload");
        artifact.setBackupRows(7L);
        artifact.setStatementCount(3);
        artifact.setFileSize(10L);
        artifact.setFileSha256("a".repeat(64));
        String hash = artifact.getFileSha256();
        Path staging = Files.createTempFile("rollback-test-", ".sql");
        Files.writeString(staging, "DELETE FROM t WHERE id=1;");
        DmExecRollbackBackupDO pending = new DmExecRollbackBackupDO();
        pending.setId(15L);
        pending.setJobId(job.getId());
        pending.setTicketId(ticket.getId());
        ticket.setOwnerUid("requester");
        pending.setStatus(BackupStatus.PREPARING);
        pending.setCheckpoint(CHECKPOINT);
        when(backups.queryByJobId(6L)).thenReturn(pending);
        when(backups.queryByJobIdForUpdate(6L)).thenReturn(pending);
        assertEquals(CHECKPOINT, rollback.readCheckpoint(job));
        when(files.stagingPath(6L, "upload")).thenReturn(staging);
        when(files.verifyUpload(staging, 10L, hash)).thenReturn(hash);
        when(files.storeBackup(any(DmExecRollbackBackupDO.class), eq(staging), eq(10L), eq(hash))).thenReturn(17L);
        when(backups.publish(pending)).thenReturn(1);
        rollback.finishArtifact(job, artifact);
        assertFalse(Files.exists(staging));

        ArgumentCaptor<DmExecRollbackBackupDO> published = ArgumentCaptor.forClass(DmExecRollbackBackupDO.class);
        var order = inOrder(files, backups);
        order.verify(files).storeBackup(any(DmExecRollbackBackupDO.class), eq(staging), eq(10L), eq(hash));
        order.verify(backups).publish(published.capture());
        DmExecRollbackBackupDO backup = published.getValue();
        assertEquals(ticket.getId(), backup.getTicketId());
        assertEquals("requester", backup.getOwnerUid());
        assertEquals(job.getId(), backup.getJobId());
        assertEquals(BackupStatus.COMMITTED, backup.getStatus());
        assertEquals(Long.valueOf(17L), backup.getAttachmentId());
        assertEquals(artifact.getFileSize(), backup.getFileSize());
        assertEquals(artifact.getBackupRows(), backup.getBackupRows());
        assertEquals(artifact.getStatementCount(), backup.getStatementCount());
        assertEquals(hash, backup.getFileSha256());
        assertEquals(BackupStatus.COMMITTED, capture.getStatus());
        SystemDal system = mock(SystemDal.class, RETURNS_DEEP_STUBS);
        ReflectionTestUtils.setField(files, "systemDal", system);
        doCallRealMethod().when(files).verifyPublishedBackup(any(), any());
        DmSysAttachmentDO file = new DmSysAttachmentDO();
        file.setId(17L);
        file.setFileSize(10L);
        file.setFileHash(hash);
        when(system.attachmentMapper().queryRollbackFilesByIds(List.of(17L))).thenReturn(List.of(file));
        backup.setFileSize(null);
        backup.setFileSha256(null);
        when(backups.queryByJobId(6L)).thenReturn(backup);
        assertTrue(backup.isAvailable(new Date()));
        rollback.finishArtifact(job, artifact);
        artifact.setFileSha256("b".repeat(64));
        try {
            rollback.finishArtifact(job, artifact);
            fail("Accepted a replacement rollback file");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("already published"));
        }

        verify(files).verifyUpload(staging, 10L, hash);

        // A concurrent publisher may commit between the initial lookup and the row lock.
        DmExecRollbackBackupDO stale = new DmExecRollbackBackupDO();
        stale.setStatus(BackupStatus.PREPARING);
        stale.setCheckpoint(CHECKPOINT);
        when(backups.queryByJobId(6L)).thenReturn(stale);
        artifact.setFileSha256(hash);
        rollback.finishArtifact(job, artifact);
        artifact.setBackupRows(8L);
        try {
            rollback.finishArtifact(job, artifact);
            fail("Accepted different row counts after concurrent publication");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("already published"));
        }

        verify(files).storeBackup(backup, staging, 10L, hash);
        RollbackOutcomeDTO lateFailure = new RollbackOutcomeDTO();
        lateFailure.setStatus("CAPTURE_FAILED");
        rollback.reportOutcome(job, lateFailure);
        assertEquals(BackupStatus.COMMITTED, capture.getStatus());
        verify(backups, never()).insert(any(DmExecRollbackBackupDO.class));
        verify(backups).publish(pending);
        verifyConfigUpdates(job, 1);
    }

    @Test
    public void missingRollbackFlagsDoNotRequireCompleteExecution() throws Exception {
        RsExecAutoJobConfigObj config = JsonUtils.defaultObjectMapper().readValue("{}", RsExecAutoJobConfigObj.class);
        assertNull(config.getEnableRollbackBackup());
        assertNull(config.getRollbackReplay());
        assertNull(config.getRollbackCommitPending());
        assertFalse(config.requiresCompleteExecution());
    }

    @Test
    public void replayJobRestoresFlagFromPersistedConfig() throws Exception {
        RsExecAutoJobConfigObj config = new RsExecAutoJobConfigObj();
        config.setRollbackReplay(true);
        var mapper = JsonUtils.defaultObjectMapper();
        RsExecAutoJobConfigObj restored = mapper.readValue(mapper.writeValueAsBytes(config), RsExecAutoJobConfigObj.class);
        assertEquals(config.getRollbackReplay(), restored.getRollbackReplay());
        assertTrue(restored.requiresCompleteExecution());
    }

    @Test
    public void backupJobRequiresItsPersistedPolicy() throws Exception {
        RsExecAutoJobConfigObj config = new RsExecAutoJobConfigObj();
        config.setEnableRollbackBackup(true);
        try {
            config.requireRollbackPolicy();
            fail("Missing policy must not fall back to defaults");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("policy"));
        }

        config.setRollbackPolicy(new RollbackPolicyConfig(37, 12));
        var mapper = JsonUtils.defaultObjectMapper();
        RsExecAutoJobConfigObj restored = mapper.readValue(mapper.writeValueAsBytes(config), RsExecAutoJobConfigObj.class);
        RollbackPolicyConfig policy = restored.requireRollbackPolicy();
        assertEquals(37, policy.getMaxPayloadMb());
        assertEquals(12, policy.getTtlHours());
    }

    @Test
    public void cannotSkipOrRequeuePartialRollbackTasks() {
        DmExecAutoJobDO job = jobMapper.queryById(6L);
        job.getConfig().setRollbackReplay(true);
        try (MockedStatic<DmI18nUtils> ignored = mockStatic(DmI18nUtils.class)) {
            for (AutoExecJobStatus status : List.of(AutoExecJobStatus.FAILED, AutoExecJobStatus.PAUSE)) {
                job.setStatus(status);
                assertOperationRejected(() -> dispatchService.skipTask("approval-biz", 9L));
                assertOperationRejected(() -> dispatchService.continueTask("approval-biz", 9L));
            }
        }

        verifyNoInteractions(taskMapper);
        verify(jobMapper, never()).finishJob(6L);
        assertOperationRejected(() -> dispatchService.retryJob("approval-biz"));
        verifyNoInteractions(taskMapper);
        job.getConfig().setReplayTaskDigest("a".repeat(64));
        when(taskMapper.countUnsafeReplayTasks(6L)).thenReturn(1, 0);
        assertOperationRejected(() -> dispatchService.retryJob("approval-biz"));
        when(jobMapper.retryJob(6L)).thenReturn(1);
        dispatchService.retryJob("approval-biz");
        verify(taskMapper).retryTask(6L);
    }

    @Test
    public void backupExpiryCannotReleaseCommitUncertainty() {
        ReflectionTestUtils.setField(dispatchService, "dataRollbackConsoleService", mock(DataRollbackConsoleService.class));
        DmExecAutoJobDO job = jobMapper.queryById(6L);
        job.getConfig().setEnableRollbackBackup(true);
        job.setStatus(AutoExecJobStatus.FAILED);
        RollbackCaptureState capture = new RollbackCaptureState();
        job.getConfig().setCapture(capture);
        List<BackupStatus> states = List.of(//
                BackupStatus.EXPIRED, //
                BackupStatus.UNKNOWN, //
                BackupStatus.COMMITTED, //
                BackupStatus.COMMIT_PENDING, //
                BackupStatus.COMMITTED_PENDING, //
                BackupStatus.CAPTURE_FAILED, //
                BackupStatus.NO_CHANGES);

        for (BackupStatus state : states) {
            capture.setStatus(state);
            assertOperationRejected(() -> dispatchService.retryJob("approval-biz"));
        }

        verify(jobMapper, never()).retryJob(anyLong());
        capture.setStatus(BackupStatus.DISCARDED);
        when(jobMapper.retryJob(6L)).thenReturn(1);
        dispatchService.retryJob("approval-biz");
        verify(taskMapper).retryTask(6L);
    }

    @Test
    public void taskReportsKeepOrderWithoutSyntheticJobIds() {
        WorkerIdentity worker = mock(WorkerIdentity.class);
        ExecJobRServiceProvider service = spy(provider);
        doReturn(true).when(service).checkAccessKey(worker);
        DmExecAutoTaskDO task = taskMapper.queryByQueryId("task-query");
        task.setStatus(AutoExecTaskStatus.WAIT_EXEC);
        service.reportMessage(worker, List.of(AutoExecMessageDTO.taskStartMessage("task-query")));
        assertEquals(AutoExecTaskStatus.EXECUTING, task.getStatus());
        verify(approvalStateService).markExecutionRunning("approval-biz");

        service.reportMessage(worker, List.of(AutoExecMessageDTO.taskWaitConfirmMessage("task-query", 0L, 1)));
        assertEquals(AutoExecTaskStatus.WAIT_CONFIRM, task.getStatus());
        assertEquals(0L, task.getAffectRow().longValue());
        verify(taskMapper, times(2)).updateById(task);
    }

    @Test
    public void shouldRestoreLegacyTaskTrackingWithoutRecreatingWorkerJobs() {
        DmExecAsyncTaskMapper mapper = mock(DmExecAsyncTaskMapper.class);
        ExecutionDal dal = mock(ExecutionDal.class);
        when(dal.asyncTaskMapper()).thenReturn(mapper);
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        when(cluster.isAcceptingWork()).thenReturn(true);
        when(cluster.getConsoleInstanceId()).thenReturn("restoring-console");
        ConsoleConfig config = mock(ConsoleConfig.class);
        when(config.getAsyncTaskQueueSize()).thenReturn(1);
        ScheduleExecutor executor = mock(ScheduleExecutor.class);
        when(executor.getQueueSize()).thenReturn(0, 0, 1);
        FakerService faker = mock(FakerService.class);
        FakerStatusDTO status = new FakerStatusDTO();
        status.setStatus(FakerRunStatus.RUNNING);
        when(faker.hasInstanceById("user", "session")).thenReturn(true);
        when(faker.tailStatus("user", "session")).thenReturn(status);
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean("fakerAsyncTask", AsyncTask.class)).thenAnswer(invocation -> {
            FakerAsyncTask task = new FakerAsyncTask();
            ReflectionTestUtils.setField(task, "fakerService", faker);
            ReflectionTestUtils.setField(task, "executionDal", dal);
            return task;
        });
        List<DmExecAsyncTaskDO> rows = new ArrayList<>();
        for (AsyncTaskStatus taskStatus : List.of(AsyncTaskStatus.RUNNING, AsyncTaskStatus.PAUSING, AsyncTaskStatus.CANCELING)) {
            DmExecAsyncTaskDO row = new DmExecAsyncTaskDO();
            row.setId((long) rows.size() + 1);
            row.setConsoleInstanceId("restoring-console");
            row.setStatus(taskStatus);
            row.setHandlerName("fakerAsyncTask");
            row.setConfigData("{\"userId\":\"user\",\"sessionId\":\"session\"}");
            rows.add(row);
        }

        when(mapper.queryRunningTasks("restoring-console")).thenReturn(rows);
        DmExecAsyncTaskDO waiting = new DmExecAsyncTaskDO();
        waiting.setId(99L);
        when(mapper.queryWaitTask(anyInt(), eq("restoring-console"))).thenReturn(List.of(waiting));
        AsyncTaskServiceImpl service = new AsyncTaskServiceImpl();
        Map<Long, AsyncTask> running = new ConcurrentHashMap<>();
        ReflectionTestUtils.setField(service, "cluster", cluster);
        ReflectionTestUtils.setField(service, "config", config);
        ReflectionTestUtils.setField(service, "executionDal", dal);
        ReflectionTestUtils.setField(service, "applicationContext", context);
        ReflectionTestUtils.setField(service, "scheduleExecutor", executor);
        ReflectionTestUtils.setField(service, "scheduleTaskMap", running);
        ReflectionTestUtils.setField(service, "requestSchedule", new AtomicInteger());
        ReflectionTestUtils.invokeMethod(service, "doSchedule");
        ReflectionTestUtils.invokeMethod(service, "doSchedule");
        verify(mapper, times(1)).queryRunningTasks("restoring-console");
        verify(executor, times(3)).submitTask(any(), any());
        verify(mapper, never()).updateStatusTo(anyLong(), anyString(), anyString());
        assertEquals(3, running.size());
        try (MockedStatic<DmGlobalEventBus> events = mockStatic(DmGlobalEventBus.class)) {
            for (AsyncTask task : new ArrayList<>(running.values())) {
                task.run();
                CgFutureObj<?> future = (CgFutureObj<?>) ReflectionTestUtils.getField(task, "future");
                if (ReflectionTestUtils.invokeMethod(task, "getInterruptedType") != null) {
                    future.completed(null);
                }
            }
        }

        verify(faker, never()).execute(anyString(), any());
        verify(faker, never()).resume(anyString(), anyString());
        verify(faker).pause("user", "session");
        verify(faker).close("user", "session");
        verify(mapper).updateStatusTo(2L, "PAUSE", "by PAUSE");
        verify(mapper).updateStatusTo(3L, "CANCEL", "by CANCEL");
        assertEquals(AsyncTaskStatus.RUNNING, rows.get(0).getStatus());
        assertEquals(1, running.size());
    }

    @Test
    public void shouldWaitForTheExistingFakerWorkerToReconnectBeforeResuming() {
        DmExecAsyncTaskMapper mapper = mock(DmExecAsyncTaskMapper.class);
        ExecutionDal dal = mock(ExecutionDal.class);
        when(dal.asyncTaskMapper()).thenReturn(mapper);
        FakerService faker = mock(FakerService.class);
        when(faker.hasInstanceById("user", "session")).thenReturn(true);
        FakerStatusDTO status = new FakerStatusDTO();
        status.setStatus(FakerRunStatus.PAUSE);
        when(faker.tailStatus("user", "session")).thenThrow(new IllegalStateException("Worker is reconnecting")).thenReturn(status);
        FakerAsyncTask task = new FakerAsyncTask();
        DmExecAsyncTaskDO row = new DmExecAsyncTaskDO();
        row.setId(1L);
        row.setStatus(AsyncTaskStatus.RUNNING);
        row.setConfigData("{\"userId\":\"user\",\"sessionId\":\"session\"}");
        ReflectionTestUtils.setField(task, "taskDO", row);
        ReflectionTestUtils.setField(task, "fakerService", faker);
        ReflectionTestUtils.setField(task, "executionDal", dal);
        try (MockedStatic<DmGlobalEventBus> events = mockStatic(DmGlobalEventBus.class)) {
            task.run();
            verify(faker, never()).resume(anyString(), anyString());
            task.run();
            task.run();
        }

        verify(faker, times(1)).resume("user", "session");
        verify(faker, never()).execute(anyString(), any());
        verify(mapper, never()).updateStatusTo(anyLong(), anyString(), anyString());
        assertEquals(AsyncTaskStatus.RUNNING, row.getStatus());
        assertFalse(((CgFutureObj<?>) ReflectionTestUtils.getField(task, "future")).isDone());
    }

    @Test
    public void shouldBindNewAsyncTasksBeforeActivation() {
        DmExecAsyncTaskMapper mapper = mock(DmExecAsyncTaskMapper.class);
        ExecutionDal dal = mock(ExecutionDal.class);
        when(dal.asyncTaskMapper()).thenReturn(mapper);
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        when(cluster.getConsoleInstanceId()).thenReturn("creating-console");
        AsyncTaskServiceServiceImpl service = new AsyncTaskServiceServiceImpl();
        ReflectionTestUtils.setField(service, "cluster", cluster);
        ReflectionTestUtils.setField(service, "executionDal", dal);
        AsyncTaskConfig config = new AsyncTaskConfig();
        config.setHandlerType(HelloWordTask.class);
        config.setBizId("legacy-assignment-boundary");
        List<DmExecAsyncTaskDO> rows = service.storeTask("user", config);
        assertEquals(1, rows.size());
        assertEquals("creating-console", rows.get(0).getConsoleInstanceId());
        assertEquals(AsyncTaskStatus.INIT, rows.get(0).getStatus());
        verify(mapper).insert(rows.get(0));
    }

    @Test(timeout = 10000)
    public void shouldStopTheAsyncDispatcherWhileItsSleepConsumesTheInterrupt() throws Exception {
        AsyncTaskServiceImpl service = asyncLifecycleService();
        Thread dispatcher = null;
        ScheduleExecutor executor = null;
        try {
            service.init();
            dispatcher = (Thread) ReflectionTestUtils.getField(service, "scheduleWorkThread");
            executor = (ScheduleExecutor) ReflectionTestUtils.getField(service, "scheduleExecutor");
            assertEquals("AsyncTask-Dispatcher", dispatcher.getName());
            assertTrue(dispatcher.isDaemon());
            service.init();
            assertSame(dispatcher, ReflectionTestUtils.getField(service, "scheduleWorkThread"));
            assertSame(executor, ReflectionTestUtils.getField(service, "scheduleExecutor"));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (dispatcher.getState() != Thread.State.TIMED_WAITING && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }

            assertEquals(Thread.State.TIMED_WAITING, dispatcher.getState());
            service.stop();
            service.stop();
            dispatcher.join(2000);
            assertFalse(dispatcher.isAlive());
            service.init();
            assertSame(dispatcher, ReflectionTestUtils.getField(service, "scheduleWorkThread"));
            assertSame(executor, ReflectionTestUtils.getField(service, "scheduleExecutor"));
        } finally {
            service.stop();
            if (executor != null) {
                executor.close();
                for (Thread worker : (Thread[]) ReflectionTestUtils.getField(executor, "workerThreads")) {
                    worker.join(2000);
                    assertFalse(worker.isAlive());
                }
            }

            if (dispatcher != null) {
                dispatcher.join(2000);
            }
        }
    }

    @Test
    public void shouldNotCreateAsyncResourcesAfterStopBeforeInit() throws Exception {
        AsyncTaskServiceImpl service = asyncLifecycleService();
        service.stop();
        service.stop();
        service.init();

        assertNull(ReflectionTestUtils.getField(service, "scheduleWorkThread"));
        assertNull(ReflectionTestUtils.getField(service, "scheduleExecutor"));
    }

    @Test
    public void shouldCloseTheOwnedExecutorWhenAsyncDispatcherInitializationFails() throws Exception {
        AsyncTaskServiceImpl service = asyncLifecycleService();
        IllegalStateException failure = new IllegalStateException("dispatcher thread creation failed");
        try (MockedConstruction<ScheduleExecutor> executors = mockConstruction(ScheduleExecutor.class);
                MockedStatic<ThreadUtils> threads = mockStatic(ThreadUtils.class, invocation -> {
                    if (invocation.getMethod().getName().equals("daemonThread") && invocation.getArguments().length == 2) {
                        throw failure;
                    }
                    return invocation.callRealMethod();
                })) {
            try {
                try {
                    service.init();
                    fail("dispatcher initialization must fail");
                } catch (IllegalStateException expected) {
                    assertSame(failure, expected);
                }

                assertEquals(1, executors.constructed().size());
                ScheduleExecutor executor = executors.constructed().get(0);
                verify(executor).close();
                assertNull(ReflectionTestUtils.getField(service, "scheduleWorkThread"));
                service.stop();
                service.init();
                assertEquals(1, executors.constructed().size());
                verify(executor, times(1)).close();
            } finally {
                service.stop();
            }
        }
    }

    @Test(timeout = 5000)
    public void shouldKeepOneWorkerCheckerAndNeverReviveItAfterStop() throws Exception {
        WorkerServiceImpl service = new WorkerServiceImpl();
        ReflectionTestUtils.setField(service, "cluster", mock(ConsoleClusterService.class));
        Thread checker = null;
        try {
            service.init();
            checker = (Thread) ReflectionTestUtils.getField(service, "checker");
            assertEquals("checkWorkerStatus", checker.getName());
            assertTrue(checker.isDaemon());
            service.init();
            assertSame(checker, ReflectionTestUtils.getField(service, "checker"));
            service.stop();
            service.stop();
            checker.join(2000);
            assertFalse(checker.isAlive());
            service.init();
            assertSame(checker, ReflectionTestUtils.getField(service, "checker"));
            assertFalse(checker.isAlive());
        } finally {
            service.stop();
            if (checker != null) {
                checker.join(2000);
            }
        }
    }

    @Test
    public void shouldNotStartAWorkerCheckerAfterStopBeforeInit() {
        WorkerServiceImpl service = new WorkerServiceImpl();
        ReflectionTestUtils.setField(service, "cluster", mock(ConsoleClusterService.class));
        service.stop();
        service.stop();
        service.init();

        assertNull(ReflectionTestUtils.getField(service, "checker"));
    }

    @Test(timeout = 5000)
    public void shouldKeepAutoExecPoolsUntilStopAndNeverRecreateThem() throws Exception {
        AutoExecScheduleService service = autoLifecycleService();
        try {
            service.init();
            ThreadPoolExecutor workers = (ThreadPoolExecutor) ReflectionTestUtils.getField(service, "threadPoolExecutor");
            ScheduledThreadPoolExecutor timer = (ScheduledThreadPoolExecutor) ReflectionTestUtils.getField(service, "scheduledThreadPoolExecutor");
            assertEquals(10, workers.getCorePoolSize());
            assertEquals(10, workers.getMaximumPoolSize());
            assertEquals(1, workers.getKeepAliveTime(TimeUnit.MINUTES));
            assertEquals(2, workers.getQueue().remainingCapacity());
            assertEquals(2, timer.getCorePoolSize());
            assertTrue(workers.getRejectedExecutionHandler() instanceof ThreadPoolExecutor.AbortPolicy);
            service.init();
            assertSame(workers, ReflectionTestUtils.getField(service, "threadPoolExecutor"));
            assertSame(timer, ReflectionTestUtils.getField(service, "scheduledThreadPoolExecutor"));
            service.stop();
            service.stop();
            assertTrue(workers.awaitTermination(2, TimeUnit.SECONDS));
            assertTrue(timer.awaitTermination(2, TimeUnit.SECONDS));
            service.init();
            assertSame(workers, ReflectionTestUtils.getField(service, "threadPoolExecutor"));
            assertSame(timer, ReflectionTestUtils.getField(service, "scheduledThreadPoolExecutor"));
            assertTrue(workers.isShutdown());
            assertTrue(timer.isShutdown());
        } finally {
            service.stop();
        }
    }

    @Test
    public void backupCleanupRunsOnlyOnLeaderAndContinuesAfterOneFailure() {
        AutoExecScheduleService scheduler = autoLifecycleService();
        ConsoleClusterService cluster = (ConsoleClusterService) ReflectionTestUtils.getField(scheduler, "cluster");
        ExecutionDal dal = mock(ExecutionDal.class);
        DmExecRollbackBackupMapper backups = mock(DmExecRollbackBackupMapper.class);
        RollbackBackupService backupService = mock(RollbackBackupService.class);
        when(dal.rollbackBackupMapper()).thenReturn(backups);
        ReflectionTestUtils.setField(scheduler, "executionDal", dal);
        ReflectionTestUtils.setField(scheduler, "rollbackBackupService", backupService);

        try (MockedConstruction<ScheduledThreadPoolExecutor> timers = mockConstruction(ScheduledThreadPoolExecutor.class)) {
            scheduler.init();
            scheduler.init();
            ScheduledThreadPoolExecutor timer = timers.constructed().get(0);
            ArgumentCaptor<Runnable> cleanup = ArgumentCaptor.forClass(Runnable.class);
            verify(timer).scheduleWithFixedDelay(cleanup.capture(), eq(2L), eq(60L), eq(TimeUnit.MINUTES));
            cleanup.getValue().run();
            verifyNoInteractions(backups, backupService);

            when(cluster.isSchedulerLeader()).thenReturn(true);
            DmExecRollbackBackupDO first = new DmExecRollbackBackupDO();
            first.setId(1L);
            DmExecRollbackBackupDO second = new DmExecRollbackBackupDO();
            second.setId(2L);
            when(backups.listExpiredBackups(any(Date.class), eq(50))).thenReturn(List.of(first, second));
            doThrow(new IllegalStateException("Missing attachment")).when(backupService).expire(eq(first), any(Date.class));
            cleanup.getValue().run();

            ArgumentCaptor<Date> cutoff = ArgumentCaptor.forClass(Date.class);
            verify(backups).deleteExpiredPending(cutoff.capture(), eq(50));
            verify(backups).listExpiredBackups(cutoff.getValue(), 50);
            verify(backupService).expire(first, cutoff.getValue());
            verify(backupService).expire(second, cutoff.getValue());
        } finally {
            scheduler.stop();
        }
    }

    @Test
    public void shouldNotCreateAutoExecPoolsAfterStopBeforeInit() {
        AutoExecScheduleService service = autoLifecycleService();
        service.stop();
        service.stop();
        service.init();

        assertNull(ReflectionTestUtils.getField(service, "threadPoolExecutor"));
        assertNull(ReflectionTestUtils.getField(service, "scheduledThreadPoolExecutor"));
    }

    @Test
    public void shouldCloseBothAutoExecPoolsWhenSchedulingInitializationFails() {
        AutoExecScheduleService service = autoLifecycleService();
        IllegalStateException failure = new IllegalStateException("periodic task registration failed");
        try (MockedConstruction<ScheduledThreadPoolExecutor> timers = mockConstruction(ScheduledThreadPoolExecutor.class, (timer, context) -> {
            doThrow(failure).when(timer).scheduleWithFixedDelay(any(Runnable.class), eq(0L), eq(1L), eq(TimeUnit.MINUTES));
        })) {
            try {
                try {
                    service.init();
                    fail("periodic task registration must fail");
                } catch (IllegalStateException expected) {
                    assertSame(failure, expected);
                }

                ThreadPoolExecutor workers = (ThreadPoolExecutor) ReflectionTestUtils.getField(service, "threadPoolExecutor");
                assertTrue(workers.isShutdown());
                assertEquals(1, timers.constructed().size());
                ScheduledThreadPoolExecutor timer = timers.constructed().get(0);
                verify(timer).scheduleWithFixedDelay(any(Runnable.class), eq(5L), eq(5L), eq(TimeUnit.SECONDS));
                verify(timer).shutdownNow();
                service.stop();
                service.init();
                assertEquals(1, timers.constructed().size());
                verify(timer, times(1)).shutdownNow();
                assertSame(workers, ReflectionTestUtils.getField(service, "threadPoolExecutor"));
            } finally {
                service.stop();
            }
        }
    }

    private AsyncTaskServiceImpl asyncLifecycleService() {
        ConsoleConfig config = mock(ConsoleConfig.class);
        when(config.getAsyncThreadCount()).thenReturn(1);
        when(config.getAsyncTaskQueueSize()).thenReturn(2);
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getClassLoader()).thenReturn(getClass().getClassLoader());
        AsyncTaskServiceImpl service = new AsyncTaskServiceImpl();
        ReflectionTestUtils.setField(service, "config", config);
        ReflectionTestUtils.setField(service, "applicationContext", context);
        ReflectionTestUtils.setField(service, "cluster", mock(ConsoleClusterService.class));
        return service;
    }

    private AutoExecScheduleService autoLifecycleService() {
        ConsoleConfig config = mock(ConsoleConfig.class);
        when(config.getAsyncTaskQueueSize()).thenReturn(2);
        AutoExecScheduleService service = new AutoExecScheduleService();
        ReflectionTestUtils.setField(service, "config", config);
        ReflectionTestUtils.setField(service, "cluster", mock(ConsoleClusterService.class));
        return service;
    }

    @Test
    public void shouldContinueScanningAfterTransientLeaderLookupFailure() {
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        when(cluster.isSchedulerLeader()).thenThrow(new IllegalStateException("database temporarily unavailable")).thenReturn(true);
        ExecutionDal executionDal = mock(ExecutionDal.class);
        when(executionDal.autoJobMapper()).thenReturn(jobMapper);
        when(jobMapper.queryByStatusesAndLastReportTimeBefore(eq(List.of(AutoExecJobStatus.PACKAGING, AutoExecJobStatus.WAIT_EXEC)), any(Date.class))).thenReturn(List.of());
        AutoExecScheduleService scheduler = new AutoExecScheduleService();
        ReflectionTestUtils.setField(scheduler, "cluster", cluster);
        ReflectionTestUtils.setField(scheduler, "executionDal", executionDal);

        ReflectionTestUtils.invokeMethod(scheduler, "updateOverOutJob");
        ReflectionTestUtils.invokeMethod(scheduler, "updateOverOutJob");

        verify(jobMapper).queryByStatusesAndLastReportTimeBefore(eq(List.of(AutoExecJobStatus.PACKAGING, AutoExecJobStatus.WAIT_EXEC)), any(Date.class));
    }

    @Test
    public void shouldFailStaleDispatchWithoutResubmittingSql() {
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        when(cluster.isSchedulerLeader()).thenReturn(true);
        ExecutionDal executionDal = mock(ExecutionDal.class);
        when(executionDal.autoJobMapper()).thenReturn(jobMapper);
        DmExecAutoJobDO stale = new DmExecAutoJobDO();
        stale.setId(6L);
        stale.setDependOnBizId("approval-biz");
        stale.setStatus(AutoExecJobStatus.WAIT_EXEC);
        List<AutoExecJobStatus> statuses = List.of(AutoExecJobStatus.PACKAGING, AutoExecJobStatus.WAIT_EXEC);
        when(jobMapper.queryByStatusesAndLastReportTimeBefore(eq(statuses), any(Date.class))).thenReturn(List.of(stale));
        when(jobMapper.updateStatusByIdAndLastReportTimeBefore(eq(6L), eq(AutoExecJobStatus.FAILED), eq(statuses), any(Date.class))).thenReturn(1);
        AutoExecService autoExecService = mock(AutoExecService.class);
        AutoExecScheduleService scheduler = new AutoExecScheduleService();
        ReflectionTestUtils.setField(scheduler, "cluster", cluster);
        ReflectionTestUtils.setField(scheduler, "executionDal", executionDal);
        ReflectionTestUtils.setField(scheduler, "approvalStateService", approvalStateService);
        ReflectionTestUtils.setField(scheduler, "autoExecService", autoExecService);

        ReflectionTestUtils.invokeMethod(scheduler, "updateOverOutJob");

        ArgumentCaptor<Date> before = ArgumentCaptor.forClass(Date.class);
        verify(jobMapper).queryByStatusesAndLastReportTimeBefore(eq(statuses), before.capture());
        verify(jobMapper).updateStatusByIdAndLastReportTimeBefore(6L, AutoExecJobStatus.FAILED, statuses, before.getValue());
        verify(approvalStateService).failExecution(eq("approval-biz"), anyString());
        verifyNoInteractions(autoExecService);
        verify(jobMapper, never()).retryJob(anyLong());
        verify(jobMapper, never()).claimJobForPackaging(anyLong());
    }

    @Test
    public void shouldNotFailTicketWhenStaleStatusOrHeartbeatChangesBeforeUpdate() {
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        when(cluster.isSchedulerLeader()).thenReturn(true);
        ExecutionDal executionDal = mock(ExecutionDal.class);
        when(executionDal.autoJobMapper()).thenReturn(jobMapper);
        DmExecAutoJobDO stale = new DmExecAutoJobDO();
        stale.setId(6L);
        stale.setDependOnBizId("approval-biz");
        List<AutoExecJobStatus> statuses = List.of(AutoExecJobStatus.PACKAGING, AutoExecJobStatus.WAIT_EXEC);
        when(jobMapper.queryByStatusesAndLastReportTimeBefore(eq(statuses), any(Date.class))).thenReturn(List.of(stale));
        AutoExecScheduleService scheduler = new AutoExecScheduleService();
        ReflectionTestUtils.setField(scheduler, "cluster", cluster);
        ReflectionTestUtils.setField(scheduler, "executionDal", executionDal);
        ReflectionTestUtils.setField(scheduler, "approvalStateService", approvalStateService);

        ReflectionTestUtils.invokeMethod(scheduler, "updateOverOutJob");

        verify(jobMapper).updateStatusByIdAndLastReportTimeBefore(eq(6L), eq(AutoExecJobStatus.FAILED), eq(statuses), any(Date.class));
        verifyNoInteractions(approvalStateService);
    }

    @Test
    public void shouldOfferOnlyManualEndForStaleRunningJob() {
        DmExecAutoJobDO job = jobMapper.queryById(6L);
        job.setLastReportTime(new Date(System.currentTimeMillis() - 6 * 60 * 1000));
        for (AutoExecJobStatus status : new AutoExecJobStatus[] { AutoExecJobStatus.EXECUTING, AutoExecJobStatus.PAUSING }) {
            job.setStatus(status);

            DmAutoExecJobVO result = dispatchService.queryAutoExecJob("approval-biz", true);

            assertEquals(status, result.getStatus());
            assertFalse(result.isNormal());
            assertEquals(DmI18nUtils.getMessage(I18nDmMsgKeys.CLUSTER_EXECUTION_UNKNOWN.name()), result.getMessage());
            assertTrue(result.isCanEnd());
            assertFalse(result.isCanRetry());
            assertFalse(result.isCanRestart());
            assertFalse(result.isCanPause());
            assertEquals(status, job.getStatus());
        }

        verify(jobMapper, never()).updateById(any(DmExecAutoJobDO.class));
        verifyNoInteractions(approvalStateService);
    }

    @Test
    public void shouldKeepLongRunningJobActiveWhileHeartbeatsContinue() {
        DmExecAutoJobDO job = jobMapper.queryById(6L);
        job.setScheduleTime(new Date(System.currentTimeMillis() - 60 * 60 * 1000));

        DmAutoExecJobVO result = dispatchService.queryAutoExecJob("approval-biz", true);

        assertTrue(result.isNormal());
        assertTrue(result.isCanPause());
        assertFalse(result.isCanEnd());
        assertFalse(result.isCanRetry());
    }

    @Test
    public void shouldEndStaleRunningJobWithoutSendingOrResubmittingSql() {
        DmExecAutoJobDO job = jobMapper.queryById(6L);
        job.setLastReportTime(new Date(System.currentTimeMillis() - 6 * 60 * 1000));
        AutoExecRService execRService = mock(AutoExecRService.class);
        ReflectionTestUtils.setField(dispatchService, "execRService", execRService);
        for (AutoExecJobStatus status : new AutoExecJobStatus[] { AutoExecJobStatus.EXECUTING, AutoExecJobStatus.PAUSING }) {
            job.setStatus(status);

            dispatchService.endJob("approval-biz");

            assertEquals(AutoExecJobStatus.TERMINATION, job.getStatus());
        }

        verify(jobMapper, times(2)).queryByIdForUpdate(6L);
        verify(taskMapper, times(2)).cancelAllWaitTask(6L);
        verify(approvalStateService, times(2)).cancelExecution("approval-biz");
        verify(bizLogMapper, times(2)).insert(argThat((DmMonBizLogDO log) -> log.getLogLevel() == Loglevel.WARING && log.getDependOnBizType() == LogDependBizType.AUTO_EXEC_JOB));
        verify(jobMapper, never()).retryJob(anyLong());
        verify(jobMapper, never()).claimJobForPackaging(anyLong());
        verifyNoInteractions(execRService);
    }

    @Test
    public void shouldRejectManualEndWhenHeartbeatResumesBeforeLock() {
        DmExecAutoJobDO observed = jobMapper.queryById(6L);
        observed.setLastReportTime(new Date(System.currentTimeMillis() - 6 * 60 * 1000));
        DmExecAutoJobDO current = new DmExecAutoJobDO();
        current.setId(6L);
        current.setStatus(AutoExecJobStatus.EXECUTING);
        current.setLastReportTime(new Date());
        when(jobMapper.queryByIdForUpdate(6L)).thenReturn(current);

        try {
            dispatchService.endJob("approval-biz");
            fail("Expected resumed heartbeat to reject manual end");
        } catch (ErrorMessageException expected) {
            assertEquals(AutoExecJobStatus.EXECUTING, current.getStatus());
        }

        verify(jobMapper, never()).updateById(any(DmExecAutoJobDO.class));
        verify(taskMapper, never()).cancelAllWaitTask(anyLong());
        verifyNoInteractions(approvalStateService, bizLogMapper);
    }

    @Test
    public void shouldRejectRetryForStaleRunningJob() {
        DmExecAutoJobDO job = jobMapper.queryById(6L);
        job.setLastReportTime(new Date(System.currentTimeMillis() - 6 * 60 * 1000));
        for (AutoExecJobStatus status : new AutoExecJobStatus[] { AutoExecJobStatus.EXECUTING, AutoExecJobStatus.PAUSING }) {
            job.setStatus(status);
            try {
                dispatchService.retryJob("approval-biz");
                fail("Expected unknown execution to reject retry");
            } catch (ErrorMessageException expected) {
                assertEquals(status, job.getStatus());
            }
        }

        verify(jobMapper, never()).retryJob(anyLong());
        verify(taskMapper, never()).retryTask(anyLong());
    }

    @Test
    public void shouldIgnoreLatePauseAfterManualTermination() {
        DmExecAutoJobDO job = jobMapper.queryById(6L);
        job.setStatus(AutoExecJobStatus.TERMINATION);
        AutoExecRService execRService = mock(AutoExecRService.class);
        ReflectionTestUtils.setField(dispatchService, "execRService", execRService);

        dispatchService.stopJob("approval-biz");

        assertEquals(AutoExecJobStatus.TERMINATION, job.getStatus());
        verify(jobMapper, never()).updateById(any(DmExecAutoJobDO.class));
        verifyNoInteractions(execRService, approvalStateService);
    }

    @Test
    public void shouldIgnoreLateTaskStartAfterLockedJobTerminalTransition() {
        DmExecAutoTaskDO task = taskMapper.queryByQueryId("task-query");
        task.setStatus(AutoExecTaskStatus.WAIT_EXEC);
        DmExecAutoJobDO current = new DmExecAutoJobDO();
        current.setId(6L);
        when(jobMapper.queryByIdForUpdate(6L)).thenReturn(current);
        for (AutoExecJobStatus terminal : new AutoExecJobStatus[] { AutoExecJobStatus.FINISH, AutoExecJobStatus.FAILED, AutoExecJobStatus.TERMINATION }) {
            current.setStatus(terminal);

            ReflectionTestUtils.invokeMethod(provider, "taskStart", AutoExecMessageDTO.taskStartMessage("task-query"));

            assertEquals(AutoExecTaskStatus.WAIT_EXEC, task.getStatus());
        }

        verify(jobMapper, times(3)).queryByIdForUpdate(6L);
        verify(taskMapper, never()).updateById(any(DmExecAutoTaskDO.class));
        verifyNoInteractions(approvalStateService);
    }

    @Test
    public void shouldLockParentJobBeforeMarkingTaskAndTicketRunning() {
        DmExecAutoTaskDO task = taskMapper.queryByQueryId("task-query");
        task.setStatus(AutoExecTaskStatus.WAIT_EXEC);

        ReflectionTestUtils.invokeMethod(provider, "taskStart", AutoExecMessageDTO.taskStartMessage("task-query"));

        var order = inOrder(jobMapper, taskMapper, approvalStateService);
        order.verify(jobMapper).queryByIdForUpdate(6L);
        order.verify(taskMapper).updateById(argThat((DmExecAutoTaskDO update) -> update.getStatus() == AutoExecTaskStatus.EXECUTING));
        order.verify(approvalStateService).markExecutionRunning("approval-biz");
        verifyNoInteractions(bizLogMapper);
    }

    @Test
    public void shouldKeepOnlineDdlOutsideRollbackAndGenericRetries() {
        AutoExecCreateMO request = AutoExecCreateMO.builder() //
            .jobBizId("ddl-job")
            .ddlExecType(DdlExecType.ONLINE_DDL)
            .ddlExecOptions(Map.of("chunkSize", 500)) //
            .transactional(true)
            .errorStrategy(ErrorStrategy.RETRY)
            .languageTag("zh-CN")
            .build();
        ReflectionTestUtils.invokeMethod(dispatchService, "validateJobRequest", request);
        RsExecAutoJobConfigObj config = ReflectionTestUtils.invokeMethod(dispatchService, "buildJobConfig", request, 1L);

        assertNotNull(config);
        assertEquals(DdlExecType.ONLINE_DDL, config.getDdlExecType());
        assertEquals(request.getDdlExecOptions(), config.getDdlExecOptions());
        assertEquals(request.getLanguageTag(), config.getLanguageTag());
        assertFalse(config.isEnableTransactional());
        assertFalse(config.requiresCompleteExecution());
        assertEquals(ErrorStrategy.NONE, config.getErrorStrategy());
    }

    @Test(expected = ErrorMessageException.class)
    public void shouldRejectOnlineDdlWithRollbackBackup() {
        AutoExecCreateMO request = AutoExecCreateMO.builder().jobBizId("ddl-job").ddlExecType(DdlExecType.ONLINE_DDL).enableRollbackBackup(true).build();
        ReflectionTestUtils.invokeMethod(dispatchService, "validateJobRequest", request);
    }

    @Test(expected = ErrorMessageException.class)
    public void shouldRejectOnlineDdlWithRollbackReplay() {
        AutoExecCreateMO request = AutoExecCreateMO.builder().jobBizId("ddl-job").ddlExecType(DdlExecType.ONLINE_DDL).rollbackBackupId(1L).build();
        ReflectionTestUtils.invokeMethod(dispatchService, "validateJobRequest", request);
    }

    @Test
    public void shouldLogDdlWarningsOnceOnTaskStart() {
        DmExecAutoTaskDO task = taskMapper.queryByQueryId("task-query");
        task.setStatus(AutoExecTaskStatus.WAIT_EXEC);
        AutoExecMessageDTO start = AutoExecMessageDTO.taskStartMessage("task-query");
        start.setMessage("Long transaction\nRepeated target");

        ReflectionTestUtils.invokeMethod(provider, "taskStart", start);
        ReflectionTestUtils.invokeMethod(provider, "taskStart", start);

        assertEquals(AutoExecTaskStatus.EXECUTING, task.getStatus());
        verify(bizLogMapper).insert(argThat((DmMonBizLogDO log) -> log.getLogLevel() == Loglevel.WARING && log.getDependOnBizType() == LogDependBizType.AUTO_EXEC_TASK
                                                                   && "ticket-task".equals(log.getDependOnBizId()) && start.getMessage().equals(log.getContent())));
    }

    @Test
    public void shouldRecordDdlCheckFailureBeforeTaskStart() {
        DmExecAutoTaskDO task = taskMapper.queryByQueryId("task-query");
        task.setStatus(AutoExecTaskStatus.WAIT_EXEC);
        AutoExecMessageDTO failed = AutoExecMessageDTO.taskFailMessage("task-query", "Missing privileges", 1);

        ReflectionTestUtils.invokeMethod(provider, "taskFailed", failed);

        assertEquals(AutoExecTaskStatus.FAILED, task.getStatus());
        verify(bizLogMapper).insert(argThat((DmMonBizLogDO log) -> log.getLogLevel() == Loglevel.ERROR && failed.getMessage().equals(log.getContent())));
    }

    @Test
    public void shouldIgnoreLateStartForCanceledOrFinishedTask() {
        DmExecAutoTaskDO task = taskMapper.queryByQueryId("task-query");
        for (AutoExecTaskStatus terminal : new AutoExecTaskStatus[] { AutoExecTaskStatus.CANCELED, AutoExecTaskStatus.FINISH }) {
            task.setStatus(terminal);

            ReflectionTestUtils.invokeMethod(provider, "taskStart", AutoExecMessageDTO.taskStartMessage("task-query"));

            assertEquals(terminal, task.getStatus());
        }

        verify(taskMapper, never()).updateById(any(DmExecAutoTaskDO.class));
        verifyNoInteractions(approvalStateService);
    }

    @Test
    public void shouldIgnoreLateDispatchAfterJobTerminalTransition() {
        for (AutoExecJobStatus terminal : new AutoExecJobStatus[] { AutoExecJobStatus.FINISH, AutoExecJobStatus.TERMINATION, AutoExecJobStatus.FAILED }) {
            DmExecAutoJobDO job = jobMapper.queryById(6L);
            job.setStatus(terminal);

            dispatchService.dispatchJob(6L);
        }

        verify(jobMapper, never()).claimJobForPackaging(anyLong());
        verify(jobMapper, never()).updateJobStatus(anyLong(), any());
        verify(customApprovalService, never()).canExecute(any(), any());
        verifyNoInteractions(approvalStateService);
        verify(dispatchService, never()).create(anyLong());
    }

    @Test
    public void shouldIgnoreLateDispatchAfterTicketTerminalTransition() {
        jobMapper.queryById(6L).setStatus(AutoExecJobStatus.INIT);
        for (ApprovalStatus status : ApprovalStatus.values()) {
            if (ApprovalStatus.isEndStatus(status)) {
                ticket.setTicketStatus(status);
                dispatchService.dispatchJob(6L);
            }
        }

        verify(jobMapper, never()).claimJobForPackaging(anyLong());
        verify(jobMapper, never()).updateJobStatus(anyLong(), any());
        verifyNoInteractions(approvalStateService);
        verify(dispatchService, never()).create(anyLong());
    }

    @Test
    public void shouldCheckLockedTicketStateBeforeClaimingDispatch() {
        jobMapper.queryById(6L).setStatus(AutoExecJobStatus.INIT);
        DmApprovalDO finished = new DmApprovalDO();
        finished.setTicketStatus(ApprovalStatus.FINISHED);
        when(approvalMapper.selectByIdForUpdate(11L)).thenReturn(finished);

        dispatchService.dispatchJob(6L);

        verify(approvalMapper).selectByIdForUpdate(11L);
        verify(jobMapper, never()).claimJobForPackaging(anyLong());
        verifyNoInteractions(approvalStateService);
    }

    @Test
    public void shouldFailUnauthorizedDispatchOnlyAfterClaimInOneTransaction() {
        jobMapper.queryById(6L).setStatus(AutoExecJobStatus.INIT);
        when(jobMapper.claimJobForPackaging(6L)).thenReturn(1);

        dispatchService.dispatchJob(6L);

        var order = inOrder(approvalMapper, jobMapper, customApprovalService, approvalStateService, txManager);
        order.verify(approvalMapper).selectByIdForUpdate(11L);
        order.verify(jobMapper).claimJobForPackaging(6L);
        order.verify(customApprovalService).canExecute(ticket, "executor");
        order.verify(jobMapper).updateJobStatus(6L, AutoExecJobStatus.FAILED);
        order.verify(approvalStateService).failExecution(eq("approval-biz"), any());
        order.verify(txManager).commit(any());
        verify(dispatchService, never()).create(anyLong());
    }

    @Test
    public void shouldRollBackDispatchClaimWhenSavingTicketFailureFails() {
        jobMapper.queryById(6L).setStatus(AutoExecJobStatus.INIT);
        when(jobMapper.claimJobForPackaging(6L)).thenReturn(1);
        doThrow(new IllegalStateException("save failure")).when(approvalStateService).failExecution(eq("approval-biz"), any());

        try {
            dispatchService.dispatchJob(6L);
            fail("Expected saving the ticket failure to fail");
        } catch (IllegalStateException e) {
            assertEquals("save failure", e.getMessage());
        }

        verify(txManager).rollback(any());
        verify(txManager, never()).commit(any());
        verify(dispatchService, never()).create(anyLong());
    }

    @Test
    public void shouldPrepareAuthorizedDispatchAfterClaimCommits() {
        jobMapper.queryById(6L).setStatus(AutoExecJobStatus.INIT);
        when(jobMapper.claimJobForPackaging(6L)).thenReturn(1);
        when(customApprovalService.canExecute(ticket, "executor")).thenReturn(true);
        doReturn(mock(AutoExecTaskPackageInfo.class)).when(dispatchService).create(6L);

        dispatchService.dispatchJob(6L);

        var order = inOrder(jobMapper, customApprovalService, txManager, dispatchService);
        order.verify(jobMapper).claimJobForPackaging(6L);
        order.verify(customApprovalService).canExecute(ticket, "executor");
        order.verify(txManager).commit(any());
        order.verify(dispatchService).create(6L);
        verifyNoInteractions(approvalStateService);
    }

    @Test
    public void shouldPreserveLegacyDispatchWithoutCustomPermissionCheck() {
        jobMapper.queryById(6L).setStatus(AutoExecJobStatus.INIT);
        when(customApprovalService.isCustomApproval(ticket)).thenReturn(false);
        when(jobMapper.claimJobForPackaging(6L)).thenReturn(1);
        doReturn(mock(AutoExecTaskPackageInfo.class)).when(dispatchService).create(6L);

        dispatchService.dispatchJob(6L);

        verify(jobMapper).claimJobForPackaging(6L);
        verify(approvalMapper, never()).selectByIdForUpdate(anyLong());
        verify(customApprovalService, never()).canExecute(any(), any());
        verify(dispatchService).create(6L);
        verifyNoInteractions(approvalStateService);
    }

    @Test
    public void shouldIgnoreDispatchWhenClaimIsLostAfterInitialRead() {
        jobMapper.queryById(6L).setStatus(AutoExecJobStatus.INIT);

        dispatchService.dispatchJob(6L);

        verify(jobMapper).claimJobForPackaging(6L);
        verify(jobMapper, never()).updateJobStatus(anyLong(), any());
        verify(customApprovalService, never()).canExecute(any(), any());
        verifyNoInteractions(approvalStateService);
        verify(dispatchService, never()).create(anyLong());
    }

    @Test
    public void shouldNotifyApprovalWhenJobFails() {
        ReflectionTestUtils.invokeMethod(provider, "jobFailed", AutoExecMessageDTO.jobFailedMessage(6L, "task-query"));

        verify(jobMapper).markJobFailedIfActive(6L);
        verify(approvalStateService).failExecution("approval-biz", null);
    }

    @Test
    public void shouldPersistTaskFailureReason() {
        AutoExecMessageDTO message = AutoExecMessageDTO.taskFailMessage("task-query", "Table already exists", 1);
        ReflectionTestUtils.invokeMethod(provider, "taskFailed", message);

        verify(taskMapper).updateById(argThat((DmExecAutoTaskDO task) -> task.getStatus() == AutoExecTaskStatus.FAILED));
        verify(bizLogMapper).insert(argThat((DmMonBizLogDO log) -> log.getLogLevel() == Loglevel.ERROR && log.getDependOnBizType() == LogDependBizType.AUTO_EXEC_TASK
                                                                   && "ticket-task".equals(log.getDependOnBizId()) && "Table already exists".equals(log.getContent())));
    }

    @Test
    public void shouldLocalizeExportTimeoutFailureInChinese() {
        jobMapper.queryById(6L).getConfig().setLanguageTag("zh-CN");
        String workerMessage = "Ticket export timed out (phase=QUERYING, elapsed=300s, timeout=300s, processedRows=350000). "
                               + "You can adjust the datasource advanced option \"Task timeout\" (查询超时(任务)) and click \"Retry\".";
        AutoExecMessageDTO message = AutoExecMessageDTO.taskFailMessage("task-query", workerMessage, 1);

        ReflectionTestUtils.invokeMethod(provider, "taskFailed", message);

        String expected = "数据导出执行超时（阶段：查询中，已耗时：300 秒，超时阈值：300 秒，已处理：350000 行）。可通过修改对应数据源高级选项参数“查询超时(任务)”，再点击“重试”。";
        verify(bizLogMapper).insert(argThat((DmMonBizLogDO log) -> log.getLogLevel() == Loglevel.ERROR && log.getDependOnBizType() == LogDependBizType.AUTO_EXEC_TASK
                                                                   && "ticket-task".equals(log.getDependOnBizId()) && expected.equals(log.getContent())));
    }

    @Test
    public void shouldLocalizeExportTimeoutFailureInEnglish() {
        jobMapper.queryById(6L).getConfig().setLanguageTag("en-US");
        String workerMessage = "Ticket export timed out (phase=CONVERTING, elapsed=301s, timeout=300s, processedRows=120000). "
                               + "You can adjust the datasource advanced option \"Task timeout\" (查询超时(任务)) and click \"Retry\".";
        AutoExecMessageDTO message = AutoExecMessageDTO.taskFailMessage("task-query", workerMessage, 1);

        ReflectionTestUtils.invokeMethod(provider, "taskFailed", message);

        String expected = "Ticket export timed out (phase: Converting, elapsed: 301s, timeout limit: 300s, processed rows: 120000). "
                          + "You can adjust the datasource advanced option \"Task timeout\", then click \"Retry\".";
        verify(bizLogMapper).insert(argThat((DmMonBizLogDO log) -> log.getLogLevel() == Loglevel.ERROR && log.getDependOnBizType() == LogDependBizType.AUTO_EXEC_TASK
                                                                   && "ticket-task".equals(log.getDependOnBizId()) && expected.equals(log.getContent())));
    }

    @Test
    public void shouldIgnoreDuplicateJobFailureAfterTerminalTransition() {
        when(jobMapper.markJobFailedIfActive(6L)).thenReturn(0);

        ReflectionTestUtils.invokeMethod(provider, "jobFailed", AutoExecMessageDTO.jobFailedMessage(6L, "task-query"));

        verify(approvalStateService, never()).failExecution(anyString(), any());
        verifyNoInteractions(bizLogMapper);
    }

    @Test
    public void shouldIgnoreJobFailureForTaskFromAnotherJob() {
        DmExecAutoTaskDO foreignTask = new DmExecAutoTaskDO();
        foreignTask.setId(9L);
        foreignTask.setAutoExecJobId(7L);
        when(providerTaskMapper().queryByQueryId("task-query")).thenReturn(foreignTask);

        ReflectionTestUtils.invokeMethod(provider, "jobFailed", AutoExecMessageDTO.jobFailedMessage(6L, "task-query"));

        verify(jobMapper, never()).markJobFailedIfActive(anyLong());
        verifyNoInteractions(approvalStateService, bizLogMapper);
    }

    @Test
    public void shouldNotifyApprovalWhenJobFinishes() {
        ReflectionTestUtils.invokeMethod(provider, "jobFinish", AutoExecMessageDTO.jobFinishMessage(6L, 1L));

        verify(jobMapper).finishJobIfActive(6L);
        verify(approvalStateService).completeExecution("approval-biz");
    }

    @Test
    public void shouldIgnoreJobFinishAfterAnotherTerminalTransition() {
        when(jobMapper.finishJobIfActive(6L)).thenReturn(0);

        ReflectionTestUtils.invokeMethod(provider, "jobFinish", AutoExecMessageDTO.jobFinishMessage(6L, 1L));

        verify(approvalStateService, never()).completeExecution(anyString());
        verifyNoInteractions(bizLogMapper);
    }

    @Test
    public void shouldIgnoreJobPauseAfterTerminalTransition() {
        when(jobMapper.pauseJobIfActive(6L)).thenReturn(0);

        ReflectionTestUtils.invokeMethod(provider, "jobPause", AutoExecMessageDTO.jobPauseMessage(6L));

        verify(jobMapper).pauseJobIfActive(6L);
        verifyNoInteractions(bizLogMapper);
    }

    private DmExecAutoTaskMapper providerTaskMapper() {
        ExecutionDal executionDal = (ExecutionDal) ReflectionTestUtils.getField(provider, "execDal");
        return executionDal.autoTaskMapper();
    }

    @Test
    public void shouldCancelInactiveAsyncTaskWithoutContactingItsDeadOwner() {
        DmExecAsyncTaskMapper mapper = mock(DmExecAsyncTaskMapper.class);
        ConsoleTaskRouter router = mock(ConsoleTaskRouter.class);
        AsyncTaskServiceImpl service = asyncControls(mapper, router);
        when(mapper.updateFromInitTo(18L, AsyncTaskStatus.CANCEL.name(), "cancel")).thenReturn(1);
        when(mapper.updateFromBlockTo(18L, AsyncTaskStatus.CANCEL.name(), "cancel")).thenReturn(1);
        when(mapper.updateFromPauseTo(18L, AsyncTaskStatus.CANCEL.name(), "cancel")).thenReturn(1);
        try (MockedStatic<DmGlobalEventBus> events = mockStatic(DmGlobalEventBus.class)) {
            for (AsyncTaskStatus status : new AsyncTaskStatus[] { AsyncTaskStatus.INIT, AsyncTaskStatus.BLOCK, AsyncTaskStatus.PAUSE }) {
                DmExecAsyncTaskDO task = new DmExecAsyncTaskDO();
                task.setId(18L);
                task.setStatus(status);
                task.setConsoleInstanceId("dead-console");
                when(mapper.queryById(18L)).thenReturn(task);

                service.cancelTask(18L, "cancel");

                assertEquals(AsyncTaskStatus.CANCEL, task.getStatus());
                events.verify(() -> DmGlobalEventBus.triggerDmAsyncEvent(task));
            }
        }

        verifyNoInteractions(router);
    }

    @Test
    public void shouldNotPublishCancellationWhenInactiveTaskStartsConcurrently() {
        DmExecAsyncTaskMapper mapper = mock(DmExecAsyncTaskMapper.class);
        ConsoleTaskRouter router = mock(ConsoleTaskRouter.class);
        AsyncTaskServiceImpl service = asyncControls(mapper, router);
        try (MockedStatic<DmGlobalEventBus> events = mockStatic(DmGlobalEventBus.class)) {
            for (AsyncTaskStatus status : new AsyncTaskStatus[] { AsyncTaskStatus.INIT, AsyncTaskStatus.BLOCK, AsyncTaskStatus.PAUSE }) {
                DmExecAsyncTaskDO task = new DmExecAsyncTaskDO();
                task.setId(18L);
                task.setStatus(status);
                task.setConsoleInstanceId("dead-console");
                when(mapper.queryById(18L)).thenReturn(task);
                doAnswer(invocation -> {
                    task.setStatus(AsyncTaskStatus.RUNNING);
                    return 0;
                }).when(mapper).updateFromInitTo(18L, AsyncTaskStatus.CANCEL.name(), "cancel");
                doAnswer(invocation -> {
                    task.setStatus(AsyncTaskStatus.RUNNING);
                    return 0;
                }).when(mapper).updateFromBlockTo(18L, AsyncTaskStatus.CANCEL.name(), "cancel");
                doAnswer(invocation -> {
                    task.setStatus(AsyncTaskStatus.RUNNING);
                    return 0;
                }).when(mapper).updateFromPauseTo(18L, AsyncTaskStatus.CANCEL.name(), "cancel");

                service.cancelTask(18L, "cancel");

                assertEquals(AsyncTaskStatus.RUNNING, task.getStatus());
            }

            events.verifyNoInteractions();
        }

        verifyNoInteractions(router);
        verify(mapper, never()).updateStatusTo(anyLong(), anyString(), anyString());
    }

    @Test
    public void shouldKeepRunningAsyncControlOnItsOwner() {
        DmExecAsyncTaskMapper mapper = mock(DmExecAsyncTaskMapper.class);
        ConsoleTaskRouter router = mock(ConsoleTaskRouter.class);
        AsyncTaskServiceImpl service = asyncControls(mapper, router);
        DmExecAsyncTaskDO task = new DmExecAsyncTaskDO();
        task.setId(18L);
        task.setStatus(AsyncTaskStatus.RUNNING);
        task.setConsoleInstanceId("original-console");
        when(mapper.queryById(18L)).thenReturn(task);
        when(router.forwardAsyncControl(any(), any(ConsoleTaskControlAction.class), anyString())).thenReturn(true);
        try (MockedStatic<DmGlobalEventBus> events = mockStatic(DmGlobalEventBus.class)) {
            service.cancelTask(18L, "cancel");
            service.pauseTask(18L, "pause");

            assertEquals(AsyncTaskStatus.RUNNING, task.getStatus());
            verify(router).forwardAsyncControl(task, ConsoleTaskControlAction.CANCEL_ASYNC, "cancel");
            verify(router).forwardAsyncControl(task, ConsoleTaskControlAction.PAUSE_ASYNC, "pause");
            events.verifyNoInteractions();
        }

        verify(mapper, never()).updateFromRunningTo(anyLong(), anyString(), anyString());
        verify(mapper, never()).updateStatusTo(anyLong(), anyString(), anyString());
    }

    @Test
    public void shouldPauseBlockedAsyncTaskLocallyOnlyAfterSuccessfulCas() {
        DmExecAsyncTaskMapper mapper = mock(DmExecAsyncTaskMapper.class);
        ConsoleTaskRouter router = mock(ConsoleTaskRouter.class);
        AsyncTaskServiceImpl service = asyncControls(mapper, router);
        DmExecAsyncTaskDO task = new DmExecAsyncTaskDO();
        task.setId(18L);
        task.setStatus(AsyncTaskStatus.BLOCK);
        task.setConsoleInstanceId("dead-console");
        when(mapper.queryById(18L)).thenReturn(task);
        when(mapper.updateFromBlockTo(18L, AsyncTaskStatus.PAUSE.name(), "pause")).thenReturn(1);
        try (MockedStatic<DmGlobalEventBus> events = mockStatic(DmGlobalEventBus.class)) {
            service.pauseTask(18L, "pause");

            assertEquals(AsyncTaskStatus.PAUSE, task.getStatus());
            events.verify(() -> DmGlobalEventBus.triggerDmAsyncEvent(task));
            events.clearInvocations();
            task.setStatus(AsyncTaskStatus.BLOCK);
            doAnswer(invocation -> {
                task.setStatus(AsyncTaskStatus.RUNNING);
                return 0;
            }).when(mapper).updateFromBlockTo(18L, AsyncTaskStatus.PAUSE.name(), "pause");

            service.pauseTask(18L, "pause");

            assertEquals(AsyncTaskStatus.RUNNING, task.getStatus());
            events.verifyNoInteractions();
        }

        verifyNoInteractions(router);
    }

    @Test
    public void shouldIgnoreQueuedTransitioningAndFinishedAsyncControlWithoutContactingItsOwner() {
        DmExecAsyncTaskMapper mapper = mock(DmExecAsyncTaskMapper.class);
        ConsoleTaskRouter router = mock(ConsoleTaskRouter.class);
        AsyncTaskServiceImpl service = asyncControls(mapper, router);
        try (MockedStatic<DmGlobalEventBus> events = mockStatic(DmGlobalEventBus.class)) {
            for (AsyncTaskStatus status : new AsyncTaskStatus[] { AsyncTaskStatus.WAIT_START, AsyncTaskStatus.PAUSING, AsyncTaskStatus.CANCELING, AsyncTaskStatus.FAILURE,
                                                                  AsyncTaskStatus.CANCEL, AsyncTaskStatus.COMPLETE }) {
                DmExecAsyncTaskDO task = new DmExecAsyncTaskDO();
                task.setId(18L);
                task.setStatus(status);
                task.setConsoleInstanceId("dead-console");
                when(mapper.queryById(18L)).thenReturn(task);

                service.cancelTask(18L, "cancel");
                service.pauseTask(18L, "pause");

                assertEquals(status, task.getStatus());
            }

            events.verifyNoInteractions();
        }

        verifyNoInteractions(router);
    }

    @Test
    public void shouldAggregateJobProgressWithLiveWorkerSnapshot() {
        DmExecAutoJobDO job = jobMapper.queryById(6L);
        job.setStatus(AutoExecJobStatus.EXECUTING);
        job.setWorkerSeqNumber("worker-1");

        DmSysWorkerMapper workerMapper = mock(DmSysWorkerMapper.class);
        DmSysWorkerDO worker = new DmSysWorkerDO();
        worker.setClusterId(2L);
        worker.setWorkerSeqNumber("worker-1");
        worker.setWorkerIp("127.0.0.1");
        worker.setUid("primary");
        when(workerMapper.queryConnectedByWsn("worker-1")).thenReturn(worker);
        SystemDal systemDal = mock(SystemDal.class);
        when(systemDal.workerMapper()).thenReturn(workerMapper);
        AutoExecRService execRService = mock(AutoExecRService.class);
        ReflectionTestUtils.setField(dispatchService, "systemDal", systemDal);
        ReflectionTestUtils.setField(dispatchService, "execRService", execRService);

        when(taskMapper.countByStatus(6L)).thenReturn(List.of( //
                statusCount(AutoExecTaskStatus.FINISH, 2), //
                statusCount(AutoExecTaskStatus.EXECUTING, 1), //
                statusCount(AutoExecTaskStatus.FAILED, 1), //
                statusCount(AutoExecTaskStatus.CANCELED, 1), //
                statusCount(AutoExecTaskStatus.WAIT_EXEC, 3) //
        ));

        DmExecAutoTaskDO runningTask = taskMapper.queryByQueryId("task-query");
        runningTask.setId(9L);
        runningTask.setExecOrder(4);
        runningTask.setStatus(AutoExecTaskStatus.EXECUTING);

        when(execRService.queryProgress(any(RSocketSendDTO.class), eq(6L)))
            .thenReturn(new AutoExecProgress("task-query", "batch-1", AutoExecPhase.CONVERTING, AutoExecProgressUnit.ROWS, 12000L, 80000L, false))
            .thenReturn(new AutoExecProgress("task-query", "batch-1", AutoExecPhase.CONVERTING, AutoExecProgressUnit.ROWS, 0L, 0L, false))
            .thenReturn(new AutoExecProgress("task-query", "batch-1", AutoExecPhase.QUERYING, AutoExecProgressUnit.ROWS, 50000L, null, false))
            .thenReturn(new AutoExecProgress("task-query", "batch-1", AutoExecPhase.EXECUTING, AutoExecProgressUnit.ROWS, 120000L, 100000L, true));

        DmAutoExecProgressVO exact = dispatchService.queryAutoExecProgress("approval-biz");
        assertEquals(Long.valueOf(6L), exact.getJobId());
        assertEquals(AutoExecJobStatus.EXECUTING, exact.getJobStatus());
        assertEquals(8, exact.getTotalTaskCount());
        assertEquals(2, exact.getFinishedTaskCount());
        assertEquals(1, exact.getFailedTaskCount());
        assertEquals(1, exact.getSkippedTaskCount());
        assertNotNull(exact.getCurrentTask());
        assertEquals(Long.valueOf(9L), exact.getCurrentTask().getTaskId());
        assertEquals(Integer.valueOf(4), exact.getCurrentTask().getExecuteOrder());
        assertEquals(AutoExecPhase.CONVERTING, exact.getCurrentTask().getPhase());
        assertEquals(AutoExecProgressUnit.ROWS, exact.getCurrentTask().getUnit());
        assertEquals(Long.valueOf(12000L), exact.getCurrentTask().getProcessedCount());
        assertEquals(Long.valueOf(80000L), exact.getCurrentTask().getTotalCount());
        assertFalse(exact.getCurrentTask().isEstimated());

        DmAutoExecProgressVO zeroTotal = dispatchService.queryAutoExecProgress("approval-biz");
        assertEquals(Long.valueOf(0L), zeroTotal.getCurrentTask().getTotalCount());
        assertFalse(zeroTotal.getCurrentTask().isEstimated());

        DmAutoExecProgressVO unknownTotal = dispatchService.queryAutoExecProgress("approval-biz");
        assertEquals(AutoExecPhase.QUERYING, unknownTotal.getCurrentTask().getPhase());
        assertNull(unknownTotal.getCurrentTask().getTotalCount());
        assertFalse(unknownTotal.getCurrentTask().isEstimated());

        job.setStatus(AutoExecJobStatus.PAUSING);
        DmAutoExecProgressVO exceededEstimate = dispatchService.queryAutoExecProgress("approval-biz");
        assertEquals(AutoExecJobStatus.PAUSING, exceededEstimate.getJobStatus());
        assertEquals(Long.valueOf(120000L), exceededEstimate.getCurrentTask().getProcessedCount());
        assertEquals(Long.valueOf(100000L), exceededEstimate.getCurrentTask().getTotalCount());
        assertTrue(exceededEstimate.getCurrentTask().isEstimated());
    }

    @Test
    public void shouldFallbackToPersistedExecutingTaskWhenWorkerProgressUnavailable() {
        assertNull(dispatchService.queryAutoExecProgress("missing-biz"));

        DmExecAutoJobDO job = jobMapper.queryById(6L);
        job.setStatus(AutoExecJobStatus.EXECUTING);
        job.setWorkerSeqNumber("worker-1");

        DmSysWorkerMapper workerMapper = mock(DmSysWorkerMapper.class);
        DmSysWorkerDO worker = new DmSysWorkerDO();
        worker.setClusterId(2L);
        worker.setWorkerSeqNumber("worker-1");
        worker.setWorkerIp("127.0.0.1");
        worker.setUid("primary");
        when(workerMapper.queryConnectedByWsn("worker-1")).thenReturn(worker);
        SystemDal systemDal = mock(SystemDal.class);
        when(systemDal.workerMapper()).thenReturn(workerMapper);
        AutoExecRService execRService = mock(AutoExecRService.class);
        ReflectionTestUtils.setField(dispatchService, "systemDal", systemDal);
        ReflectionTestUtils.setField(dispatchService, "execRService", execRService);

        DmExecAutoTaskDO persistedExecuting = new DmExecAutoTaskDO();
        persistedExecuting.setId(15L);
        persistedExecuting.setAutoExecJobId(6L);
        persistedExecuting.setExecOrder(3);
        persistedExecuting.setStatus(AutoExecTaskStatus.EXECUTING);
        when(taskMapper.queryFirstExecutingByJobId(6L)).thenReturn(persistedExecuting);
        when(taskMapper.countByStatus(6L)).thenReturn(List.of(statusCount(AutoExecTaskStatus.EXECUTING, 1)));

        // Worker RPC failure falls back to persisted executing statement without live counters.
        when(execRService.queryProgress(any(RSocketSendDTO.class), eq(6L))).thenThrow(new IllegalStateException("worker timeout"));
        DmAutoExecProgressVO rpcFailed = dispatchService.queryAutoExecProgress("approval-biz");
        assertNotNull(rpcFailed.getCurrentTask());
        assertEquals(Long.valueOf(15L), rpcFailed.getCurrentTask().getTaskId());
        assertEquals(Integer.valueOf(3), rpcFailed.getCurrentTask().getExecuteOrder());
        assertNull(rpcFailed.getCurrentTask().getPhase());
        assertNull(rpcFailed.getCurrentTask().getProcessedCount());

        // Stale live snapshot for an already finished statement must be ignored.
        DmExecAutoTaskDO finishedTask = taskMapper.queryByQueryId("task-query");
        finishedTask.setStatus(AutoExecTaskStatus.FINISH);
        reset(execRService);
        when(execRService.queryProgress(any(RSocketSendDTO.class), eq(6L))).thenReturn(AutoExecProgress.rows("task-query", "batch-1", AutoExecPhase.PUBLISHING, 10L, 10L));
        DmAutoExecProgressVO staleSnapshot = dispatchService.queryAutoExecProgress("approval-biz");
        assertEquals(Long.valueOf(15L), staleSnapshot.getCurrentTask().getTaskId());
        assertNull(staleSnapshot.getCurrentTask().getPhase());

        // Stale heartbeat (unknown execution) skips Worker RPC.
        reset(execRService);
        job.setLastReportTime(new Date(System.currentTimeMillis() - 6 * 60 * 1000));
        DmAutoExecProgressVO unknownExec = dispatchService.queryAutoExecProgress("approval-biz");
        assertEquals(Long.valueOf(15L), unknownExec.getCurrentTask().getTaskId());
        verifyNoInteractions(execRService);

        // Non-active jobs skip Worker RPC and report no current executing statement.
        job.setLastReportTime(new Date());
        for (AutoExecJobStatus inactive : new AutoExecJobStatus[] { AutoExecJobStatus.PACKAGING, AutoExecJobStatus.PAUSE, AutoExecJobStatus.FAILED, AutoExecJobStatus.FINISH,
                                                                    AutoExecJobStatus.TERMINATION }) {
            job.setStatus(inactive);
            DmAutoExecProgressVO progress = dispatchService.queryAutoExecProgress("approval-biz");
            assertNull(progress.getCurrentTask());
            if (inactive == AutoExecJobStatus.PACKAGING) {
                assertEquals(AutoExecJobStatus.INIT, progress.getJobStatus());
            } else {
                assertEquals(inactive, progress.getJobStatus());
            }
        }

        verifyNoInteractions(execRService);
    }

    @Test
    public void shouldListExportFilesWithEffectiveExpiryAndDownloadFlag() {
        ExecutionDal executionDal = (ExecutionDal) ReflectionTestUtils.getField(dispatchService, "execDal");
        DmExecAutoTaskFileMapper fileMapper = mock(DmExecAutoTaskFileMapper.class);
        when(executionDal.autoTaskFileMapper()).thenReturn(fileMapper);

        long now = System.currentTimeMillis();
        DmExecAutoTaskFileDO ready = exportFileRecord(101L, 9L, 1, "result-1.csv", "CSV", 512L, 20L, AutoExecTaskFileStatus.READY, now + 60_000L);
        DmExecAutoTaskFileDO expiredByTime = exportFileRecord(102L, 10L, 2, "result-2.csv", "CSV", 0L, 0L, AutoExecTaskFileStatus.READY, now - 1_000L);
        DmExecAutoTaskFileDO deleted = exportFileRecord(103L, 11L, 3, "result-3.csv", "CSV", 128L, 3L, AutoExecTaskFileStatus.DELETED, now - 60_000L);
        when(fileMapper.queryListByJobId(6L)).thenReturn(List.of(ready, expiredByTime, deleted));

        assertTrue(dispatchService.queryAutoExecExportFiles("missing-biz", true).isEmpty());

        List<DmAutoExecExportFileVO> forApplicant = dispatchService.queryAutoExecExportFiles("approval-biz", true);
        assertEquals(3, forApplicant.size());
        assertEquals(Long.valueOf(101L), forApplicant.get(0).getFileId());
        assertEquals(Integer.valueOf(1), forApplicant.get(0).getExecuteOrder());
        assertEquals(AutoExecTaskFileStatus.READY, forApplicant.get(0).getStatus());
        assertTrue(forApplicant.get(0).isDownloadable());

        assertEquals(Long.valueOf(102L), forApplicant.get(1).getFileId());
        assertEquals(AutoExecTaskFileStatus.EXPIRED, forApplicant.get(1).getStatus());
        assertFalse(forApplicant.get(1).isDownloadable());

        assertEquals(Long.valueOf(103L), forApplicant.get(2).getFileId());
        assertEquals(AutoExecTaskFileStatus.DELETED, forApplicant.get(2).getStatus());
        assertFalse(forApplicant.get(2).isDownloadable());

        List<DmAutoExecExportFileVO> forOtherUser = dispatchService.queryAutoExecExportFiles("approval-biz", false);
        assertEquals(AutoExecTaskFileStatus.READY, forOtherUser.get(0).getStatus());
        assertFalse(forOtherUser.get(0).isDownloadable());
    }

    private AutoExecTaskStatusCountDO statusCount(AutoExecTaskStatus status, int count) {
        AutoExecTaskStatusCountDO row = new AutoExecTaskStatusCountDO();
        row.setStatus(status);
        row.setTaskCount(count);
        return row;
    }

    private DmExecAutoTaskFileDO exportFileRecord(long id, long taskId, int order, String name, String format, long size, long rows, AutoExecTaskFileStatus status,
                                                  long expireTimeMs) {
        DmExecAutoTaskFileDO file = new DmExecAutoTaskFileDO();
        file.setId(id);
        file.setAutoExecTaskId(taskId);
        file.setExecOrder(order);
        file.setBatchId("batch-" + id);
        file.setWorkerSeqNumber("worker-1");
        file.setStorageType(ExportStorageType.LOCAL);
        file.setFileKey("ticket-export/key-" + id);
        file.setFileName(name);
        file.setFileFormat(format);
        file.setFileSize(size);
        file.setRowCount(rows);
        file.setStatus(status);
        file.setExpireTimeMs(expireTimeMs);
        return file;
    }

    private AsyncTaskServiceImpl asyncControls(DmExecAsyncTaskMapper mapper, ConsoleTaskRouter router) {
        ExecutionDal dal = mock(ExecutionDal.class);
        when(dal.asyncTaskMapper()).thenReturn(mapper);
        AsyncTaskServiceImpl service = new AsyncTaskServiceImpl();
        ReflectionTestUtils.setField(service, "executionDal", dal);
        ReflectionTestUtils.setField(service, "taskRouter", router);
        ReflectionTestUtils.setField(service, "scheduleTaskMap", Map.of());
        return service;
    }
}
