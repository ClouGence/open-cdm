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
import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.RDP_ROLE_MANAGE;
import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.RDP_ROLE_READ;

import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.clougence.clouddm.console.web.component.auth.DmAuthLabelService;
import com.clougence.clouddm.console.web.model.fo.role.CreateRoleFO;
import com.clougence.clouddm.console.web.service.auth.RdpRoleService;
import com.clougence.clouddm.console.web.service.auth.RdpUserService;
import com.clougence.clouddm.console.web.util.RdpConvertUtils;
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.access.DataSourceDal;
import com.clougence.clouddm.platform.dal.model.LifeCycleState;
import com.clougence.clouddm.platform.dal.model.ResourceType;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthRoleDO;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.auth.RsRoleResPathObj;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.monitor.AuditType;
import com.clougence.clouddm.platform.dal.model.monitor.SecurityLevel;
import com.clougence.clouddm.sdk.openapi.OpenApiCaller;
import com.clougence.clouddm.sdk.openapi.OpenApiException;
import com.clougence.clouddm.sdk.openapi.role.OpenApiRole;
import com.clougence.clouddm.sdk.openapi.role.OpenApiRoleAuthLabel;
import com.clougence.clouddm.sdk.openapi.role.OpenApiRoleResPath;
import com.clougence.clouddm.sdk.openapi.role.OpenApiRoleService;
import com.clougence.clouddm.sdk.security.auth.AuthInfo;
import com.clougence.clouddm.sdk.security.auth.AuthInfoType;
import com.clougence.rdp.service.RdpDsEnvService;
import com.clougence.rdp.service.RdpOpAuditService;
import com.clougence.rdp.service.model.AddRoleMO;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.JsonUtils;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;

@Service
public class ConsoleOpenApiRoleService implements OpenApiRoleService {

    private static final int   MAX_ROLE_NAME_LENGTH = 127;

    @Resource
    private AuthDal            authDal;
    @Resource
    private DataSourceDal      dataSourceDal;
    @Resource
    private RdpUserService     userService;
    @Resource
    private RdpRoleService     roleService;
    @Resource
    private DmAuthLabelService authLabelService;
    @Resource
    private RdpDsEnvService    envService;
    @Resource
    private RdpOpAuditService  auditService;

    @Override
    public List<OpenApiRole> listRoles(OpenApiCaller caller, String roleNamePrefix, Boolean innerTag) {
        this.requireRole(caller, RDP_ROLE_READ);
        Set<String> validKeys = this.currentRoleAuthLabelKeys();
        return this.roleService.listRoleByUID(caller.puid())
            .stream()
            .filter(role -> StringUtils.isBlank(roleNamePrefix) || startsWith(role.getRoleName(), roleNamePrefix))
            .filter(role -> innerTag == null || innerTag.booleanValue() == role.isInnerTag())
            .sorted(Comparator.comparing(DmAuthRoleDO::getId))
            .map(role -> toSummary(role, validKeys))
            .toList();
    }

    @Override
    public OpenApiRole getRole(OpenApiCaller caller, long roleId) {
        this.requireRole(caller, RDP_ROLE_READ);
        if (roleId <= 0) {
            throw new OpenApiException(INVALID_ARGUMENT);
        }

        DmAuthRoleDO role = this.roleService.fetchRoleById(roleId);
        if (role == null || !caller.puid().equals(role.getOwnerUid())) {
            throw new OpenApiException(NOT_FOUND);
        }
        return toDetail(role, this.currentRoleAuthLabelKeys());
    }

    @Override
    public List<OpenApiRoleAuthLabel> listRoleAuthLabels(OpenApiCaller caller) {
        this.requireRole(caller, RDP_ROLE_READ);
        return this.authLabelService.getRoleAuthLabel()
            .stream()
            .filter(info -> info.getAuthType() == AuthInfoType.Auth)
            .sorted(Comparator.comparing(AuthInfo::getKey))
            .map(this::toRoleAuthLabel)
            .toList();
    }

    private OpenApiRoleAuthLabel toRoleAuthLabel(AuthInfo info) {
        List<String> included = info.getInclude() == null ? List.of() : info.getInclude().stream().filter(StringUtils::isNotBlank).sorted().toList();
        return new OpenApiRoleAuthLabel(info.getKey(), info.getCategory(), included, info.isMustSelectAndReadOnly());
    }

    @Override
    public Supplier<OpenApiRole> prepareCreateRole(OpenApiCaller caller, String roleName, List<String> authLabelList, List<OpenApiRoleResPath> roleResPaths) {
        DmAuthRoleDO operator = this.requireRole(caller, RDP_ROLE_MANAGE);
        validateRoleName(roleName);
        ValidatedLabels labels = this.validateAndNormalizeLabels(operator, authLabelList);
        List<RsRoleResPathObj> convertedResPaths = convertAndValidateResPaths(roleResPaths);

        return () -> {
            // Serialize role-name uniqueness checks per primary account using the same primary lock as account writes.
            this.authDal.userMapper().lockByUid(caller.puid());
            this.requireUniqueRoleName(caller.puid(), roleName, null);
            this.requireResPathBindings(caller, convertedResPaths);

            CreateRoleFO form = new CreateRoleFO();
            form.setRoleName(roleName);
            form.setAuthLabelList(labels.selected());
            form.setRoleResPaths(convertedResPaths);
            AddRoleMO result = this.roleService.createRole(caller.puid(), form);
            if (!result.isSuccess() || result.getRoleUid() == null) {
                throw new OpenApiException(STATE_CONFLICT);
            }
            DmAuthRoleDO created = this.roleService.fetchRoleById(result.getRoleUid());
            if (created == null) {
                throw new OpenApiException(STATE_CONFLICT);
            }
            this.audit(caller, created.getId(), AuditType.CREATE_ROLE, null);
            return toDetail(created, this.currentRoleAuthLabelKeys());
        };
    }

    @Override
    public Runnable prepareUpdateRole(OpenApiCaller caller, long roleId, String roleName, List<String> authLabelList, List<OpenApiRoleResPath> roleResPaths) {
        DmAuthRoleDO operator = this.requireRole(caller, RDP_ROLE_MANAGE);
        if (roleId <= 0 || (roleName == null && authLabelList == null && roleResPaths == null)) {
            throw new OpenApiException(INVALID_ARGUMENT);
        }
        if (roleName != null) {
            validateRoleName(roleName);
        }

        ValidatedLabels labels = authLabelList == null ? null : this.validateAndNormalizeLabels(operator, authLabelList);
        List<RsRoleResPathObj> convertedResPaths = roleResPaths == null ? null : convertAndValidateResPaths(roleResPaths);

        if (Objects.equals(operator.getId(), roleId)) {
            throw new OpenApiException(FORBIDDEN);
        }
        DmAuthRoleDO existing = this.roleService.fetchRoleById(roleId);
        if (existing != null) {
            if (!caller.puid().equals(existing.getOwnerUid())) {
                throw new OpenApiException(NOT_FOUND);
            }
            if (!canManageExistingRole(operator, existing)) {
                throw new OpenApiException(FORBIDDEN);
            }
        }

        return () -> {
            if (roleName != null) {
                this.authDal.userMapper().lockByUid(caller.puid());
            }
            DmAuthRoleDO target = this.authDal.roleMapper().lockById(roleId);
            if (target == null || !caller.puid().equals(target.getOwnerUid())) {
                throw new OpenApiException(NOT_FOUND);
            }
            if (!canManageExistingRole(operator, target)) {
                throw new OpenApiException(FORBIDDEN);
            }

            String finalRoleName = roleName != null ? roleName : target.getRoleName();
            if (roleName != null && !roleName.equals(target.getRoleName())) {
                this.requireUniqueRoleName(caller.puid(), finalRoleName, target.getId());
            }

            if (convertedResPaths != null) {
                this.requireResPathBindings(caller, convertedResPaths);
            }

            String finalLabelsJson = this.resolveUpdatedLabelsJson(target, labels);
            List<RsRoleResPathObj> finalResPaths = convertedResPaths != null ? convertedResPaths : (target.getRoleResPaths() == null ? List.of() : target.getRoleResPaths());

            int updated = this.authDal.roleMapper().updateRole(target.getId(), finalRoleName, finalLabelsJson, JsonUtils.toJson(finalResPaths));
            if (updated == 0) {
                throw new OpenApiException(STATE_CONFLICT);
            }
            this.audit(caller, target.getId(), AuditType.UPDATE_ROLE, null);
        };
    }

    @Override
    public Runnable prepareDeleteRole(OpenApiCaller caller, long roleId) {
        DmAuthRoleDO operator = this.requireRole(caller, RDP_ROLE_MANAGE);
        if (roleId <= 0) {
            throw new OpenApiException(INVALID_ARGUMENT);
        }
        if (Objects.equals(operator.getId(), roleId)) {
            throw new OpenApiException(FORBIDDEN);
        }

        // Only deny during authorize when the row is still present; a missing row may be an idempotent retry after hard delete.
        DmAuthRoleDO existing = this.roleService.fetchRoleById(roleId);
        if (existing != null) {
            if (!caller.puid().equals(existing.getOwnerUid())) {
                throw new OpenApiException(NOT_FOUND);
            }
            if (!canManageExistingRole(operator, existing)) {
                throw new OpenApiException(FORBIDDEN);
            }
        }

        return () -> {
            DmAuthRoleDO target = this.authDal.roleMapper().lockById(roleId);
            if (target == null || !caller.puid().equals(target.getOwnerUid())) {
                throw new OpenApiException(NOT_FOUND);
            }
            if (!canManageExistingRole(operator, target)) {
                throw new OpenApiException(FORBIDDEN);
            }

            List<DmAuthUserDO> users = this.authDal.userMapper().listByRoleId(roleId);
            if (users != null && !users.isEmpty()) {
                throw new OpenApiException(STATE_CONFLICT);
            }

            int deleted = this.authDal.roleMapper().deleteById(roleId);
            if (deleted == 0) {
                throw new OpenApiException(STATE_CONFLICT);
            }
            this.audit(caller, target.getId(), AuditType.DELETE_ROLE, target.getRoleName());
        };
    }

    private DmAuthRoleDO requireRole(OpenApiCaller caller, String label) {
        DmAuthUserDO user = this.userService.getUserByUid(caller.uid());
        if (user == null || user.isDisable()) {
            throw new OpenApiException(FORBIDDEN);
        }
        DmAuthRoleDO role = this.findRole(user);
        if (role == null || !caller.puid().equals(role.getOwnerUid()) || role.getRoleAuthLabels() == null || !role.getRoleAuthLabels().contains(label)) {
            throw new OpenApiException(FORBIDDEN);
        }
        return role;
    }

    private DmAuthRoleDO findRole(DmAuthUserDO user) {
        if (user.getRoleId() == null) {
            return null;
        }
        return this.roleService.fetchRoleById(user.getRoleId());
    }

    private Set<String> currentRoleAuthLabelKeys() {
        return this.authLabelService.getRoleAuthLabel().stream().filter(info -> info.getAuthType() == AuthInfoType.Auth).map(AuthInfo::getKey).collect(Collectors.toSet());
    }

    private ValidatedLabels validateAndNormalizeLabels(DmAuthRoleDO operatorRole, List<String> requestedLabels) {
        if (requestedLabels == null || requestedLabels.isEmpty()) {
            throw new OpenApiException(INVALID_ARGUMENT);
        }
        Set<String> validRoleAuthKeys = this.currentRoleAuthLabelKeys();
        List<String> selected = new ArrayList<>(requestedLabels.size());
        for (String label : requestedLabels) {
            if (StringUtils.isBlank(label) || !validRoleAuthKeys.contains(label)) {
                throw new OpenApiException(INVALID_ARGUMENT);
            }
            if (!selected.contains(label)) {
                selected.add(label);
            }
        }

        for (AuthInfo info : this.authLabelService.getRoleAuthLabel()) {
            if (info.getAuthType() == AuthInfoType.Auth && info.isMustSelectAndReadOnly() && !selected.contains(info.getKey())) {
                selected.add(info.getKey());
            }
        }

        List<String> normalized = this.authLabelService.normalizeRoleAuthLabels(selected);
        if (normalized.isEmpty()) {
            throw new OpenApiException(INVALID_ARGUMENT);
        }

        if (!storedEffectiveLabels(operatorRole).containsAll(normalized)) {
            throw new OpenApiException(FORBIDDEN);
        }
        return new ValidatedLabels(List.copyOf(selected), List.copyOf(normalized));
    }

    private String resolveUpdatedLabelsJson(DmAuthRoleDO target, ValidatedLabels labels) {
        if (labels == null) {
            return JsonUtils.toJson(target.getRoleAuthLabels() == null ? List.of() : target.getRoleAuthLabels());
        }

        Set<String> keepLabel = new HashSet<>(labels.normalized());
        List<String> removeLabel = this.authLabelService.getRoleAuthLabel()
            .stream()
            .filter(info -> info.getAuthType() == AuthInfoType.Auth)
            .map(AuthInfo::getKey)
            .collect(Collectors.toList());
        removeLabel.removeAll(keepLabel);

        // Preserve any labels belonging to currently unloaded plugins, matching RdpRoleServiceImpl.updateRole.
        Set<String> finalLabel = new HashSet<>(RdpConvertUtils.removeSelectedRoleAuthLabelsMeta(target.getRoleAuthLabels()));
        finalLabel.removeAll(removeLabel);
        finalLabel.removeIf(label -> {
            AuthInfo authInfo = this.authLabelService.getAuthLabel(label);
            return authInfo != null && authInfo.getAuthType() == AuthInfoType.Category;
        });
        finalLabel.addAll(keepLabel);
        return JsonUtils.toJson(RdpConvertUtils.buildStoredRoleAuthLabels(new ArrayList<>(finalLabel), labels.selected()));
    }

    private void requireUniqueRoleName(String puid, String roleName, Long excludeRoleId) {
        Set<String> innerLabels = this.roleService.getInnerRoleLabel(roleName);
        if (innerLabels != null && !innerLabels.isEmpty()) {
            throw new OpenApiException(STATE_CONFLICT);
        }
        List<DmAuthRoleDO> sameRoles = this.authDal.roleMapper().queryByRoleName(puid, roleName);
        if (sameRoles != null) {
            for (DmAuthRoleDO other : sameRoles) {
                if (excludeRoleId == null || !Objects.equals(excludeRoleId, other.getId())) {
                    throw new OpenApiException(STATE_CONFLICT);
                }
            }
        }
    }

    private void requireResPathBindings(OpenApiCaller caller, List<RsRoleResPathObj> resPaths) {
        if (CollectionUtils.isEmpty(resPaths)) {
            return;
        }
        Set<Long> envIds = new LinkedHashSet<>();
        Set<Long> dsIds = new LinkedHashSet<>();
        for (RsRoleResPathObj item : resPaths) {
            if (item.getEnvId() != null) {
                envIds.add(item.getEnvId());
            } else if (item.getDsId() != null) {
                dsIds.add(item.getDsId());
            }
        }
        for (Long envId : envIds) {
            if (this.envService.queryByUserAndId(caller.puid(), caller.uid(), envId) == null) {
                throw new OpenApiException(NOT_FOUND);
            }
        }
        for (Long dsId : dsIds) {
            DmDsDO ds = this.dataSourceDal.dsMapper().selectById(dsId);
            if (ds == null || !caller.puid().equals(ds.getUid()) || ds.getLifeCycleState() == LifeCycleState.DELETED) {
                throw new OpenApiException(NOT_FOUND);
            }
        }
    }

    private static List<RsRoleResPathObj> convertAndValidateResPaths(List<OpenApiRoleResPath> roleResPaths) {
        if (roleResPaths == null || roleResPaths.isEmpty()) {
            return List.of();
        }
        List<RsRoleResPathObj> converted = new ArrayList<>(roleResPaths.size());
        boolean hasAll = false;
        for (OpenApiRoleResPath item : roleResPaths) {
            if (item == null) {
                throw new OpenApiException(INVALID_ARGUMENT);
            }
            if (item.all()) {
                if (item.envId() != null || item.dsId() != null || (item.path() != null && !item.path().isEmpty())) {
                    throw new OpenApiException(INVALID_ARGUMENT);
                }
                hasAll = true;
                RsRoleResPathObj obj = new RsRoleResPathObj();
                obj.setAll(true);
                converted.add(obj);
            } else if (item.envId() != null) {
                if (item.envId() <= 0 || item.dsId() != null || item.path() != null) {
                    throw new OpenApiException(INVALID_ARGUMENT);
                }
                RsRoleResPathObj obj = new RsRoleResPathObj();
                obj.setEnvId(item.envId());
                converted.add(obj);
            } else if (item.dsId() != null) {
                if (item.dsId() <= 0) {
                    throw new OpenApiException(INVALID_ARGUMENT);
                }
                List<String> path = item.path() == null ? List.of() : item.path();
                for (String segment : path) {
                    if (segment == null || segment.isBlank() || segment.indexOf(0) >= 0) {
                        throw new OpenApiException(INVALID_ARGUMENT);
                    }
                }
                RsRoleResPathObj obj = new RsRoleResPathObj();
                obj.setDsId(item.dsId());
                obj.setPath(new ArrayList<>(path));
                converted.add(obj);
            } else {
                throw new OpenApiException(INVALID_ARGUMENT);
            }
        }
        if (hasAll && converted.size() > 1) {
            throw new OpenApiException(INVALID_ARGUMENT);
        }
        return converted;
    }

    private static void validateRoleName(String roleName) {
        if (roleName == null || roleName.isBlank() || roleName.indexOf(0) >= 0 || roleName.codePointCount(0, roleName.length()) > MAX_ROLE_NAME_LENGTH) {
            throw new OpenApiException(INVALID_ARGUMENT);
        }
    }

    private static boolean canManageExistingRole(DmAuthRoleDO operatorRole, DmAuthRoleDO targetRole) {
        return operatorRole != null && targetRole != null && operatorRole.getOwnerUid().equals(targetRole.getOwnerUid()) && !targetRole.isInnerTag()
               && !Objects.equals(operatorRole.getId(), targetRole.getId()) && storedEffectiveLabels(operatorRole).containsAll(storedEffectiveLabels(targetRole));
    }

    private static Set<String> storedEffectiveLabels(DmAuthRoleDO role) {
        return new HashSet<>(RdpConvertUtils.removeSelectedRoleAuthLabelsMeta(role.getRoleAuthLabels()));
    }

    private static boolean startsWith(String value, String prefix) {
        return value != null && value.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    private static OpenApiRole toSummary(DmAuthRoleDO role, Set<String> validKeys) {
        return new OpenApiRole(role.getId(), role.getRoleName(), role.isInnerTag(), visibleRoleLabels(role, validKeys), List.of());
    }

    private static OpenApiRole toDetail(DmAuthRoleDO role, Set<String> validKeys) {
        return new OpenApiRole(role.getId(), role.getRoleName(), role.isInnerTag(), visibleRoleLabels(role, validKeys), toApiResPaths(role));
    }

    private static List<String> visibleRoleLabels(DmAuthRoleDO role, Set<String> validKeys) {
        return RdpConvertUtils.removeSelectedRoleAuthLabelsMeta(role.getRoleAuthLabels()).stream().filter(validKeys::contains).distinct().sorted().toList();
    }

    private static List<OpenApiRoleResPath> toApiResPaths(DmAuthRoleDO role) {
        if (role.isInnerTag() || CollectionUtils.isEmpty(role.getRoleResPaths())) {
            return List.of();
        }
        List<OpenApiRoleResPath> result = new ArrayList<>(role.getRoleResPaths().size());
        for (RsRoleResPathObj obj : role.getRoleResPaths()) {
            if (obj == null) {
                continue;
            }
            if (obj.isAll()) {
                result.add(new OpenApiRoleResPath(true, null, null, null));
            } else if (obj.getEnvId() != null) {
                result.add(new OpenApiRoleResPath(false, obj.getEnvId(), null, null));
            } else if (obj.getDsId() != null) {
                result.add(new OpenApiRoleResPath(false, null, obj.getDsId(), obj.getPath() == null ? List.of() : obj.getPath()));
            }
        }
        return result;
    }

    private void audit(OpenApiCaller caller, long roleId, AuditType type, String oldName) {
        String requestUri = "";
        String remoteAddr = "";
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            requestUri = request.getRequestURI();
            remoteAddr = request.getRemoteAddr();
        }
        if (oldName != null) {
            this.auditService.logAndAddOperationAudit(caller.puid(), caller.uid(), requestUri, remoteAddr, roleId, null, SecurityLevel.HIGH, type, ResourceType.ROLE, oldName);
        } else {
            this.auditService.logAndAddOperationAudit(caller.puid(), caller.uid(), requestUri, remoteAddr, roleId, null, SecurityLevel.HIGH, type, ResourceType.ROLE);
        }
    }

    private record ValidatedLabels(List<String> selected, List<String> normalized) {
    }
}
