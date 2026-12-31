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
package com.clougence.clouddm.console.web.service.sdk;

import static com.clougence.clouddm.sdk.openapi.OpenApiErrorCode.*;
import static com.clougence.clouddm.sdk.security.auth.def.SecDataAuthLabel.RDP_DAUTH_DS_MANAGER;
import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.DM_DS_MANAGE;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.function.Supplier;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.clougence.clouddm.api.common.rpc.ResWebDataUtils;
import com.clougence.clouddm.console.web.component.auth.DmAuthServiceForBiz;
import com.clougence.clouddm.console.web.service.cicd.DmChangeFlowService;
import com.clougence.clouddm.console.web.service.datasource.DmDsWebService;
import com.clougence.clouddm.platform.dal.access.ApprovalDal;
import com.clougence.clouddm.platform.dal.access.DataSourceDal;
import com.clougence.clouddm.platform.dal.mapper.approval.DmApprovalMapper;
import com.clougence.clouddm.platform.dal.mapper.datasource.DmDsMapper;
import com.clougence.clouddm.platform.dal.model.LifeCycleState;
import com.clougence.clouddm.platform.dal.model.ResourceType;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.monitor.AuditType;
import com.clougence.clouddm.platform.dal.model.monitor.SecurityLevel;
import com.clougence.clouddm.sdk.openapi.OpenApiCaller;
import com.clougence.clouddm.sdk.openapi.OpenApiErrorCode;
import com.clougence.clouddm.sdk.openapi.OpenApiException;
import com.clougence.clouddm.sdk.security.auth.AuthKind;
import com.clougence.rdp.service.RdpOpAuditService;

public class ConsoleOpenApiDataSourceServiceTest {

    private ConsoleOpenApiDataSourceService service;
    private DmAuthServiceForBiz             authorization;
    private DataSourceDal                   dataSourceDal;
    private DmDsMapper                      dsMapper;
    private ApprovalDal                     approvalDal;
    private DmApprovalMapper                approvalMapper;
    private DmChangeFlowService             changeFlowService;
    private DmDsWebService                  dataSourceService;
    private RdpOpAuditService               auditService;

    private final OpenApiCaller             caller = new OpenApiCaller("sub-1", "pri-1");

    @Before
    public void setUp() {
        this.service = new ConsoleOpenApiDataSourceService();
        this.authorization = mock(DmAuthServiceForBiz.class);
        this.dataSourceDal = mock(DataSourceDal.class);
        this.dsMapper = mock(DmDsMapper.class);
        this.approvalDal = mock(ApprovalDal.class);
        this.approvalMapper = mock(DmApprovalMapper.class);
        this.changeFlowService = mock(DmChangeFlowService.class);
        this.dataSourceService = mock(DmDsWebService.class);
        this.auditService = mock(RdpOpAuditService.class);

        when(this.dataSourceDal.dsMapper()).thenReturn(this.dsMapper);
        when(this.approvalDal.approvalMapper()).thenReturn(this.approvalMapper);

        ReflectionTestUtils.setField(this.service, "authorization", this.authorization);
        ReflectionTestUtils.setField(this.service, "dataSourceDal", this.dataSourceDal);
        ReflectionTestUtils.setField(this.service, "approvalDal", this.approvalDal);
        ReflectionTestUtils.setField(this.service, "changeFlowService", this.changeFlowService);
        ReflectionTestUtils.setField(this.service, "dataSourceService", this.dataSourceService);
        ReflectionTestUtils.setField(this.service, "auditService", this.auditService);

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/open/v1/datasource/deleteDataSource");
        request.setRemoteAddr("127.0.0.1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @After
    public void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    public void prepareDeleteAllowsAlreadyDeletedRowForIdempotentReplayAndRejectsExecutionWithNotFound() {
        DmDsDO deleted = dataSource(10L, "pri-1", LifeCycleState.DELETED);
        when(this.authorization.checkRoleAuth("pri-1", "sub-1", DM_DS_MANAGE)).thenReturn(true);
        when(this.dsMapper.selectByIdForUpdate(10L)).thenReturn(deleted);
        // Simulate per-datasource grant already cleared by the initial delDataSource call.
        when(this.authorization.checkResAuthWithoutError(eq("pri-1"), eq("sub-1"), eq(10L), any(), eq(RDP_DAUTH_DS_MANAGER), eq(AuthKind.DataSource))).thenReturn(false);

        // Authorize phase must pass so OpenApiIdempotencyService.queryCompleted can replay 200 OK.
        Supplier<String> write = this.service.prepareDeleteDataSource(this.caller, 10L);
        assertNotNull(write);

        // If no completed idempotency entry matches (new key / different caller), execution returns NOT_FOUND.
        assertOpenApiError(NOT_FOUND, write::get);
        verify(this.dataSourceService, never()).delDataSource(anyString(), anyLong());
    }

    @Test
    public void prepareDeleteStillEnforcesResourceManagerAuthOnLiveDataSource() {
        DmDsDO live = dataSource(11L, "pri-1", LifeCycleState.CREATED);
        when(this.authorization.checkRoleAuth("pri-1", "sub-1", DM_DS_MANAGE)).thenReturn(true);
        when(this.dsMapper.selectByIdForUpdate(11L)).thenReturn(live);
        when(this.authorization.checkResAuthWithoutError(eq("pri-1"), eq("sub-1"), eq(11L), any(), eq(RDP_DAUTH_DS_MANAGER), eq(AuthKind.DataSource))).thenReturn(false);

        assertOpenApiError(FORBIDDEN, () -> this.service.prepareDeleteDataSource(this.caller, 11L));
    }

    @Test
    public void prepareDeleteStillEnforcesRoleAuthEvenWhenDeleted() {
        when(this.authorization.checkRoleAuth("pri-1", "sub-1", DM_DS_MANAGE)).thenReturn(false);

        assertOpenApiError(FORBIDDEN, () -> this.service.prepareDeleteDataSource(this.caller, 10L));
        verify(this.dsMapper, never()).selectByIdForUpdate(anyLong());
    }

    @Test
    public void prepareDeleteRejectsMissingOrForeignTenantDataSource() {
        when(this.authorization.checkRoleAuth("pri-1", "sub-1", DM_DS_MANAGE)).thenReturn(true);
        when(this.dsMapper.selectByIdForUpdate(99L)).thenReturn(null);
        assertOpenApiError(NOT_FOUND, () -> this.service.prepareDeleteDataSource(this.caller, 99L));

        when(this.dsMapper.selectByIdForUpdate(100L)).thenReturn(dataSource(100L, "pri-other", LifeCycleState.DELETED));
        assertOpenApiError(NOT_FOUND, () -> this.service.prepareDeleteDataSource(this.caller, 100L));
    }

    @Test
    public void prepareDeleteDeletesLiveDataSourceWhenAuthorized() {
        DmDsDO live = dataSource(12L, "pri-1", LifeCycleState.CREATED);
        when(this.authorization.checkRoleAuth("pri-1", "sub-1", DM_DS_MANAGE)).thenReturn(true);
        when(this.dsMapper.selectByIdForUpdate(12L)).thenReturn(live);
        when(this.authorization.checkResAuthWithoutError(eq("pri-1"), eq("sub-1"), eq(12L), any(), eq(RDP_DAUTH_DS_MANAGER), eq(AuthKind.DataSource))).thenReturn(true);
        when(this.approvalMapper.existsActiveByDataSource(eq("pri-1"), eq(12L), anyList())).thenReturn(false);
        when(this.changeFlowService.queryEnableDevopsByDsId("pri-1", 12L)).thenReturn(List.of());
        when(this.dataSourceService.delDataSource("pri-1", 12L)).thenReturn(ResWebDataUtils.buildSuccess(12L));

        Supplier<String> write = this.service.prepareDeleteDataSource(this.caller, 12L);
        assertEquals(LifeCycleState.DELETED.name(), write.get());
        verify(this.dataSourceService).delDataSource("pri-1", 12L);
        verify(this.auditService)
            .logAndAddOperationAudit(eq("pri-1"), eq("sub-1"), eq("/api/open/v1/datasource/deleteDataSource"), eq("127.0.0.1"), eq(12L), isNull(), eq(SecurityLevel.HIGH), eq(AuditType.DELETE_DATA_SOURCE), eq(ResourceType.DATASOURCE), eq("inst-12"));
    }

    private static DmDsDO dataSource(long id, String ownerUid, LifeCycleState state) {
        DmDsDO ds = new DmDsDO();
        ds.setId(id);
        ds.setUid(ownerUid);
        ds.setInstanceId("inst-" + id);
        ds.setLifeCycleState(state);
        return ds;
    }

    private static void assertOpenApiError(OpenApiErrorCode expected, Runnable action) {
        try {
            action.run();
            fail("Expected OpenApiException " + expected);
        } catch (OpenApiException e) {
            assertEquals(expected, e.getCode());
        }
    }
}
