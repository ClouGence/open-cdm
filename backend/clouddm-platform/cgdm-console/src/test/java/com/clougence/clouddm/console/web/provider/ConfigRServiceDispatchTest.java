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

import static com.clougence.clouddm.api.console.sqlaudit.Type.SQL_END;
import static org.awaitility.Awaitility.await;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.io.*;
import java.lang.reflect.Type;
import java.net.SocketTimeoutException;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.apache.catalina.Context;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;
import org.slf4j.MDC;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.messaging.rsocket.RSocketRequester;
import org.springframework.messaging.rsocket.RSocketStrategies;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.web.servlet.DispatcherServlet;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.common.boot.UnifiedPostConstruct;
import com.clougence.clouddm.api.common.boot.UnifiedPostConstructUtils;
import com.clougence.clouddm.api.common.crypt.CryptService;
import com.clougence.clouddm.api.common.exception.ConsoleErrorCode;
import com.clougence.clouddm.api.common.exception.DmErrorCode;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.common.i18n.I18nDictionary;
import com.clougence.clouddm.api.console.autoexec.ExportFormat;
import com.clougence.clouddm.api.console.autoexec.ExportSettings;
import com.clougence.clouddm.api.console.autoexec.ExportStorageType;
import com.clougence.clouddm.api.console.configs.ConfigRService;
import com.clougence.clouddm.api.console.sqlaudit.SqlExecNotifyDTO;
import com.clougence.clouddm.api.console.sqlaudit.SqlStatus;
import com.clougence.clouddm.api.sidecar.session.execute.AsyncWaitResult;
import com.clougence.clouddm.api.sidecar.session.execute.ExecuteRService;
import com.clougence.clouddm.api.sidecar.session.execute.ResultList;
import com.clougence.clouddm.api.sidecar.session.execute.StatusDTO;
import com.clougence.clouddm.api.sidecar.status.WorkerStatusRService;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.comm.*;
import com.clougence.clouddm.comm.component.RSocketExceptionManager;
import com.clougence.clouddm.comm.component.RSocketRequestDispatcher;
import com.clougence.clouddm.comm.component.RSocketRequestManager;
import com.clougence.clouddm.comm.component.RSocketStopListener;
import com.clougence.clouddm.comm.component.client.RSocketClientAuthManager;
import com.clougence.clouddm.comm.component.impl.MainRequestDispatcher;
import com.clougence.clouddm.comm.component.impl.RSocketApiManager;
import com.clougence.clouddm.comm.component.server.RSocketServerSender;
import com.clougence.clouddm.comm.component.server.ServerSideRegistry;
import com.clougence.clouddm.comm.constants.rsocket.RSocketLogNames;
import com.clougence.clouddm.comm.constants.worker.WorkerConnStatus;
import com.clougence.clouddm.comm.model.*;
import com.clougence.clouddm.comm.model.auth.ConnAuthDTO;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;
import com.clougence.clouddm.comm.model.rsocket.RSocketRegisterInfo;
import com.clougence.clouddm.comm.util.RSocketRespUtil;
import com.clougence.clouddm.component.resultfile.FileResultSetInputStream;
import com.clougence.clouddm.component.resultfile.FileResultSetOutputStream;
import com.clougence.clouddm.component.resultfile.ResultDataTag;
import com.clougence.clouddm.component.resultfile.ResultSetOverflowException;
import com.clougence.clouddm.console.web.component.approval.ApprovalStarter;
import com.clougence.clouddm.console.web.component.approval.impl.ApprovalProviderServiceImpl;
import com.clougence.clouddm.console.web.component.approval.model.AuthorizedExportFile;
import com.clougence.clouddm.console.web.component.cluster.ConsoleBulkConnectionOwnership;
import com.clougence.clouddm.console.web.component.cluster.ConsoleBulkFileRouter;
import com.clougence.clouddm.console.web.component.cluster.ConsoleClusterService;
import com.clougence.clouddm.console.web.component.cluster.ConsoleInternalClient;
import com.clougence.clouddm.console.web.component.cluster.model.*;
import com.clougence.clouddm.console.web.component.config.*;
import com.clougence.clouddm.console.web.component.dsconfig.DmDsConfigService;
import com.clougence.clouddm.console.web.component.execute.AsyncTaskService;
import com.clougence.clouddm.console.web.component.execute.control.ConsoleTaskRouter;
import com.clougence.clouddm.console.web.component.execute.impl.QueryServiceImpl;
import com.clougence.clouddm.console.web.component.execute.model.ConsoleTaskControlAction;
import com.clougence.clouddm.console.web.component.execute.model.ConsoleTaskControlRequest;
import com.clougence.clouddm.console.web.constants.ConsoleInternalPaths;
import com.clougence.clouddm.console.web.constants.LoginAuthType;
import com.clougence.clouddm.console.web.controller.approval.ApprovalController;
import com.clougence.clouddm.console.web.controller.cluster.ClusterController;
import com.clougence.clouddm.console.web.controller.cluster.ConsoleInternalController;
import com.clougence.clouddm.console.web.global.events.DmGlobalEventBus;
import com.clougence.clouddm.console.web.global.exception.GlobalExceptionHandler;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.global.notify.DmWorkerRegisterNotify;
import com.clougence.clouddm.console.web.global.rsocket.*;
import com.clougence.clouddm.console.web.global.ws.WsChannel;
import com.clougence.clouddm.console.web.global.ws.WsType;
import com.clougence.clouddm.console.web.model.fo.UpdateUserEmailWithPwdFO;
import com.clougence.clouddm.console.web.model.fo.UpdateUserPhoneWithPwdFO;
import com.clougence.clouddm.console.web.model.fo.UpsertUserConfigFO;
import com.clougence.clouddm.console.web.model.lo.UpsertUserConfigLO;
import com.clougence.clouddm.console.web.service.approval.ApprovalControlService;
import com.clougence.clouddm.console.web.service.approval.TicketExportDownloadService;
import com.clougence.clouddm.console.web.service.auth.RdpUserService;
import com.clougence.clouddm.console.web.service.cluster.WorkerServiceImpl;
import com.clougence.clouddm.console.web.service.login.LoginDefService;
import com.clougence.clouddm.console.web.service.login.LoginStarter;
import com.clougence.clouddm.console.web.service.security.AuditService;
import com.clougence.clouddm.console.web.util.DmDsUtils;
import com.clougence.clouddm.console.web.util.RdpAuthUtils;
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.access.ExecutionDal;
import com.clougence.clouddm.platform.dal.access.ObjectQueryDao;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.access.entry.DsEntry;
import com.clougence.clouddm.platform.dal.access.impl.ObjectQueryDaoImpl;
import com.clougence.clouddm.platform.dal.mapper.auth.DmAuthRoleMapper;
import com.clougence.clouddm.platform.dal.mapper.auth.DmAuthUserMapper;
import com.clougence.clouddm.platform.dal.mapper.execution.DmExecAsyncTaskMapper;
import com.clougence.clouddm.platform.dal.mapper.execution.DmExecSessionMapper;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysClusterMapper;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysConsoleMapper;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysUserConfMapper;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysWorkerMapper;
import com.clougence.clouddm.platform.dal.model.ResourceType;
import com.clougence.clouddm.platform.dal.model.auth.AccountBindType;
import com.clougence.clouddm.platform.dal.model.auth.AccountType;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthRoleDO;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecAsyncTaskDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecSessionDO;
import com.clougence.clouddm.platform.dal.model.monitor.AuditType;
import com.clougence.clouddm.platform.dal.model.monitor.SecurityLevel;
import com.clougence.clouddm.platform.dal.model.system.*;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.LifeSpiRequest;
import com.clougence.clouddm.sdk.approval.ApprovalProvider;
import com.clougence.clouddm.sdk.approval.ApprovalProviderSpi;
import com.clougence.clouddm.sdk.execute.dsconf.Serialization;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.QueryResultConf;
import com.clougence.clouddm.sdk.execute.session.SessionContextDTO;
import com.clougence.clouddm.sdk.execute.session.result.ReaderOptions;
import com.clougence.clouddm.sdk.security.login.LoginProvider;
import com.clougence.clouddm.sdk.security.login.LoginProviderSpi;
import com.clougence.clouddm.sdk.security.login.LoginRequest;
import com.clougence.clouddm.sdk.security.login.LoginResponse;
import com.clougence.clouddm.sdk.service.config.ConsoleConfigService;
import com.clougence.clouddm.sdk.service.secrules.Requester;
import com.clougence.rdp.service.RdpNotifyService;
import com.clougence.rdp.service.RdpOpAuditService;
import com.clougence.rdp.service.impl.RdpUserServiceImpl;
import com.clougence.rdp.service.model.UserConfigMO;
import com.clougence.utils.JsonUtils;
import com.fasterxml.jackson.databind.ObjectReader;

import io.rsocket.ConnectionSetupPayload;
import io.rsocket.RSocket;
import io.rsocket.SocketAcceptor;
import io.rsocket.exceptions.ApplicationErrorException;
import io.rsocket.exceptions.ConnectionErrorException;
import io.rsocket.exceptions.RejectedSetupException;
import io.rsocket.transport.netty.server.CloseableChannel;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * Sends the 1 argument fetchDsConfig request that the sidecar AutoExecJob sends, through the console RSocket registry and
 * MainRequestDispatcher, and checks that the response carries the plugin serialization provider the sidecar needs to decode it.
 */
public class ConfigRServiceDispatchTest {

    @Serialization(provider = "test-ds")
    public static class PluginDsConfig extends DataSourceConfig {
    }

    @Test
    public void objectQueriesReadCurrentUserAndRoleWithoutCaching() {
        AuthDal authDal = mock(AuthDal.class);
        DmAuthUserMapper users = mock(DmAuthUserMapper.class);
        DmAuthRoleMapper roles = mock(DmAuthRoleMapper.class);
        when(authDal.userMapper()).thenReturn(users);
        when(authDal.roleMapper()).thenReturn(roles);
        ObjectQueryDaoImpl dao = new ObjectQueryDaoImpl();
        ReflectionTestUtils.setField(dao, "authDal", authDal);

        DmAuthUserDO user = new DmAuthUserDO();
        user.setId(1L);
        user.setUid("user");
        user.setRoleId(2L);
        user.setUsername("before");
        user.setAccessKey("ak");
        user.setAccountType(AccountType.PRIMARY_ACCOUNT);
        when(users.queryByUid("user")).thenReturn(user);
        when(users.queryById(1L)).thenReturn(user);
        when(users.queryByAccessKey("ak")).thenReturn(user);

        DmAuthRoleDO role = new DmAuthRoleDO();
        role.setRoleName("before-role");
        when(roles.selectById(2L)).thenReturn(role);
        assertEquals("before", dao.queryByUid("user").getUserName());
        assertEquals("before-role", dao.queryByUserNumberId(1L).getRoleName());
        assertEquals("before", dao.queryByAk("ak").getUserName());

        user.setUsername("after");
        role.setRoleName("after-role");
        assertEquals("after", dao.queryByUid("user").getUserName());
        assertEquals("after-role", dao.queryByUserNumberId(1L).getRoleName());
        assertEquals("after", dao.queryByAk("ak").getUserName());
        when(users.queryByUid("user")).thenReturn(null);
        when(users.queryById(1L)).thenReturn(null);
        when(users.queryByAccessKey("ak")).thenReturn(null);
        assertNull(dao.queryByUid("user"));
        assertNull(dao.queryByUserNumberId(1L));
        assertNull(dao.queryByAk("ak"));
    }

    @Test
    public void ownershipChecksReadWorkerAndClusterChangesWithoutCaching() {
        SystemDal systemDal = mock(SystemDal.class);
        DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
        DmSysClusterMapper clusters = mock(DmSysClusterMapper.class);
        when(systemDal.workerMapper()).thenReturn(workers);
        when(systemDal.clusterMapper()).thenReturn(clusters);
        ObjectQueryDaoImpl dao = new ObjectQueryDaoImpl();
        ReflectionTestUtils.setField(dao, "systemDal", systemDal);
        ReflectionTestUtils.setField(dao, "i18nDictionary", mock(I18nDictionary.class));

        DmSysWorkerDO worker = new DmSysWorkerDO();
        worker.setId(1L);
        worker.setWorkerSeqNumber("worker");
        worker.setUid("owner");
        when(workers.selectById(1L)).thenReturn(worker);
        when(workers.getByWsn("worker")).thenReturn(worker);

        DmSysClusterDO cluster = new DmSysClusterDO();
        cluster.setUid("owner");
        when(clusters.selectById(2L)).thenReturn(cluster);
        dao.ownWorker("owner", 1L);
        dao.ownCluster("owner", 2L);
        assertEquals("owner", dao.queryByWsn("worker").getOwnerUid());

        worker.setUid("new-owner");
        cluster.setUid("new-owner");
        try {
            dao.ownWorker("owner", 1L);
            fail("ownership check must reject stale or missing objects");
        } catch (ErrorMessageException expected) {
            assertEquals(DmErrorCode.O_AUTHORITY.code(), expected.getErrorCode());
        }
        try {
            dao.ownCluster("owner", 2L);
            fail("ownership check must reject stale or missing objects");
        } catch (ErrorMessageException expected) {
            assertEquals(DmErrorCode.O_AUTHORITY.code(), expected.getErrorCode());
        }
        dao.ownWorker("new-owner", 1L);
        dao.ownCluster("new-owner", 2L);
        assertEquals("new-owner", dao.queryByWsn("worker").getOwnerUid());

        when(workers.selectById(1L)).thenReturn(null);
        when(workers.getByWsn("worker")).thenReturn(null);
        when(clusters.selectById(2L)).thenReturn(null);
        try {
            dao.ownWorker("new-owner", 1L);
            fail("ownership check must reject stale or missing objects");
        } catch (ErrorMessageException expected) {
            assertEquals(DmErrorCode.O_DATA.code(), expected.getErrorCode());
        }
        try {
            dao.ownCluster("new-owner", 2L);
            fail("ownership check must reject stale or missing objects");
        } catch (ErrorMessageException expected) {
            assertEquals(DmErrorCode.O_DATA.code(), expected.getErrorCode());
        }
        assertNull(dao.queryByWsn("worker"));
    }

    @Test
    public void consoleClusterProtocolKeepsItsExistingWireValues() {
        assertArrayEquals(new String[] { "PAUSE_ASYNC", "CANCEL_ASYNC" }, Arrays.stream(ConsoleTaskControlAction.values()).map(Enum::name).toArray(String[]::new));
        assertArrayEquals(new String[] { "STARTING", "READY", "DRAINING" }, Arrays.stream(ConsoleLeaseState.values()).map(Enum::name).toArray(String[]::new));
        assertEquals("X-Cdm-Origin", ConsoleInternalClient.HEADER_ORIGIN);
        assertEquals("X-Cdm-Target", ConsoleInternalClient.HEADER_TARGET);
        assertEquals("X-Cdm-Time", ConsoleInternalClient.HEADER_TIME);
        assertEquals("X-Cdm-Nonce", ConsoleInternalClient.HEADER_NONCE);
        assertEquals("X-Cdm-Deadline", ConsoleInternalClient.HEADER_DEADLINE);
        assertEquals("X-Cdm-Signature", ConsoleInternalClient.HEADER_SIGNATURE);
        assertEquals("EXECUTION_UNKNOWN", RSocketRespCode.EXECUTION_UNKNOWN.getCode());
        assertEquals("OWNER_CHANGED_NOT_DISPATCHED", RSocketRespCode.OWNER_CHANGED_NOT_DISPATCHED.getCode());
        assertEquals("QUERY_SESSION_INTERRUPTED", DmErrorCode.QUERY_SESSION_INTERRUPTED.code());
        assertEquals("INTERRUPTED", DmExecSessionDO.INTERRUPTED_BATCH_ID);
    }

    @Test
    public void taskControlRejectsNullAndUnknownWireActionsBeforeDispatch() throws Exception {
        ConsoleInternalClient internalClient = mock(ConsoleInternalClient.class);
        when(internalClient.verify(any(HttpServletRequest.class), anyString())).thenReturn("console-a");
        ExecutionDal executionDal = mock(ExecutionDal.class);
        AsyncTaskService tasks = mock(AsyncTaskService.class);
        ConsoleInternalController controller = new ConsoleInternalController();
        ReflectionTestUtils.setField(controller, "internalClient", internalClient);
        ReflectionTestUtils.setField(controller, "executionDal", executionDal);
        ReflectionTestUtils.setField(controller, "asyncTasks", tasks);
        controller.init();
        try {
            MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
            for (Object action : Arrays.asList(null, "UNKNOWN_ACTION", "pause_async", "PAUSE", "CANCEL", "", 0, 1, true)) {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("action", action);
                payload.put("taskId", 42L);
                payload.put("locale", "en-US");
                String body = JsonUtils.toJson(new ConsoleInternalRequest(ConsoleInternalAction.CONTROL_TASK, payload));
                mvc.perform(post(ConsoleInternalPaths.DISPATCH).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
            }

            List<String> invalidBodies = List.of( //
                    "{}", //
                    "[]", //
                    "{", //
                    "{\"action\":\"UNKNOWN\",\"payload\":{}}", //
                    "{\"action\":0,\"payload\":{}}", //
                    "{\"action\":\"CONTROL_TASK\",\"payload\":[]}" //
            );

            for (String invalid : invalidBodies) {
                mvc.perform(post(ConsoleInternalPaths.DISPATCH).contentType(MediaType.APPLICATION_JSON).content(invalid)).andExpect(status().isBadRequest());
            }

            verifyNoInteractions(executionDal, tasks);
        } finally {
            controller.stop();
        }
    }

    @Test(timeout = 10000)
    public void typedTaskControlRoundTripsThroughTheExistingJsonAndHttpProtocol() throws Exception {
        ConsoleClusterService origin = mock(ConsoleClusterService.class);
        when(origin.getInstanceId()).thenReturn("console-a");
        DmSysConsoleDO target = new DmSysConsoleDO();
        target.setInstanceId("console-b");
        when(origin.findAliveByConsoleInstanceId("console-b")).thenReturn(target);
        when(origin.getConsoleInstanceId()).thenReturn("console-a");
        ConsoleInternalClient internalClient = mock(ConsoleInternalClient.class);
        when(internalClient.verify(any(HttpServletRequest.class), anyString())).thenReturn("console-a");
        ConsoleTaskRouter router = new ConsoleTaskRouter();
        ReflectionTestUtils.setField(router, "cluster", origin);
        ReflectionTestUtils.setField(router, "internalClient", internalClient);

        ConsoleClusterService receiver = mock(ConsoleClusterService.class);
        when(receiver.getInstanceId()).thenReturn("console-b");
        when(receiver.getConsoleInstanceId()).thenReturn("console-b");
        DmExecAsyncTaskDO task = new DmExecAsyncTaskDO();
        task.setId(42L);
        task.setConsoleInstanceId("console-b");
        DmExecAsyncTaskMapper mapper = mock(DmExecAsyncTaskMapper.class);
        when(mapper.queryById(42L)).thenReturn(task);
        ExecutionDal executionDal = mock(ExecutionDal.class);
        when(executionDal.asyncTaskMapper()).thenReturn(mapper);
        AsyncTaskService tasks = mock(AsyncTaskService.class);
        ConsoleInternalController controller = new ConsoleInternalController();
        ReflectionTestUtils.setField(controller, "cluster", receiver);
        ReflectionTestUtils.setField(controller, "internalClient", internalClient);
        ReflectionTestUtils.setField(controller, "executionDal", executionDal);
        ReflectionTestUtils.setField(controller, "asyncTasks", tasks);
        controller.init();
        try {
            MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
            List<String> transmitted = new ArrayList<>();
            when(internalClient.post(eq(target), eq(ConsoleInternalPaths.DISPATCH), any(ConsoleInternalRequest.class), anyLong())).thenAnswer(invocation -> {
                ConsoleInternalRequest request = invocation.getArgument(2);
                String body = JsonUtils.toJson(request);
                transmitted.add(((ConsoleTaskControlRequest) request.getPayload()).getAction());
                String deadline = String.valueOf((long) invocation.getArgument(3));
                MvcResult pending = mvc.perform(post(ConsoleInternalPaths.DISPATCH) //
                    .contentType(MediaType.APPLICATION_JSON) //
                    .content(body) //
                    .header(ConsoleInternalClient.HEADER_DEADLINE, deadline)) //
                    .andExpect(request().asyncStarted()) //
                    .andReturn();

                mvc.perform(asyncDispatch(pending)).andExpect(status().isOk()).andExpect(content().string("null"));
                return "null";
            });

            assertTrue(router.forwardAsyncControl(task, ConsoleTaskControlAction.PAUSE_ASYNC, "pause request"));
            assertTrue(router.forwardAsyncControl(task, ConsoleTaskControlAction.CANCEL_ASYNC, "cancel request"));
            assertEquals(List.of("PAUSE_ASYNC", "CANCEL_ASYNC"), transmitted);
            verify(tasks).pauseTask(42L, "pause request");
            verify(tasks).cancelTask(42L, "cancel request");
            verifyNoMoreInteractions(tasks);
        } finally {
            controller.stop();
        }
    }

    @Test
    public void userEventUsesTheSameDispatchEndpointAndBroadcastsLocally() throws Exception {
        ConsoleInternalClient internalClient = mock(ConsoleInternalClient.class);
        when(internalClient.verify(any(HttpServletRequest.class), anyString())).thenReturn("console-a");
        WsChannel channels = mock(WsChannel.class);
        ConsoleInternalController controller = new ConsoleInternalController();
        ReflectionTestUtils.setField(controller, "internalClient", internalClient);
        ReflectionTestUtils.setField(controller, "channels", channels);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();

        ConsoleNotification notification = new ConsoleNotification();
        notification.setUid("user-1");
        notification.setType(WsType.WS_RES_EXPORT_EVENT);
        notification.setData(Map.of("stage", "COMPLETE"));
        String body = JsonUtils.toJson(new ConsoleInternalRequest(ConsoleInternalAction.DELIVER_USER_EVENT, notification));
        MvcResult pending = mvc.perform(post(ConsoleInternalPaths.DISPATCH).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(pending)).andExpect(status().isOk()).andExpect(content().string(""));
        verify(channels).broadcastLocal(WsType.WS_RES_EXPORT_EVENT, "user-1", Map.of("stage", "COMPLETE"));

        notification.setType(null);
        String invalid = JsonUtils.toJson(new ConsoleInternalRequest(ConsoleInternalAction.DELIVER_USER_EVENT, notification));
        mvc.perform(post(ConsoleInternalPaths.DISPATCH).contentType(MediaType.APPLICATION_JSON).content(invalid)).andExpect(status().isBadRequest());
        doThrow(new IllegalArgumentException("invalid signature")).when(internalClient).verify(any(HttpServletRequest.class), eq(body));
        mvc.perform(post(ConsoleInternalPaths.DISPATCH).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        verifyNoMoreInteractions(channels);
    }

    @Test
    public void sidecarFetchDsConfigByDsIdReturnsPluginConfig() throws Exception {
        DmDsConfigService dsConfigService = mock(DmDsConfigService.class);
        when(dsConfigService.fetchDsConfigFromExists(42L)).thenReturn(new PluginDsConfig());
        ConfigRServiceProvider provider = new ConfigRServiceProvider();
        ReflectionTestUtils.setField(provider, "dsConfigService", dsConfigService);
        RSocketApiManager.scanAllApiAndRegister( //
                getClass().getClassLoader(), //
                "com.clougence.clouddm.console.web.provider", //
                type -> type == ConfigRServiceProvider.class ? provider : null //
        );

        List<String> encodeProviders = new ArrayList<>();
        RSocketSerialization serialization = new RSocketSerialization() {

            @Override
            public String encode(String provider, Object argData) {
                encodeProviders.add(provider);
                return JsonUtils.toJson(argData);
            }

            @Override
            public Object decode(String provider, String jsonData, Type tryType) {
                return RSocketSerializationImpl.DEFAULT.decode(provider, jsonData, tryType);
            }
        };
        CompletableFuture<RSocketRespDTO<?>> sentBack = new CompletableFuture<>();
        RSocketRequestManager requestManager = mock(RSocketRequestManager.class);
        doAnswer(invocation -> sentBack.complete(invocation.getArgument(0))).when(requestManager).sendAsyncResultBack(any());
        MainRequestDispatcher dispatcher = new MainRequestDispatcher(requestManager, throwable -> {
        }, serialization, (request, requester) -> {
        });

        RSocketRequestWrapperDTO request = new RSocketRequestWrapperDTO();
        request.setRequestId("fetch-ds-config");
        request.setRSocketDirectionType(RSocketDirectionType.CLIENT_TO_SERVER);
        request.setApiFullMethodName(ConfigRService.class.getCanonicalName() + ".fetchDsConfig");
        request.setParamJsonValues(new ArrayList<>(List.of(JsonUtils.toJson(new RSocketParam(null, JsonUtils.toJson(42L))))));
        dispatcher.dispatchByRouteName(request, null);

        RSocketRespDTO<?> response = sentBack.get(20, TimeUnit.SECONDS);
        assertEquals(response.getMsg(), RSocketRespCode.SUCCESS.getCode(), response.getCode());
        verify(dsConfigService).fetchDsConfigFromExists(42L);
        RSocketParam result = JsonUtils.toObj(String.valueOf(response.getData()), RSocketParam.class);
        assertEquals("test-ds", result.getSerializer());
        assertEquals(List.of("test-ds"), encodeProviders);
    }

    @Test
    public void invalidWorkerCredentialsNeverClaimAnOwner() {
        for (String invalidField : List.of("ak", "sk")) {
            AuthDal authDal = mock(AuthDal.class);
            SystemDal systemDal = mock(SystemDal.class);
            DmAuthUserMapper users = mock(DmAuthUserMapper.class);
            DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
            when(authDal.userMapper()).thenReturn(users);
            when(systemDal.workerMapper()).thenReturn(workers);

            DmAuthUserDO user = new DmAuthUserDO();
            user.setUid("test-user");
            user.setSecretKey(CryptService.INSTANCE.encryptUseDefaultKeyAndSalt("test-secret"));
            when(users.queryByAccessKey("test-ak")).thenReturn(user);

            DmSysWorkerDO worker = new DmSysWorkerDO();
            worker.setUid("test-user");
            worker.setWorkerSeqNumber("test-worker");
            worker.setOwnerInstanceId("original-owner");
            worker.setConnectionGeneration(7);
            when(workers.getByWsn("test-worker")).thenReturn(worker);

            ConnAuthDTO auth = new ConnAuthDTO();
            auth.setAk("test-ak");
            auth.setSk("test-secret");
            auth.setWsn("test-worker");
            auth.setIp("127.0.0.1");
            if ("ak".equals(invalidField)) {
                auth.setAk("wrong-ak");
            } else {
                auth.setSk("wrong-secret");
            }

            ConsoleClusterService cluster = mock(ConsoleClusterService.class);
            RSocketExceptionManager errors = mock(RSocketExceptionManager.class);
            DmServerSideRegistry registry = new DmServerSideRegistry(authDal, systemDal, mock(ExecutionDal.class), List.of(), cluster, errors);
            ConnectionSetupPayload setup = mock(ConnectionSetupPayload.class);
            when(setup.getDataUtf8()).thenReturn(JsonUtils.toJson(auth));
            SocketAcceptor acceptor = mock(SocketAcceptor.class);
            DmConsoleSAInterceptor interceptor = new DmConsoleSAInterceptor(registry);
            try {
                interceptor.apply(acceptor).accept(setup, mock(RSocket.class)).block(Duration.ofSeconds(5));
                fail("invalid worker credentials must be rejected");
            } catch (RejectedSetupException expected) {
                assertEquals("worker credentials are invalid", expected.getMessage());
            }

            verify(acceptor, never()).accept(any(), any());
            verify(workers, never()).lockByWsn(anyString());
            verify(workers, never()).updateConnectionByWsn(any());
            verifyNoInteractions(errors);
            assertEquals("original-owner", worker.getOwnerInstanceId());
            assertEquals(7, worker.getConnectionGeneration());
        }
    }

    @Test(timeout = 15000)
    public void reusedAuthenticationReadersKeepConcurrentConnectionDtosIndependent() throws Exception {
        ServerSideRegistry registry = mock(ServerSideRegistry.class);
        DmConsoleSAInterceptor interceptor = new DmConsoleSAInterceptor(registry);
        ConnSetupProcessor processor = new ConnSetupProcessor(registry);
        ObjectReader interceptorReader = (ObjectReader) ReflectionTestUtils.getField(interceptor, "authReader");
        ObjectReader setupReader = (ObjectReader) ReflectionTestUtils.getField(processor, "authReader");
        assertNotNull(interceptorReader);
        assertNotNull(setupReader);
        Set<ConnAuthDTO> identities = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
        ExecutorService executor = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<?>> requests = new ArrayList<>();
            for (int worker = 0; worker < 8; worker++) {
                int workerId = worker;
                requests.add(executor.submit(() -> {
                    start.await();
                    for (int round = 0; round < 16; round++) {
                        String value = workerId + "-" + round;
                        String json = "{\"ak\":\"ak-" + value + "\",\"sk\":\"sk-" + value + "\",\"wsn\":\"worker-" + value + "\",\"ip\":\"127.0.0.1\",\"sendAuthTimeMs\":" + round
                                      + "}";
                        for (ObjectReader reader : List.of(interceptorReader, setupReader)) {
                            ConnAuthDTO first = reader.readValue(json);
                            ConnAuthDTO second = reader.readValue(json);
                            assertTrue(identities.add(first));
                            assertTrue(identities.add(second));
                            assertNotSame(first, second);
                            assertEquals("ak-" + value, first.getAk());
                            assertEquals("sk-" + value, first.getSk());
                            assertEquals("worker-" + value, first.getWsn());
                            assertEquals("127.0.0.1", first.getIp());
                            assertEquals(round, first.getSendAuthTimeMs());
                            first.setAk("changed locally");
                            assertEquals("ak-" + value, second.getAk());
                        }
                    }
                    return null;
                }));
            }

            start.countDown();
            for (Future<?> request : requests) {
                request.get(10, TimeUnit.SECONDS);
            }

            assertEquals(512, identities.size());
            assertSame(interceptorReader, ReflectionTestUtils.getField(interceptor, "authReader"));
            assertSame(setupReader, ReflectionTestUtils.getField(processor, "authReader"));
            verifyNoInteractions(registry);
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    public void reusedInterceptorReaderPreservesAuthenticationAndParsingErrorClassification() {
        ServerSideRegistry registry = mock(ServerSideRegistry.class);
        DmConsoleSAInterceptor interceptor = new DmConsoleSAInterceptor(registry);
        ObjectReader reader = (ObjectReader) ReflectionTestUtils.getField(interceptor, "authReader");
        SocketAcceptor downstream = mock(SocketAcceptor.class);
        RSocket socket = mock(RSocket.class);
        when(downstream.accept(any(), eq(socket))).thenReturn(Mono.just(socket));
        SocketAcceptor acceptor = interceptor.apply(downstream);
        for (String worker : List.of("worker-a", "worker-b")) {
            ConnectionSetupPayload setup = mock(ConnectionSetupPayload.class);
            when(setup.getDataUtf8()).thenReturn("{\"ak\":\"ak\",\"sk\":\"sk\",\"wsn\":\"" + worker + "\",\"ip\":\"127.0.0.1\"}");
            assertSame(socket, acceptor.accept(setup, socket).block(Duration.ofSeconds(5)));
        }

        ArgumentCaptor<ConnAuthDTO> authenticated = ArgumentCaptor.forClass(ConnAuthDTO.class);
        verify(registry, times(2)).checkAuth(authenticated.capture());
        assertNotSame(authenticated.getAllValues().get(0), authenticated.getAllValues().get(1));
        assertEquals("worker-a", authenticated.getAllValues().get(0).getWsn());
        assertEquals("worker-b", authenticated.getAllValues().get(1).getWsn());
        for (String json : List.of("{", "{\"ak\":\"ak\",\"sk\":\"sk\",\"wsn\":\"worker\",\"ip\":\"127.0.0.1\",\"unknown\":true}")) {
            ConnectionSetupPayload setup = mock(ConnectionSetupPayload.class);
            when(setup.getDataUtf8()).thenReturn(json);
            try {
                acceptor.accept(setup, socket).block(Duration.ofSeconds(5));
                fail("malformed JSON and unknown fields must retain the setup parsing failure classification");
            } catch (ConnectionErrorException expected) {
                assertEquals("console is temporarily unavailable", expected.getMessage());
            }
        }

        ConnectionSetupPayload blankSecret = mock(ConnectionSetupPayload.class);
        when(blankSecret.getDataUtf8()).thenReturn("{\"ak\":\"ak\",\"sk\":\" \",\"wsn\":\"worker\",\"ip\":\"127.0.0.1\"}");
        try {
            acceptor.accept(blankSecret, socket).block(Duration.ofSeconds(5));
            fail("invalid credentials must remain a rejected setup");
        } catch (RejectedSetupException expected) {
            assertEquals("worker credentials are invalid", expected.getMessage());
        }

        verify(downstream, times(2)).accept(any(), eq(socket));
        verifyNoMoreInteractions(registry, downstream);
        assertSame(reader, ReflectionTestUtils.getField(interceptor, "authReader"));
    }

    @Test
    public void reusedSetupReaderPreservesRegistrationAndFailedConnectionCleanup() {
        ServerSideRegistry registry = mock(ServerSideRegistry.class);
        ConnSetupProcessor processor = new ConnSetupProcessor(registry);
        ObjectReader reader = (ObjectReader) ReflectionTestUtils.getField(processor, "authReader");
        RSocketRequester requester = mock(RSocketRequester.class);
        RSocket socket = mock(RSocket.class);
        when(requester.rsocket()).thenReturn(socket);
        when(socket.onClose()).thenReturn(Mono.never());
        for (String worker : List.of("worker-a", "worker-b")) {
            String json = "{\"ak\":\"ak\",\"sk\":\"sk\",\"wsn\":\"" + worker + "\",\"ip\":\"127.0.0.1\"}";
            Mono<Void> connected = ReflectionTestUtils.invokeMethod(processor, "channelConnect", requester, json);
            assertNotNull(connected);
            connected.block(Duration.ofSeconds(5));
        }

        ArgumentCaptor<RSocketRegisterInfo> registered = ArgumentCaptor.forClass(RSocketRegisterInfo.class);
        verify(registry, times(2)).register(registered.capture());
        assertNotSame(registered.getAllValues().get(0), registered.getAllValues().get(1));
        assertEquals("worker-a", registered.getAllValues().get(0).getWorkerSeqNumber());
        assertEquals("worker-b", registered.getAllValues().get(1).getWorkerSeqNumber());
        assertEquals("127.0.0.1", registered.getAllValues().get(0).getWorkerIp());
        verify(registry, never()).unRegister(any());
        verify(socket, never()).dispose();
        List<String> invalidSetups = List.of( //
                "{", //
                "{\"ak\":\"ak\",\"sk\":\"sk\",\"wsn\":\"worker\",\"ip\":\"127.0.0.1\",\"unknown\":true}", //
                "{\"ak\":\"ak\",\"sk\":\" \",\"wsn\":\"worker\",\"ip\":\"127.0.0.1\"}" //
        );

        for (String json : invalidSetups) {
            Mono<Void> connected = ReflectionTestUtils.invokeMethod(processor, "channelConnect", requester, json);
            assertNotNull(connected);
            try {
                connected.block(Duration.ofSeconds(5));
                fail("invalid setup data must fail registration and release the connection");
            } catch (ConnectionErrorException expected) {
                assertEquals("worker connection temporarily unavailable", expected.getMessage());
            }
        }

        verify(registry, times(3)).unRegister(any());
        verify(socket, times(3)).dispose();
        verifyNoMoreInteractions(registry);
        assertSame(reader, ReflectionTestUtils.getField(processor, "authReader"));
    }

    @Test
    public void setupRegistrationIsLazyAndCleansOnlyTheFailedSubscriptionIdentity() {
        ServerSideRegistry registry = mock(ServerSideRegistry.class);
        ConnSetupProcessor processor = new ConnSetupProcessor(registry);
        RSocketRequester requester = mock(RSocketRequester.class);
        RSocket socket = mock(RSocket.class);
        when(requester.rsocket()).thenReturn(socket);
        when(socket.onClose()).thenReturn(Mono.never());
        String json = "{\"ak\":\"ak\",\"sk\":\"sk\",\"wsn\":\"worker\",\"ip\":\"127.0.0.1\"}";
        Mono<Void> connected = ReflectionTestUtils.invokeMethod(processor, "channelConnect", requester, json);
        assertNotNull(connected);
        verifyNoInteractions(registry, requester, socket);

        connected.block(Duration.ofSeconds(5));
        connected.block(Duration.ofSeconds(5));
        doThrow(new IllegalStateException("registration failed")).when(registry).register(any());
        try {
            connected.block(Duration.ofSeconds(5));
            fail("a failed subscription must retain the registration error classification");
        } catch (ConnectionErrorException expected) {
            assertEquals("worker connection temporarily unavailable", expected.getMessage());
        }

        ArgumentCaptor<RSocketRegisterInfo> registered = ArgumentCaptor.forClass(RSocketRegisterInfo.class);
        verify(registry, times(3)).register(registered.capture());
        List<RSocketRegisterInfo> identities = registered.getAllValues();
        assertNotSame(identities.get(0), identities.get(1));
        assertNotSame(identities.get(0), identities.get(2));
        assertNotSame(identities.get(1), identities.get(2));
        for (RSocketRegisterInfo identity : identities) {
            assertEquals("worker", identity.getWorkerSeqNumber());
            assertEquals("127.0.0.1", identity.getWorkerIp());
            assertSame(requester, identity.getRequester());
        }

        ArgumentCaptor<RSocketRegisterInfo> released = ArgumentCaptor.forClass(RSocketRegisterInfo.class);
        verify(registry).unRegister(released.capture());
        assertSame(identities.get(2), released.getValue());
        verify(socket).dispose();
        verifyNoMoreInteractions(registry);
    }

    @Test
    public void bulkRouterUsesEmbeddedWorkerOrSingleConsoleWithoutClusterLookup() {
        BulkFileReader local = mock(BulkFileReader.class);
        BulkFileReceiver receiver = mock(BulkFileReceiver.class);
        SystemDal systemDal = mock(SystemDal.class);
        ConsoleInternalClient client = mock(ConsoleInternalClient.class);
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        StaticListableBeanFactory beans = new StaticListableBeanFactory(Map.of("reader", local));
        ConsoleBulkFileRouter router = new ConsoleBulkFileRouter(beans.getBeanProvider(BulkFileReader.class), receiver, new ConsoleClusterProperties(), cluster, systemDal, client);
        BulkFileReadRequest request = new BulkFileReadRequest("file", 7, 1L);
        when(local.read(request)).thenReturn(Flux.just(new byte[] { 1 }));
        when(receiver.read("worker", request)).thenReturn(Flux.just(new byte[] { 2 }));

        String previous = GlobalConfUtils.config.put(GlobalConfUtils.WORKER_SEQUENCE_NUMBER, "worker");
        try (MockedStatic<GlobalConfUtils> mode = mockStatic(GlobalConfUtils.class)) {
            mode.when(GlobalConfUtils::isAloneMode).thenReturn(true);
            assertArrayEquals(new byte[] { 1 }, router.read("worker", request).single().block());
            assertTrue(router.read("other", request).materialize().blockLast().getThrowable() instanceof IllegalArgumentException);
            verifyNoInteractions(receiver);

            mode.when(GlobalConfUtils::isAloneMode).thenReturn(false);
            assertArrayEquals(new byte[] { 2 }, router.read("worker", request).single().block());
            verify(local).read(request);
            verifyNoInteractions(client, cluster, systemDal);
        } finally {
            if (previous == null) {
                GlobalConfUtils.config.remove(GlobalConfUtils.WORKER_SEQUENCE_NUMBER);
            } else {
                GlobalConfUtils.config.put(GlobalConfUtils.WORKER_SEQUENCE_NUMBER, previous);
            }
        }
    }

    @Test
    public void bulkGenerationFencesReplacedSocketsAndLateCloseWithoutControlUpdates() {
        SystemDal systemDal = mock(SystemDal.class);
        DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
        when(systemDal.workerMapper()).thenReturn(workers);
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        when(cluster.getInstanceId()).thenReturn("bulk-owner");
        DmSysWorkerDO worker = new DmSysWorkerDO();
        worker.setBulkOwnerInstanceId("bulk-owner");
        worker.setBulkConnectionGeneration(8);
        when(workers.claimBulkConnection("worker", "bulk-owner")).thenReturn(1);
        when(workers.getBulkConnectionByWsn("worker")).thenReturn(worker);

        BulkRSocketSessionRegistry sessions = new BulkRSocketSessionRegistry(() -> true, new ConsoleBulkConnectionOwnership(systemDal, cluster));
        ConnAuthDTO auth = new ConnAuthDTO();
        auth.setWsn("worker");
        Sinks.Empty<Void> retired = Sinks.empty();
        Sinks.Empty<Void> current = Sinks.empty();
        RSocketRequester first = mock(RSocketRequester.class);
        RSocketRequester second = mock(RSocketRequester.class);
        when(first.rsocket()).thenReturn(mock(RSocket.class));
        when(second.rsocket()).thenReturn(mock(RSocket.class));
        when(first.rsocket().onClose()).thenReturn(retired.asMono());
        when(second.rsocket().onClose()).thenReturn(current.asMono());

        sessions.register(first, auth);
        Flux<byte[]> pending = new BulkFileReceiver(sessions).read("worker", 8, new BulkFileReadRequest("file"));
        worker.setBulkConnectionGeneration(9);
        sessions.register(second, auth);
        retired.tryEmitEmpty();
        assertTrue(pending.materialize().blockLast().getThrowable() instanceof IllegalStateException);
        verify(second, never()).route(anyString());
        assertTrue(sessions.heartbeat(second, "worker").block());
        worker.setBulkOwnerInstanceId("other");
        assertFalse(sessions.heartbeat(second, "worker").block());
        current.tryEmitEmpty();
        verify(workers, timeout(3000)).releaseBulkConnection("worker", "bulk-owner", 9);
        verify(workers, never()).releaseBulkConnection("worker", "bulk-owner", 8);
        verify(workers, never()).updateConnectionByWsn(any());
        verify(workers, never()).updateConnectionByWsnAndOwner(any());
        sessions.shutdown();
    }

    @Test(timeout = 30000)
    public void bulkHttpForwardUsesSignedOwnerAndPropagatesCancellationAndTruncation() throws Exception {
        ConsoleClusterProperties properties = new ConsoleClusterProperties();
        properties.setEnabled(true);
        properties.setSecret("bulk-test-secret");
        ConsoleClusterService origin = mock(ConsoleClusterService.class);
        ConsoleClusterService peer = mock(ConsoleClusterService.class);
        when(origin.getInstanceId()).thenReturn("console-a");
        when(peer.getInstanceId()).thenReturn("console-b");
        when(peer.isAlive("console-a")).thenReturn(true);
        for (ConsoleClusterService cluster : List.of(origin, peer)) {
            when(cluster.isLeaseValid()).thenReturn(true);
            when(cluster.isAcceptingWork()).thenReturn(true);
        }
        DmSysConsoleDO target = new DmSysConsoleDO();
        target.setInstanceId("console-b");
        target.setState(ConsoleLeaseState.READY.name());
        when(origin.findAlive("console-b")).thenReturn(target);
        DmSysWorkerDO worker = new DmSysWorkerDO();
        worker.setOwnerInstanceId("console-a");
        worker.setConnectionGeneration(10);
        worker.setBulkOwnerInstanceId("console-b");
        worker.setBulkConnectionGeneration(3);
        SystemDal systemDal = mock(SystemDal.class);
        DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
        when(systemDal.workerMapper()).thenReturn(workers);
        when(workers.getBulkConnectionByWsn("worker")).thenReturn(worker);
        when(workers.claimBulkConnection("worker", "console-b")).thenReturn(1);

        TemporaryFolder folder = new TemporaryFolder();
        folder.create();
        Path directory = folder.newFolder("bulk").toPath();
        BulkFileReader reader = spy(new BulkFileReader(BulkFileSource.local(directory)));
        BulkRSocketSessionRegistry sessions = new BulkRSocketSessionRegistry(peer::isAcceptingWork, new ConsoleBulkConnectionOwnership(systemDal, peer));
        ServerSideRegistry registry = mock(ServerSideRegistry.class);
        RSocketStrategies strategies = new ConsoleRSocketConfig().consoleRSocketStrategies();
        ConsoleRSocketServer socketServer = new ConsoleRSocketServer(strategies,
            mock(RSocketRequestDispatcher.class),
            new ConnSetupProcessor(registry),
            sessions,
            mock(RSocketRequestManager.class),
            mock(RSocketStopListener.class),
            new DmConsoleSAInterceptor(registry),
            0);

        RSocketClientAuthManager credentials = mock(RSocketClientAuthManager.class);
        BulkRSocketClient bulk = new BulkRSocketClient(strategies, new WorkerRSocketTransport(credentials), reader);

        ConsoleInternalClient client = new ConsoleInternalClient();
        ConsoleInternalClient server = new ConsoleInternalClient();
        ReflectionTestUtils.setField(client, "cluster", origin);
        ReflectionTestUtils.setField(server, "cluster", peer);
        ReflectionTestUtils.setField(client, "properties", properties);
        ReflectionTestUtils.setField(server, "properties", properties);
        BulkFileReceiver local = mock(BulkFileReceiver.class);
        ConsoleBulkFileRouter router = new ConsoleBulkFileRouter(null, local, properties, origin, systemDal, client);
        ConsoleBulkFileRouter owner = new ConsoleBulkFileRouter(null, new BulkFileReceiver(sessions), properties, peer, systemDal, server);
        ConsoleInternalController controller = new ConsoleInternalController();
        ReflectionTestUtils.setField(controller, "internalClient", server);
        ReflectionTestUtils.setField(controller, "bulkFiles", owner);

        Tomcat tomcat = new Tomcat();
        tomcat.setBaseDir(folder.getRoot().getAbsolutePath());
        tomcat.setPort(0);
        tomcat.getConnector().setProperty("address", "127.0.0.1");
        Context context = tomcat.addContext("", folder.getRoot().getAbsolutePath());
        GenericWebApplicationContext app = new GenericWebApplicationContext();
        app.getBeanFactory().registerSingleton("internalController", controller);
        Tomcat.addServlet(context, "bulk", new DispatcherServlet(app)).setAsyncSupported(true);
        context.addServletMappingDecoded("/", "bulk");
        try {
            client.init();
            server.init();
            controller.init();
            tomcat.start();
            target.setAdvertiseUrl("http://127.0.0.1:" + tomcat.getConnector().getLocalPort());
            startLoopbackServer(socketServer, credentials);
            bulk.start();
            await().atMost(5, TimeUnit.SECONDS).until(() -> sessions.getRequester("worker") != null);

            Duration timeout = Duration.ofSeconds(5);
            byte[] data = new byte[BulkFileReader.CHUNK_BYTES + 32];
            new Random(18).nextBytes(data);
            Files.write(directory.resolve("下载.bin"), data);
            BulkFileReadRequest request = new BulkFileReadRequest("下载.bin", 23, BulkFileReader.CHUNK_BYTES + 3L);
            List<byte[]> result = router.read("worker", request).collectList().block(timeout);
            assertEquals(2, result.size());
            byte[] chunk = Arrays.copyOfRange(data, 23, 23 + BulkFileReader.CHUNK_BYTES);
            assertArrayEquals(chunk, result.get(0));
            assertArrayEquals(Arrays.copyOfRange(data, 23 + chunk.length, 26 + chunk.length), result.get(1));
            verifyNoInteractions(local);

            Flux<byte[]> stale = client.forwardBulkFile(target, new BulkFileForwardRequest("worker", 2, request));
            assertTrue(stale.materialize().blockLast(timeout).getThrowable().getMessage().contains("502"));
            worker.setBulkOwnerInstanceId("console-c");
            Flux<byte[]> moved = client.forwardBulkFile(target, new BulkFileForwardRequest("worker", 3, request));
            assertTrue(moved.materialize().blockLast(timeout).getThrowable().getMessage().contains("502"));
            verify(peer, never()).findAlive(anyString());
            worker.setBulkOwnerInstanceId("console-b");
            when(peer.isAlive("console-a")).thenReturn(false);
            assertTrue(router.read("worker", request).materialize().blockLast(timeout).getThrowable().getMessage().contains("403"));
            verify(reader).read(request);
            when(peer.isAlive("console-a")).thenReturn(true);
            assertForwardedBulkTermination(router, client, reader);
        } finally {
            bulk.stop();
            socketServer.stop();
            reader.close();
            client.stop();
            server.stop();
            controller.stop();
            tomcat.stop();
            tomcat.destroy();
            app.close();
            folder.delete();
        }
    }

    private void assertForwardedBulkTermination(ConsoleBulkFileRouter router, ConsoleInternalClient client, BulkFileReader reader) throws Exception {
        Duration timeout = Duration.ofSeconds(5);
        BulkFileReadRequest file = new BulkFileReadRequest("file");
        byte[] chunk = new byte[BulkFileReader.CHUNK_BYTES];
        CountDownLatch cancelled = new CountDownLatch(1);
        CountDownLatch stopped = new CountDownLatch(1);
        Sinks.Empty<byte[]> disconnected = Sinks.empty();
        Flux<byte[]> continuous = Flux.generate(sink -> sink.next(chunk));
        doReturn(Flux.empty()).doReturn(Flux.just(chunk).concatWith(disconnected.asMono()))
            .doReturn(continuous.doOnCancel(cancelled::countDown))
            .doReturn(continuous.doOnCancel(stopped::countDown))
            .when(reader)
            .read(file);

        Flux<byte[]> stream = router.read("worker", file);
        assertNull(stream.blockFirst(timeout));
        Throwable failure = stream.doOnNext(bytes -> disconnected.tryEmitError(new EOFException("worker disconnected"))).materialize().blockLast(timeout).getThrowable();
        assertTrue(String.valueOf(failure), failure instanceof EOFException);
        assertArrayEquals(chunk, stream.blockFirst(timeout));
        assertTrue(cancelled.await(5, TimeUnit.SECONDS));

        CountDownLatch first = new CountDownLatch(1);
        CompletableFuture<Throwable> terminal = stream.doOnNext(bytes -> first.countDown()).materialize().last().map(signal -> signal.getThrowable()).toFuture();
        assertTrue(first.await(5, TimeUnit.SECONDS));
        client.stop();
        assertTrue(terminal.get(5, TimeUnit.SECONDS) instanceof IllegalStateException);
        assertTrue(stopped.await(5, TimeUnit.SECONDS));
    }

    @Test
    public void lateBulkCloseCannotRemoveReplacementAndShutdownRejectsLateSetup() {
        BulkRSocketSessionRegistry sessions = new BulkRSocketSessionRegistry(() -> true);
        ConnAuthDTO auth = new ConnAuthDTO();
        auth.setWsn("worker");
        RSocketRequester retired = mock(RSocketRequester.class);
        RSocket oldSocket = mock(RSocket.class);
        Sinks.Empty<Void> close = Sinks.empty();
        when(retired.rsocket()).thenReturn(oldSocket);
        when(oldSocket.onClose()).thenReturn(close.asMono());
        RSocketRequester current = mock(RSocketRequester.class);
        RSocket socket = mock(RSocket.class);
        when(current.rsocket()).thenReturn(socket);
        when(socket.onClose()).thenReturn(Mono.never());

        sessions.register(retired, auth);
        sessions.register(current, auth);
        verify(retired).dispose();
        close.tryEmitEmpty();
        assertSame(current, sessions.getRequester("worker"));
        assertFalse(sessions.heartbeat(retired, "worker").block());
        assertFalse(sessions.heartbeat(current, "another-worker").block());
        assertTrue(sessions.heartbeat(current, "worker").block());

        sessions.shutdown();
        sessions.shutdown();
        verify(current).dispose();
        assertNull(sessions.getRequester("worker"));
        try {
            sessions.register(retired, auth);
            fail("late setup after shutdown must fail");
        } catch (ConnectionErrorException expected) {
            assertNull(sessions.getRequester("worker"));
        }
    }

    private void startLoopbackServer(ConsoleRSocketServer server, RSocketClientAuthManager credentials) throws Exception {
        server.start();
        CloseableChannel channel = (CloseableChannel) ReflectionTestUtils.getField(server, "channel");
        ConnAuthDTO auth = new ConnAuthDTO();
        auth.setAk("test-ak");
        auth.setSk("test-sk");
        auth.setWsn("worker");
        auth.setIp("127.0.0.1");
        auth.setConsoleHost("127.0.0.1");
        auth.setConsolePort(String.valueOf(channel.address().getPort()));
        when(credentials.acquireClientAuthInfo()).thenReturn(auth);
        when(credentials.acquireServerDomain()).thenReturn(auth.getConsoleHost());
    }

    @Test(timeout = 30000)
    public void bulkReconnectsOnSameTlsPortWithoutReregisteringControl() throws Exception {
        RSocketStrategies strategies = new ConsoleRSocketConfig().consoleRSocketStrategies();
        ServerSideRegistry registry = mock(ServerSideRegistry.class);
        BulkRSocketSessionRegistry sessions = spy(new BulkRSocketSessionRegistry(() -> true));
        RSocketRequestDispatcher dispatcher = mock(RSocketRequestDispatcher.class);
        RSocketRequestManager requests = mock(RSocketRequestManager.class);
        RSocketStopListener stop = mock(RSocketStopListener.class);
        ConsoleRSocketServer server = new ConsoleRSocketServer(strategies,
            dispatcher,
            new ConnSetupProcessor(registry),
            sessions,
            requests,
            stop,
            new DmConsoleSAInterceptor(registry),
            0);
        RSocketClientAuthManager credentials = mock(RSocketClientAuthManager.class);
        WorkerRSocketTransport transport = new WorkerRSocketTransport(credentials);
        WorkerRSocketClient control = new WorkerRSocketClient(stop, strategies, requests, dispatcher, transport, RSocketRequester.builder().rsocketStrategies(strategies));
        TemporaryFolder folder = new TemporaryFolder();
        folder.create();
        Path directory = folder.getRoot().toPath();
        BulkFileSource source = BulkFileSource.local(directory);
        AtomicReference<SeekableByteChannel> opened = new AtomicReference<>();
        BulkFileReader reader = new BulkFileReader(key -> {
            SeekableByteChannel channel = source.open(key);
            opened.set(channel);
            return channel;
        });
        BulkRSocketClient bulk = new BulkRSocketClient(strategies, transport, reader);
        try {
            startLoopbackServer(server, credentials);
            control.start();
            verify(registry, timeout(5000)).register(any());
            RSocket controlSocket = control.getWorkingRequester().rsocket();

            doThrow(new RSocketAuthException("rejected bulk setup")).doNothing().when(registry).checkAuth(any());
            doReturn(Mono.just(false)).doCallRealMethod().when(sessions).heartbeat(any(), eq("worker"));
            bulk.start();
            bulk.start();
            verify(sessions, timeout(10000).times(2)).heartbeat(any(), eq("worker"));
            RSocketRequester first = sessions.getRequester("worker");
            assertNotNull(first);
            BulkFileReceiver receiver = new BulkFileReceiver(sessions);
            assertBulkFileTransfer(receiver, directory);

            assertBulkCancelAndDisconnect(receiver, first, opened);
            verify(sessions, timeout(8000).times(3)).heartbeat(any(), eq("worker"));
            RSocketRequester second = sessions.getRequester("worker");
            assertNotNull(second);
            assertNotSame(first, second);
            assertEquals(7, receiver.read("worker", new BulkFileReadRequest("data.bin", 1, 7L)).single().block(Duration.ofSeconds(3)).length);
            bulk.stop();
            bulk.stop();
            second.rsocket().onClose().onErrorComplete(ConnectionErrorException.class).block(Duration.ofSeconds(3));
            assertNull(sessions.getRequester("worker"));
            assertTrue(receiver.read("worker", new BulkFileReadRequest("data.bin")).materialize().blockLast().getThrowable() instanceof IllegalStateException);

            verify(registry, after(1800).times(5)).checkAuth(any());
            verify(registry).register(any());
            verify(registry, never()).unRegister(any());
            verifyNoInteractions(stop);
            assertSame(controlSocket, control.getWorkingRequester().rsocket());
            assertFalse(controlSocket.isDisposed());
        } finally {
            bulk.stop();
            reader.close();
            control.stop();
            server.stop();
            folder.delete();
        }
    }

    private void assertBulkFileTransfer(BulkFileReceiver receiver, Path directory) throws Exception {
        int chunkSize = 64 * 1024;
        byte[] data = new byte[10 * chunkSize + 37];
        new Random(42).nextBytes(data);
        Files.write(directory.resolve("data.bin"), data);
        Files.createFile(directory.resolve("empty.bin"));
        Duration timeout = Duration.ofSeconds(5);
        List<byte[]> chunks = receiver.read("worker", new BulkFileReadRequest("data.bin")).collectList().block(timeout);
        assertEquals(11, chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            assertArrayEquals(Arrays.copyOfRange(data, i * chunkSize, Math.min(data.length, (i + 1) * chunkSize)), chunks.get(i));
        }

        BulkFileReadRequest range = new BulkFileReadRequest("data.bin", 17, chunkSize + 3L);
        chunks = receiver.read("worker", range).collectList().block(timeout);
        assertEquals(2, chunks.size());
        assertArrayEquals(Arrays.copyOfRange(data, 17, 17 + chunkSize), chunks.get(0));
        assertArrayEquals(Arrays.copyOfRange(data, 17 + chunkSize, 20 + chunkSize), chunks.get(1));
        assertEquals(Long.valueOf(0), receiver.read("worker", new BulkFileReadRequest("empty.bin")).count().block(timeout));
        assertTrue(receiver.read("worker", new BulkFileReadRequest("missing")).materialize().blockLast(timeout).getThrowable() instanceof ApplicationErrorException);
    }

    private void assertBulkCancelAndDisconnect(BulkFileReceiver receiver, RSocketRequester connection, AtomicReference<SeekableByteChannel> opened) throws Exception {
        Flux<byte[]> download = receiver.read("worker", new BulkFileReadRequest("data.bin"));
        Subscription subscription = requestFirstChunk(download, mock(Subscriber.class));
        SeekableByteChannel paused = opened.get();
        await().atMost(Duration.ofSeconds(2)).until(() -> paused.position() >= 4 * 64 * 1024);
        assertEquals(4 * 64 * 1024, paused.position());
        subscription.cancel();
        await().atMost(Duration.ofSeconds(2)).until(() -> !paused.isOpen());

        Subscriber<byte[]> interrupted = mock(Subscriber.class);
        Subscription active = requestFirstChunk(download, interrupted);
        SeekableByteChannel reading = opened.get();
        connection.dispose();
        await().atMost(Duration.ofSeconds(2)).until(() -> !reading.isOpen());
        active.request(Long.MAX_VALUE);
        verify(interrupted, timeout(2000)).onError(any());
        verify(interrupted, never()).onComplete();
    }

    private Subscription requestFirstChunk(Flux<byte[]> stream, Subscriber<byte[]> subscriber) {
        stream.subscribe(subscriber);
        ArgumentCaptor<Subscription> subscription = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriber, timeout(2000)).onSubscribe(subscription.capture());
        subscription.getValue().request(1);
        verify(subscriber, timeout(2000)).onNext(any());
        return subscription.getValue();
    }

    @Test(timeout = 10000)
    public void bulkReadsOnlyRequestedChunksAndClosesOnCancelOrTruncation() throws Exception {
        Path file = Files.createTempFile("bulk-read-", ".bin");
        int chunkSize = 64 * 1024;
        AtomicReference<SeekableByteChannel> opened = new AtomicReference<>();
        AtomicReference<String> opener = new AtomicReference<>();
        try (BulkFileReader reader = new BulkFileReader(key -> {
            opener.set(Thread.currentThread().getName());
            SeekableByteChannel channel = Files.newByteChannel(file);
            opened.set(channel);
            return channel;
        })) {
            Files.write(file, new byte[3 * chunkSize]);
            Flux<byte[]> stream = reader.read(new BulkFileReadRequest("data"));
            Subscription cancelled = requestFirstChunk(stream, mock(Subscriber.class));
            assertTrue(opener.get().startsWith("bulk-file-read"));
            assertEquals(chunkSize, opened.get().position());
            cancelled.cancel();
            assertFalse(opened.get().isOpen());

            Subscriber<byte[]> truncated = mock(Subscriber.class);
            Subscription subscription = requestFirstChunk(stream, truncated);
            Files.write(file, new byte[0]);
            subscription.request(1);
            verify(truncated, timeout(2000)).onError(isA(EOFException.class));
            assertFalse(opened.get().isOpen());

            Files.write(file, new byte[3 * chunkSize]);
            Subscriber<byte[]> stopped = mock(Subscriber.class);
            requestFirstChunk(stream, stopped);
            reader.close();
            verify(stopped, timeout(2000)).onError(isA(IllegalStateException.class));
            assertFalse(opened.get().isOpen());
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test(timeout = 10000)
    public void pausedBulkTransfersAreBoundedAndCancellationReleasesCapacity() throws Exception {
        try (BulkFileReader reader = new BulkFileReader(key -> mock(SeekableByteChannel.class))) {
            Flux<byte[]> stream = reader.read(new BulkFileReadRequest("data"));
            Subscriber<byte[]> paused = mock(Subscriber.class);
            for (int i = 0; i < 128; i++) {
                stream.subscribe(paused);
            }
            ArgumentCaptor<Subscription> pending = ArgumentCaptor.forClass(Subscription.class);
            verify(paused, times(128)).onSubscribe(pending.capture());
            verify(paused, never()).onError(any());
            assertTrue(stream.materialize().blockLast().getThrowable() instanceof RejectedExecutionException);

            pending.getAllValues().forEach(Subscription::cancel);
            assertNull(stream.blockFirst());
        }
    }

    @Test(timeout = 10000)
    public void bulkRestrictsFileKeysAndChecksRangesWithoutOverflow() throws Exception {
        TemporaryFolder folder = new TemporaryFolder();
        folder.create();
        Path directory = folder.newFolder("bulk").toPath();
        try (BulkFileReader reader = new BulkFileReader(BulkFileSource.local(directory))) {
            Path file = Files.write(directory.resolve("file"), new byte[] { 1, 2, 3 });
            Files.createSymbolicLink(directory.resolve("link"), file);
            for (String key : List.of("", ".", "..", "../file", "..\\file", file.toString())) {
                assertTrue(reader.read(new BulkFileReadRequest(key)).materialize().blockLast().getThrowable() instanceof IllegalArgumentException);
            }
            assertTrue(reader.read(new BulkFileReadRequest("link")).materialize().blockLast().getThrowable() instanceof NoSuchFileException);
            for (BulkFileReadRequest request : List.of(new BulkFileReadRequest("file", -1, null), new BulkFileReadRequest("file", 0, -1L), new BulkFileReadRequest("file",
                4,
                null), new BulkFileReadRequest("file", 1, Long.MAX_VALUE))) {
                assertTrue(reader.read(request).materialize().blockLast().getThrowable() instanceof IllegalArgumentException);
            }
            assertArrayEquals(new byte[] { 2, 3 }, reader.read(new BulkFileReadRequest("file", 1, null)).single().block());
            assertNull(reader.read(new BulkFileReadRequest("file", 3, null)).blockFirst());
            assertNull(reader.read(new BulkFileReadRequest("file", 1, 0L)).blockFirst());
        } finally {
            folder.delete();
        }
    }

    @Test
    public void shutdownClosesEverySocketWhenUnregisteringFails() {
        DmServerSideRegistry registry = mock(DmServerSideRegistry.class);
        RSocketRequester first = mock(RSocketRequester.class);
        RSocketRequester second = mock(RSocketRequester.class);
        RSocket firstSocket = mock(RSocket.class);
        RSocket secondSocket = mock(RSocket.class);
        when(first.rsocket()).thenReturn(firstSocket);
        when(second.rsocket()).thenReturn(secondSocket);
        Map<String, RSocketRequester> connections = new LinkedHashMap<>();
        connections.put("first-worker", first);
        connections.put("second-worker", second);
        when(registry.getRequesterMap()).thenReturn(connections);
        RSocketRegisterInfo firstInfo = new RSocketRegisterInfo();
        firstInfo.setRequester(first);
        RSocketRegisterInfo secondInfo = new RSocketRegisterInfo();
        secondInfo.setRequester(second);
        when(registry.connection("first-worker")).thenReturn(firstInfo);
        when(registry.connection("second-worker")).thenReturn(secondInfo);
        doThrow(new IllegalStateException("metadata unavailable")).when(registry).unRegister(firstInfo);
        DmServerSender sender = new DmServerSender(mock(RSocketRequestManager.class),
            mock(SystemDal.class),
            registry,
            RSocketSerializationImpl.DEFAULT,
            mock(ConsoleClusterService.class),
            new ConsoleClusterProperties(),
            mock(ConsoleInternalClient.class));

        sender.shutdown();

        verify(registry).unRegister(firstInfo);
        verify(registry).unRegister(secondInfo);
        verify(firstSocket).dispose();
        verify(secondSocket).dispose();
    }

    @Test
    public void firstProviderSnapshotRebuildsExistingClientsAndRetriesFailedRefreshes() throws Exception {
        String owner = "provider-owner";
        DmSysUserConfDO authConfig = new DmSysUserConfDO();
        authConfig.setConfigName(RootUserConfig.Fields.accountAuthType);
        authConfig.setConfigValue("OIDC");
        DmSysUserConfDO valueConfig = new DmSysUserConfDO();
        valueConfig.setConfigName("fixtureLoginValue");
        valueConfig.setConfigValue("v2");
        DmSysUserConfMapper configs = mock(DmSysUserConfMapper.class);
        when(configs.listByUid(owner)).thenReturn(List.of(authConfig, valueConfig));
        SystemDal systemDal = mock(SystemDal.class);
        when(systemDal.userConfMapper()).thenReturn(configs);
        UserConfigKvDef authDefinition = new UserConfigKvDef();
        authDefinition.setConfigName(RootUserConfig.Fields.accountAuthType);
        authDefinition.setDefaultValue("PASSWORD");
        authDefinition.setUserConfigTagType(UserConfigTagType.SECURITY);
        UserConfigKvDef valueDefinition = new UserConfigKvDef();
        valueDefinition.setConfigName("fixtureLoginValue");
        valueDefinition.setUserConfigTagType(UserConfigTagType.OIDC);
        UserConfigServiceImpl definitions = mock(UserConfigServiceImpl.class);
        when(definitions.fetchUserDefinedDefaultConfig(owner)).thenReturn(List.of(authDefinition, valueDefinition));
        AuthDal authDal = mock(AuthDal.class);
        when(authDal.isRootUser(owner)).thenReturn(true);
        LoginDefService loginDefinitions = mock(LoginDefService.class);
        when(loginDefinitions.checkLoginEnable(LoginProvider.OIDC)).thenReturn(true);
        when(loginDefinitions.listConfLoginTypes()).thenReturn(List.of(LoginAuthType.OIDC));
        LoginStarter login = new LoginStarter();
        ReflectionTestUtils.setField(login, "authDal", authDal);
        ReflectionTestUtils.setField(login, "loginDefService", loginDefinitions);
        ProviderConfigRefresh refresh = new ProviderConfigRefresh();
        ReflectionTestUtils.setField(refresh, "systemDal", systemDal);
        ReflectionTestUtils.setField(refresh, "userConfigService", definitions);
        ReflectionTestUtils.setField(refresh, "loginStarter", login);
        AtomicReference<String> client = new AtomicReference<>("v1");
        AtomicBoolean removedClientRunning = new AtomicBoolean(true);
        AtomicBoolean rejectStart = new AtomicBoolean();
        LoginProviderSpi oidc = mock(LoginProviderSpi.class);
        LoginProviderSpi feishu = mock(LoginProviderSpi.class);
        doAnswer(invocation -> {
            client.set(null);
            return null;
        }).when(oidc).stop(eq(owner), any(LifeSpiRequest.class));

        doAnswer(invocation -> {
            if (rejectStart.get()) {
                throw new IllegalStateException("Provider client initialization failed");
            }

            client.compareAndSet(null, valueConfig.getConfigValue());
            return null;
        }).when(oidc).start(eq(owner), any(LifeSpiRequest.class));

        doAnswer(invocation -> {
            removedClientRunning.set(false);
            return null;
        }).when(feishu).stop(eq(owner), any(LifeSpiRequest.class));

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            plugins.when(() -> PluginManager.findSpi(LoginProviderSpi.class, LoginProvider.OIDC.name())).thenReturn(oidc);
            plugins.when(() -> PluginManager.findSpi(LoginProviderSpi.class, LoginProvider.Feishu.name())).thenReturn(feishu);

            ReflectionTestUtils.invokeMethod(refresh, "refreshLogin", owner);
            assertEquals("v2", client.get());
            assertFalse(removedClientRunning.get());
            ReflectionTestUtils.invokeMethod(refresh, "refreshLogin", owner);
            verify(oidc).start(eq(owner), any(LifeSpiRequest.class));
            verify(feishu).stop(eq(owner), any(LifeSpiRequest.class));

            valueConfig.setConfigValue("v1");

            ReflectionTestUtils.invokeMethod(refresh, "refreshLogin", owner);
            assertEquals("v1", client.get());

            authConfig.setConfigValue("PASSWORD");

            ReflectionTestUtils.invokeMethod(refresh, "refreshLogin", owner);
            assertNull(client.get());

            authConfig.setConfigValue("OIDC");
            valueConfig.setConfigValue("v3");
            rejectStart.set(true);

            try {
                ReflectionTestUtils.invokeMethod(refresh, "refreshLogin", owner);
                fail("failed initialization must not commit the configuration snapshot");
            } catch (IllegalStateException expected) {
                assertEquals("provider configuration is not ready", expected.getMessage());
            }

            Map<?, ?> snapshots = (Map<?, ?>) ReflectionTestUtils.getField(refresh, "loginSnapshots");
            assertFalse(snapshots.containsKey(owner));
            rejectStart.set(false);
            ReflectionTestUtils.invokeMethod(refresh, "refreshLogin", owner);
            assertEquals("v3", client.get());
            ReflectionTestUtils.invokeMethod(refresh, "refreshLogin", owner);
            verify(oidc, times(4)).start(eq(owner), any(LifeSpiRequest.class));
            verify(feishu, never()).start(eq(owner), any(LifeSpiRequest.class));
        }
    }

    @Test
    public void ticketRequestsUseTaskLimitsAndKeepUnlimitedValues() {
        ObjectQueryDao objects = mock(ObjectQueryDao.class);
        DsEntry ds = new DsEntry();
        ds.setDsNumId(7L);
        when(objects.queryByDsId(7L)).thenReturn(ds);
        DmDsConfigService sources = mock(DmDsConfigService.class);
        when(sources.fetchDsConfigFromExists(7L)).thenReturn(new DataSourceConfig());
        ConsoleConfigService settings = mock(ConsoleConfigService.class);
        Map<String, String> values = Map.of( //
                RootUserConfig.Fields.taskMaxRecordCount, //
                "42", //
                RootUserConfig.Fields.taskMaxResultSetMegaByte, //
                "4096", //
                RootUserConfig.Fields.taskMaxColumnMegaByte, //
                "-1", //
                RootUserConfig.Fields.taskMaxElementMegaByte, //
                "3", //
                RootUserConfig.Fields.onlineMaxRecordCount, //
                "5" //
        );

        when(settings.fetchSettingsMap(argThat(keys -> keys.containsAll(values.keySet())))).thenReturn(values);

        Object oldObjects = ReflectionTestUtils.getField(DmDsUtils.class, "objectQueryDao");
        Object oldSources = ReflectionTestUtils.getField(DmDsUtils.class, "dsConfigService");
        Object oldSettings = ReflectionTestUtils.getField(DmDsUtils.class, "consoleService");
        try {
            ReflectionTestUtils.setField(DmDsUtils.class, "objectQueryDao", objects);
            ReflectionTestUtils.setField(DmDsUtils.class, "dsConfigService", sources);
            ReflectionTestUtils.setField(DmDsUtils.class, "consoleService", settings);
            QueryRequest ticket = new QueryRequest();
            ticket.setRequester(Requester.TICKET);
            ticket.setResultConf(new QueryResultConf());
            ticket.getResultConf().setFileOnly(true);
            QueryRequest online = new QueryRequest();
            online.setRequester(Requester.CONSOLE);
            online.setResultConf(new QueryResultConf());
            DmDsUtils.fillRequestConfig(List.of(ticket, online), 7L);
            QueryRequest packaged = JsonUtils.toObj(JsonUtils.toJson(ticket.clone()), QueryRequest.class);
            QueryResultConf limits = packaged.getResultConf();
            assertTrue(limits.isFileOnly());
            assertTrue(limits.isCacheResult());
            assertFalse(online.getResultConf().isFileOnly());
            assertFalse(online.getResultConf().isCacheResult());
            assertEquals(42, limits.getFetchRecordCountLimit());
            assertEquals(43, limits.sourceRowLimit());
            assertEquals(5, online.getResultConf().sourceRowLimit());
            assertEquals(4096L * 1024 * 1024, limits.getFetchResultSetBytesLimit());
            assertEquals(-1, limits.getFetchColumnBytesLimit());
            assertEquals(3 * 1024 * 1024, limits.getFetchElementBytesLimit());
            assertEquals(5, online.getResultConf().getFetchRecordCountLimit());
            limits.setFetchRecordCountLimit(-1);
            assertEquals(-1, limits.sourceRowLimit());
            limits.setFetchRecordCountLimit(0);
            assertEquals(1, limits.sourceRowLimit());
        } finally {
            ReflectionTestUtils.setField(DmDsUtils.class, "objectQueryDao", oldObjects);
            ReflectionTestUtils.setField(DmDsUtils.class, "dsConfigService", oldSources);
            ReflectionTestUtils.setField(DmDsUtils.class, "consoleService", oldSettings);
        }
    }

    @Test
    public void ticketFileLimitsCountEncodedPayloadAndDiscardFailedRows() throws Exception {
        Path file = Files.createTempFile("ticket-result", ".dat");
        try {
            ReaderOptions options = new ReaderOptions();
            options.setColumnBytesLimit(7);
            AtomicBoolean canceled = new AtomicBoolean();
            options.setCancellation(canceled::get);
            String value = "中😀";
            try (var output = new FileResultSetOutputStream(file.toFile(), false)) {
                output.setFileOptions(options);
                output.newRow();
                output.writeString((byte) 0, new StringReader(value), StandardCharsets.UTF_8);
                output.closeRow();

                output.newRow();
                try {
                    output.writeString((byte) 0, new StringReader(value + "x"), StandardCharsets.UTF_8);
                    fail("Expected a column overflow");
                } catch (ResultSetOverflowException e) {
                    assertEquals(1, e.getOverflowSize());
                    output.discardRow();
                }
                output.newRow();
                canceled.set(true);
                try {
                    output.writeString((byte) 0, new StringReader(value), StandardCharsets.UTF_8);
                    fail("Expected a canceled read");
                } catch (InterruptedIOException e) {
                    output.discardRow();
                }
            }
            try (var input = new FileResultSetInputStream(file.toFile())) {
                assertEquals(1, input.getRowCount());
                assertTrue(input.nextRow());
                assertEquals(value, input.readString());
                assertFalse(input.nextRow());
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void ticketLobsKeepCompleteUtf8CharactersAndMarkOnlyTruncatedValues() throws Exception {
        Path file = Files.createTempFile("ticket-lob", ".dat");
        try {
            ReaderOptions options = new ReaderOptions();
            options.setColumnBytesLimit(8192);
            String value = "中😀";
            String prefix = "a".repeat(4095);
            try (var output = new FileResultSetOutputStream(file.toFile(), false)) {
                output.setFileOptions(options);
                output.newRow();
                output.writeClob((byte) 0, new StringReader(value), 6);
                output.writeClob((byte) 0, new StringReader(value), 7);
                output.writeClob((byte) 0, new StringReader(prefix + "😀x"), 4099);
                output.writeBlob((byte) 0, new ByteArrayInputStream(new byte[] { 1, 2, 3 }), 2);
                output.writeBlob((byte) 0, new ByteArrayInputStream(new byte[] { 1, 2 }), 2);
                output.writeClob((byte) 0, new StringReader(value), 0);
                output.writeBlob((byte) 0, null, 0);
                output.closeRow();
            }
            try (var input = new FileResultSetInputStream(file.toFile())) {
                assertTrue(input.nextRow());
                assertEquals(ResultDataTag.DATA_CROPPED_TAG, input.nextDataHeader().getTag());
                assertEquals("中", input.readString());
                assertEquals(0, input.nextDataHeader().getTag());
                assertEquals(value, input.readString());
                assertEquals(ResultDataTag.DATA_CROPPED_TAG, input.nextDataHeader().getTag());
                assertEquals(prefix + "😀", input.readString());
                assertEquals(ResultDataTag.DATA_CROPPED_TAG, input.nextDataHeader().getTag());
                assertArrayEquals(new byte[] { 1, 2 }, input.readBytes());
                assertEquals(0, input.nextDataHeader().getTag());
                assertArrayEquals(new byte[] { 1, 2 }, input.readBytes());
                assertEquals(ResultDataTag.DATA_CROPPED_TAG, input.nextDataHeader().getTag());
                assertEquals("", input.readString());
                assertEquals(0, input.nextDataHeader().getTag());
                assertNull(input.readBytes());
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void exportSettingsCheckLimitsAndConvertCapacityWithoutOverflow() {
        assertEquals(new ExportSettings(7, 2, 4, 10240L * 1024 * 1024), ExportSettings.from(Map.of()));
        Map<String, String> max = Map.of( //
                RootUserConfig.Fields.exportRetentionDays, //
                "365", //
                RootUserConfig.Fields.exportConcurrency, //
                "128", //
                RootUserConfig.Fields.exportDownloadConcurrency, //
                "128", //
                RootUserConfig.Fields.exportStorageCapacityMegaByte, //
                "1048576" //
        );

        assertEquals(new ExportSettings(365, 128, 128, 1L << 40), ExportSettings.from(max));
        max.forEach((key, value) -> {
            for (String invalid : List.of("0", "-1", "1.5", String.valueOf(Integer.parseInt(value) + 1))) {
                try {
                    ExportSettings.from(Map.of(key, invalid));
                    fail("Accepted invalid setting " + key + "=" + invalid);
                } catch (IllegalArgumentException expected) {
                    assertNotNull(expected.getMessage());
                }
            }
        });
    }

    @Test
    public void configurationNotificationsOnlyIncludeAffectedDomains() {
        ProviderConfigRefresh refresh = spy(new ProviderConfigRefresh());
        ScheduledExecutorService executor = mock(ScheduledExecutorService.class);
        doAnswer(call -> {
            ((Runnable) call.getArgument(0)).run();
            return null;
        }).when(executor).execute(any(Runnable.class));
        ReflectionTestUtils.setField(refresh, "executor", executor);
        doNothing().when(refresh).apply(any(ProviderConfigChange.class));
        for (UserConfigTagType tag : List.of(UserConfigTagType.COMMON, UserConfigTagType.QUERY_RESULT, UserConfigTagType.SECURITY, UserConfigTagType.DATA_EXPORT)) {
            refresh.notifyUserConfig("owner", List.of(providerConfigChange("unrelated", tag)));
        }

        refresh.notifyUserConfig("owner", List.of());
        verifyNoInteractions(executor);
        refresh.notifyUserConfig("owner", List.of(providerConfigChange("ldap-setting", UserConfigTagType.LDAP_CONFIG)));
        ArgumentCaptor<ProviderConfigChange> changes = ArgumentCaptor.forClass(ProviderConfigChange.class);
        verify(refresh).apply(changes.capture());
        assertEquals("owner", changes.getValue().getOwnerUid());
        assertTrue(changes.getValue().isLogin());
        assertFalse(changes.getValue().isApproval());
        clearInvocations(refresh);
        refresh.notifyUserConfig("owner", List.of(providerConfigChange("feishu-setting", UserConfigTagType.FEISHU)));
        verify(refresh).apply(changes.capture());
        assertTrue(changes.getValue().isLogin());
        assertTrue(changes.getValue().isApproval());
    }

    @Test
    public void generalSaveSkipsReadOnlyAndUnavailablePluginSettingsWithoutLoadingDisplayStatus() {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        AuthDal auth = mock(AuthDal.class, RETURNS_DEEP_STUBS);
        when(auth.userMapper().lockByUid("owner")).thenReturn(new DmAuthUserDO());
        SystemDal system = mock(SystemDal.class);
        DmSysUserConfMapper configs = mock(DmSysUserConfMapper.class);
        when(system.userConfMapper()).thenReturn(configs);
        DataRollbackPluginConfigService rollback = spy(new DataRollbackPluginConfigService());
        SqlAuditExportPluginConfigService kafka = spy(new SqlAuditExportPluginConfigService(auth, system));
        UserConfigServiceImpl service = new UserConfigServiceImpl();
        ReflectionTestUtils.setField(service, "txManager", transactions);
        ReflectionTestUtils.setField(service, "authDal", auth);
        ReflectionTestUtils.setField(service, "systemDal", system);
        ReflectionTestUtils.setField(service, "providerConfig", mock(ProviderConfigRefresh.class));
        ReflectionTestUtils.setField(service, "notifyServices", List.of());
        ReflectionTestUtils.setField(service, "pluginConfigServices", List.of(rollback, kafka));
        ReflectionTestUtils.setField(service, "sqlAuditExportPluginConfigService", kafka);

        String ordinary = RootUserConfig.Fields.oidcLoginClientId;
        String rollbackEnabled = RootUserConfig.Fields.dataRollbackEnabled;
        String kafkaEnabled = RootUserConfig.Fields.sqlAuditKafkaEnabled;
        String trustMode = RootUserConfig.Fields.sqlAuditKafkaTrustStoreMode;
        when(configs.queryByUidAndConfigName("owner", ordinary)).thenReturn(new DmSysUserConfDO());
        UpsertUserConfigFO request = new UpsertUserConfigFO();
        request.setUpdateConfigs(Map.of(ordinary, "client", kafkaEnabled, "true"));
        request.setNeedCreateConfigs(Map.of(rollbackEnabled, "true", trustMode, "JVM_DEFAULT"));

        doReturn(false).when(kafka).isPluginAvailable();
        doReturn(true).when(rollback).isPluginAvailable();
        List<UpsertUserConfigLO> saved = service.upsertConfigValue("owner", request);
        assertEquals(2, saved.size());
        verify(configs).updateUserConfig("owner", ordinary, "client");
        verify(configs, never()).queryByUidAndConfigName("owner", kafkaEnabled);
        assertEquals(rollbackEnabled, saved.get(1).getConfigName());

        doReturn(true).when(kafka).isPluginAvailable();
        doReturn(false).when(rollback).isPluginAvailable();
        request.setUpdateConfigs(Map.of(kafkaEnabled, "true"));
        saved = service.upsertConfigValue("owner", request);
        assertEquals(1, saved.size());
        assertEquals(kafkaEnabled, saved.get(0).getConfigName());
        verify(configs, never()).queryByUidAndConfigName("owner", trustMode);
        verify(rollback, never()).applyStatus(any(), any());
        verify(kafka, never()).applyStatus(any(), any());

        UpsertUserConfigFO trust = new UpsertUserConfigFO();
        trust.setUpdateConfigs(Map.of(trustMode, "JVM_DEFAULT"));
        saved = service.upsertSqlAuditExportConfig("owner", trust, null);
        assertEquals(trustMode, saved.get(0).getConfigName());
    }

    @Test
    public void rollbackConfigValidationRejectsOutOfRangeValuesAndAcceptsBounds() {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());
        AuthDal auth = mock(AuthDal.class, RETURNS_DEEP_STUBS);
        when(auth.userMapper().lockByUid("owner")).thenReturn(new DmAuthUserDO());
        SystemDal system = mock(SystemDal.class);
        DmSysUserConfMapper configs = mock(DmSysUserConfMapper.class);
        when(system.userConfMapper()).thenReturn(configs);
        DataRollbackPluginConfigService rollback = spy(new DataRollbackPluginConfigService());
        doReturn(true).when(rollback).isPluginAvailable();
        ProviderConfigRefresh refresh = mock(ProviderConfigRefresh.class);
        UserConfigServiceImpl service = new UserConfigServiceImpl();
        ReflectionTestUtils.setField(service, "txManager", transactions);
        ReflectionTestUtils.setField(service, "authDal", auth);
        ReflectionTestUtils.setField(service, "systemDal", system);
        ReflectionTestUtils.setField(service, "providerConfig", refresh);
        ReflectionTestUtils.setField(service, "notifyServices", List.of(rollback));
        ReflectionTestUtils.setField(service, "pluginConfigServices", List.of(rollback));

        String maxPayload = RootUserConfig.Fields.dataRollbackMaxPayloadMb;
        String ttlHours = RootUserConfig.Fields.dataRollbackTtlHours;
        List<Map<String, String>> invalidRequests = List.of( //
                Map.of(maxPayload, "0"), //
                Map.of(maxPayload, "-10"), //
                Map.of(maxPayload, "2049"), //
                Map.of(maxPayload, "abc"), //
                Map.of(maxPayload, ""), //
                Map.of(ttlHours, "0"), //
                Map.of(ttlHours, "8761"), //
                Map.of(ttlHours, "12.5") //
        );

        for (Map<String, String> invalid : invalidRequests) {
            UpsertUserConfigFO request = new UpsertUserConfigFO();
            request.setNeedCreateConfigs(invalid);
            try {
                service.upsertConfigValue("owner", request);
                fail("Accepted invalid rollback config: " + invalid);
            } catch (ErrorMessageException expected) {
                assertFalse(expected.getMessage().isBlank());
            }
        }

        verify(refresh, never()).notifyUserConfig(anyString(), anyList());

        UpsertUserConfigFO minBounds = new UpsertUserConfigFO();
        minBounds.setNeedCreateConfigs(Map.of(maxPayload, "1", ttlHours, "1"));
        assertEquals(2, service.upsertConfigValue("owner", minBounds).size());

        UpsertUserConfigFO maxBounds = new UpsertUserConfigFO();
        maxBounds.setNeedCreateConfigs(Map.of(maxPayload, "2048", ttlHours, "8760"));
        assertEquals(2, service.upsertConfigValue("owner", maxBounds).size());

        verify(refresh, times(2)).notifyUserConfig(eq("owner"), anyList());
    }

    @Test
    public void providerNotificationsRunOnlyAfterConfigurationCommit() {
        String configName = RootUserConfig.Fields.oidcLoginClientId;
        for (String failure : List.of("none", "validation", "write", "commit")) {
            PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
            SimpleTransactionStatus transaction = new SimpleTransactionStatus();
            when(transactions.getTransaction(any())).thenReturn(transaction);
            SystemDal systemDal = mock(SystemDal.class);
            DmSysUserConfMapper configs = mock(DmSysUserConfMapper.class);
            when(systemDal.userConfMapper()).thenReturn(configs);
            AuthDal authDal = mock(AuthDal.class);
            DmAuthUserMapper users = mock(DmAuthUserMapper.class);
            when(authDal.userMapper()).thenReturn(users);
            when(users.lockByUid("owner")).thenReturn(new DmAuthUserDO());
            DmSysUserConfDO oldConfig = new DmSysUserConfDO();
            oldConfig.setConfigValue("before");
            when(configs.queryByUidAndConfigName("owner", configName)).thenReturn(oldConfig);
            RdpNotifyService validator = mock(RdpNotifyService.class);
            ProviderConfigRefresh refresh = mock(ProviderConfigRefresh.class);
            UserConfigServiceImpl service = new UserConfigServiceImpl();
            ReflectionTestUtils.setField(service, "txManager", transactions);
            ReflectionTestUtils.setField(service, "systemDal", systemDal);
            ReflectionTestUtils.setField(service, "authDal", authDal);
            ReflectionTestUtils.setField(service, "providerConfig", refresh);
            ReflectionTestUtils.setField(service, "notifyServices", List.of(validator));
            ReflectionTestUtils.setField(service, "pluginConfigServices", List.of());
            IllegalStateException expected = new IllegalStateException(failure);
            if ("validation".equals(failure)) {
                doThrow(expected).when(validator).notifyUserConfig(eq("owner"), anyList());
            } else if ("write".equals(failure)) {
                doThrow(expected).when(configs).updateUserConfig("owner", configName, "after");
            } else if ("commit".equals(failure)) {
                doThrow(expected).when(transactions).commit(transaction);
            }

            UpsertUserConfigFO update = new UpsertUserConfigFO();
            update.setUpdateConfigs(Map.of(configName, "after"));
            try {
                List<UpsertUserConfigLO> result = service.upsertConfigValue("owner", update);
                assertEquals("none", failure);
                assertEquals(1, result.size());
                InOrder order = inOrder(users, configs, validator, transactions, refresh);
                order.verify(users).lockByUid("owner");
                order.verify(configs).updateUserConfig("owner", configName, "after");
                order.verify(validator).notifyUserConfig(eq("owner"), anyList());
                order.verify(transactions).commit(transaction);
                order.verify(refresh).notifyUserConfig(eq("owner"), //
                        argThat(changes -> changes.size() == 1 && configName.equals(changes.get(0).getConfig()) //
                                           && changes.get(0).getTagType() == UserConfigTagType.OIDC));
            } catch (IllegalStateException error) {
                assertSame(expected, error);
                verifyNoInteractions(refresh);
                if (!"commit".equals(failure)) {
                    verify(transactions).rollback(transaction);
                }
            }
        }
    }

    @Test
    public void providerConfigurationRefreshesLocallyAfterSaveAndOnPeerReconciliation() {
        String owner = "owner";
        String setting = "feishu-setting";
        DmAuthUserDO user = new DmAuthUserDO();
        user.setUid(owner);
        DmAuthUserMapper users = mock(DmAuthUserMapper.class);
        when(users.listPrimaryAccount()).thenReturn(List.of(user));
        AuthDal authDal = mock(AuthDal.class);
        when(authDal.userMapper()).thenReturn(users);

        DmSysUserConfDO saved = new DmSysUserConfDO();
        saved.setConfigName(setting);
        saved.setConfigValue("before");
        DmSysUserConfMapper configs = mock(DmSysUserConfMapper.class);
        when(configs.listByUid(owner)).thenReturn(List.of(saved));
        SystemDal systemDal = mock(SystemDal.class);
        when(systemDal.userConfMapper()).thenReturn(configs);

        UserConfigKvDef definition = new UserConfigKvDef();
        definition.setConfigName(setting);
        definition.setUserConfigTagType(UserConfigTagType.FEISHU);
        UserConfigServiceImpl definitions = mock(UserConfigServiceImpl.class);
        when(definitions.fetchUserDefinedDefaultConfig(owner)).thenReturn(List.of(definition));

        LoginStarter localLogin = mock(LoginStarter.class);
        ApprovalStarter localApproval = mock(ApprovalStarter.class);
        ScheduledExecutorService localExecutor = mock(ScheduledExecutorService.class);
        ProviderConfigRefresh local = new ProviderConfigRefresh();
        ReflectionTestUtils.setField(local, "authDal", authDal);
        ReflectionTestUtils.setField(local, "systemDal", systemDal);
        ReflectionTestUtils.setField(local, "userConfigService", definitions);
        ReflectionTestUtils.setField(local, "loginStarter", localLogin);
        ReflectionTestUtils.setField(local, "approvalStarter", localApproval);
        ReflectionTestUtils.setField(local, "executor", localExecutor);

        LoginStarter peerLogin = mock(LoginStarter.class);
        ApprovalStarter peerApproval = mock(ApprovalStarter.class);
        ProviderConfigRefresh peer = new ProviderConfigRefresh();
        ReflectionTestUtils.setField(peer, "authDal", authDal);
        ReflectionTestUtils.setField(peer, "systemDal", systemDal);
        ReflectionTestUtils.setField(peer, "userConfigService", definitions);
        ReflectionTestUtils.setField(peer, "loginStarter", peerLogin);
        ReflectionTestUtils.setField(peer, "approvalStarter", peerApproval);

        ReflectionTestUtils.invokeMethod(local, "reconcile");
        ReflectionTestUtils.invokeMethod(peer, "reconcile");
        clearInvocations(localLogin, localApproval, peerLogin, peerApproval);

        saved.setConfigValue("after");
        local.notifyUserConfig(owner, List.of(providerConfigChange(setting, UserConfigTagType.FEISHU)));

        ArgumentCaptor<Runnable> queued = ArgumentCaptor.forClass(Runnable.class);
        verify(localExecutor).execute(queued.capture());
        verifyNoInteractions(localLogin, localApproval, peerLogin, peerApproval);

        queued.getValue().run();
        verify(localLogin).notifyUserConfig(eq(owner), argThat(changes -> "after".equals(changes.get(0).getNewValue())));
        verify(localApproval).notifyUserConfig(eq(owner), argThat(changes -> "after".equals(changes.get(0).getNewValue())));
        verifyNoInteractions(peerLogin, peerApproval);

        ReflectionTestUtils.invokeMethod(peer, "reconcile");
        verify(peerLogin).notifyUserConfig(eq(owner), argThat(changes -> "after".equals(changes.get(0).getNewValue())));
        verify(peerApproval).notifyUserConfig(eq(owner), argThat(changes -> "after".equals(changes.get(0).getNewValue())));
        ReflectionTestUtils.invokeMethod(peer, "reconcile");
        verifyNoMoreInteractions(peerLogin, peerApproval);
    }

    @Test
    public void providerReconciliationRetriesFailedOwners() {
        ProviderConfigRefresh refresh = spy(new ProviderConfigRefresh());
        AuthDal authDal = mock(AuthDal.class);
        DmAuthUserMapper users = mock(DmAuthUserMapper.class);
        when(authDal.userMapper()).thenReturn(users);
        ReflectionTestUtils.setField(refresh, "authDal", authDal);
        DmAuthUserDO first = new DmAuthUserDO();
        first.setUid("first");
        DmAuthUserDO second = new DmAuthUserDO();
        second.setUid("second");
        when(users.listPrimaryAccount()).thenReturn(List.of(first, second));
        AtomicBoolean firstAttempt = new AtomicBoolean(true);
        doAnswer(call -> {
            ProviderConfigChange change = call.getArgument(0);
            if ("first".equals(change.getOwnerUid()) && firstAttempt.getAndSet(false)) {
                throw new IllegalStateException("Temporary provider failure");
            }
            return null;
        }).when(refresh).apply(any(ProviderConfigChange.class));

        ReflectionTestUtils.invokeMethod(refresh, "reconcile");
        ReflectionTestUtils.invokeMethod(refresh, "reconcile");
        verify(refresh, times(2)).apply(argThat(change -> "first".equals(change.getOwnerUid()) && change.isLogin() && change.isApproval()));
        verify(refresh, times(2)).apply(argThat(change -> "second".equals(change.getOwnerUid()) && change.isLogin() && change.isApproval()));
    }

    @Test
    public void failedLoginRefreshDoesNotPreventApprovalRefreshOrCommitItsSnapshot() {
        String owner = "shared-provider-owner";
        SystemDal systemDal = mock(SystemDal.class);
        DmSysUserConfMapper configs = mock(DmSysUserConfMapper.class);
        when(systemDal.userConfMapper()).thenReturn(configs);
        when(configs.listByUid(owner)).thenReturn(List.of());
        UserConfigKvDef definition = new UserConfigKvDef();
        definition.setConfigName("shared-setting");
        definition.setDefaultValue("current");
        definition.setUserConfigTagType(UserConfigTagType.FEISHU);
        UserConfigServiceImpl definitions = mock(UserConfigServiceImpl.class);
        when(definitions.fetchUserDefinedDefaultConfig(owner)).thenReturn(List.of(definition));
        LoginStarter login = mock(LoginStarter.class);
        doThrow(new IllegalStateException("login restart failed")).doNothing().when(login).notifyUserConfig(eq(owner), anyList());
        ApprovalStarter approval = mock(ApprovalStarter.class);
        ProviderConfigRefresh refresh = new ProviderConfigRefresh();
        ReflectionTestUtils.setField(refresh, "systemDal", systemDal);
        ReflectionTestUtils.setField(refresh, "userConfigService", definitions);
        ReflectionTestUtils.setField(refresh, "loginStarter", login);
        ReflectionTestUtils.setField(refresh, "approvalStarter", approval);
        ProviderConfigChange change = new ProviderConfigChange();
        change.setOwnerUid(owner);
        change.setLogin(true);
        change.setApproval(true);
        try {
            refresh.apply(change);
            fail("the failed login update must remain visible and retryable");
        } catch (IllegalStateException expected) {
            assertEquals("provider configuration is not ready", expected.getMessage());
        }

        verify(approval).notifyUserConfig(eq(owner), anyList());
        refresh.apply(change);
        refresh.apply(change);
        verify(login, times(2)).notifyUserConfig(eq(owner), anyList());
        verifyNoMoreInteractions(approval);
    }

    private UserConfigMO providerConfigChange(String name, UserConfigTagType tag) {
        UserConfigMO config = new UserConfigMO();
        config.setConfig(name);
        config.setTagType(tag);
        config.setUpdate(true);
        return config;
    }

    @Test
    public void contactUpdatesUseExistingExternalLoginClient() {
        DmAuthUserDO external = new DmAuthUserDO();
        external.setUid("external-user");
        external.setUsername("external-login");
        external.setParentId(42L);
        external.setAccountType(AccountType.SUB_ACCOUNT);
        external.setBindType(AccountBindType.LDAP);
        DmAuthUserDO primary = new DmAuthUserDO();
        primary.setUid("provider-owner");

        AuthDal authDal = mock(AuthDal.class);
        DmAuthUserMapper users = mock(DmAuthUserMapper.class);
        when(authDal.userMapper()).thenReturn(users);
        when(users.queryByUid(external.getUid())).thenReturn(external);
        when(users.queryById(external.getParentId())).thenReturn(primary);
        ProviderConfigRefresh refresh = mock(ProviderConfigRefresh.class);
        LoginProviderSpi provider = mock(LoginProviderSpi.class);
        when(provider.authLogin(eq(primary.getUid()), any(LoginRequest.class))).thenReturn(new LoginResponse(null, true));
        RdpUserServiceImpl service = new RdpUserServiceImpl();
        ReflectionTestUtils.setField(service, "authDal", authDal);

        UpdateUserPhoneWithPwdFO phone = new UpdateUserPhoneWithPwdFO();
        phone.setPhone("13800000000");
        phone.setPassword("verification-password");
        UpdateUserEmailWithPwdFO email = new UpdateUserEmailWithPwdFO();
        email.setEmail("contact@example.invalid");
        email.setPassword("verification-password");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            plugins.when(() -> PluginManager.findSpi(LoginProviderSpi.class, LoginProvider.LDAP.name())).thenReturn(provider);

            assertTrue(service.updateUserPhoneWithPwd(external.getUid(), phone).isSuccess());
            assertTrue(service.updateUserEmailWithPwd(external.getUid(), email).isSuccess());

            InOrder order = inOrder(refresh, provider, users);
            order.verify(provider).authLogin(eq(primary.getUid()), //
                    argThat(request -> external.getUsername().equals(request.getLoginAccount()) //
                                       && phone.getPassword().equals(request.getLoginPassword()) && request.getLoginVerifyCode() == null));

            order.verify(users).updateUserContactInfo(external.getUid(), phone.getPhone(), null);
            order.verify(provider).authLogin(eq(primary.getUid()), any(LoginRequest.class));
            order.verify(users).updateUserContactInfo(external.getUid(), null, email.getEmail());

            verify(provider, times(2)).authLogin(eq(primary.getUid()), any(LoginRequest.class));
            verifyNoInteractions(refresh);
        }
    }

    @Test
    public void primaryAndInternalContactUpdatesKeepLocalPasswordChecks() {
        AuthDal authDal = mock(AuthDal.class);
        DmAuthUserMapper users = mock(DmAuthUserMapper.class);
        when(authDal.userMapper()).thenReturn(users);
        ProviderConfigRefresh refresh = mock(ProviderConfigRefresh.class);
        RdpUserServiceImpl service = new RdpUserServiceImpl();
        ReflectionTestUtils.setField(service, "authDal", authDal);

        UpdateUserPhoneWithPwdFO phone = new UpdateUserPhoneWithPwdFO();
        phone.setPhone("13800000000");
        phone.setPassword("verification-password");
        UpdateUserEmailWithPwdFO email = new UpdateUserEmailWithPwdFO();
        email.setEmail("contact@example.invalid");
        email.setPassword("verification-password");

        try (MockedStatic<RdpAuthUtils> passwords = mockStatic(RdpAuthUtils.class); MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            passwords.when(() -> RdpAuthUtils.isErrorPasswd("encoded-password", phone.getPassword())).thenReturn(false);

            for (AccountType type : List.of(AccountType.PRIMARY_ACCOUNT, AccountType.SUB_ACCOUNT)) {
                DmAuthUserDO user = new DmAuthUserDO();
                user.setUid(type.name());
                user.setAccountType(type);
                user.setBindType(AccountBindType.INTERNAL);
                user.setParentId(42L);
                user.setPassword("encoded-password");
                when(users.queryByUid(user.getUid())).thenReturn(user);

                assertTrue(service.updateUserPhoneWithPwd(user.getUid(), phone).isSuccess());
                assertTrue(service.updateUserEmailWithPwd(user.getUid(), email).isSuccess());
            }

            passwords.verify(() -> RdpAuthUtils.isErrorPasswd("encoded-password", phone.getPassword()), times(4));
            plugins.verifyNoInteractions();
        }

        verifyNoInteractions(refresh);
        verify(users, never()).queryById(anyLong());
    }

    @Test
    public void changedConnectionIsNotAutomaticallyRerouted() throws Exception {
        assertRoutingRetryContract(true);
    }

    @Test
    public void unknownTransportOutcomeIsNeverAutomaticallyReplayed() throws Exception {
        assertRoutingRetryContract(false);
    }

    @Test
    public void registryReportsUnexpectedFailuresWithoutAlertingExpectedRejections() {
        SystemDal systemDal = mock(SystemDal.class);
        DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
        when(systemDal.workerMapper()).thenReturn(workers);
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        when(cluster.getInstanceId()).thenReturn("console-a");
        when(cluster.isAcceptingWork()).thenReturn(true);
        when(cluster.isAlive("console-b")).thenReturn(true);
        RSocketExceptionManager errors = mock(RSocketExceptionManager.class);
        DmWorkerRegisterNotify callback = mock(DmWorkerRegisterNotify.class);
        ExecutionDal executionDal = mock(ExecutionDal.class);
        DmExecSessionMapper sessions = mock(DmExecSessionMapper.class);
        when(executionDal.sessionMapper()).thenReturn(sessions);
        DmServerSideRegistry registry = new DmServerSideRegistry(mock(AuthDal.class), systemDal, executionDal, List.of(callback), cluster, errors);
        RSocketRegisterInfo info = new RSocketRegisterInfo();
        info.setWorkerSeqNumber("test-worker");
        RSocketRequester requester = mock(RSocketRequester.class);
        when(requester.rsocket()).thenReturn(mock(RSocket.class));
        info.setRequester(requester);

        IllegalStateException databaseFailure = new IllegalStateException("metadata unavailable");
        when(workers.lockByWsn("test-worker")).thenThrow(databaseFailure);
        try {
            registry.register(info);
            fail("unexpected database failure must propagate");
        } catch (IllegalStateException expected) {
            assertSame(databaseFailure, expected);
        }

        verify(errors).saveExcOrAlert(databaseFailure);

        DmSysWorkerDO worker = new DmSysWorkerDO();
        worker.setWorkerSeqNumber("test-worker");
        worker.setOwnerInstanceId("console-b");
        worker.setConnectionGeneration(7);
        worker.setConnStatus(WorkerConnStatus.CONNECTED);
        doReturn(worker).when(workers).lockByWsn("test-worker");
        try {
            registry.register(info);
            fail("an active owner must reject another registration");
        } catch (IllegalStateException expected) {
            assertEquals("worker already has an active owner", expected.getMessage());
        }

        // A stale disposed local entry must not steal ownership from another alive Console
        RSocketRegisterInfo staleLocal = new RSocketRegisterInfo();
        staleLocal.setWorkerSeqNumber("test-worker");
        staleLocal.setOwnerConsoleId("console-a");
        staleLocal.setConnectionGeneration(6);
        RSocketRequester staleRequester = mock(RSocketRequester.class);
        RSocket staleSocket = mock(RSocket.class);
        when(staleSocket.isDisposed()).thenReturn(true);
        when(staleRequester.rsocket()).thenReturn(staleSocket);
        staleLocal.setRequester(staleRequester);
        @SuppressWarnings("unchecked")
        Map<String, RSocketRegisterInfo> localConns = (Map<String, RSocketRegisterInfo>) ReflectionTestUtils.getField(registry, "connections");
        localConns.put("test-worker", staleLocal);
        try {
            registry.register(info);
            fail("stale disposed local entry must not steal active peer owner");
        } catch (IllegalStateException expected) {
            assertEquals("worker already has an active owner", expected.getMessage());
        } finally {
            localConns.remove("test-worker");
        }

        verifyNoMoreInteractions(errors);

        worker.setConnStatus(WorkerConnStatus.DISCONNECTED);
        when(workers.updateConnectionByWsnAndOwner(any())).thenReturn(1);
        IllegalStateException callbackFailure = new IllegalStateException("registration callback failed");
        doThrow(callbackFailure).when(callback).notifyRegister("test-worker");
        try {
            registry.register(info);
            fail("unexpected callback failure must propagate");
        } catch (IllegalStateException expected) {
            assertSame(callbackFailure, expected);
        }

        verify(errors).saveExcOrAlert(callbackFailure);
        InOrder claimedBeforeInvalidation = inOrder(workers, sessions, callback);
        claimedBeforeInvalidation.verify(workers).updateConnectionByWsn(any());
        claimedBeforeInvalidation.verify(sessions).updateActiveBatchIdByWsn("test-worker", DmExecSessionDO.INTERRUPTED_BATCH_ID);
        claimedBeforeInvalidation.verify(callback).notifyRegister("test-worker");

        IllegalStateException unregisterFailure = new IllegalStateException("metadata unavailable during unregister");
        doThrow(unregisterFailure).when(workers).updateConnectionByWsnAndOwner(any());
        try {
            registry.unRegister(info);
            fail("unexpected unregister failure must propagate");
        } catch (IllegalStateException expected) {
            assertSame(unregisterFailure, expected);
        }

        verify(errors).saveExcOrAlert(unregisterFailure);
    }

    @Test
    public void forwardedRequestRestoresTheCallerAndExecutorMdc() throws Exception {
        ConsoleInternalClient internalClient = mock(ConsoleInternalClient.class);
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        when(cluster.getInstanceId()).thenReturn("console-b");
        DmServerSender sender = mock(DmServerSender.class);
        ConsoleInternalController controller = new ConsoleInternalController();
        ReflectionTestUtils.setField(controller, "internalClient", internalClient);
        ReflectionTestUtils.setField(controller, "cluster", cluster);
        ReflectionTestUtils.setField(controller, "sender", sender);
        ReflectionTestUtils.setField(controller, "channels", mock(WsChannel.class));
        ThreadPoolExecutor executor;
        Map<String, String> previous = MDC.getCopyOfContextMap();
        try {
            assertNull(ReflectionTestUtils.getField(controller, "calls"));
            ReflectionTestUtils.invokeMethod(controller, "init");
            executor = (ThreadPoolExecutor) ReflectionTestUtils.getField(controller, "calls");
            assertEquals(4, executor.getCorePoolSize());
            assertEquals(16, executor.getMaximumPoolSize());
            assertEquals(30, executor.getKeepAliveTime(TimeUnit.SECONDS));
            assertEquals(64, executor.getQueue().remainingCapacity());
            assertTrue(executor.getRejectedExecutionHandler() instanceof ThreadPoolExecutor.AbortPolicy);
            Thread worker = executor.getThreadFactory().newThread(() -> {
            });

            assertTrue(worker.isDaemon());
            assertEquals("console-peer-rpc", worker.getName());
            executor.setCorePoolSize(1);
            executor.setMaximumPoolSize(1);
            executor.submit(() -> MDC.setContextMap(Map.of("module", "executor-module", "trace", "executor-trace"))).get(5, TimeUnit.SECONDS);
            when(sender.sendLocal(any())).thenAnswer(invocation -> {
                assertEquals("caller-module", MDC.get("module"));
                assertEquals("caller-trace", MDC.get("trace"));
                return RSocketRespUtil.buildSuccess("pong");
            });

            ConsoleForwardRequest request = new ConsoleForwardRequest();
            request.setOriginConsoleId("console-a");
            request.setTargetConsoleId("console-b");
            request.setForwardCount(1);
            request.setDeadline(System.currentTimeMillis() + 10000);
            request.setRoute("test.worker.ping");
            request.setLocale("en-US");
            request.setParams(List.of());
            String body = JsonUtils.toJson(request);
            HttpServletRequest servletRequest = mock(HttpServletRequest.class);
            when(internalClient.verify(servletRequest, body)).thenReturn("console-a");
            when(servletRequest.getHeader(ConsoleInternalClient.HEADER_DEADLINE)).thenReturn(String.valueOf(request.getDeadline()));

            MDC.setContextMap(Map.of("module", "caller-module", "trace", "caller-trace"));
            assertEquals("1", controller.forward(body, servletRequest).get(5, TimeUnit.SECONDS).getCode());
            assertEquals("caller-module", MDC.get("module"));
            assertEquals("caller-trace", MDC.get("trace"));
            assertEquals(Map.of("module", "executor-module", "trace", "executor-trace"), executor.submit(() -> {
                return MDC.getCopyOfContextMap();
            }).get(5, TimeUnit.SECONDS));
            controller.stop();
            controller.stop();
            assertTrue(executor.isShutdown());
        } finally {
            controller.stop();
            if (previous == null) {
                MDC.clear();
            } else {
                MDC.setContextMap(previous);
            }
        }
    }

    @Test
    public void peerClientCreatesItsOwnedResourcesOnlyDuringInitAndDoesNotReviveAfterStop() {
        ConsoleInternalClient internalClient = new ConsoleInternalClient();
        ReflectionTestUtils.setField(internalClient, "properties", new ConsoleClusterProperties());
        ReflectionTestUtils.setField(internalClient, "cluster", mock(ConsoleClusterService.class));
        try {
            assertNull(ReflectionTestUtils.getField(internalClient, "client"));
            assertNull(ReflectionTestUtils.getField(internalClient, "mac"));
            ReflectionTestUtils.invokeMethod(internalClient, "init");
            OkHttpClient client = (OkHttpClient) ReflectionTestUtils.getField(internalClient, "client");
            assertNotNull(client);
            assertNull(ReflectionTestUtils.getField(internalClient, "mac"));
            assertFalse(client.retryOnConnectionFailure());
            assertFalse(client.followRedirects());
            assertFalse(client.followSslRedirects());
            assertFalse(client.dispatcher().executorService().isShutdown());
            ReflectionTestUtils.invokeMethod(internalClient, "init");
            assertSame(client, ReflectionTestUtils.getField(internalClient, "client"));

            internalClient.stop();
            internalClient.stop();
            ReflectionTestUtils.invokeMethod(internalClient, "init");
            assertSame(client, ReflectionTestUtils.getField(internalClient, "client"));
            assertNull(ReflectionTestUtils.getField(internalClient, "mac"));
            assertTrue(client.dispatcher().executorService().isShutdown());
            assertEquals(0, client.connectionPool().connectionCount());
        } finally {
            internalClient.stop();
        }
    }

    @Test
    public void peerClientStoppedBeforeInitDoesNotCreateAClient() {
        ConsoleInternalClient internalClient = new ConsoleInternalClient();
        ReflectionTestUtils.setField(internalClient, "properties", new ConsoleClusterProperties());
        ReflectionTestUtils.setField(internalClient, "cluster", mock(ConsoleClusterService.class));
        try {
            internalClient.stop();
            internalClient.stop();
            ReflectionTestUtils.invokeMethod(internalClient, "init");
            assertNull(ReflectionTestUtils.getField(internalClient, "client"));
            assertNull(ReflectionTestUtils.getField(internalClient, "mac"));
        } finally {
            internalClient.stop();
        }
    }

    @Test
    public void peerHmacInitializationPreservesTheExistingUtf8SignatureAcrossCallsAndLifecycle() throws Exception {
        ConsoleClusterProperties properties = new ConsoleClusterProperties();
        properties.setEnabled(true);
        properties.setSecret("共享密钥🔐");
        ConsoleInternalClient internalClient = new ConsoleInternalClient();
        ReflectionTestUtils.setField(internalClient, "properties", properties);
        ReflectionTestUtils.setField(internalClient, "cluster", mock(ConsoleClusterService.class));
        try {
            assertNull(ReflectionTestUtils.getField(internalClient, "mac"));
            assertNull(ReflectionTestUtils.getField(internalClient, "client"));
            internalClient.init();
            Mac initialized = (Mac) ReflectionTestUtils.getField(internalClient, "mac");
            OkHttpClient client = (OkHttpClient) ReflectionTestUtils.getField(internalClient, "client");
            assertNotNull(initialized);
            assertNotNull(client);
            for (int round = 0; round < 16; round++) {
                String origin = "console-a";
                String target = "console-b";
                String path = ConsoleInternalPaths.DISPATCH;
                String deadline = "1800000030000";
                String timestamp = "1800000000000";
                String nonce = "utf8-" + round;
                String body = "{\"message\":\"中文与emoji🔐\",\"round\":" + round + "}\n";
                String canonical = origin + "\n" + target + "\nPOST\n" + path + "\n" + deadline + "\n" + timestamp + "\n" + nonce + "\n" + body;
                Mac oracle = Mac.getInstance("HmacSHA256");
                oracle.init(new SecretKeySpec(properties.getSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
                String expected = Base64.getEncoder().encodeToString(oracle.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
                assertEquals(expected, ReflectionTestUtils.invokeMethod(internalClient, "signature", origin, target, path, deadline, timestamp, nonce, body));
                assertSame(initialized, ReflectionTestUtils.getField(internalClient, "mac"));
            }

            internalClient.init();
            assertSame(initialized, ReflectionTestUtils.getField(internalClient, "mac"));
            assertSame(client, ReflectionTestUtils.getField(internalClient, "client"));
            internalClient.stop();
            internalClient.stop();
            internalClient.init();
            assertSame(initialized, ReflectionTestUtils.getField(internalClient, "mac"));
            assertSame(client, ReflectionTestUtils.getField(internalClient, "client"));
            assertTrue(client.dispatcher().executorService().isShutdown());
        } finally {
            internalClient.stop();
        }
    }

    @Test(timeout = 20000)
    public void peerHmacRemainsIndependentAcrossConcurrentSigningAndVerification() throws Exception {
        ConsoleClusterProperties properties = new ConsoleClusterProperties();
        properties.setEnabled(true);
        properties.setSecret("并发签名🔐");
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        when(cluster.isLeaseValid()).thenReturn(true);
        when(cluster.getInstanceId()).thenReturn("console-b");
        when(cluster.isAlive("console-a")).thenReturn(true);
        ConsoleInternalClient internalClient = new ConsoleInternalClient();
        ReflectionTestUtils.setField(internalClient, "properties", properties);
        ReflectionTestUtils.setField(internalClient, "cluster", cluster);
        ExecutorService executor = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        try {
            internalClient.init();
            List<Future<?>> requests = new ArrayList<>();
            for (int worker = 0; worker < 8; worker++) {
                int workerId = worker;
                requests.add(executor.submit(() -> {
                    start.await();
                    for (int round = 0; round < 32; round++) {
                        String origin = "console-a";
                        String target = "console-b";
                        String path = ConsoleInternalPaths.DISPATCH;
                        String timestamp = String.valueOf(System.currentTimeMillis());
                        String deadline = String.valueOf(System.currentTimeMillis() + 30000);
                        String nonce = "concurrent-" + workerId + "-" + round;
                        String body = "{\"message\":\"并发中文🔐\",\"worker\":" + workerId + ",\"round\":" + round + "}";
                        String canonical = origin + "\n" + target + "\nPOST\n" + path + "\n" + deadline + "\n" + timestamp + "\n" + nonce + "\n" + body;
                        Mac oracle = Mac.getInstance("HmacSHA256");
                        oracle.init(new SecretKeySpec(properties.getSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
                        String expected = Base64.getEncoder().encodeToString(oracle.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
                        String signature = ReflectionTestUtils.invokeMethod(internalClient, "signature", origin, target, path, deadline, timestamp, nonce, body);
                        assertEquals(expected, signature);
                        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
                        request.addHeader(ConsoleInternalClient.HEADER_ORIGIN, origin);
                        request.addHeader(ConsoleInternalClient.HEADER_TARGET, target);
                        request.addHeader(ConsoleInternalClient.HEADER_TIME, timestamp);
                        request.addHeader(ConsoleInternalClient.HEADER_DEADLINE, deadline);
                        request.addHeader(ConsoleInternalClient.HEADER_NONCE, nonce);
                        request.addHeader(ConsoleInternalClient.HEADER_SIGNATURE, expected);
                        assertEquals(origin, internalClient.verify(request, body));
                        try {
                            internalClient.verify(request, body);
                            fail("a verified nonce must not be accepted twice");
                        } catch (IllegalArgumentException expectedReplay) {
                            assertEquals("cluster request replay rejected", expectedReplay.getCause().getMessage());
                        }
                    }
                    return null;
                }));
            }

            start.countDown();
            for (Future<?> request : requests) {
                request.get(10, TimeUnit.SECONDS);
            }

            assertEquals(256, ((Map<?, ?>) ReflectionTestUtils.getField(internalClient, "nonces")).size());
        } finally {
            start.countDown();
            executor.shutdownNow();
            internalClient.stop();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    public void enabledPeerRejectsMissingOrBlankSecretsBeforeAllocatingResources() throws Exception {
        for (String secret : Arrays.asList(null, "", " ", "\t\r\n")) {
            ConsoleClusterProperties properties = new ConsoleClusterProperties();
            properties.setEnabled(true);
            properties.setSecret(secret);
            ConsoleInternalClient internalClient = new ConsoleInternalClient();
            ReflectionTestUtils.setField(internalClient, "properties", properties);
            ReflectionTestUtils.setField(internalClient, "cluster", mock(ConsoleClusterService.class));
            try {
                try {
                    internalClient.init();
                    fail("enabled cluster must reject a missing or blank secret during initialization");
                } catch (IllegalArgumentException expected) {
                    assertTrue(expected.getMessage().toLowerCase(Locale.ROOT).contains("secret"));
                }

                assertNull(ReflectionTestUtils.getField(internalClient, "mac"));
                assertNull(ReflectionTestUtils.getField(internalClient, "client"));
                internalClient.stop();
                internalClient.stop();
                properties.setSecret("valid-after-stop");
                internalClient.init();
                assertNull(ReflectionTestUtils.getField(internalClient, "mac"));
                assertNull(ReflectionTestUtils.getField(internalClient, "client"));
            } finally {
                internalClient.stop();
            }
        }
    }

    @Test
    public void websocketInitializesItsNotificationPoolOnceAndDoesNotReviveAfterStop() throws Exception {
        WsChannel channel = new WsChannel();
        try (MockedStatic<DmGlobalEventBus> events = mockStatic(DmGlobalEventBus.class)) {
            try {
                assertNull(ReflectionTestUtils.getField(channel, "notifications"));
                channel.init();
                ThreadPoolExecutor notifications = (ThreadPoolExecutor) ReflectionTestUtils.getField(channel, "notifications");
                assertEquals(2, notifications.getCorePoolSize());
                assertEquals(8, notifications.getMaximumPoolSize());
                assertEquals(30, notifications.getKeepAliveTime(TimeUnit.SECONDS));
                assertEquals(256, notifications.getQueue().remainingCapacity());
                assertTrue(notifications.getRejectedExecutionHandler() instanceof ThreadPoolExecutor.AbortPolicy);
                Thread worker = notifications.getThreadFactory().newThread(() -> {
                });

                assertTrue(worker.isDaemon());
                assertEquals("console-user-notification", worker.getName());
                channel.init();
                assertSame(notifications, ReflectionTestUtils.getField(channel, "notifications"));
                channel.stop();
                channel.stop();
                channel.init();
                assertSame(notifications, ReflectionTestUtils.getField(channel, "notifications"));
                assertTrue(notifications.isShutdown());
                assertFalse(((AtomicBoolean) ReflectionTestUtils.getField(channel, "inited")).get());
                events.verify(() -> DmGlobalEventBus.addQueryResultEventListen(any()), times(1));
            } finally {
                channel.stop();
            }
        }
    }

    @Test
    public void websocketStoppedBeforeInitDoesNotCreateResourcesOrListeners() throws Exception {
        WsChannel channel = new WsChannel();
        try (MockedStatic<DmGlobalEventBus> events = mockStatic(DmGlobalEventBus.class)) {
            try {
                channel.stop();
                channel.stop();
                channel.init();
                assertNull(ReflectionTestUtils.getField(channel, "notifications"));
                assertFalse(((AtomicBoolean) ReflectionTestUtils.getField(channel, "inited")).get());
                events.verifyNoInteractions();
            } finally {
                channel.stop();
            }
        }
    }

    @Test
    public void websocketReleasesItsPoolWhenListenerInitializationFails() throws Exception {
        WsChannel channel = new WsChannel();
        IllegalStateException initializationFailure = new IllegalStateException("event listener registration failed");
        try (MockedStatic<DmGlobalEventBus> events = mockStatic(DmGlobalEventBus.class)) {
            events.when(() -> DmGlobalEventBus.addQueryResultEventListen(any())).thenThrow(initializationFailure);
            try {
                try {
                    channel.init();
                    fail("listener registration must fail");
                } catch (IllegalStateException expected) {
                    assertSame(initializationFailure, expected);
                }

                ThreadPoolExecutor notifications = (ThreadPoolExecutor) ReflectionTestUtils.getField(channel, "notifications");
                assertTrue(notifications.isShutdown());
                assertFalse(((AtomicBoolean) ReflectionTestUtils.getField(channel, "inited")).get());
                channel.stop();
                channel.stop();
                channel.init();
                assertSame(notifications, ReflectionTestUtils.getField(channel, "notifications"));
                assertTrue(notifications.isShutdown());
                assertFalse(((AtomicBoolean) ReflectionTestUtils.getField(channel, "inited")).get());
                events.verify(() -> DmGlobalEventBus.addQueryResultEventListen(any()), times(1));
            } finally {
                channel.stop();
            }
        }
    }

    @Test
    public void consoleInventoryReportsExpiredInstancesAsOffline() throws Exception {
        DmSysConsoleDO online = new DmSysConsoleDO();
        online.setConsoleInstanceId("control-a");
        online.setAdvertiseUrl("http://console-a:8222");
        online.setState("READY");
        online.setLeaseUntil(new Date(Long.MAX_VALUE));

        DmSysConsoleDO expired = new DmSysConsoleDO();
        expired.setConsoleInstanceId("control-b");
        expired.setState("OFFLINE");
        expired.setLeaseUntil(new Date(0));

        DmSysConsoleMapper mapper = mock(DmSysConsoleMapper.class);
        when(mapper.listConsolesWithStatus()).thenReturn(List.of(online, expired));
        ConsoleClusterService service = new ConsoleClusterService();
        ReflectionTestUtils.setField(service, "mapper", mapper);
        ClusterController controller = new ClusterController();
        ReflectionTestUtils.setField(controller, "consoleClusterService", service);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();

        mvc.perform(post("/api/entry/cluster/listConsoleInstances"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].consoleInstanceId").value("control-a"))
            .andExpect(jsonPath("$.data[0].advertiseUrl").value("http://console-a:8222"))
            .andExpect(jsonPath("$.data[0].status").value("READY"))
            .andExpect(jsonPath("$.data[1].consoleInstanceId").value("control-b"))
            .andExpect(jsonPath("$.data[1].status").value("OFFLINE"))
            .andExpect(jsonPath("$.data[0].instanceId").doesNotExist());
    }

    @Test
    public void duplicateConsoleIdIsRejectedUntilTheOldLeaseExpires() {
        ConsoleClusterProperties properties = new ConsoleClusterProperties();
        properties.setInstanceId("console-a");
        DmSysConsoleMapper mapper = mock(DmSysConsoleMapper.class);
        doThrow(new DuplicateKeyException("duplicate ID")).when(mapper).insertConsole(any());
        when(mapper.replaceExpiredConsole(any())).thenReturn(0, 1);
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean(WsChannel.class)).thenReturn(mock(WsChannel.class));
        when(context.getBean(BulkRSocketSessionRegistry.class)).thenReturn(mock(BulkRSocketSessionRegistry.class));
        when(context.getBean(RSocketServerSender.class)).thenReturn(mock(RSocketServerSender.class));
        ConsoleClusterService rejected = new ConsoleClusterService();
        ConsoleClusterService restarted = new ConsoleClusterService();
        for (ConsoleClusterService cluster : List.of(rejected, restarted)) {
            ReflectionTestUtils.setField(cluster, "properties", properties);
            ReflectionTestUtils.setField(cluster, "mapper", mapper);
            ReflectionTestUtils.setField(cluster, "context", context);
        }

        try {
            try {
                rejected.init();
                fail("a live Console already owns the configured ID");
            } catch (IllegalStateException expected) {
                assertEquals("Console instance ID is already in use: console-a", expected.getMessage());
            }

            assertFalse(rejected.isLeaseValid());
            restarted.init();
            assertTrue(restarted.isLeaseValid());
            assertEquals(rejected.getConsoleInstanceId(), restarted.getConsoleInstanceId());
            assertNotEquals(rejected.getInstanceId(), restarted.getInstanceId());
        } finally {
            rejected.stop();
            restarted.stop();
        }
    }

    @Test(timeout = 5000)
    public void springInjectsClusterBeforeUnifiedInitializationAndClosesItsLeaseScheduler() throws Exception {
        ConsoleClusterProperties properties = new ConsoleClusterProperties();
        properties.setInstanceId("configured-console");
        DmSysConsoleMapper mapper = mock(DmSysConsoleMapper.class);
        WsChannel channels = mock(WsChannel.class);
        RSocketServerSender sender = mock(RSocketServerSender.class);
        when(mapper.updateStateAndLeaseUntilExcludingState(anyString(), eq(ConsoleLeaseState.READY.name()), eq(ConsoleLeaseState.DRAINING.name()))).thenReturn(1);
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.getBeanFactory().registerSingleton("properties", properties);
        context.getBeanFactory().registerSingleton("mapper", mapper);
        context.getBeanFactory().registerSingleton("channels", channels);
        context.getBeanFactory().registerSingleton("sender", sender);
        context.getBeanFactory().registerSingleton("bulkSessions", mock(BulkRSocketSessionRegistry.class));
        context.registerBean(ConsoleClusterService.class);
        try {
            verifyNoInteractions(mapper);
            context.refresh();

            ConsoleClusterService cluster = context.getBean(ConsoleClusterService.class);
            assertSame(properties, ReflectionTestUtils.getField(cluster, "properties"));
            assertSame(mapper, ReflectionTestUtils.getField(cluster, "mapper"));
            assertSame(context, ReflectionTestUtils.getField(cluster, "context"));
            assertNull(ReflectionTestUtils.getField(cluster, "renewal"));
            assertFalse(cluster.isLeaseValid());
            verifyNoInteractions(mapper);

            UnifiedPostConstructUtils.doPostConstruct(context, type -> type == ConsoleClusterService.class);

            ScheduledExecutorService renewal = (ScheduledExecutorService) ReflectionTestUtils.getField(cluster, "renewal");
            assertNotNull(renewal);
            assertFalse(renewal.isShutdown());
            assertTrue(cluster.isLeaseValid());
            assertFalse(cluster.isAcceptingWork());
            ArgumentCaptor<DmSysConsoleDO> member = ArgumentCaptor.forClass(DmSysConsoleDO.class);
            verify(mapper).insertConsole(member.capture());
            assertEquals(cluster.getInstanceId(), member.getValue().getInstanceId());
            assertEquals("configured-console", member.getValue().getConsoleInstanceId());
            assertEquals(ConsoleLeaseState.STARTING.name(), member.getValue().getState());
            ReflectionTestUtils.invokeMethod(cluster, "init");
            assertSame(renewal, ReflectionTestUtils.getField(cluster, "renewal"));
            cluster.markReady();
            assertTrue(cluster.isAcceptingWork());

            UnifiedPostConstructUtils.doDestroyConstruct(context, type -> type == ConsoleClusterService.class);
            assertTrue(renewal.isShutdown());
            assertFalse(cluster.isAcceptingWork());
            verify(channels).stop();
            verify(sender).shutdown();
            cluster.stop();
            ReflectionTestUtils.invokeMethod(cluster, "init");
            assertSame(renewal, ReflectionTestUtils.getField(cluster, "renewal"));
            assertTrue(renewal.isShutdown());
            assertFalse(cluster.isLeaseValid());
            verify(mapper, times(1)).insertConsole(any());
            context.close();
            assertTrue(renewal.isShutdown());
            verify(channels, times(1)).stop();
            verify(sender, times(1)).shutdown();
        } finally {
            if (context.isActive()) {
                UnifiedPostConstructUtils.doDestroyConstruct(context, type -> type == ConsoleClusterService.class);
            }

            context.close();
        }
    }

    @Test
    public void unifiedLifecycleInitializesResourcesBeforeTheLeaseAndDrainsTheLeaseFirst() throws Exception {
        ConsoleInternalClient internalClient = mock(ConsoleInternalClient.class);
        ConsoleInternalController controller = mock(ConsoleInternalController.class);
        WsChannel channels = mock(WsChannel.class);
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        Map<String, UnifiedPostConstruct> beans = new LinkedHashMap<>();
        beans.put("cluster", cluster);
        beans.put("channels", channels);
        beans.put("internalClient", internalClient);
        beans.put("controller", controller);
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBeansOfType(UnifiedPostConstruct.class)).thenReturn(beans);
        doReturn(ConsoleClusterService.class).when(context).getType("cluster");
        doReturn(WsChannel.class).when(context).getType("channels");
        doReturn(ConsoleInternalClient.class).when(context).getType("internalClient");
        doReturn(ConsoleInternalController.class).when(context).getType("controller");

        UnifiedPostConstructUtils.doPostConstruct(context);
        UnifiedPostConstructUtils.doDestroyConstruct(context);

        for (UnifiedPostConstruct resource : List.of(internalClient, controller, channels)) {
            InOrder lifecycle = inOrder(resource, cluster);
            lifecycle.verify(resource).init();
            lifecycle.verify(cluster).init();
            lifecycle.verify(cluster).stop();
            lifecycle.verify(resource).stop();
        }
    }

    @Test
    public void unifiedShutdownContinuesClosingResourcesWhenDrainingTheLeaseFails() {
        DmSysConsoleMapper mapper = mock(DmSysConsoleMapper.class);
        WsChannel channels = mock(WsChannel.class);
        RSocketServerSender sender = mock(RSocketServerSender.class);
        ConsoleInternalClient internalClient = mock(ConsoleInternalClient.class);
        ConsoleInternalController controller = mock(ConsoleInternalController.class);
        ScheduledExecutorService renewal = mock(ScheduledExecutorService.class);
        ApplicationContext context = mock(ApplicationContext.class);
        BulkRSocketSessionRegistry sessions = mock(BulkRSocketSessionRegistry.class);
        when(context.getBean(BulkRSocketSessionRegistry.class)).thenReturn(sessions);
        doThrow(new IllegalStateException("bulk close failed")).when(sessions).shutdown();
        when(context.getBean(WsChannel.class)).thenReturn(channels);
        when(context.getBean(RSocketServerSender.class)).thenReturn(sender);

        ConsoleClusterService cluster = new ConsoleClusterService();
        ReflectionTestUtils.setField(cluster, "mapper", mapper);
        ReflectionTestUtils.setField(cluster, "context", context);
        ReflectionTestUtils.setField(cluster, "renewal", renewal);
        when(mapper.updateStateAndLeaseUntilToNow(cluster.getInstanceId(), ConsoleLeaseState.DRAINING.name())).thenThrow(new IllegalStateException("database unavailable"));

        Map<String, UnifiedPostConstruct> beans = new LinkedHashMap<>();
        beans.put("cluster", cluster);
        beans.put("internalClient", internalClient);
        beans.put("controller", controller);
        when(context.getBeansOfType(UnifiedPostConstruct.class)).thenReturn(beans);
        doReturn(ConsoleClusterService.class).when(context).getType("cluster");
        doReturn(ConsoleInternalClient.class).when(context).getType("internalClient");
        doReturn(ConsoleInternalController.class).when(context).getType("controller");

        UnifiedPostConstructUtils.doDestroyConstruct(context);

        assertFalse(cluster.isLeaseValid());
        assertEquals(ConsoleLeaseState.DRAINING, ReflectionTestUtils.getField(cluster, "state"));
        verify(channels).stop();
        verify(sessions).shutdown();
        verify(sender).shutdown();
        InOrder shutdown = inOrder(renewal, mapper, controller, internalClient);
        shutdown.verify(renewal).shutdownNow();
        shutdown.verify(mapper).updateStateAndLeaseUntilToNow(cluster.getInstanceId(), ConsoleLeaseState.DRAINING.name());
        shutdown.verify(controller).stop();
        shutdown.verify(internalClient).stop();
        verifyNoMoreInteractions(mapper);
    }

    @Test
    public void rsocketReadyFailureClosesTheStartedServerAndPreservesTheOriginalFailure() {
        for (boolean cleanupFails : List.of(false, true)) {
            ConsoleRSocketServer server = mock(ConsoleRSocketServer.class);
            ConsoleClusterService cluster = mock(ConsoleClusterService.class);
            ApplicationContext context = mock(ApplicationContext.class);
            when(context.getClassLoader()).thenReturn(getClass().getClassLoader());
            IllegalStateException readyFailure = new IllegalStateException("console lease is not valid");
            IllegalStateException cleanupFailure = new IllegalStateException("server cleanup failed");
            doThrow(readyFailure).when(cluster).markReady();
            if (cleanupFails) {
                doThrow(cleanupFailure).when(server).stop();
            }

            RSocketServerServiceImpl service = new RSocketServerServiceImpl();
            ReflectionTestUtils.setField(service, "consoleRSocketServer", server);
            ReflectionTestUtils.setField(service, "cluster", cluster);
            ReflectionTestUtils.setField(service, "applicationContext", context);
            try (MockedStatic<RSocketApiManager> apis = mockStatic(RSocketApiManager.class)) {
                try {
                    service.init();
                    fail("READY publication must fail");
                } catch (IllegalStateException expected) {
                    assertSame(readyFailure, expected);
                    assertEquals(cleanupFails ? 1 : 0, expected.getSuppressed().length);
                    if (cleanupFails) {
                        assertSame(cleanupFailure, expected.getSuppressed()[0]);
                    }
                }

                apis.verify(() -> RSocketApiManager.scanAllApiAndRegister(eq(getClass().getClassLoader()), eq("com.clougence.clouddm"), any()));
            }

            InOrder startup = inOrder(server, cluster);
            startup.verify(server).start();
            startup.verify(cluster).markReady();
            startup.verify(server).stop();
        }
    }

    @Test
    public void clusterCanStopAfterConfigurationValidationFailsWithoutCreatingAScheduler() {
        ConsoleClusterProperties properties = new ConsoleClusterProperties();
        properties.setEnabled(true);
        DmSysConsoleMapper mapper = mock(DmSysConsoleMapper.class);
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean(WsChannel.class)).thenReturn(mock(WsChannel.class));
        when(context.getBean(BulkRSocketSessionRegistry.class)).thenReturn(mock(BulkRSocketSessionRegistry.class));
        when(context.getBean(RSocketServerSender.class)).thenReturn(mock(RSocketServerSender.class));
        ConsoleClusterService cluster = new ConsoleClusterService();
        ReflectionTestUtils.setField(cluster, "properties", properties);
        ReflectionTestUtils.setField(cluster, "mapper", mapper);
        ReflectionTestUtils.setField(cluster, "context", context);
        try {
            try {
                ReflectionTestUtils.invokeMethod(cluster, "init");
                fail("cluster configuration must be validated before starting resources");
            } catch (IllegalArgumentException expected) {
                assertNull(ReflectionTestUtils.getField(cluster, "renewal"));
            }

            cluster.stop();
            cluster.stop();
            ReflectionTestUtils.invokeMethod(cluster, "init");
            assertNull(ReflectionTestUtils.getField(cluster, "renewal"));
            verify(mapper, never()).insertConsole(any());
        } finally {
            cluster.stop();
        }
    }

    @Test(timeout = 5000)
    public void singleConsoleRecoversItsLeaseWithoutRevivingAfterStop() {
        ConsoleClusterProperties properties = new ConsoleClusterProperties();
        DmSysConsoleMapper mapper = mock(DmSysConsoleMapper.class);
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean(WsChannel.class)).thenReturn(mock(WsChannel.class));
        when(context.getBean(BulkRSocketSessionRegistry.class)).thenReturn(mock(BulkRSocketSessionRegistry.class));
        when(context.getBean(RSocketServerSender.class)).thenReturn(mock(RSocketServerSender.class));
        ConsoleClusterService cluster = new ConsoleClusterService();
        ReflectionTestUtils.setField(cluster, "properties", properties);
        ReflectionTestUtils.setField(cluster, "mapper", mapper);
        ReflectionTestUtils.setField(cluster, "context", context);
        ReflectionTestUtils.setField(cluster, "state", ConsoleLeaseState.READY);
        when(mapper.updateStateAndLeaseUntilExcludingState(cluster.getInstanceId(), ConsoleLeaseState.READY.name(), ConsoleLeaseState.DRAINING.name()))
            .thenThrow(new IllegalStateException("database unavailable"))
            .thenReturn(1);

        try {
            ReflectionTestUtils.invokeMethod(cluster, "renew");
            assertFalse(cluster.isLeaseValid());
            assertFalse(cluster.isAcceptingWork());
            assertTrue(cluster.isAlive(cluster.getInstanceId()));

            ReflectionTestUtils.invokeMethod(cluster, "renew");
            assertTrue(cluster.isLeaseValid());
            assertTrue(cluster.isAcceptingWork());

            cluster.stop();
            ReflectionTestUtils.invokeMethod(cluster, "renew");
            assertFalse(cluster.isLeaseValid());
            assertFalse(cluster.isAcceptingWork());
            assertFalse(cluster.isAlive(cluster.getInstanceId()));
            verify(mapper, times(2)).updateStateAndLeaseUntilExcludingState(cluster.getInstanceId(), ConsoleLeaseState.READY.name(), ConsoleLeaseState.DRAINING.name());
            verify(mapper, never()).updateStateAndLeaseUntil(anyString(), anyString());
        } finally {
            cluster.stop();
        }
    }

    @Test(timeout = 5000)
    public void clusteredConsoleNeverRenewsAnExpiredLease() {
        ConsoleClusterProperties properties = new ConsoleClusterProperties();
        properties.setEnabled(true);
        DmSysConsoleMapper mapper = mock(DmSysConsoleMapper.class);
        ApplicationContext context = mock(ApplicationContext.class);
        WsChannel channels = mock(WsChannel.class);
        RSocketServerSender sender = mock(RSocketServerSender.class);
        BulkRSocketSessionRegistry sessions = mock(BulkRSocketSessionRegistry.class);
        when(context.getBean(BulkRSocketSessionRegistry.class)).thenReturn(sessions);
        when(context.getBean(WsChannel.class)).thenReturn(channels);
        when(context.getBean(RSocketServerSender.class)).thenReturn(sender);
        ConsoleClusterService cluster = new ConsoleClusterService();
        ReflectionTestUtils.setField(cluster, "properties", properties);
        ReflectionTestUtils.setField(cluster, "mapper", mapper);
        ReflectionTestUtils.setField(cluster, "context", context);
        ReflectionTestUtils.setField(cluster, "state", ConsoleLeaseState.READY);

        try {
            ReflectionTestUtils.invokeMethod(cluster, "renew");
            assertFalse(cluster.isLeaseValid());
            assertFalse(cluster.isAcceptingWork());
            verify(channels).stop();
            verify(sender).shutdown();
            verify(sessions).shutdown();
            verify(mapper, never()).updateStateAndLeaseUntil(anyString(), anyString());
            verify(mapper, never()).updateStateAndLeaseUntilExcludingState(anyString(), anyString(), anyString());
        } finally {
            cluster.stop();
        }
    }

    @Test
    public void schedulerKeepsItsLiveOwnerAndDoesNotPreemptDrainingWork() {
        ConsoleClusterProperties properties = new ConsoleClusterProperties();
        properties.setEnabled(true);
        DmSysConsoleMapper mapper = mock(DmSysConsoleMapper.class);
        ConsoleClusterService follower = new ConsoleClusterService();
        ReflectionTestUtils.setField(follower, "properties", properties);
        ReflectionTestUtils.setField(follower, "mapper", mapper);
        ReflectionTestUtils.setField(follower, "context", mock(ApplicationContext.class));
        ReflectionTestUtils.setField(follower, "state", ConsoleLeaseState.READY);
        ReflectionTestUtils.setField(follower, "leaseDeadline", System.nanoTime() + TimeUnit.SECONDS.toNanos(30));
        DmSysConsoleDO leader = new DmSysConsoleDO();
        leader.setInstanceId("existing-leader");
        leader.setState(ConsoleLeaseState.DRAINING.name());
        when(mapper.querySchedulerOwnerInstanceId()).thenReturn(leader.getInstanceId());
        when(mapper.queryByInstanceIdAndLeaseUntilAfterNow(leader.getInstanceId())).thenReturn(leader);

        assertSame(leader, follower.schedulerLeader());
        assertFalse(follower.isSchedulerLeader());
        verify(mapper, never()).updateSchedulerOwnerInstanceId(any(), any());
    }

    @Test
    public void onlyOneConsoleClaimsSchedulingAfterThePreviousMemberExpires() {
        ConsoleClusterProperties properties = new ConsoleClusterProperties();
        properties.setEnabled(true);
        DmSysConsoleMapper mapper = mock(DmSysConsoleMapper.class);
        ConsoleClusterService first = new ConsoleClusterService();
        ReflectionTestUtils.setField(first, "properties", properties);
        ReflectionTestUtils.setField(first, "mapper", mapper);
        ReflectionTestUtils.setField(first, "context", mock(ApplicationContext.class));
        ConsoleClusterService second = new ConsoleClusterService();
        ReflectionTestUtils.setField(second, "properties", properties);
        ReflectionTestUtils.setField(second, "mapper", mapper);
        ReflectionTestUtils.setField(second, "context", mock(ApplicationContext.class));
        ReflectionTestUtils.setField(first, "state", ConsoleLeaseState.READY);
        ReflectionTestUtils.setField(second, "state", ConsoleLeaseState.READY);
        ReflectionTestUtils.setField(first, "leaseDeadline", System.nanoTime() + TimeUnit.SECONDS.toNanos(30));
        ReflectionTestUtils.setField(second, "leaseDeadline", System.nanoTime() + TimeUnit.SECONDS.toNanos(30));
        AtomicReference<String> owner = new AtomicReference<>("expired-leader");
        when(mapper.querySchedulerOwnerInstanceId()).thenAnswer(invocation -> owner.get());
        when(mapper.queryByInstanceIdAndLeaseUntilAfterNow(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            if ("expired-leader".equals(id)) {
                return null;
            }

            DmSysConsoleDO member = new DmSysConsoleDO();
            member.setInstanceId(id);
            member.setState(ConsoleLeaseState.READY.name());
            return member;
        });

        when(mapper.updateSchedulerOwnerInstanceId(any(), anyString())).thenAnswer(invocation -> {
            if (owner.compareAndSet(invocation.getArgument(0), invocation.getArgument(1))) {
                return 1;
            }
            return 0;
        });

        CompletableFuture<Boolean> firstClaim = CompletableFuture.supplyAsync(first::isSchedulerLeader);
        CompletableFuture<Boolean> secondClaim = CompletableFuture.supplyAsync(second::isSchedulerLeader);
        assertNotEquals(firstClaim.join(), secondClaim.join());
        assertEquals(owner.get().equals(first.getInstanceId()), first.isSchedulerLeader());
        assertEquals(owner.get().equals(second.getInstanceId()), second.isSchedulerLeader());
    }

    @Test
    public void expiredConsoleCannotStartSchedulingOrClaimLeadership() {
        ConsoleClusterProperties properties = new ConsoleClusterProperties();
        properties.setEnabled(true);
        DmSysConsoleMapper mapper = mock(DmSysConsoleMapper.class);
        ConsoleClusterService cluster = new ConsoleClusterService();
        ReflectionTestUtils.setField(cluster, "properties", properties);
        ReflectionTestUtils.setField(cluster, "mapper", mapper);
        ReflectionTestUtils.setField(cluster, "context", mock(ApplicationContext.class));
        ReflectionTestUtils.setField(cluster, "state", ConsoleLeaseState.READY);

        assertFalse(cluster.isSchedulerLeader());
        try {
            cluster.requireSchedulerLeader();
            fail("an expired Console must not start scheduled work");
        } catch (IllegalStateException expected) {
            assertEquals("console is not the scheduler leader", expected.getMessage());
        }

        verify(mapper, never()).updateSchedulerOwnerInstanceId(any(), any());
    }

    @Test
    public void stoppedClusteredConsoleImmediatelyRejectsForwardedWork() {
        ConsoleClusterProperties properties = new ConsoleClusterProperties();
        properties.setEnabled(true);
        DmSysConsoleMapper mapper = mock(DmSysConsoleMapper.class);
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean(WsChannel.class)).thenReturn(mock(WsChannel.class));
        when(context.getBean(BulkRSocketSessionRegistry.class)).thenReturn(mock(BulkRSocketSessionRegistry.class));
        when(context.getBean(RSocketServerSender.class)).thenReturn(mock(RSocketServerSender.class));
        ConsoleClusterService cluster = new ConsoleClusterService();
        ReflectionTestUtils.setField(cluster, "properties", properties);
        ReflectionTestUtils.setField(cluster, "mapper", mapper);
        ReflectionTestUtils.setField(cluster, "context", context);
        ReflectionTestUtils.setField(cluster, "state", ConsoleLeaseState.READY);
        ReflectionTestUtils.setField(cluster, "leaseDeadline", System.nanoTime() + TimeUnit.SECONDS.toNanos(30));
        assertTrue(cluster.isLeaseValid());
        assertNull(ReflectionTestUtils.getField(cluster, "renewal"));

        cluster.stop();

        assertFalse(cluster.isLeaseValid());
        assertFalse(cluster.isAcceptingWork());
        verify(mapper).updateStateAndLeaseUntilToNow(cluster.getInstanceId(), ConsoleLeaseState.DRAINING.name());
        cluster.stop();
        ReflectionTestUtils.invokeMethod(cluster, "init");
        assertNull(ReflectionTestUtils.getField(cluster, "renewal"));
        verify(mapper, never()).insertConsole(any());
        verify(mapper, times(2)).updateStateAndLeaseUntilToNow(cluster.getInstanceId(), ConsoleLeaseState.DRAINING.name());
    }

    private void assertRoutingRetryContract(boolean explicitlyNotDispatched) throws Exception {
        SystemDal systemDal = mock(SystemDal.class);
        DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
        when(systemDal.workerMapper()).thenReturn(workers);

        DmSysWorkerDO first = new DmSysWorkerDO();
        first.setWorkerSeqNumber("test-worker");
        first.setOwnerInstanceId("console-b");
        first.setConnectionGeneration(7);

        DmSysWorkerDO second = new DmSysWorkerDO();
        second.setWorkerSeqNumber("test-worker");
        second.setOwnerInstanceId("console-c");
        second.setConnectionGeneration(8);
        when(workers.queryConnectedByWsn("test-worker")).thenReturn(first, second);

        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        when(cluster.getInstanceId()).thenReturn("console-a");
        when(cluster.isLeaseValid()).thenReturn(true);
        DmSysConsoleDO memberB = new DmSysConsoleDO();
        memberB.setInstanceId("console-b");
        memberB.setAdvertiseUrl("http://console-b:8222");
        DmSysConsoleDO memberC = new DmSysConsoleDO();
        memberC.setInstanceId("console-c");
        memberC.setAdvertiseUrl("http://console-c:8222");
        when(cluster.findAlive("console-b")).thenReturn(memberB);
        when(cluster.findAlive("console-c")).thenReturn(memberC);

        ConsoleClusterProperties properties = new ConsoleClusterProperties();
        properties.setEnabled(true);
        ConsoleInternalClient internalClient = mock(ConsoleInternalClient.class);
        List<String> transmitted = new ArrayList<>();
        when(internalClient.post(any(), eq(ConsoleInternalPaths.FORWARD_WORKER_RPC), any(), anyLong())).thenAnswer(invocation -> {
            assertEquals(RSocketLogNames.RSOCKET_SEND_RECV_LOG_NAME, MDC.get("module"));
            assertEquals("caller-trace", MDC.get("trace"));
            transmitted.add(JsonUtils.toJson(invocation.getArgument(2)));
            if (!explicitlyNotDispatched) {
                throw new SocketTimeoutException("Response lost");
            }

            if (transmitted.size() == 1) {
                return JsonUtils.toJson(RSocketRespUtil.buildError(RSocketRespCode.OWNER_CHANGED_NOT_DISPATCHED.getCode(), "owner changed before dispatch"));
            }

            return JsonUtils.toJson(RSocketRespUtil.buildSuccess("pong"));
        });

        RSocketSendDTO send = new RSocketSendDTO();
        send.setWorkerSeqNumber("test-worker");
        send.setUid("test-user");
        DmServerSender sender = new DmServerSender(mock(RSocketRequestManager.class),
            systemDal,
            mock(DmServerSideRegistry.class),
            RSocketSerializationImpl.DEFAULT,
            cluster,
            properties,
            internalClient);
        RSocketRespDTO<?> result;
        Map<String, String> previous = MDC.getCopyOfContextMap();
        try {
            MDC.setContextMap(Map.of("module", "caller-module", "trace", "caller-trace"));
            result = sender.requestNonBlock("test.worker.ping", "test-worker", new Object[] { send, 123L });
            assertEquals("caller-module", MDC.get("module"));
            assertEquals("caller-trace", MDC.get("trace"));
        } finally {
            if (previous == null) {
                MDC.clear();
            } else {
                MDC.setContextMap(previous);
            }
        }

        ConsoleForwardRequest firstRequest = JsonUtils.toObj(transmitted.get(0), ConsoleForwardRequest.class);
        assertEquals("console-a", firstRequest.getOriginConsoleId());
        assertEquals("console-b", firstRequest.getTargetConsoleId());
        assertEquals(1, firstRequest.getForwardCount());

        if (explicitlyNotDispatched) {
            assertEquals(RSocketRespCode.OWNER_CHANGED_NOT_DISPATCHED.getCode(), result.getCode());
        } else {
            assertEquals(RSocketRespCode.EXECUTION_UNKNOWN.getCode(), result.getCode());
        }

        assertEquals(1, transmitted.size());
        verify(workers).queryConnectedByWsn("test-worker");
        verify(cluster, never()).findAlive("console-c");
    }

    @Test
    public void retiredSocketCannotUpdateTheNewOwnerAndIdentityStaysOffTheWire() {
        SystemDal systemDal = mock(SystemDal.class);
        DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
        when(systemDal.workerMapper()).thenReturn(workers);
        ExecutionDal executionDal = mock(ExecutionDal.class);
        DmExecSessionMapper sessions = mock(DmExecSessionMapper.class);
        when(executionDal.sessionMapper()).thenReturn(sessions);
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        when(cluster.getInstanceId()).thenReturn("console-a");
        when(cluster.isAcceptingWork()).thenReturn(true);
        when(cluster.isLeaseValid()).thenReturn(true);
        DmServerSideRegistry registry = new DmServerSideRegistry(mock(AuthDal.class), systemDal, executionDal, List.of(), cluster, throwable -> {
        });

        DmSysWorkerDO worker = new DmSysWorkerDO();
        worker.setWorkerSeqNumber("worker");
        worker.setConnectionGeneration(7);
        worker.setConnStatus(WorkerConnStatus.DISCONNECTED);
        when(workers.lockByWsn("worker")).thenReturn(worker);
        when(workers.getByWsn("worker")).thenReturn(worker);

        RSocketRequester retired = mock(RSocketRequester.class);
        when(retired.rsocket()).thenReturn(mock(RSocket.class));
        RSocketRegisterInfo first = new RSocketRegisterInfo();
        first.setWorkerSeqNumber("worker");
        first.setRequester(retired);
        registry.register(first);
        RSocketRequester current = mock(RSocketRequester.class);
        when(current.rsocket()).thenReturn(mock(RSocket.class));
        RSocketRegisterInfo second = new RSocketRegisterInfo();
        second.setWorkerSeqNumber("worker");
        second.setRequester(current);
        registry.register(second);
        registry.unRegister(first);
        assertSame(current, registry.getRSocketRequester("worker"));
        verify(workers).updateConnectionByWsnAndOwner(argThat(update -> update.getConnectionGeneration() == 8 && "console-a".equals(update.getOwnerInstanceId())));
        verify(sessions, times(2)).updateActiveBatchIdByWsn("worker", DmExecSessionDO.INTERRUPTED_BATCH_ID);

        WorkerIdentity identity = new WorkerIdentity();
        identity.setWorkerSeqNumber("worker");
        identity.setAccessKey("ak");
        RSocketRequestWrapperDTO request = new RSocketRequestWrapperDTO();
        request.setWorkerIdentity(identity);
        try {
            registry.checkIncoming(request, retired);
            fail("an obsolete socket must not supply a current connection identity");
        } catch (IllegalStateException expected) {
            assertEquals("stale worker connection", expected.getMessage());
        }

        registry.checkIncoming(request, current);
        assertEquals("console-a", identity.getOwnerConsoleId());
        assertEquals(9, identity.getConnectionGeneration());
        String json = JsonUtils.toJson(identity);
        assertFalse(json.contains("ownerConsoleId"));
        assertFalse(json.contains("connectionGeneration"));
        assertEquals("worker", JsonUtils.toObj(json, WorkerIdentity.class).getWorkerSeqNumber());
    }

    @Test
    public void registrationFinishingAfterConsoleStopClosesAndRemovesTheLateSocket() {
        SystemDal systemDal = mock(SystemDal.class);
        DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
        when(systemDal.workerMapper()).thenReturn(workers);
        ExecutionDal executionDal = mock(ExecutionDal.class);
        when(executionDal.sessionMapper()).thenReturn(mock(DmExecSessionMapper.class));
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        AtomicBoolean accepting = new AtomicBoolean(true);
        when(cluster.isAcceptingWork()).thenAnswer(invocation -> accepting.get());
        when(cluster.getInstanceId()).thenReturn("console-a");
        DmWorkerRegisterNotify callback = mock(DmWorkerRegisterNotify.class);
        doAnswer(invocation -> {
            accepting.set(false);
            return null;
        }).when(callback).notifyRegister("worker");
        DmServerSideRegistry registry = new DmServerSideRegistry(mock(AuthDal.class), systemDal, executionDal, List.of(callback), cluster, mock(RSocketExceptionManager.class));
        DmSysWorkerDO worker = new DmSysWorkerDO();
        worker.setWorkerSeqNumber("worker");
        worker.setConnectionGeneration(7);
        worker.setConnStatus(WorkerConnStatus.DISCONNECTED);
        when(workers.lockByWsn("worker")).thenReturn(worker);
        RSocket socket = mock(RSocket.class);
        RSocketRequester requester = mock(RSocketRequester.class);
        when(requester.rsocket()).thenReturn(socket);
        RSocketRegisterInfo info = new RSocketRegisterInfo();
        info.setWorkerSeqNumber("worker");
        info.setRequester(requester);
        try {
            registry.register(info);
            fail("a registration finishing after stop must be rejected");
        } catch (IllegalStateException expected) {
            assertEquals("console stopped during worker registration", expected.getMessage());
        }

        assertNull(registry.connection("worker"));
        assertNull(registry.getRSocketRequester("worker"));
        assertTrue(registry.getRequesterMap().isEmpty());
        verify(socket).dispose();
        verify(workers).updateConnectionByWsnAndOwner(argThat(update -> "worker".equals(update.getWorkerSeqNumber()) && "console-a".equals(update.getOwnerInstanceId())
                                                                        && update.getConnectionGeneration() == 8 && update.getConnStatus() == WorkerConnStatus.DISCONNECTED));
    }

    @Test
    public void expiredConsoleWorkersAreRetiredWithTheirOriginalOwnershipOnly() {
        SystemDal systemDal = mock(SystemDal.class);
        DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
        when(systemDal.workerMapper()).thenReturn(workers);
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);
        when(cluster.getInstanceId()).thenReturn("console-a");
        when(cluster.isLeaseValid()).thenReturn(true);
        when(cluster.isAlive("console-live")).thenReturn(true);
        DmSysWorkerDO expired = new DmSysWorkerDO();
        expired.setWorkerSeqNumber("expired");
        expired.setOwnerInstanceId("console-dead");
        expired.setConnectionGeneration(4);
        DmSysWorkerDO live = new DmSysWorkerDO();
        live.setWorkerSeqNumber("live");
        live.setOwnerInstanceId("console-live");
        live.setConnectionGeneration(7);
        DmSysWorkerDO legacy = new DmSysWorkerDO();
        legacy.setWorkerSeqNumber("legacy");
        DmSysWorkerDO local = new DmSysWorkerDO();
        local.setWorkerSeqNumber("local");
        local.setOwnerInstanceId("console-a");
        local.setConnectionGeneration(9);
        local.setLastHeartbeatReportMs(System.currentTimeMillis());
        when(workers.queryByConnStatus(WorkerConnStatus.CONNECTED)).thenReturn(List.of(expired, live, legacy, local));
        WorkerStatusRService status = mock(WorkerStatusRService.class);
        DmServerSideRegistry registry = mock(DmServerSideRegistry.class);
        WorkerServiceImpl service = new WorkerServiceImpl();
        ReflectionTestUtils.setField(service, "systemDal", systemDal);
        ReflectionTestUtils.setField(service, "cluster", cluster);
        ReflectionTestUtils.setField(service, "registry", registry);
        ReflectionTestUtils.setField(service, "statusRService", status);

        ReflectionTestUtils.invokeMethod(service, "checkWorkerStatus");
        verify(workers).updateConnectionByWsnAndOwner(argThat(update -> "expired".equals(update.getWorkerSeqNumber()) && "console-dead".equals(update.getOwnerInstanceId())
                                                                        && update.getConnectionGeneration() == 4 && update.getConnStatus() == WorkerConnStatus.DISCONNECTED
                                                                        && update.getLastHeartbeatReportMs() == null));
        verify(workers).updateConnectionByWsnAndOwner(argThat(update -> "legacy".equals(update.getWorkerSeqNumber()) && update.getOwnerInstanceId() == null
                                                                        && update.getConnectionGeneration() == 0 && update.getConnStatus() == WorkerConnStatus.DISCONNECTED));
        verify(workers, never()).updateConnectionByWsnAndOwner(argThat(update -> "live".equals(update.getWorkerSeqNumber())));
        verify(workers, never()).updateConnectionByWsn(any());
        verify(status).ping(argThat(send -> "local".equals(send.getWorkerSeqNumber())), anyLong());
        verifyNoMoreInteractions(status);
        verifyNoInteractions(registry);

        clearInvocations(workers, status);
        when(cluster.isLeaseValid()).thenReturn(false);
        ReflectionTestUtils.invokeMethod(service, "checkWorkerStatus");
        verifyNoInteractions(workers, status);
    }

    @Test
    public void interruptedSessionsRejectProbeAndControlWithoutWorkerRpc() {
        QueryServiceImpl queries = new QueryServiceImpl();
        ExecutionDal executionDal = mock(ExecutionDal.class);
        DmExecSessionMapper sessions = mock(DmExecSessionMapper.class);
        when(executionDal.sessionMapper()).thenReturn(sessions);
        ReflectionTestUtils.setField(queries, "execDal", executionDal);
        ExecuteRService rpc = mock(ExecuteRService.class);
        ReflectionTestUtils.setField(queries, "sessionRService", rpc);
        DmExecSessionDO interrupted = new DmExecSessionDO();
        interrupted.setUid("uid");
        interrupted.setSessionId("sid");
        interrupted.setWsn("worker");
        interrupted.setActiveBatchId(DmExecSessionDO.INTERRUPTED_BATCH_ID);
        when(sessions.queryBySessionId("uid", "sid")).thenReturn(interrupted);
        List<Runnable> operations = List.of( //
                () -> queries.findActiveSession("uid", "sid"), //
                () -> queries.isExecuting("uid", "sid"), //
                () -> queries.commitSession("uid", "sid"), //
                () -> queries.rollbackSession("uid", "sid") //
        );

        for (Runnable operation : operations) {
            try {
                operation.run();
                fail("a reconnected Worker cannot resume its previous SQL session");
            } catch (ErrorMessageException expected) {
                assertEquals(DmErrorCode.QUERY_SESSION_INTERRUPTED.code(), expected.getErrorCode());
            }
        }

        verifyNoInteractions(rpc);
        verify(sessions, never()).updateActiveBatchIfBatchNull(anyString(), anyString(), anyString());
    }

    @Test
    public void preDispatchFailuresEndOnlyThisCallsAuditsAndPreserveBusinessCodes() {
        for (String failure : List.of("claim", "request", "worker")) {
            DmExecSessionMapper sessions = mock(DmExecSessionMapper.class);
            DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
            ExecuteRService rpc = mock(ExecuteRService.class);
            AuditService audits = mock(AuditService.class);
            QueryServiceImpl queries = queryServiceForAuditBoundary(sessions, workers, rpc, audits);
            QueryRequest first = new QueryRequest();
            first.setQueryId("this-call-first");
            QueryRequest second = new QueryRequest();
            second.setQueryId("this-call-second");
            List<QueryRequest> requests = List.of(first, second);
            String expectedCode = ConsoleErrorCode.UNKNOWN.getCode();
            if ("claim".equals(failure)) {
                DmExecSessionDO claimed = sessions.queryBySessionId("uid", "sid");
                claimed.setActiveBatchId("same-batch");
                when(sessions.updateActiveBatchIfBatchNull("uid", "sid", "same-batch")).thenReturn(0);
                expectedCode = DmErrorCode.QUERY_SESSION_INTERRUPTED.code();
            } else if ("worker".equals(failure)) {
                when(workers.queryConnectedByWsn("worker")).thenReturn(null);
            }

            try (MockedStatic<DmDsUtils> configs = mockStatic(DmDsUtils.class)) {
                if ("request".equals(failure)) {
                    configs.when(() -> DmDsUtils.fillRequestConfig(requests, 1L)).thenThrow(new ErrorMessageException("Invalid request configuration"));
                }

                try {
                    queries.asyncExecuteQuery(sessions.queryBySessionId("uid", "sid"), "same-batch", requests);
                    fail("a failed pre-dispatch check must reject this call");
                } catch (ErrorMessageException expected) {
                    assertEquals(expectedCode, expected.getErrorCode());
                }
            }

            ArgumentCaptor<SqlExecNotifyDTO> ended = ArgumentCaptor.forClass(SqlExecNotifyDTO.class);
            verify(audits, times(2)).recordAudit(ended.capture(), isNull());
            assertEquals(List.of("this-call-first", "this-call-second"), ended.getAllValues().stream().map(SqlExecNotifyDTO::getQueryId).toList());
            for (SqlExecNotifyDTO audit : ended.getAllValues()) {
                assertEquals(SQL_END, audit.getType());
                assertEquals(SqlStatus.ERROR, audit.getStatus());
                assertEquals("sid", audit.getSessionId());
                assertNotNull(audit.getTime());
            }

            verifyNoMoreInteractions(audits);
            verifyNoInteractions(rpc);
            verify(sessions, never()).clearActiveBatchByBatch(anyString(), anyString(), anyString());
        }
    }

    @Test
    public void unknownDispatchOutcomesKeepAuditsPendingAndDoNotReleaseTheClaim() {
        for (boolean throwsException : new boolean[] { true, false }) {
            DmExecSessionMapper sessions = mock(DmExecSessionMapper.class);
            DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
            ExecuteRService rpc = mock(ExecuteRService.class);
            AuditService audits = mock(AuditService.class);
            QueryServiceImpl queries = queryServiceForAuditBoundary(sessions, workers, rpc, audits);
            QueryRequest request = new QueryRequest();
            request.setQueryId("unknown-call");
            List<QueryRequest> requests = List.of(request);
            ErrorMessageException unknown = new ErrorMessageException(RSocketRespCode.EXECUTION_UNKNOWN.getCode(), "Worker response was lost");
            if (throwsException) {
                when(rpc.asyncExecuteQuery(any(), eq("sid"), eq("same-batch"), same(requests))).thenThrow(unknown);
            } else {
                AsyncWaitResult failed = new AsyncWaitResult();
                failed.setSuccess(false);
                failed.setMessage("Failure after the Worker queued the batch");
                when(rpc.asyncExecuteQuery(any(), eq("sid"), eq("same-batch"), same(requests))).thenReturn(failed);
            }

            try (MockedStatic<DmDsUtils> configs = mockStatic(DmDsUtils.class)) {
                try {
                    queries.asyncExecuteQuery(sessions.queryBySessionId("uid", "sid"), "same-batch", requests);
                    fail("an unavailable dispatch outcome must propagate");
                } catch (ErrorMessageException expected) {
                    if (throwsException) {
                        assertSame(unknown, expected);
                        assertEquals(RSocketRespCode.EXECUTION_UNKNOWN.getCode(), expected.getErrorCode());
                    } else {
                        assertEquals("Failure after the Worker queued the batch", expected.getMessage());
                    }
                }
            }

            verify(sessions).updateActiveBatchIfBatchNull("uid", "sid", "same-batch");
            verify(rpc).asyncExecuteQuery(any(), eq("sid"), eq("same-batch"), same(requests));
            verifyNoInteractions(audits);
            verify(sessions, never()).clearActiveBatchByBatch(anyString(), anyString(), anyString());
        }
    }

    @Test
    public void auditCompletionFailuresDoNotReplaceTheOriginalPreDispatchFailure() {
        DmExecSessionMapper sessions = mock(DmExecSessionMapper.class);
        DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
        ExecuteRService rpc = mock(ExecuteRService.class);
        AuditService audits = mock(AuditService.class);
        QueryServiceImpl queries = queryServiceForAuditBoundary(sessions, workers, rpc, audits);
        ErrorMessageException original = new ErrorMessageException(DmErrorCode.QUERY_SESSION_INTERRUPTED.code(), "Original claim failure");
        when(sessions.updateActiveBatchIfBatchNull("uid", "sid", "same-batch")).thenThrow(original);
        doThrow(new IllegalStateException("audit storage unavailable")).when(audits).recordAudit(any(), isNull());
        QueryRequest first = new QueryRequest();
        first.setQueryId("first-audit-fails");
        QueryRequest second = new QueryRequest();
        second.setQueryId("second-audit-still-attempted");
        try (MockedStatic<DmDsUtils> configs = mockStatic(DmDsUtils.class)) {
            try {
                queries.asyncExecuteQuery(sessions.queryBySessionId("uid", "sid"), "same-batch", List.of(first, second));
                fail("the original claim failure must propagate");
            } catch (ErrorMessageException expected) {
                assertSame(original, expected);
                assertEquals(DmErrorCode.QUERY_SESSION_INTERRUPTED.code(), expected.getErrorCode());
            }
        }

        verify(audits).recordAudit(argThat(audit -> "first-audit-fails".equals(audit.getQueryId())), isNull());
        verify(audits).recordAudit(argThat(audit -> "second-audit-still-attempted".equals(audit.getQueryId())), isNull());
        verifyNoMoreInteractions(audits);
        verifyNoInteractions(rpc);
        verify(sessions, never()).clearActiveBatchByBatch(anyString(), anyString(), anyString());
    }

    private QueryServiceImpl queryServiceForAuditBoundary(DmExecSessionMapper sessions, DmSysWorkerMapper workers, ExecuteRService rpc, AuditService audits) {
        ExecutionDal executionDal = mock(ExecutionDal.class);
        when(executionDal.sessionMapper()).thenReturn(sessions);
        SystemDal systemDal = mock(SystemDal.class);
        when(systemDal.workerMapper()).thenReturn(workers);
        DmExecSessionDO session = new DmExecSessionDO();
        session.setUid("uid");
        session.setSessionId("sid");
        session.setWsn("worker");
        session.setDatasourceId(1L);
        when(sessions.queryBySessionId("uid", "sid")).thenReturn(session);
        when(sessions.updateActiveBatchIfBatchNull("uid", "sid", "same-batch")).thenReturn(1);
        DmSysWorkerDO worker = new DmSysWorkerDO();
        worker.setWorkerSeqNumber("worker");
        worker.setClusterId(1L);
        worker.setUid("uid");
        when(workers.queryConnectedByWsn("worker")).thenReturn(worker);
        QueryServiceImpl queries = new QueryServiceImpl();
        ReflectionTestUtils.setField(queries, "execDal", executionDal);
        ReflectionTestUtils.setField(queries, "systemDal", systemDal);
        ReflectionTestUtils.setField(queries, "sessionRService", rpc);
        ReflectionTestUtils.setField(queries, "auditService", audits);
        return queries;
    }

    @Test
    public void synchronousPollingWaitsForWorkerThenRejectsAnInvalidatedBatchBeforeConsumingResults() {
        DmExecSessionMapper sessions = mock(DmExecSessionMapper.class);
        DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
        ExecuteRService rpc = mock(ExecuteRService.class);
        QueryServiceImpl queries = queryServiceForAuditBoundary(sessions, workers, rpc, mock(AuditService.class));
        DmExecSessionDO session = sessions.queryBySessionId("uid", "sid");
        when(sessions.updateActiveBatchIfBatchNull(eq("uid"), eq("sid"), anyString())).thenAnswer(invocation -> {
            session.setActiveBatchId(invocation.getArgument(2));
            return 1;
        });

        AsyncWaitResult accepted = new AsyncWaitResult();
        accepted.setSuccess(true);
        when(rpc.asyncExecuteQuery(any(), eq("sid"), anyString(), anyList())).thenReturn(accepted);
        when(rpc.isExecuting(any(), eq("sid"))).thenAnswer(invocation -> {
            session.setActiveBatchId(DmExecSessionDO.INTERRUPTED_BATCH_ID);
            return true;
        }).thenReturn(false);
        clearInvocations(sessions, workers);

        try (MockedStatic<DmDsUtils> configs = mockStatic(DmDsUtils.class)) {
            try {
                queries.syncExecuteQuery("uid", "sid", new QueryRequest());
                fail("the final result-pop boundary must reject the invalidated batch after the Worker finishes");
            } catch (ErrorMessageException expected) {
                assertEquals(DmErrorCode.QUERY_SESSION_INTERRUPTED.code(), expected.getErrorCode());
            }
        }

        ArgumentCaptor<RSocketSendDTO> originalRoute = ArgumentCaptor.forClass(RSocketSendDTO.class);
        verify(rpc).asyncExecuteQuery(originalRoute.capture(), eq("sid"), anyString(), anyList());
        verify(rpc, times(2)).isExecuting(same(originalRoute.getValue()), eq("sid"));
        verify(sessions, times(2)).queryBySessionId("uid", "sid");
        verify(workers).queryConnectedByWsn("worker");
        verify(rpc, never()).lastResultList(any(), anyString());
        verify(sessions, never()).clearActiveBatchByBatch(anyString(), anyString(), anyString());
    }

    @Test
    public void activeBatchDoesNotReportExecutionWhenTheWorkerIsIdle() {
        DmExecSessionMapper sessions = mock(DmExecSessionMapper.class);
        DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
        ExecuteRService rpc = mock(ExecuteRService.class);
        QueryServiceImpl queries = queryServiceForAuditBoundary(sessions, workers, rpc, mock(AuditService.class));
        DmExecSessionDO session = sessions.queryBySessionId("uid", "sid");
        session.setActiveBatchId("still-collecting-results");
        when(rpc.isExecuting(any(), eq("sid"))).thenReturn(false);

        assertFalse(queries.isExecuting("uid", "sid"));
        assertEquals("still-collecting-results", session.getActiveBatchId());
        verify(rpc).isExecuting(any(), eq("sid"));
        verify(rpc, never()).lastResultList(any(), anyString());
        verify(sessions, never()).clearActiveBatchByBatch(anyString(), anyString(), anyString());
    }

    @Test
    public void onlyTheClaimedBatchCanConsumeAndReleaseResults() {
        DmExecSessionMapper sessions = mock(DmExecSessionMapper.class);
        DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
        ExecuteRService rpc = mock(ExecuteRService.class);
        QueryServiceImpl queries = queryServiceForAuditBoundary(sessions, workers, rpc, mock(AuditService.class));
        DmExecSessionDO session = sessions.queryBySessionId("uid", "sid");
        session.setActiveBatchId("server-generated-batch");
        session.setConfig(JsonUtils.toJson(new SessionContextDTO()));
        try {
            queries.fetchQueryResult("uid", "sid", "another-batch");
            fail("another request must not consume the claimed session queue");
        } catch (ErrorMessageException expected) {
            assertEquals(DmErrorCode.QUERY_SESSION_INTERRUPTED.code(), expected.getErrorCode());
        }

        verifyNoInteractions(rpc);
        ResultList finished = new ResultList();
        finished.setResultList(List.of());
        StatusDTO status = new StatusDTO();
        status.setExecuting(false);
        status.setWaitQuerySize(0);
        finished.setStatus(status);
        when(rpc.lastResultList(any(), eq("sid"))).thenReturn(finished);

        assertSame(finished, queries.fetchQueryResult("uid", "sid", "server-generated-batch"));

        verify(rpc).lastResultList(any(), eq("sid"));
        verify(sessions).clearActiveBatchByBatch("uid", "sid", "server-generated-batch");
        verify(sessions, never()).clearActiveBatchByBatch("uid", "sid", "another-batch");
    }

    @Test
    public void approvalSnapshotsRetryFailedStartsAndObserveChangesFromOtherConsoles() throws Exception {
        String owner = "approval-owner";
        DmSysUserConfDO savedConfig = new DmSysUserConfDO();
        savedConfig.setConfigName(RootUserConfig.Fields.feishuApprovalAppSecret);
        savedConfig.setConfigValue("saved-v2");
        DmSysUserConfMapper configs = mock(DmSysUserConfMapper.class);
        when(configs.listByUid(owner)).thenReturn(List.of(savedConfig));
        SystemDal systemDal = mock(SystemDal.class);
        when(systemDal.userConfMapper()).thenReturn(configs);

        UserConfigKvDef definition = new UserConfigKvDef();
        definition.setConfigName(savedConfig.getConfigName());
        definition.setUserConfigTagType(UserConfigTagType.FEISHU);
        UserConfigServiceImpl definitions = mock(UserConfigServiceImpl.class);
        when(definitions.fetchUserDefinedDefaultConfig(owner)).thenReturn(List.of(definition));
        ApprovalProviderServiceImpl providerService = mock(ApprovalProviderServiceImpl.class);
        when(providerService.isApprovalConfigured(owner, ApprovalProvider.Feishu)).thenReturn(true);
        ApprovalStarter starter = new ApprovalStarter();
        ReflectionTestUtils.setField(starter, "approvalService", providerService);

        ProviderConfigRefresh refresh = new ProviderConfigRefresh();
        ReflectionTestUtils.setField(refresh, "systemDal", systemDal);
        ReflectionTestUtils.setField(refresh, "userConfigService", definitions);
        ReflectionTestUtils.setField(refresh, "approvalStarter", starter);
        AtomicReference<String> clientConfig = new AtomicReference<>("stale-v1");
        AtomicBoolean rejectStart = new AtomicBoolean(true);
        ApprovalProviderSpi provider = mock(ApprovalProviderSpi.class);
        doAnswer(invocation -> {
            clientConfig.set(null);
            return null;
        }).when(provider).stop(eq(owner), any(LifeSpiRequest.class));

        doAnswer(invocation -> {
            if (rejectStart.get()) {
                throw new IllegalStateException("Approval client initialization failed");
            }

            clientConfig.compareAndSet(null, savedConfig.getConfigValue());
            return null;
        }).when(provider).start(eq(owner), any(LifeSpiRequest.class));

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            plugins.when(() -> PluginManager.findSpi(ApprovalProviderSpi.class, ApprovalProvider.Feishu.name())).thenReturn(provider);

            try {
                ReflectionTestUtils.invokeMethod(refresh, "refreshApproval", owner);
                fail("failed approval initialization must remain retryable");
            } catch (IllegalStateException expected) {
                assertEquals("provider configuration is not ready", expected.getMessage());
            }

            Map<?, ?> snapshots = (Map<?, ?>) ReflectionTestUtils.getField(refresh, "approvalSnapshots");
            assertFalse(snapshots.containsKey(owner));
            rejectStart.set(false);
            ReflectionTestUtils.invokeMethod(refresh, "refreshApproval", owner);
            assertEquals("saved-v2", clientConfig.get());
            verify(provider, times(2)).start(eq(owner), any(LifeSpiRequest.class));

            savedConfig.setConfigValue("changed-by-another-console-v3");
            ReflectionTestUtils.invokeMethod(refresh, "refreshApproval", owner);
            assertEquals("changed-by-another-console-v3", clientConfig.get());
            ReflectionTestUtils.invokeMethod(refresh, "refreshApproval", owner);
            verify(provider, times(3)).start(eq(owner), any(LifeSpiRequest.class));
        }
    }

    @Test(timeout = 30000)
    public void ticketExportHttpDownloadStreamsFormatsHandlesErrorsAndAudits() throws Exception {
        DmI18nUtils.getInstance();
        ApprovalControlService approvalControl = mock(ApprovalControlService.class);
        ConsoleBulkFileRouter router = mock(ConsoleBulkFileRouter.class);
        RdpOpAuditService opAudit = mock(RdpOpAuditService.class);

        TicketExportDownloadService downloadService = new TicketExportDownloadService();
        ReflectionTestUtils.setField(downloadService, "approvalControlService", approvalControl);
        ReflectionTestUtils.setField(downloadService, "bulkFileRouter", router);
        ReflectionTestUtils.setField(downloadService, "opAuditService", opAudit);

        ApprovalController controller = new ApprovalController();
        ReflectionTestUtils.setField(controller, "ticketExportDownloadService", downloadService);

        TemporaryFolder folder = new TemporaryFolder();
        folder.create();
        Tomcat tomcat = new Tomcat();
        tomcat.setBaseDir(folder.getRoot().getAbsolutePath());
        tomcat.setPort(0);
        tomcat.getConnector().setProperty("address", "127.0.0.1");
        Context context = tomcat.addContext("", folder.getRoot().getAbsolutePath());
        Filter authFilter = (servletRequest, servletResponse, chain) -> {
            servletRequest.setAttribute(RdpUserService.PUID, "primary");
            servletRequest.setAttribute(RdpUserService.UID, "applicant");
            chain.doFilter(servletRequest, servletResponse);
        };
        FilterDef filterDef = new FilterDef();
        filterDef.setFilterName("testAuth");
        filterDef.setFilter(authFilter);
        filterDef.setAsyncSupported("true");
        context.addFilterDef(filterDef);
        FilterMap filterMap = new FilterMap();
        filterMap.setFilterName("testAuth");
        filterMap.addURLPattern("/*");
        context.addFilterMap(filterMap);

        GenericWebApplicationContext app = new GenericWebApplicationContext();
        app.getBeanFactory().registerSingleton("approvalController", controller);
        app.getBeanFactory().registerSingleton("globalExceptionHandler", new GlobalExceptionHandler());
        Tomcat.addServlet(context, "export", new DispatcherServlet(app)).setAsyncSupported(true);
        context.addServletMappingDecoded("/", "export");

        OkHttpClient http = new OkHttpClient.Builder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build();
        try {
            downloadService.init();
            tomcat.start();
            String baseUrl = "http://127.0.0.1:" + tomcat.getConnector().getLocalPort() + "/api/entry/approval/downloadAutoExecExportFile";
            long futureExpire = System.currentTimeMillis() + 600_000L;

            // 1. Multi-chunk CSV download (> 128 KiB)
            byte[] csvData = new byte[BulkFileReader.CHUNK_BYTES * 2 + 17];
            new Random(42).nextBytes(csvData);
            AuthorizedExportFile csvFile = new AuthorizedExportFile(11L,
                "TKT-11",
                20L,
                30L,
                1,
                50L,
                "worker-1",
                ExportStorageType.LOCAL,
                "ticket-export/secret-csv",
                "result-1.csv",
                ExportFormat.CSV,
                csvData.length,
                500L,
                futureExpire);

            when(approvalControl.authorizeExportFileDownload("primary", "applicant", 11L, 50L)).thenReturn(csvFile);
            when(router.read("worker-1", new BulkFileReadRequest("ticket-export/secret-csv", 0L, (long) csvData.length))).thenReturn(Flux.just( //
                    Arrays.copyOfRange(csvData, 0, BulkFileReader.CHUNK_BYTES), //
                    Arrays.copyOfRange(csvData, BulkFileReader.CHUNK_BYTES, BulkFileReader.CHUNK_BYTES * 2), //
                    Arrays.copyOfRange(csvData, BulkFileReader.CHUNK_BYTES * 2, csvData.length) //
            ));

            try (Response resp = http.newCall(new Request.Builder().url(baseUrl + "?ticketId=11&fileId=50").get().build()).execute()) {
                assertEquals(200, resp.code());
                assertEquals("text/csv;charset=UTF-8", resp.header("Content-Type").replace(" ", ""));
                assertTrue(resp.header("Content-Disposition").contains("attachment"));
                assertTrue(resp.header("Content-Disposition").contains("result-1.csv"));
                assertEquals(String.valueOf(csvData.length), resp.header("Content-Length"));
                assertTrue(resp.header("Cache-Control").contains("no-store"));
                assertEquals("nosniff", resp.header("X-Content-Type-Options"));
                assertArrayEquals(csvData, resp.body().bytes());
            }
            verifyDownloadAudit(opAudit, "50", "result-1.csv", "SERVER_WRITE_COMPLETED", csvData.length);
            reset(opAudit);

            // 2. Single-chunk XLSX (binary content-type without charset) and 0-byte SQL file
            byte[] xlsxData = new byte[] { 0x50, 0x4B, 0x03, 0x04, 1, 2, 3 };
            AuthorizedExportFile xlsxFile = new AuthorizedExportFile(11L,
                "TKT-11",
                20L,
                31L,
                2,
                51L,
                "worker-1",
                ExportStorageType.LOCAL,
                "ticket-export/secret-xlsx",
                "result-2.xlsx",
                ExportFormat.XLSX,
                xlsxData.length,
                1L,
                futureExpire);

            when(approvalControl.authorizeExportFileDownload("primary", "applicant", null, 51L)).thenReturn(xlsxFile);
            when(router.read("worker-1", new BulkFileReadRequest("ticket-export/secret-xlsx", 0L, (long) xlsxData.length))).thenReturn(Flux.just(xlsxData));
            try (Response resp = http.newCall(new Request.Builder().url(baseUrl + "?fileId=51").get().build()).execute()) {
                assertEquals(200, resp.code());
                assertEquals(ExportFormat.XLSX.getMimeType(), resp.header("Content-Type"));
                assertArrayEquals(xlsxData, resp.body().bytes());
            }
            verifyDownloadAudit(opAudit, "51", "result-2.xlsx", "SERVER_WRITE_COMPLETED", xlsxData.length);
            reset(opAudit);

            AuthorizedExportFile emptySql = new AuthorizedExportFile(11L,
                "TKT-11",
                20L,
                32L,
                3,
                52L,
                "worker-1",
                ExportStorageType.LOCAL,
                "ticket-export/secret-empty",
                "result-3.sql",
                ExportFormat.SQL,
                0L,
                0L,
                futureExpire);

            when(approvalControl.authorizeExportFileDownload("primary", "applicant", 11L, 52L)).thenReturn(emptySql);
            when(router.read("worker-1", new BulkFileReadRequest("ticket-export/secret-empty", 0L, 0L))).thenReturn(Flux.empty());
            try (Response resp = http.newCall(new Request.Builder().url(baseUrl + "?ticketId=11&fileId=52").get().build()).execute()) {
                assertEquals(200, resp.code());
                assertEquals("0", resp.header("Content-Length"));
                assertEquals(0, resp.body().bytes().length);
            }
            verifyDownloadAudit(opAudit, "52", "result-3.sql", "SERVER_WRITE_COMPLETED", 0L);
            reset(opAudit);

            // 3. Pre-commit authorization and startup errors return proper HTTP status JSON without attachment headers or file keys
            String deniedCode = I18nDmMsgKeys.TICKET_EXPORT_DOWNLOAD_NO_PERMISSION.name();
            when(approvalControl.authorizeExportFileDownload("primary", "applicant", 11L, 60L)).thenThrow( //
                    new ErrorMessageException(deniedCode, DmI18nUtils.getMessage(deniedCode)) //
            );

            assertJsonErrorResponse(http, baseUrl + "?ticketId=11&fileId=60", 403, deniedCode, "ticket-export/");
            verifyDownloadAudit(opAudit, "60", "60", "DENIED", -1L);
            reset(opAudit);

            String expiredCode = I18nDmMsgKeys.TICKET_EXPORT_FILE_EXPIRED.name();
            when(approvalControl.authorizeExportFileDownload("primary", "applicant", 11L, 61L)).thenThrow( //
                    new ErrorMessageException(expiredCode, DmI18nUtils.getMessage(expiredCode)) //
            );

            assertJsonErrorResponse(http, baseUrl + "?ticketId=11&fileId=61", 410, expiredCode, "ticket-export/");

            AuthorizedExportFile missingOnDisk = new AuthorizedExportFile(11L,
                "TKT-11",
                20L,
                33L,
                4,
                62L,
                "worker-1",
                ExportStorageType.LOCAL,
                "ticket-export/secret-missing",
                "result-4.csv",
                ExportFormat.CSV,
                10L,
                1L,
                futureExpire);

            when(approvalControl.authorizeExportFileDownload("primary", "applicant", 11L, 62L)).thenReturn(missingOnDisk);
            when(router.read("worker-1", new BulkFileReadRequest("ticket-export/secret-missing", 0L, 10L))).thenReturn( //
                    Flux.error(new NoSuchFileException("ticket-export/secret-missing")) //
            );

            assertJsonErrorResponse(http, baseUrl + "?ticketId=11&fileId=62", 404, I18nDmMsgKeys.TICKET_EXPORT_FILE_NOT_FOUND.name(), "ticket-export/secret-missing");
            verifyDownloadAudit(opAudit, "62", "result-4.csv", "FAILED", 0L);
            reset(opAudit);

            AuthorizedExportFile busyFile = new AuthorizedExportFile(11L,
                "TKT-11",
                20L,
                34L,
                5,
                63L,
                "worker-1",
                ExportStorageType.LOCAL,
                "ticket-export/secret-busy",
                "result-5.csv",
                ExportFormat.CSV,
                10L,
                1L,
                futureExpire);

            when(approvalControl.authorizeExportFileDownload("primary", "applicant", 11L, 63L)).thenReturn(busyFile);
            when(router.read("worker-1", new BulkFileReadRequest("ticket-export/secret-busy", 0L, 10L))).thenReturn( //
                    Flux.error(new ApplicationErrorException("Export download concurrency limit reached")) //
            );

            assertJsonErrorResponse(http, baseUrl + "?ticketId=11&fileId=63", 503, I18nDmMsgKeys.TICKET_EXPORT_DOWNLOAD_BUSY.name(), "ticket-export/secret-busy");
            verifyDownloadAudit(opAudit, "63", "result-5.csv", "FAILED", 0L);
            reset(opAudit);

            AuthorizedExportFile offlineWorkerFile = new AuthorizedExportFile(11L,
                "TKT-11",
                20L,
                35L,
                6,
                64L,
                "worker-1",
                ExportStorageType.LOCAL,
                "ticket-export/secret-offline",
                "result-6.csv",
                ExportFormat.CSV,
                10L,
                1L,
                futureExpire);

            when(approvalControl.authorizeExportFileDownload("primary", "applicant", 11L, 64L)).thenReturn(offlineWorkerFile);
            when(router.read("worker-1", new BulkFileReadRequest("ticket-export/secret-offline", 0L, 10L))).thenReturn( //
                    Flux.error(new IllegalStateException("Bulk connection unavailable for worker worker-1")) //
            );

            assertJsonErrorResponse(http, baseUrl + "?ticketId=11&fileId=64", 502, I18nDmMsgKeys.TICKET_EXPORT_DOWNLOAD_UNAVAILABLE.name(), "worker-1");
            verifyDownloadAudit(opAudit, "64", "result-6.csv", "FAILED", 0L);
            reset(opAudit);

            // 4. Mid-stream error on JSON format aborts transfer after commit without appending JSON error text
            byte[] jsonChunk1 = new byte[BulkFileReader.CHUNK_BYTES];
            Arrays.fill(jsonChunk1, (byte) 'a');
            byte[] jsonChunk2 = new byte[BulkFileReader.CHUNK_BYTES];
            Arrays.fill(jsonChunk2, (byte) 'b');
            byte[] jsonChunk3 = "[{\"id\":1}]".getBytes(StandardCharsets.UTF_8);
            long totalJsonSize = jsonChunk1.length + jsonChunk2.length + jsonChunk3.length;
            AuthorizedExportFile truncatedJson = new AuthorizedExportFile(11L,
                "TKT-11",
                20L,
                36L,
                7,
                65L,
                "worker-1",
                ExportStorageType.LOCAL,
                "ticket-export/secret-json",
                "result-7.json",
                ExportFormat.JSON,
                totalJsonSize,
                1L,
                futureExpire);

            when(approvalControl.authorizeExportFileDownload("primary", "applicant", 11L, 65L)).thenReturn(truncatedJson);
            when(router.read("worker-1", new BulkFileReadRequest("ticket-export/secret-json", 0L, totalJsonSize))).thenReturn( //
                    Flux.just(jsonChunk1, jsonChunk2, jsonChunk3).concatWith(Flux.error(new EOFException("missing end frame"))) //
            );

            long truncateStart = System.nanoTime();
            try (Response resp = http.newCall(new Request.Builder().url(baseUrl + "?ticketId=11&fileId=65").get().build()).execute()) {
                assertEquals(200, resp.code());
                assertEquals(String.valueOf(totalJsonSize), resp.header("Content-Length"));
                ByteArrayOutputStream received = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                try (InputStream bodyStream = resp.body().byteStream()) {
                    while (true) {
                        int n = bodyStream.read(buf);
                        if (n < 0) {
                            fail("Truncated mid-stream response must fail on client instead of completing normally");
                        }
                        received.write(buf, 0, n);
                    }
                } catch (IOException expected) {
                    assertFalse("Mid-stream abort must close immediately instead of timing out: " + expected, expected instanceof SocketTimeoutException);
                }
                assertArrayEquals(jsonChunk1, received.toByteArray());
            }
            assertTrue("Mid-stream abort took too long", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - truncateStart) < 3000L);
            verifyDownloadAudit(opAudit, "65", "result-7.json", "FAILED", jsonChunk1.length);
            reset(opAudit);

            // 5. Client disconnect cancels upstream Flux and releases download concurrency permit
            CountDownLatch upstreamCancelled = new CountDownLatch(1);
            byte[] streamChunk = new byte[BulkFileReader.CHUNK_BYTES];
            long largeSize = (long) BulkFileReader.CHUNK_BYTES * 256L;
            AuthorizedExportFile largeFile = new AuthorizedExportFile(11L,
                "TKT-11",
                20L,
                37L,
                8,
                66L,
                "worker-1",
                ExportStorageType.LOCAL,
                "ticket-export/secret-large",
                "result-8.csv",
                ExportFormat.CSV,
                largeSize,
                100_000L,
                futureExpire);

            when(approvalControl.authorizeExportFileDownload("primary", "applicant", 11L, 66L)).thenReturn(largeFile);
            when(router.read("worker-1", new BulkFileReadRequest("ticket-export/secret-large", 0L, largeSize))).thenReturn( //
                    Flux.<byte[]> generate(sink -> sink.next(streamChunk)).doOnCancel(upstreamCancelled::countDown) //
            );

            Call disconnectCall = http.newCall(new Request.Builder().url(baseUrl + "?ticketId=11&fileId=66").get().build());
            try (Response resp = disconnectCall.execute()) {
                assertEquals(200, resp.code());
                byte[] sample = new byte[1024];
                assertTrue(resp.body().byteStream().read(sample) > 0);
                disconnectCall.cancel();
            }
            assertTrue("Upstream Bulk stream must cancel when browser disconnects", upstreamCancelled.await(5, TimeUnit.SECONDS));
            verifyDownloadAudit(opAudit, "66", "result-8.csv", "CLIENT_DISCONNECTED", -1L);
            reset(opAudit);

            // 6. Download concurrency semaphore saturation rejects with 503 and audits REJECTED_BUSY
            Semaphore permits = (Semaphore) ReflectionTestUtils.getField(downloadService, "downloadPermits");
            await().atMost(5, TimeUnit.SECONDS).until(() -> permits.availablePermits() == 16);
            permits.drainPermits();
            try {
                assertJsonErrorResponse(http, baseUrl + "?ticketId=11&fileId=50", 503, I18nDmMsgKeys.TICKET_EXPORT_DOWNLOAD_BUSY.name(), "ticket-export/");
                verifyDownloadAudit(opAudit, "50", "result-1.csv", "REJECTED_BUSY", 0L);
            } finally {
                permits.release(16);
            }
        } finally {
            downloadService.stop();
            tomcat.stop();
            tomcat.destroy();
            app.close();
            http.dispatcher().executorService().shutdown();
            http.connectionPool().evictAll();
            folder.delete();
        }
    }

    @Test(timeout = 30000)
    public void ticketExportHttpDownloadForwardsAcrossConsolesAndCancelsUpstream() throws Exception {
        DmI18nUtils.getInstance();
        ConsoleClusterProperties properties = new ConsoleClusterProperties();
        properties.setEnabled(true);
        properties.setSecret("export-download-forward-secret");
        ConsoleClusterService origin = mock(ConsoleClusterService.class);
        ConsoleClusterService peer = mock(ConsoleClusterService.class);
        when(origin.getInstanceId()).thenReturn("console-a");
        when(peer.getInstanceId()).thenReturn("console-b");
        when(peer.isAlive("console-a")).thenReturn(true);
        for (ConsoleClusterService cluster : List.of(origin, peer)) {
            when(cluster.isLeaseValid()).thenReturn(true);
            when(cluster.isAcceptingWork()).thenReturn(true);
        }

        DmSysConsoleDO target = new DmSysConsoleDO();
        target.setInstanceId("console-b");
        target.setState(ConsoleLeaseState.READY.name());
        when(origin.findAlive("console-b")).thenReturn(target);

        DmSysWorkerDO worker = new DmSysWorkerDO();
        worker.setBulkOwnerInstanceId("console-b");
        worker.setBulkConnectionGeneration(4);
        SystemDal systemDal = mock(SystemDal.class);
        DmSysWorkerMapper workers = mock(DmSysWorkerMapper.class);
        when(systemDal.workerMapper()).thenReturn(workers);
        when(workers.getBulkConnectionByWsn("worker")).thenReturn(worker);
        when(workers.claimBulkConnection("worker", "console-b")).thenReturn(1);

        TemporaryFolder folder = new TemporaryFolder();
        folder.create();
        Path directory = folder.newFolder("export-bulk").toPath();
        BulkFileReader reader = spy(new BulkFileReader(BulkFileSource.local(directory)));
        BulkRSocketSessionRegistry sessions = new BulkRSocketSessionRegistry(peer::isAcceptingWork, new ConsoleBulkConnectionOwnership(systemDal, peer));
        ServerSideRegistry registry = mock(ServerSideRegistry.class);
        RSocketStrategies strategies = new ConsoleRSocketConfig().consoleRSocketStrategies();
        ConsoleRSocketServer socketServer = new ConsoleRSocketServer(strategies,
            mock(RSocketRequestDispatcher.class),
            new ConnSetupProcessor(registry),
            sessions,
            mock(RSocketRequestManager.class),
            mock(RSocketStopListener.class),
            new DmConsoleSAInterceptor(registry),
            0);

        RSocketClientAuthManager credentials = mock(RSocketClientAuthManager.class);
        BulkRSocketClient bulk = new BulkRSocketClient(strategies, new WorkerRSocketTransport(credentials), reader);

        ConsoleInternalClient client = new ConsoleInternalClient();
        ConsoleInternalClient server = new ConsoleInternalClient();
        ReflectionTestUtils.setField(client, "cluster", origin);
        ReflectionTestUtils.setField(server, "cluster", peer);
        ReflectionTestUtils.setField(client, "properties", properties);
        ReflectionTestUtils.setField(server, "properties", properties);
        ConsoleBulkFileRouter entryRouter = new ConsoleBulkFileRouter(null, mock(BulkFileReceiver.class), properties, origin, systemDal, client);
        ConsoleBulkFileRouter ownerRouter = new ConsoleBulkFileRouter(null, new BulkFileReceiver(sessions), properties, peer, systemDal, server);
        ConsoleInternalController peerController = new ConsoleInternalController();
        ReflectionTestUtils.setField(peerController, "internalClient", server);
        ReflectionTestUtils.setField(peerController, "bulkFiles", ownerRouter);

        ApprovalControlService approvalControl = mock(ApprovalControlService.class);
        RdpOpAuditService opAudit = mock(RdpOpAuditService.class);
        TicketExportDownloadService downloadService = new TicketExportDownloadService();
        ReflectionTestUtils.setField(downloadService, "approvalControlService", approvalControl);
        ReflectionTestUtils.setField(downloadService, "bulkFileRouter", entryRouter);
        ReflectionTestUtils.setField(downloadService, "opAuditService", opAudit);
        ApprovalController entryController = new ApprovalController();
        ReflectionTestUtils.setField(entryController, "ticketExportDownloadService", downloadService);

        Tomcat entryTomcat = new Tomcat();
        entryTomcat.setBaseDir(folder.newFolder("entry-tomcat").getAbsolutePath());
        entryTomcat.setPort(0);
        entryTomcat.getConnector().setProperty("address", "127.0.0.1");
        Context entryCtx = entryTomcat.addContext("", folder.newFolder("entry-doc").getAbsolutePath());
        Filter authFilter = (servletRequest, servletResponse, chain) -> {
            servletRequest.setAttribute(RdpUserService.PUID, "primary");
            servletRequest.setAttribute(RdpUserService.UID, "applicant");
            chain.doFilter(servletRequest, servletResponse);
        };
        FilterDef filterDef = new FilterDef();
        filterDef.setFilterName("testAuth");
        filterDef.setFilter(authFilter);
        filterDef.setAsyncSupported("true");
        entryCtx.addFilterDef(filterDef);
        FilterMap filterMap = new FilterMap();
        filterMap.setFilterName("testAuth");
        filterMap.addURLPattern("/*");
        entryCtx.addFilterMap(filterMap);
        GenericWebApplicationContext entryApp = new GenericWebApplicationContext();
        entryApp.getBeanFactory().registerSingleton("approvalController", entryController);
        Tomcat.addServlet(entryCtx, "entry", new DispatcherServlet(entryApp)).setAsyncSupported(true);
        entryCtx.addServletMappingDecoded("/", "entry");

        Tomcat peerTomcat = new Tomcat();
        peerTomcat.setBaseDir(folder.newFolder("peer-tomcat").getAbsolutePath());
        peerTomcat.setPort(0);
        peerTomcat.getConnector().setProperty("address", "127.0.0.1");
        Context peerCtx = peerTomcat.addContext("", folder.newFolder("peer-doc").getAbsolutePath());
        GenericWebApplicationContext peerApp = new GenericWebApplicationContext();
        peerApp.getBeanFactory().registerSingleton("internalController", peerController);
        Tomcat.addServlet(peerCtx, "peer", new DispatcherServlet(peerApp)).setAsyncSupported(true);
        peerCtx.addServletMappingDecoded("/", "peer");

        OkHttpClient http = new OkHttpClient.Builder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build();
        try {
            client.init();
            server.init();
            peerController.init();
            downloadService.init();
            peerTomcat.start();
            entryTomcat.start();
            target.setAdvertiseUrl("http://127.0.0.1:" + peerTomcat.getConnector().getLocalPort());
            startLoopbackServer(socketServer, credentials);
            bulk.start();
            await().atMost(5, TimeUnit.SECONDS).until(() -> sessions.getRequester("worker") != null);

            byte[] payload = new byte[BulkFileReader.CHUNK_BYTES + 123];
            new Random(77).nextBytes(payload);
            Files.write(directory.resolve("export-1.csv"), payload);
            long futureExpire = System.currentTimeMillis() + 600_000L;
            AuthorizedExportFile forwardedFile = new AuthorizedExportFile(11L,
                "TKT-11",
                20L,
                30L,
                1,
                70L,
                "worker",
                ExportStorageType.LOCAL,
                "export-1.csv",
                "result-1.csv",
                ExportFormat.CSV,
                payload.length,
                99L,
                futureExpire);

            when(approvalControl.authorizeExportFileDownload("primary", "applicant", 11L, 70L)).thenReturn(forwardedFile);

            String url = "http://127.0.0.1:" + entryTomcat.getConnector().getLocalPort() + "/api/entry/approval/downloadAutoExecExportFile";
            try (Response resp = http.newCall(new Request.Builder().url(url + "?ticketId=11&fileId=70").get().build()).execute()) {
                assertEquals(200, resp.code());
                assertArrayEquals(payload, resp.body().bytes());
            }
            verifyDownloadAudit(opAudit, "70", "result-1.csv", "SERVER_WRITE_COMPLETED", payload.length);
            reset(opAudit);

            // Disconnecting on Entry Console propagates cancel across peer HTTP forward and Bulk RSocket to Worker.
            CountDownLatch workerCancelled = new CountDownLatch(1);
            byte[] block = new byte[BulkFileReader.CHUNK_BYTES];
            long infiniteSize = (long) BulkFileReader.CHUNK_BYTES * 512L;
            AuthorizedExportFile streamed = new AuthorizedExportFile(11L,
                "TKT-11",
                20L,
                31L,
                2,
                71L,
                "worker",
                ExportStorageType.LOCAL,
                "streamed.csv",
                "result-2.csv",
                ExportFormat.CSV,
                infiniteSize,
                100_000L,
                futureExpire);

            when(approvalControl.authorizeExportFileDownload("primary", "applicant", 11L, 71L)).thenReturn(streamed);
            doReturn( //
                    Flux.<byte[]> generate(sink -> sink.next(block)).doOnCancel(workerCancelled::countDown) //
            ).when(reader).read(new BulkFileReadRequest("streamed.csv", 0L, infiniteSize));

            Call call = http.newCall(new Request.Builder().url(url + "?ticketId=11&fileId=71").get().build());
            try (Response resp = call.execute()) {
                assertEquals(200, resp.code());
                assertTrue(resp.body().byteStream().read(new byte[512]) > 0);
                call.cancel();
            }
            assertTrue("Worker BulkFileReader must cancel when Entry Console client disconnects", workerCancelled.await(5, TimeUnit.SECONDS));
            verifyDownloadAudit(opAudit, "71", "result-2.csv", "CLIENT_DISCONNECTED", -1L);
        } finally {
            downloadService.stop();
            bulk.stop();
            socketServer.stop();
            reader.close();
            client.stop();
            server.stop();
            peerController.stop();
            entryTomcat.stop();
            entryTomcat.destroy();
            peerTomcat.stop();
            peerTomcat.destroy();
            entryApp.close();
            peerApp.close();
            http.dispatcher().executorService().shutdown();
            http.connectionPool().evictAll();
            folder.delete();
        }
    }

    private void assertJsonErrorResponse(OkHttpClient http, String url, int expectedStatus, String expectedCode, String forbiddenLeak) throws IOException {
        try (Response resp = http.newCall(new Request.Builder().url(url).get().build()).execute()) {
            assertEquals(expectedStatus, resp.code());
            assertNull(resp.header("Content-Disposition"));
            assertTrue(resp.header("Content-Type").contains("application/json"));
            String body = resp.body().string();
            assertTrue("Expected error code " + expectedCode + " in body: " + body, body.contains(expectedCode));
            assertFalse("Error body must not leak internal key or host: " + body, body.contains(forbiddenLeak));
        }
    }

    @SuppressWarnings("unchecked")
    private void verifyDownloadAudit(RdpOpAuditService opAudit, String fileId, String fileName, String expectedResult, long expectedWrittenBytes) {
        ArgumentCaptor<Object> detailCaptor = ArgumentCaptor.forClass(Object.class);
        // Transfer audits are recorded in WebAsyncTask's finally block after response bytes are flushed.
        verify(opAudit, timeout(5000).atLeastOnce()).logAndAddOperationAudit( //
                eq("primary"), //
                eq("applicant"), //
                eq("/api/entry/approval/downloadAutoExecExportFile"), //
                anyString(), //
                eq(fileId), //
                detailCaptor.capture(), //
                eq(SecurityLevel.HIGH), //
                eq(AuditType.DOWNLOAD_QUERY_RESULT), //
                eq(ResourceType.DATA_EXPORT), //
                eq(fileName) //
        );

        Map<String, Object> detail = (Map<String, Object>) detailCaptor.getValue();
        assertEquals("TICKET_EXPORT", detail.get("source"));
        assertEquals(expectedResult, detail.get("result"));
        if (expectedWrittenBytes >= 0) {
            assertEquals(expectedWrittenBytes, detail.get("writtenBytes"));
        }
    }

}
