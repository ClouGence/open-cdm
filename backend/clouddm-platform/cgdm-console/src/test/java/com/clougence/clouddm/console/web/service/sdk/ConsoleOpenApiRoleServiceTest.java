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
import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.*;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.*;
import java.util.function.Supplier;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.clougence.clouddm.console.web.component.auth.DmAuthLabelService;
import com.clougence.clouddm.console.web.model.fo.role.CreateRoleFO;
import com.clougence.clouddm.console.web.service.auth.RdpRoleService;
import com.clougence.clouddm.console.web.service.auth.RdpUserService;
import com.clougence.clouddm.console.web.util.RdpConvertUtils;
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.access.DataSourceDal;
import com.clougence.clouddm.platform.dal.mapper.auth.DmAuthRoleMapper;
import com.clougence.clouddm.platform.dal.mapper.auth.DmAuthUserMapper;
import com.clougence.clouddm.platform.dal.mapper.datasource.DmDsMapper;
import com.clougence.clouddm.platform.dal.model.LifeCycleState;
import com.clougence.clouddm.platform.dal.model.ResourceType;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthRoleDO;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.auth.RsRoleResPathObj;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.monitor.AuditType;
import com.clougence.clouddm.platform.dal.model.monitor.SecurityLevel;
import com.clougence.clouddm.platform.dal.model.system.DmSysEnvDO;
import com.clougence.clouddm.sdk.openapi.OpenApiCaller;
import com.clougence.clouddm.sdk.openapi.OpenApiErrorCode;
import com.clougence.clouddm.sdk.openapi.OpenApiException;
import com.clougence.clouddm.sdk.openapi.role.OpenApiRole;
import com.clougence.clouddm.sdk.openapi.role.OpenApiRoleAuthLabel;
import com.clougence.clouddm.sdk.openapi.role.OpenApiRoleResPath;
import com.clougence.clouddm.sdk.security.auth.AuthInfo;
import com.clougence.clouddm.sdk.security.auth.AuthInfoType;
import com.clougence.rdp.service.RdpDsEnvService;
import com.clougence.rdp.service.RdpOpAuditService;
import com.clougence.rdp.service.model.AddRoleMO;
import com.clougence.utils.JsonUtils;

public class ConsoleOpenApiRoleServiceTest {

    private static final String       PUID   = "pri-1";
    private static final String       UID    = "sub-1";
    private static final OpenApiCaller CALLER = new OpenApiCaller(UID, PUID);

    private ConsoleOpenApiRoleService service;
    private AuthDal                   authDal;
    private DmAuthUserMapper          userMapper;
    private DmAuthRoleMapper          roleMapper;
    private DataSourceDal             dataSourceDal;
    private DmDsMapper                dsMapper;
    private RdpUserService            userService;
    private RdpRoleService            roleService;
    private DmAuthLabelService        authLabelService;
    private RdpDsEnvService           envService;
    private RdpOpAuditService         auditService;

    @Before
    public void setUp() {
        this.service = new ConsoleOpenApiRoleService();
        this.authDal = mock(AuthDal.class);
        this.userMapper = mock(DmAuthUserMapper.class);
        this.roleMapper = mock(DmAuthRoleMapper.class);
        this.dataSourceDal = mock(DataSourceDal.class);
        this.dsMapper = mock(DmDsMapper.class);
        this.userService = mock(RdpUserService.class);
        this.roleService = mock(RdpRoleService.class);
        this.authLabelService = mock(DmAuthLabelService.class);
        this.envService = mock(RdpDsEnvService.class);
        this.auditService = mock(RdpOpAuditService.class);

        when(this.authDal.userMapper()).thenReturn(this.userMapper);
        when(this.authDal.roleMapper()).thenReturn(this.roleMapper);
        when(this.dataSourceDal.dsMapper()).thenReturn(this.dsMapper);

        ReflectionTestUtils.setField(this.service, "authDal", this.authDal);
        ReflectionTestUtils.setField(this.service, "dataSourceDal", this.dataSourceDal);
        ReflectionTestUtils.setField(this.service, "userService", this.userService);
        ReflectionTestUtils.setField(this.service, "roleService", this.roleService);
        ReflectionTestUtils.setField(this.service, "authLabelService", this.authLabelService);
        ReflectionTestUtils.setField(this.service, "envService", this.envService);
        ReflectionTestUtils.setField(this.service, "auditService", this.auditService);

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/open/v1/role/test");
        request.setRemoteAddr("127.0.0.1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        List<AuthInfo> roleLabels = List.of(authInfo(RDP_ROLE_READ, "CAT_RDP_ROLE", List.of(), false),
            authInfo(RDP_ROLE_MANAGE, "CAT_RDP_ROLE", List.of(RDP_ROLE_READ), false),
            authInfo(DM_QUERY_CONSOLE, "CAT_DM_CONSOLE", List.of(), false),
            authInfo(RDP_DS_READ, "CAT_RDP_DS", List.of(), false),
            authInfo(RDP_DS_MANAGE, "CAT_RDP_DS", List.of(RDP_DS_READ), false),
            authInfo(DM_AI_ENGINE_MANAGE, "CAT_RDP", List.of(), false));
        when(this.authLabelService.getRoleAuthLabel()).thenReturn(roleLabels);
        when(this.authLabelService.normalizeRoleAuthLabels(anyList())).thenAnswer(invocation -> {
            List<String> input = invocation.getArgument(0);
            Set<String> result = new TreeSet<>(input);
            if (result.contains(RDP_ROLE_MANAGE)) {
                result.add(RDP_ROLE_READ);
            }
            if (result.contains(RDP_DS_MANAGE)) {
                result.add(RDP_DS_READ);
            }
            return new ArrayList<>(result);
        });
        when(this.roleService.getInnerRoleLabel(anyString())).thenReturn(Collections.emptySet());
        when(this.roleService.getInnerRoleLabel("Manager")).thenReturn(Set.of(RDP_ROLE_READ, RDP_ROLE_MANAGE, DM_AI_ENGINE_MANAGE));
        when(this.roleService.getInnerRoleLabel("DBA")).thenReturn(Set.of(RDP_ROLE_READ, RDP_ROLE_MANAGE, DM_QUERY_CONSOLE, RDP_DS_READ, RDP_DS_MANAGE));
    }

    @After
    public void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    public void listRolesIncludesBuiltInAndCustomRolesWithFiltersAndStripsMetadata() {
        setupCaller(2L, "DBA", true, List.of(RDP_ROLE_READ, RDP_ROLE_MANAGE, DM_QUERY_CONSOLE));

        DmAuthRoleDO manager = role(1L, PUID, "Manager", true, List.of(RDP_ROLE_READ, RDP_ROLE_MANAGE, DM_AI_ENGINE_MANAGE), List.of());
        DmAuthRoleDO analyst = role(10L,
            PUID,
            "analyst_readonly",
            false,
            RdpConvertUtils.buildStoredRoleAuthLabels(List.of(DM_QUERY_CONSOLE, RDP_DS_READ), List.of(DM_QUERY_CONSOLE, RDP_DS_READ)),
            List.of(resPathDs(42L, List.of("sales"))));
        when(this.roleService.listRoleByUID(PUID)).thenReturn(List.of(analyst, manager));

        List<OpenApiRole> all = this.service.listRoles(CALLER, null, null);
        assertEquals(2, all.size());
        assertEquals(1L, all.get(0).roleId());
        assertEquals("Manager", all.get(0).roleName());
        assertTrue(all.get(0).innerTag());
        assertEquals(10L, all.get(1).roleId());
        assertEquals(List.of(DM_QUERY_CONSOLE, RDP_DS_READ), all.get(1).authLabelList());
        assertTrue(all.get(1).roleResPaths().isEmpty());

        List<OpenApiRole> filtered = this.service.listRoles(CALLER, "ANALYST", false);
        assertEquals(1, filtered.size());
        assertEquals(10L, filtered.get(0).roleId());
    }

    @Test
    public void getRoleReturnsDetailWithResPathsAndEnforcesTenantIsolation() {
        setupCaller(2L, "DBA", true, List.of(RDP_ROLE_READ));

        DmAuthRoleDO custom = role(10L, PUID, "analyst", false, List.of(DM_QUERY_CONSOLE), List.of(resPathEnv(3L), resPathDs(42L, List.of("sales", "orders"))));
        when(this.roleService.fetchRoleById(10L)).thenReturn(custom);

        OpenApiRole detail = this.service.getRole(CALLER, 10L);
        assertEquals(10L, detail.roleId());
        assertEquals(2, detail.roleResPaths().size());
        assertEquals(Long.valueOf(3L), detail.roleResPaths().get(0).envId());
        assertEquals(Long.valueOf(42L), detail.roleResPaths().get(1).dsId());
        assertEquals(List.of("sales", "orders"), detail.roleResPaths().get(1).path());

        DmAuthRoleDO otherTenant = role(11L, "pri-other", "other", false, List.of(DM_QUERY_CONSOLE), List.of());
        when(this.roleService.fetchRoleById(11L)).thenReturn(otherTenant);
        assertOpenApiError(NOT_FOUND, () -> this.service.getRole(CALLER, 11L));
    }

    @Test
    public void listRoleAuthLabelsReturnsSortedAuthDefinitions() {
        setupCaller(2L, "DBA", true, List.of(RDP_ROLE_READ));

        List<OpenApiRoleAuthLabel> labels = this.service.listRoleAuthLabels(CALLER);
        assertEquals(6, labels.size());
        assertEquals(DM_AI_ENGINE_MANAGE, labels.get(0).key());
        OpenApiRoleAuthLabel dsManage = labels.stream().filter(l -> RDP_DS_MANAGE.equals(l.key())).findFirst().orElseThrow();
        assertEquals("CAT_RDP_DS", dsManage.category());
        assertEquals(List.of(RDP_DS_READ), dsManage.include());
    }

    @Test
    public void createRoleValidatesLabelsResPathsLocksPrimaryAndAudits() {
        setupCaller(2L, "DBA", true, List.of(RDP_ROLE_READ, RDP_ROLE_MANAGE, DM_QUERY_CONSOLE, RDP_DS_READ, RDP_DS_MANAGE));

        DmSysEnvDO env = new DmSysEnvDO();
        env.setId(3L);
        when(this.envService.queryByUserAndId(PUID, UID, 3L)).thenReturn(env);

        DmDsDO ds = new DmDsDO();
        ds.setId(42L);
        ds.setUid(PUID);
        ds.setLifeCycleState(LifeCycleState.CREATED);
        when(this.dsMapper.selectById(42L)).thenReturn(ds);

        when(this.roleMapper.queryByRoleName(PUID, "analyst")).thenReturn(List.of());
        when(this.roleService.createRole(eq(PUID), any(CreateRoleFO.class))).thenReturn(new AddRoleMO(true, 100L));
        when(this.roleService.fetchRoleById(100L)).thenReturn(role(100L,
            PUID,
            "analyst",
            false,
            RdpConvertUtils.buildStoredRoleAuthLabels(List.of(RDP_DS_MANAGE, RDP_DS_READ), List.of(RDP_DS_MANAGE)),
            List.of(resPathEnv(3L), resPathDs(42L, List.of("sales")))));

        Supplier<OpenApiRole> write = this.service.prepareCreateRole(CALLER,
            "analyst",
            List.of(RDP_DS_MANAGE),
            List.of(new OpenApiRoleResPath(false, 3L, null, null), new OpenApiRoleResPath(false, null, 42L, List.of("sales"))));
        OpenApiRole created = write.get();

        assertEquals(100L, created.roleId());
        assertEquals("analyst", created.roleName());
        assertFalse(created.innerTag());
        assertEquals(List.of(RDP_DS_MANAGE, RDP_DS_READ), created.authLabelList());
        assertEquals(2, created.roleResPaths().size());

        verify(this.userMapper).lockByUid(PUID);
        verify(this.auditService)
            .logAndAddOperationAudit(eq(PUID), eq(UID), eq("/api/open/v1/role/test"), eq("127.0.0.1"), eq(100L), isNull(), eq(SecurityLevel.HIGH), eq(AuditType.CREATE_ROLE), eq(ResourceType.ROLE));
    }

    @Test
    public void createRoleRejectsPrivilegeEscalationInvalidLabelsAndBadResPaths() {
        setupCaller(2L, "DBA", true, List.of(RDP_ROLE_READ, RDP_ROLE_MANAGE, DM_QUERY_CONSOLE));

        // Privilege escalation: DBA lacks DM_AI_ENGINE_MANAGE
        assertOpenApiError(FORBIDDEN, () -> this.service.prepareCreateRole(CALLER, "escalated", List.of(DM_AI_ENGINE_MANAGE), List.of()));

        // Invalid / data-auth label rejected
        assertOpenApiError(INVALID_ARGUMENT, () -> this.service.prepareCreateRole(CALLER, "bad-label", List.of("DM_DAUTH_QUERY"), List.of()));
        assertOpenApiError(INVALID_ARGUMENT, () -> this.service.prepareCreateRole(CALLER, "empty-labels", List.of(), List.of()));

        // Invalid roleResPaths combinations
        assertOpenApiError(INVALID_ARGUMENT, () -> this.service.prepareCreateRole(CALLER, "bad-path-1", List.of(DM_QUERY_CONSOLE), List.of(new OpenApiRoleResPath(true, 1L, null, null))));
        assertOpenApiError(INVALID_ARGUMENT,
            () -> this.service.prepareCreateRole(CALLER,
                "bad-path-2",
                List.of(DM_QUERY_CONSOLE),
                List.of(new OpenApiRoleResPath(true, null, null, null), new OpenApiRoleResPath(false, 1L, null, null))));
        assertOpenApiError(INVALID_ARGUMENT, () -> this.service.prepareCreateRole(CALLER, "bad-path-3", List.of(DM_QUERY_CONSOLE), List.of(new OpenApiRoleResPath(false, null, null, null))));

        // Cross-tenant or deleted datasource fails on execution with NOT_FOUND
        DmDsDO deletedDs = new DmDsDO();
        deletedDs.setId(99L);
        deletedDs.setUid(PUID);
        deletedDs.setLifeCycleState(LifeCycleState.DELETED);
        when(this.dsMapper.selectById(99L)).thenReturn(deletedDs);
        Supplier<OpenApiRole> write = this.service
            .prepareCreateRole(CALLER, "deleted-ds", List.of(DM_QUERY_CONSOLE), List.of(new OpenApiRoleResPath(false, null, 99L, List.of())));
        assertOpenApiError(NOT_FOUND, write::get);

        // Reserved built-in name conflicts
        Supplier<OpenApiRole> reservedWrite = this.service.prepareCreateRole(CALLER, "Manager", List.of(DM_QUERY_CONSOLE), List.of());
        assertOpenApiError(STATE_CONFLICT, reservedWrite::get);
    }

    @Test
    public void updateRoleSupportsPartialUpdateAndPreservesUnmodifiedFields() {
        setupCaller(2L, "DBA", true, List.of(RDP_ROLE_READ, RDP_ROLE_MANAGE, DM_QUERY_CONSOLE, RDP_DS_READ, RDP_DS_MANAGE));

        List<String> storedLabels = RdpConvertUtils.buildStoredRoleAuthLabels(List.of(DM_QUERY_CONSOLE), List.of(DM_QUERY_CONSOLE));
        List<RsRoleResPathObj> existingPaths = List.of(resPathDs(42L, List.of("sales")));
        DmAuthRoleDO target = role(10L, PUID, "analyst", false, storedLabels, existingPaths);

        when(this.roleService.fetchRoleById(10L)).thenReturn(target);
        when(this.roleMapper.lockById(10L)).thenReturn(target);
        when(this.roleMapper.queryByRoleName(PUID, "analyst_v2")).thenReturn(List.of());
        when(this.roleMapper.updateRole(eq(10L), anyString(), anyString(), anyString())).thenReturn(1);

        // Update only roleName: existing authLabelList (including selected meta) and roleResPaths must be preserved.
        Runnable updateNameOnly = this.service.prepareUpdateRole(CALLER, 10L, "analyst_v2", null, null);
        updateNameOnly.run();

        ArgumentCaptor<String> labelsCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> resPathsCaptor = ArgumentCaptor.forClass(String.class);
        verify(this.userMapper).lockByUid(PUID);
        verify(this.roleMapper).updateRole(eq(10L), eq("analyst_v2"), labelsCaptor.capture(), resPathsCaptor.capture());
        assertEquals(JsonUtils.toJson(storedLabels), labelsCaptor.getValue());
        assertEquals(JsonUtils.toJson(existingPaths), resPathsCaptor.getValue());

        // Explicit empty roleResPaths clears the resource scope to [].
        Runnable clearResPaths = this.service.prepareUpdateRole(CALLER, 10L, null, null, List.of());
        clearResPaths.run();
        verify(this.roleMapper).updateRole(eq(10L), eq("analyst"), eq(JsonUtils.toJson(storedLabels)), eq("[]"));
    }

    @Test
    public void updateRoleBlocksSelfBuiltInAndHigherPrivilegedRoles() {
        setupCaller(2L, "custom_mgr", false, List.of(RDP_ROLE_READ, RDP_ROLE_MANAGE, DM_QUERY_CONSOLE));

        // Cannot modify own role
        assertOpenApiError(FORBIDDEN, () -> this.service.prepareUpdateRole(CALLER, 2L, "renamed", null, null));

        // Cannot modify built-in role
        DmAuthRoleDO builtIn = role(1L, PUID, "DBA", true, List.of(DM_QUERY_CONSOLE), List.of());
        when(this.roleService.fetchRoleById(1L)).thenReturn(builtIn);
        assertOpenApiError(FORBIDDEN, () -> this.service.prepareUpdateRole(CALLER, 1L, "renamed", null, null));

        // Cannot modify custom role holding permissions beyond caller's own permissions
        DmAuthRoleDO higher = role(20L, PUID, "ai_admin", false, List.of(DM_QUERY_CONSOLE, DM_AI_ENGINE_MANAGE), List.of());
        when(this.roleService.fetchRoleById(20L)).thenReturn(higher);
        assertOpenApiError(FORBIDDEN, () -> this.service.prepareUpdateRole(CALLER, 20L, "renamed", null, null));

        // Duplicate name on rename returns STATE_CONFLICT
        DmAuthRoleDO editable = role(21L, PUID, "team_a", false, List.of(DM_QUERY_CONSOLE), List.of());
        DmAuthRoleDO other = role(22L, PUID, "team_b", false, List.of(DM_QUERY_CONSOLE), List.of());
        when(this.roleService.fetchRoleById(21L)).thenReturn(editable);
        when(this.roleMapper.lockById(21L)).thenReturn(editable);
        when(this.roleMapper.queryByRoleName(PUID, "team_b")).thenReturn(List.of(other));
        Runnable renameConflict = this.service.prepareUpdateRole(CALLER, 21L, "team_b", null, null);
        assertOpenApiError(STATE_CONFLICT, renameConflict::run);
    }

    @Test
    public void deleteRoleSupportsIdempotentRetryAfterHardDeleteAndBlocksAssignedRoles() {
        setupCaller(2L, "DBA", true, List.of(RDP_ROLE_READ, RDP_ROLE_MANAGE, DM_QUERY_CONSOLE));

        // Missing role during authorize must NOT throw NOT_FOUND so idempotency replay can succeed after hard delete.
        when(this.roleService.fetchRoleById(77L)).thenReturn(null);
        Runnable retryOrMissing = this.service.prepareDeleteRole(CALLER, 77L);
        assertNotNull(retryOrMissing);
        when(this.roleMapper.lockById(77L)).thenReturn(null);
        assertOpenApiError(NOT_FOUND, retryOrMissing::run);

        // Role assigned to a subaccount returns STATE_CONFLICT
        DmAuthRoleDO inUse = role(30L, PUID, "in_use", false, List.of(DM_QUERY_CONSOLE), List.of());
        when(this.roleService.fetchRoleById(30L)).thenReturn(inUse);
        when(this.roleMapper.lockById(30L)).thenReturn(inUse);
        when(this.userMapper.listByRoleId(30L)).thenReturn(List.of(new DmAuthUserDO()));
        Runnable deleteInUse = this.service.prepareDeleteRole(CALLER, 30L);
        assertOpenApiError(STATE_CONFLICT, deleteInUse::run);

        // Unused custom role deletes and records audit with old role name
        DmAuthRoleDO unused = role(31L, PUID, "to_delete", false, List.of(DM_QUERY_CONSOLE), List.of());
        when(this.roleService.fetchRoleById(31L)).thenReturn(unused);
        when(this.roleMapper.lockById(31L)).thenReturn(unused);
        when(this.userMapper.listByRoleId(31L)).thenReturn(List.of());
        when(this.roleMapper.deleteById(31L)).thenReturn(1);

        Runnable deleteUnused = this.service.prepareDeleteRole(CALLER, 31L);
        deleteUnused.run();

        verify(this.roleMapper).deleteById(31L);
        verify(this.auditService)
            .logAndAddOperationAudit(eq(PUID), eq(UID), eq("/api/open/v1/role/test"), eq("127.0.0.1"), eq(31L), isNull(), eq(SecurityLevel.HIGH), eq(AuditType.DELETE_ROLE), eq(ResourceType.ROLE), eq("to_delete"));
    }

    @Test
    public void rejectsDisabledOrUnauthorizedCaller() {
        DmAuthUserDO disabled = new DmAuthUserDO();
        disabled.setUid(UID);
        disabled.setDisable(true);
        disabled.setRoleId(2L);
        when(this.userService.getUserByUid(UID)).thenReturn(disabled);

        assertOpenApiError(FORBIDDEN, () -> this.service.listRoles(CALLER, null, null));

        setupCaller(3L, "dev", false, List.of(DM_QUERY_CONSOLE));
        assertOpenApiError(FORBIDDEN, () -> this.service.listRoles(CALLER, null, null));
        assertOpenApiError(FORBIDDEN, () -> this.service.prepareCreateRole(CALLER, "x", List.of(DM_QUERY_CONSOLE), List.of()));
    }

    private void setupCaller(long roleId, String roleName, boolean innerTag, List<String> labels) {
        DmAuthUserDO callerUser = new DmAuthUserDO();
        callerUser.setUid(UID);
        callerUser.setDisable(false);
        callerUser.setRoleId(roleId);
        when(this.userService.getUserByUid(UID)).thenReturn(callerUser);
        DmAuthRoleDO callerRole = role(roleId, PUID, roleName, innerTag, labels, List.of());
        when(this.roleService.fetchRoleById(roleId)).thenReturn(callerRole);
    }

    private static DmAuthRoleDO role(long id, String ownerUid, String name, boolean innerTag, List<String> labels, List<RsRoleResPathObj> resPaths) {
        DmAuthRoleDO role = new DmAuthRoleDO();
        role.setId(id);
        role.setOwnerUid(ownerUid);
        role.setRoleName(name);
        role.setAliasName(name);
        role.setInnerTag(innerTag);
        role.setRoleAuthLabels(new ArrayList<>(labels));
        role.setRoleResPaths(new ArrayList<>(resPaths));
        return role;
    }

    private static AuthInfo authInfo(String key, String category, List<String> include, boolean mustSelectAndReadOnly) {
        AuthInfo info = new AuthInfo();
        info.setKey(key);
        info.setCategory(category);
        info.setAuthType(AuthInfoType.Auth);
        info.setUsedOfRole(true);
        info.setInclude(include);
        info.setMustSelectAndReadOnly(mustSelectAndReadOnly);
        return info;
    }

    private static RsRoleResPathObj resPathEnv(long envId) {
        RsRoleResPathObj obj = new RsRoleResPathObj();
        obj.setEnvId(envId);
        return obj;
    }

    private static RsRoleResPathObj resPathDs(long dsId, List<String> path) {
        RsRoleResPathObj obj = new RsRoleResPathObj();
        obj.setDsId(dsId);
        obj.setPath(new ArrayList<>(path));
        return obj;
    }

    private static void assertOpenApiError(OpenApiErrorCode expected, Runnable action) {
        try {
            action.run();
            fail("Expected OpenApiException(" + expected + ")");
        } catch (OpenApiException e) {
            assertEquals(expected, e.getCode());
        }
    }
}
