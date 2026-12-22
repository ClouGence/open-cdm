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
package com.clougence.clouddm.console.web.service.approval;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.console.web.component.approval.CustomApprovalService;
import com.clougence.clouddm.console.web.component.auth.DmAuthServiceForManage;
import com.clougence.clouddm.console.web.component.execute.AutoExecService;
import com.clougence.clouddm.console.web.controller.approval.ApprovalController;
import com.clougence.clouddm.console.web.global.jwtsession.RequestAuth;
import com.clougence.clouddm.console.web.model.fo.ticket.DmQueryAutoExecFO;
import com.clougence.clouddm.console.web.model.fo.ticket.DmQueryTaskListFO;
import com.clougence.clouddm.console.web.model.fo.ticket.DmTicketFO;
import com.clougence.clouddm.platform.dal.access.ApprovalDal;
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.mapper.approval.DmApprovalMapper;
import com.clougence.clouddm.platform.dal.mapper.auth.DmAuthRoleMapper;
import com.clougence.clouddm.platform.dal.mapper.auth.DmAuthUserMapper;
import com.clougence.clouddm.platform.dal.model.approval.ApprovalBiz;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;
import com.clougence.clouddm.platform.dal.model.auth.AccountType;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthRoleDO;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.auth.RsAuthPersonObj;
import com.clougence.clouddm.sdk.security.auth.AuthKind;
import com.clougence.clouddm.sdk.security.auth.def.SecDataAuthLabel;
import com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel;

import jakarta.servlet.http.HttpServletRequest;

public class ApprovalControlExecutionAuthTest {

    private ApprovalControlServiceImpl controlService;
    private DmApprovalMapper           approvalMapper;
    private DmAuthUserMapper           authUserMapper;
    private DmAuthRoleMapper           authRoleMapper;
    private AutoExecService            autoExecService;
    private DmAuthServiceForManage     authServiceForManage;
    private CustomApprovalService      customApprovalService;
    private DmApprovalDO               ticket;

    @Before
    public void setUp() {
        controlService = new ApprovalControlServiceImpl();
        ApprovalDal approvalDal = mock(ApprovalDal.class);
        AuthDal authDal = mock(AuthDal.class);
        approvalMapper = mock(DmApprovalMapper.class);
        authUserMapper = mock(DmAuthUserMapper.class);
        authRoleMapper = mock(DmAuthRoleMapper.class);
        autoExecService = mock(AutoExecService.class);
        authServiceForManage = mock(DmAuthServiceForManage.class);
        customApprovalService = mock(CustomApprovalService.class);

        when(approvalDal.approvalMapper()).thenReturn(approvalMapper);
        when(authDal.userMapper()).thenReturn(authUserMapper);
        when(authDal.roleMapper()).thenReturn(authRoleMapper);
        when(customApprovalService.isCustomApproval(any())).thenReturn(false);

        ReflectionTestUtils.setField(controlService, "approvalDal", approvalDal);
        ReflectionTestUtils.setField(controlService, "authDal", authDal);
        ReflectionTestUtils.setField(controlService, "autoExecService", autoExecService);
        ReflectionTestUtils.setField(controlService, "authServiceForManage", authServiceForManage);
        ReflectionTestUtils.setField(controlService, "customApprovalService", customApprovalService);

        ticket = new DmApprovalDO();
        ticket.setId(100L);
        ticket.setBizId("ticket-100");
        ticket.setPrimaryUid("primary-uid");
        ticket.setOwnerUid("mike-uid");
        ticket.setBindDsId(88L);
        ticket.setTargetInfo("/junyu_mini_mssql/app_db/dbo");
        ticket.setLevels(Arrays.asList("app_db", "dbo"));
        ticket.setApproBiz(ApprovalBiz.DM_QUERY);
        ticket.setDeleted(false);
        when(approvalMapper.queryById(100L)).thenReturn(ticket);
    }

    @Test
    public void subAccountWithoutExecuteRoleCannotOperateEvenWithQueryGrantsOnDatasource() {
        DmAuthUserDO mike = subAccount("mike-uid", 1L, 10L);
        DmAuthRoleDO devRole = role(10L, Arrays.asList(SecRoleAuthLabel.RDP_WORKER_ORDER_REQUEST, SecRoleAuthLabel.RDP_WORKER_ORDER_READ));
        RsAuthPersonObj mikeQueryOnly = authPerson("mike-uid", devRole.getRoleAuthLabels(),
            Arrays.asList(SecDataAuthLabel.DM_DAUTH_QUERY, SecDataAuthLabel.DM_DAUTH_DML, SecDataAuthLabel.DM_DAUTH_DDL));

        when(authUserMapper.queryByUid("mike-uid")).thenReturn(mike);
        when(authRoleMapper.selectById(10L)).thenReturn(devRole);
        when(authUserMapper.queryApproPerson(AccountType.SUB_ACCOUNT, 1L, 88L, "/app_db/dbo/")).thenReturn(Collections.singletonList(mikeQueryOnly));

        controlService.queryExecJobInfo("primary-uid", "mike-uid", 100L);
        verify(autoExecService).queryAutoExecJob("ticket-100", false);

        DmQueryTaskListFO listFO = new DmQueryTaskListFO();
        listFO.setTicketId(100L);
        controlService.queryExecTaskList("primary-uid", "mike-uid", listFO);
        verify(autoExecService).queryAutoExecTaskSummaryList(eq("ticket-100"), eq(false), any(), any(), anyInt());

        DmQueryAutoExecFO taskFO = new DmQueryAutoExecFO();
        taskFO.setTicketId(100L);
        taskFO.setTaskId(9L);

        assertExecutionDenied(() -> controlService.endAutoExecJob("primary-uid", "mike-uid", 100L));
        assertExecutionDenied(() -> controlService.retryJob("primary-uid", "mike-uid", 100L));
        assertExecutionDenied(() -> controlService.stopJob("primary-uid", "mike-uid", 100L));
        assertExecutionDenied(() -> controlService.skipTask("primary-uid", "mike-uid", taskFO));
        assertExecutionDenied(() -> controlService.canceledSkipTask("primary-uid", "mike-uid", taskFO));
        verify(authServiceForManage, never()).hasGlobalAuth(anyString(), any(), anyString());
    }

    @Test
    public void subAccountWithExecuteRoleButNoDatasourceTicketGrantCannotOperateOtherUsersTicket() {
        DmAuthUserDO ops = subAccount("ops-uid", 1L, 20L);
        DmAuthRoleDO execRole = role(20L, Collections.singletonList(SecRoleAuthLabel.RDP_WORKER_ORDER_EXECUTE));
        RsAuthPersonObj opsQueryOnly = authPerson("ops-uid", execRole.getRoleAuthLabels(),
            Arrays.asList(SecDataAuthLabel.DM_DAUTH_QUERY, SecDataAuthLabel.DM_DAUTH_DML));

        when(authUserMapper.queryByUid("ops-uid")).thenReturn(ops);
        when(authRoleMapper.selectById(20L)).thenReturn(execRole);
        when(authUserMapper.queryApproPerson(AccountType.SUB_ACCOUNT, 1L, 88L, "/app_db/dbo/")).thenReturn(Collections.singletonList(opsQueryOnly));
        when(authServiceForManage.hasGlobalAuth("ops-uid", AuthKind.DataSource, SecDataAuthLabel.DM_DAUTH_TICKET)).thenReturn(false);

        controlService.queryExecJobInfo("primary-uid", "ops-uid", 100L);

        verify(authUserMapper).queryApproPerson(AccountType.SUB_ACCOUNT, 1L, 88L, "/app_db/dbo/");
        verify(autoExecService).queryAutoExecJob("ticket-100", false);
        assertExecutionDenied(() -> controlService.endAutoExecJob("primary-uid", "ops-uid", 100L));
    }

    @Test
    public void subAccountWithExecuteRoleAndDatasourceTicketGrantCanOperate() {
        DmAuthUserDO dba = subAccount("dba-uid", 1L, 20L);
        DmAuthRoleDO execRole = role(20L, Collections.singletonList(SecRoleAuthLabel.RDP_WORKER_ORDER_EXECUTE));
        RsAuthPersonObj dbaTicketAuth = authPerson("dba-uid", execRole.getRoleAuthLabels(),
            Arrays.asList(SecDataAuthLabel.DM_DAUTH_QUERY, SecDataAuthLabel.DM_DAUTH_TICKET));

        when(authUserMapper.queryByUid("dba-uid")).thenReturn(dba);
        when(authRoleMapper.selectById(20L)).thenReturn(execRole);
        when(authUserMapper.queryApproPerson(AccountType.SUB_ACCOUNT, 1L, 88L, "/app_db/dbo/")).thenReturn(Collections.singletonList(dbaTicketAuth));

        controlService.queryExecJobInfo("primary-uid", "dba-uid", 100L);

        verify(authUserMapper).queryApproPerson(AccountType.SUB_ACCOUNT, 1L, 88L, "/app_db/dbo/");
        verify(autoExecService).queryAutoExecJob("ticket-100", true);
    }

    @Test
    public void subAccountOwnerWithExecuteRoleCanOperateOwnTicket() {
        DmAuthUserDO mike = subAccount("mike-uid", 1L, 20L);
        DmAuthRoleDO execRole = role(20L, Collections.singletonList(SecRoleAuthLabel.RDP_WORKER_ORDER_EXECUTE));

        when(authUserMapper.queryByUid("mike-uid")).thenReturn(mike);
        when(authRoleMapper.selectById(20L)).thenReturn(execRole);

        controlService.queryExecJobInfo("primary-uid", "mike-uid", 100L);

        verify(autoExecService).queryAutoExecJob("ticket-100", true);
        verify(authUserMapper, never()).queryApproPerson(any(), anyLong(), any(), anyString());
    }

    @Test
    public void subAccountWithExecuteRoleAndGlobalTicketGrantCanOperate() {
        DmAuthUserDO globalDba = subAccount("global-dba-uid", 1L, 20L);
        DmAuthRoleDO execRole = role(20L, Collections.singletonList(SecRoleAuthLabel.RDP_WORKER_ORDER_EXECUTE));

        when(authUserMapper.queryByUid("global-dba-uid")).thenReturn(globalDba);
        when(authRoleMapper.selectById(20L)).thenReturn(execRole);
        when(authUserMapper.queryApproPerson(AccountType.SUB_ACCOUNT, 1L, 88L, "/app_db/dbo/")).thenReturn(Collections.emptyList());
        when(authServiceForManage.hasGlobalAuth("global-dba-uid", AuthKind.DataSource, SecDataAuthLabel.DM_DAUTH_TICKET)).thenReturn(true);

        controlService.queryExecJobInfo("primary-uid", "global-dba-uid", 100L);

        verify(autoExecService).queryAutoExecJob("ticket-100", true);
    }

    @Test
    public void primaryAccountCanOperateOnlyOwnTenantTickets() {
        DmAuthUserDO primary = new DmAuthUserDO();
        primary.setUid("primary-uid");
        primary.setAccountType(AccountType.PRIMARY_ACCOUNT);
        DmAuthUserDO otherPrimary = new DmAuthUserDO();
        otherPrimary.setUid("other-primary-uid");
        otherPrimary.setAccountType(AccountType.PRIMARY_ACCOUNT);

        when(authUserMapper.queryByUid("primary-uid")).thenReturn(primary);
        when(authUserMapper.queryByUid("other-primary-uid")).thenReturn(otherPrimary);

        controlService.queryExecJobInfo("primary-uid", "primary-uid", 100L);
        controlService.queryExecJobInfo("primary-uid", "other-primary-uid", 100L);

        verify(autoExecService).queryAutoExecJob("ticket-100", true);
        verify(autoExecService).queryAutoExecJob("ticket-100", false);
    }

    @Test
    public void executionControlEndpointsRequireExecuteRolePermission() throws Exception {
        assertRequiresExecuteRole("retryAutoExecJob", DmTicketFO.class);
        assertRequiresExecuteRole("stopAutoExecJob", DmTicketFO.class);
        assertRequiresExecuteRole("endAutoExecJob", DmTicketFO.class);
        assertRequiresExecuteRole("skipAutoExecTask", DmQueryAutoExecFO.class);
        assertRequiresExecuteRole("continueAutoExecTask", DmQueryAutoExecFO.class);
    }

    private void assertExecutionDenied(Runnable action) {
        try {
            action.run();
            fail("Expected ErrorMessageException for unauthorized execution action");
        } catch (ErrorMessageException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    private void assertRequiresExecuteRole(String methodName, Class<?> bodyType) throws Exception {
        Method method = ApprovalController.class.getMethod(methodName, bodyType, HttpServletRequest.class);
        RequestAuth auth = method.getAnnotation(RequestAuth.class);
        assertNotNull(methodName + " should declare @RequestAuth", auth);
        assertEquals(Collections.singletonList(SecRoleAuthLabel.RDP_WORKER_ORDER_EXECUTE), Arrays.asList(auth.value()));
    }

    private DmAuthUserDO subAccount(String uid, long parentId, long roleId) {
        DmAuthUserDO user = new DmAuthUserDO();
        user.setUid(uid);
        user.setAccountType(AccountType.SUB_ACCOUNT);
        user.setParentId(parentId);
        user.setRoleId(roleId);
        return user;
    }

    private DmAuthRoleDO role(long roleId, List<String> labels) {
        DmAuthRoleDO role = new DmAuthRoleDO();
        role.setId(roleId);
        role.setRoleAuthLabels(labels);
        return role;
    }

    private RsAuthPersonObj authPerson(String uid, List<String> roleLabels, List<String> resLabels) {
        RsAuthPersonObj person = new RsAuthPersonObj();
        person.setUid(uid);
        person.setRoleAuthLabels(roleLabels);
        person.setResAuthLabel(resLabels);
        return person;
    }
}
