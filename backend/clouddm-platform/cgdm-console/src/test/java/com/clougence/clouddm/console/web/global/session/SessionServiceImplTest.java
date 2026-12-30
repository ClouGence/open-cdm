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
package com.clougence.clouddm.console.web.global.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

import java.util.Date;

import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import com.clougence.clouddm.console.web.component.cluster.ConsoleClusterService;
import com.clougence.clouddm.console.web.component.config.ConsoleConfig;
import com.clougence.clouddm.console.web.constants.LoginAuthType;
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.mapper.auth.DmAuthSessionMapper;
import com.clougence.clouddm.platform.dal.mapper.auth.DmOpenApiAuthMapper;
import com.clougence.clouddm.platform.dal.mapper.openapi.DmOpenApiIdempotencyMapper;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthSessionDO;

import jakarta.servlet.DispatcherType;

public class SessionServiceImplTest {

    @Test
    public void databaseCreationTimeControlsAbsoluteSessionExpiry() {
        SessionServiceImpl service = new SessionServiceImpl();
        AuthDal authDal = mock(AuthDal.class);
        DmAuthSessionMapper mapper = mock(DmAuthSessionMapper.class);
        SessionConfig config = mock(SessionConfig.class);
        when(authDal.sessionMapper()).thenReturn(mapper);
        when(config.activityWindowMs()).thenReturn(60000L);
        ReflectionTestUtils.setField(service, "authDal", authDal);
        ReflectionTestUtils.setField(service, "sessionConfig", config);

        service.create("user", LoginAuthType.PASSWORD);

        ArgumentCaptor<DmAuthSessionDO> session = ArgumentCaptor.forClass(DmAuthSessionDO.class);
        verify(mapper).insert(session.capture());
        DmAuthSessionDO stored = session.getValue();
        assertNull(stored.getGmtCreate());

        long createdTimeMs = 1800000000123L;
        stored.setId(1L);
        stored.setGmtCreate(new Date(createdTimeMs));
        when(mapper.selectById(1L)).thenReturn(stored);
        when(config.absoluteDeadlineMs(createdTimeMs)).thenReturn(Long.MAX_VALUE, 0L);

        assertEquals(createdTimeMs, service.authenticateById(1L).getCreatedTimeMs());
        assertNull(service.authenticateById(1L));
    }

    @Test
    public void cleanupSkipsWhenNotSchedulerLeader() {
        SessionServiceImpl service = new SessionServiceImpl();
        AuthDal authDal = mock(AuthDal.class);
        DmAuthSessionMapper sessionMapper = mock(DmAuthSessionMapper.class);
        DmOpenApiAuthMapper openApiAuthMapper = mock(DmOpenApiAuthMapper.class);
        DmOpenApiIdempotencyMapper idempotencyMapper = mock(DmOpenApiIdempotencyMapper.class);
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);

        when(authDal.sessionMapper()).thenReturn(sessionMapper);
        when(authDal.openApiAuthMapper()).thenReturn(openApiAuthMapper);
        when(cluster.isSchedulerLeader()).thenReturn(false);

        ReflectionTestUtils.setField(service, "authDal", authDal);
        ReflectionTestUtils.setField(service, "idempotencyMapper", idempotencyMapper);
        ReflectionTestUtils.setField(service, "cluster", cluster);

        ReflectionTestUtils.invokeMethod(service, "cleanExpiredSessions");
        ReflectionTestUtils.invokeMethod(service, "cleanExpiredOpenApiNonces");
        ReflectionTestUtils.invokeMethod(service, "cleanExpiredOpenApiIdempotency");

        verify(sessionMapper, never()).deleteExpiredByExpire(anyLong(), anyInt());
        verify(openApiAuthMapper, never()).deleteExpiredNonces(anyInt());
        verify(idempotencyMapper, never()).deleteExpired(anyInt());
    }

    @Test
    public void cleanupRunsBatchesUntilDrainedOrLeadershipLost() {
        SessionServiceImpl service = new SessionServiceImpl();
        AuthDal authDal = mock(AuthDal.class);
        DmAuthSessionMapper sessionMapper = mock(DmAuthSessionMapper.class);
        DmOpenApiAuthMapper openApiAuthMapper = mock(DmOpenApiAuthMapper.class);
        DmOpenApiIdempotencyMapper idempotencyMapper = mock(DmOpenApiIdempotencyMapper.class);
        ConsoleClusterService cluster = mock(ConsoleClusterService.class);

        when(authDal.sessionMapper()).thenReturn(sessionMapper);
        when(authDal.openApiAuthMapper()).thenReturn(openApiAuthMapper);

        ReflectionTestUtils.setField(service, "authDal", authDal);
        ReflectionTestUtils.setField(service, "idempotencyMapper", idempotencyMapper);
        ReflectionTestUtils.setField(service, "cluster", cluster);

        when(cluster.isSchedulerLeader()).thenReturn(true);
        when(sessionMapper.deleteExpiredByExpire(anyLong(), eq(500))).thenReturn(3);
        ReflectionTestUtils.invokeMethod(service, "cleanExpiredSessions");
        verify(sessionMapper, times(1)).deleteExpiredByExpire(anyLong(), eq(500));

        when(openApiAuthMapper.deleteExpiredNonces(500)).thenReturn(500, 120);
        ReflectionTestUtils.invokeMethod(service, "cleanExpiredOpenApiNonces");
        verify(openApiAuthMapper, times(2)).deleteExpiredNonces(500);

        when(cluster.isSchedulerLeader()).thenReturn(true, false);
        when(idempotencyMapper.deleteExpired(500)).thenReturn(500);
        ReflectionTestUtils.invokeMethod(service, "cleanExpiredOpenApiIdempotency");
        verify(idempotencyMapper, times(1)).deleteExpired(500);
    }

    @Test
    public void webSessionInterceptorSkipsReauthenticationOnAsyncDispatch() throws Exception {
        WebSessionInterceptor interceptor = new WebSessionInterceptor();
        WebSessionManager sessionManager = mock(WebSessionManager.class);
        ConsoleConfig config = mock(ConsoleConfig.class);
        ReflectionTestUtils.setField(interceptor, "sessionManager", sessionManager);
        ReflectionTestUtils.setField(interceptor, "config", config);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/entry/approval/downloadAutoExecExportFile");
        request.setDispatcherType(DispatcherType.ASYNC);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(interceptor.preHandle(request, response, new Object()));
        verifyNoInteractions(sessionManager);
    }
}
