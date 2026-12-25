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
package com.clougence.clouddm.console.web.util;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.stream.Collectors;

import com.clougence.clouddm.base.metadata.ds.ConfigValType;
import com.clougence.clouddm.console.web.component.approval.model.ApprovalAnalysisStateMO;
import com.clougence.clouddm.console.web.component.approval.model.ApprovalExecutionStateMO;
import com.clougence.clouddm.console.web.component.approval.model.SqlExplainResultMO;
import com.clougence.clouddm.console.web.component.config.UserConfigKvDef;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsConfigKvDef;
import com.clougence.clouddm.console.web.constants.LoginAuthType;
import com.clougence.clouddm.console.web.constants.RdpTicketProcessActivityStatus;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nRdpMsgKeys;
import com.clougence.clouddm.console.web.model.fo.security.ModifyAuthForAppend;
import com.clougence.clouddm.console.web.model.fo.security.ModifyAuthForDelete;
import com.clougence.clouddm.console.web.model.fo.security.ModifyAuthForUpdate;
import com.clougence.clouddm.console.web.model.fo.ticket.ApplyAuth;
import com.clougence.clouddm.console.web.model.fo.ticket.RdpAddAuthTicketFO;
import com.clougence.clouddm.console.web.model.fo.ticket.RdpTicketBasicVO;
import com.clougence.clouddm.console.web.model.vo.*;
import com.clougence.clouddm.console.web.model.vo.role.RoleAuthTreeVO;
import com.clougence.clouddm.console.web.model.vo.role.RoleInfoVO;
import com.clougence.clouddm.console.web.model.vo.role.RoleVO;
import com.clougence.clouddm.console.web.model.vo.ticket.RdpTicketActivityVO;
import com.clougence.clouddm.console.web.model.vo.ticket.RdpTicketProcessVO;
import com.clougence.clouddm.platform.dal.model.approval.ApprovalProcessStatus;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalProcessActivityDO;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalProcessDO;
import com.clougence.clouddm.platform.dal.model.auth.*;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsConfigKv4DmDO;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysUserConfDO;
import com.clougence.clouddm.sdk.execute.explain.ExplainPlanSpi;
import com.clougence.clouddm.sdk.security.auth.AuthInfo;
import com.clougence.clouddm.sdk.security.auth.AuthInfoType;
import com.clougence.clouddm.sdk.security.auth.AuthKind;
import com.clougence.clouddm.sdk.service.approval.ApprovalActivity;
import com.clougence.clouddm.sdk.service.approval.ApprovalActivityStatus;
import com.clougence.clouddm.sdk.service.config.ConfigData;
import com.clougence.clouddm.sdk.service.config.RoleData;
import com.clougence.clouddm.sdk.service.config.UserData;
import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorAction;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.JsonUtils;
import com.clougence.utils.StringUtils;
import com.clougence.utils.format.DateFormatType;
import com.clougence.utils.format.WellKnowFormat;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import lombok.extern.slf4j.Slf4j;

/**
 * @author mode 2021/1/6 11:25
 */
@Slf4j
public class RdpConvertUtils {

    private static final String ROLE_SELECTED_AUTH_LABELS_PREFIX = "__clouddm_role_selected_auth_labels__:";

    public static String removeNoDescription(String insDesc) {
        if (StringUtils.isBlank(insDesc) || StringUtils.equalsIgnoreCase(insDesc, "No description")) {
            return null;
        } else {
            return insDesc;
        }
    }

    public static ListUserVO convertToListUserVO(DmAuthUserDO userDO, DmAuthUserDO primaryUser, DmAuthUserDO operator, Map<Long, DmAuthRoleDO> roleMap, boolean openApiEnabled,
                                                 boolean mcpEnabled) {
        if (userDO == null) {
            return null;
        }

        DmAuthRoleDO roleDO = roleMap.get(userDO.getRoleId());
        DmAuthRoleDO operatorRole = operator == null ? null : roleMap.get(operator.getRoleId());

        ListUserVO vo = new ListUserVO();
        vo.setUid(userDO.getUid());
        vo.setEmail(userDO.getEmail());
        vo.setPhone(userDO.getPhone());
        vo.setAccount(userDO.getAccount());
        vo.setUsername(userDO.getUsername());

        vo.setRoleId(userDO.getRoleId());
        if (roleDO != null) {
            if (roleDO.isInnerTag()) {
                vo.setInnerRole(true);
                vo.setRoleName(DmI18nUtils.getMessage(roleDO.getRoleName()));
            } else {
                vo.setRoleName(roleDO.getAliasName());
            }
        }
        boolean canManageCredentials = RdpAuthUtils.canManageSubAccountCredentials(primaryUser, operator, userDO, operatorRole, roleDO);
        vo.setShowOpenApiCredentials(canManageCredentials);
        vo.setShowMcpCredentials(canManageCredentials);
        vo.setCanManageOpenApiCredentials(openApiEnabled && canManageCredentials);
        vo.setCanManageMcpCredentials(mcpEnabled && canManageCredentials);

        vo.setBindType(userDO.getBindType());
        vo.setBindAccount(userDO.getBindAccount());
        vo.setAllowLocal(userDO.isAllowLocal());
        vo.setDisable(userDO.isDisable());
        vo.setLoginLocked(userDO.isLoginLocked());
        vo.setUseMfa(userDO.isUseMfa());

        if (userDO.getLastTryLoginTime() != null) {
            vo.setLastTryLoginTime(WellKnowFormat.WKF_DATE_TIME24.format(userDO.getLastTryLoginTime()));
        } else {
            vo.setLastTryLoginTime("--");
        }

        return vo;
    }

    public static LoginUserVO convertToLoginUserVO(DmAuthUserDO userDO, DmAuthUserDO primaryUserDO) {
        if (userDO == null) {
            return null;
        }

        LoginUserVO vo = new LoginUserVO();

        if (primaryUserDO != null) {
            vo.setPuid(primaryUserDO.getUid());
            vo.setPUsername(primaryUserDO.getUsername());
            vo.setPEmail(primaryUserDO.getEmail());
        }

        vo.setUid(userDO.getUid());
        vo.setEmail(userDO.getEmail());
        vo.setUsername(userDO.getUsername());
        vo.setAccount(userDO.getAccount());
        vo.setPhone(userDO.getPhone());
        if (userDO.getAccountType() == AccountType.PRIMARY_ACCOUNT) {
            vo.setLoginAccount(userDO.getUsername());
        } else {
            vo.setLoginAccount(userDO.getAccount());
        }
        vo.setAccountType(userDO.getAccountType());
        vo.setBindType(userDO.getBindType());
        vo.setBindAccount(userDO.getBindAccount());
        vo.setMaintainer(userDO.isMaintainer());
        vo.setUseMfa(userDO.isUseMfa());

        return vo;
    }

    public static RoleVO convertToRoleVO(DmAuthRoleDO info, List<String> currentAllAuth) {
        RoleVO vo = new RoleVO();

        vo.setRoleId(info.getId());
        vo.setRoleName(info.getRoleName());
        if (info.isInnerTag()) {
            vo.setAliasName(DmI18nUtils.getMessage(info.getRoleName()));
        } else {
            vo.setAliasName(info.getAliasName());
        }
        vo.setInnerTag(info.isInnerTag());
        List<String> roleLabels = removeSelectedRoleAuthLabelsMeta(info.getRoleAuthLabels());
        roleLabels.retainAll(currentAllAuth);
        vo.setRoleLabels(roleLabels);
        vo.setSelectedRoleLabels(extractSelectedRoleAuthLabels(info.getRoleAuthLabels(), currentAllAuth));
        return vo;
    }

    /**
     * Used when a single role is opened: adds the resource scope on top of the list data.
     * The resource scope can be long and the role list does not need it, so the list API does not return it; only this converter does.
     */
    public static RoleVO convertToRoleDetailVO(DmAuthRoleDO info, List<String> currentAllAuth) {
        RoleVO vo = convertToRoleVO(info, currentAllAuth);

        // Built-in roles and roles that existed before the upgrade have no resource scope; return an empty list for all of them
        List<RsRoleResPathObj> roleResPaths = info.getRoleResPaths();
        if (roleResPaths == null) {
            roleResPaths = new ArrayList<>();
        }
        vo.setRoleResPaths(roleResPaths);
        return vo;
    }

    public static boolean isSelectedRoleAuthLabelsMeta(String label) {
        return label != null && label.startsWith(ROLE_SELECTED_AUTH_LABELS_PREFIX);
    }

    public static List<String> removeSelectedRoleAuthLabelsMeta(List<String> labels) {
        if (labels == null) {
            return new ArrayList<>();
        }
        return labels.stream().filter(label -> !isSelectedRoleAuthLabelsMeta(label)).collect(Collectors.toList());
    }

    public static List<String> buildStoredRoleAuthLabels(List<String> effectiveLabels, List<String> selectedLabels) {
        Set<String> storedLabels = new TreeSet<>(removeSelectedRoleAuthLabelsMeta(effectiveLabels));
        List<String> selectedAuthLabels = removeSelectedRoleAuthLabelsMeta(selectedLabels).stream().filter(StringUtils::isNotBlank).distinct().collect(Collectors.toList());
        storedLabels.add(ROLE_SELECTED_AUTH_LABELS_PREFIX + JsonUtils.toJson(selectedAuthLabels));
        return new ArrayList<>(storedLabels);
    }

    public static List<String> extractSelectedRoleAuthLabels(List<String> storedLabels, List<String> currentAllAuth) {
        if (storedLabels == null) {
            return null;
        }
        for (String label : storedLabels) {
            if (!isSelectedRoleAuthLabelsMeta(label)) {
                continue;
            }
            try {
                String json = label.substring(ROLE_SELECTED_AUTH_LABELS_PREFIX.length());
                List<String> selectedLabels = JsonUtils.toList(json, new TypeReference<List<String>>() {});
                if (selectedLabels == null) {
                    return new ArrayList<>();
                }
                selectedLabels = new ArrayList<>(selectedLabels);
                selectedLabels.retainAll(currentAllAuth);
                return selectedLabels;
            } catch (Exception e) {
                log.warn("parse selected role auth labels failed, label={}", label, e);
                return null;
            }
        }
        return null;
    }

    public static RoleInfoVO convertToRoleInfoVO(DmAuthRoleDO info) {
        RoleInfoVO vo = new RoleInfoVO();
        vo.setRoleId(info.getId());
        vo.setRoleName(info.getRoleName());
        vo.setInnerTag(info.isInnerTag());
        if (info.isInnerTag()) {
            vo.setAliasName(DmI18nUtils.getMessage(info.getRoleName()));
        } else {
            vo.setAliasName(info.getAliasName());
        }
        return vo;
    }

    public static ResAuthVO convertToResAuthVO(DmAuthResDO dsAuthDO) {
        ResAuthVO vo = new ResAuthVO();

        vo.setId(dsAuthDO.getId());
        vo.setResId(dsAuthDO.getResId());
        vo.setResInstId(dsAuthDO.getResInstId());
        vo.setResDesc(dsAuthDO.getResDesc());
        vo.setLevel(dsAuthDO.getResPath());
        vo.setDsAuthKinds(dsAuthDO.getAuthLabels());
        vo.setStartTimeMs(dsAuthDO.getStartTime() == null ? null : dsAuthDO.getStartTime().getTime());
        vo.setEndTimeMs(dsAuthDO.getEndTime() == null ? null : dsAuthDO.getEndTime().getTime());
        return vo;
    }

    public static List<RoleAuthTreeVO> convertToCtrlAuthTree(List<AuthInfo> categoryList, List<AuthInfo> ctrlAuths) {
        List<AuthInfo> merge = new ArrayList<>();
        merge.addAll(categoryList);
        merge.addAll(ctrlAuths);

        List<AuthInfo> collect = merge.stream().sorted(Comparator.comparingInt(AuthInfo::getOrder)).collect(Collectors.toList());

        Map<String, RoleAuthTreeVO> treeMap = new LinkedHashMap<>();
        for (AuthInfo info : collect) {
            String infoKey = info.getKey();
            treeMap.put(infoKey, convertToRoleAuthTreeVO(info));
        }

        List<RoleAuthTreeVO> rootList = new ArrayList<>();
        for (AuthInfo info : collect) {
            String infoKey = info.getKey();
            RoleAuthTreeVO infoTreeNode = treeMap.get(infoKey);

            String parentKey = infoTreeNode.getParent();
            boolean hasParent = StringUtils.isNotBlank(parentKey) && treeMap.containsKey(parentKey);

            if (hasParent) {
                treeMap.get(parentKey).getChildren().add(infoTreeNode);
            } else {
                rootList.add(infoTreeNode);
            }
        }

        return filterEmptyCategory(rootList);
    }

    public static List<RoleAuthTreeVO> convertToResourceAuthTree(List<AuthInfo> categoryList, List<AuthInfo> resAuths) {
        List<AuthInfo> merge = new ArrayList<>();
        merge.addAll(categoryList);
        merge.addAll(resAuths);

        List<AuthInfo> collect = merge.stream().sorted(Comparator.comparingInt(AuthInfo::getOrder)).collect(Collectors.toList());

        Map<String, RoleAuthTreeVO> treeMap = new LinkedHashMap<>();
        for (AuthInfo info : collect) {
            String infoKey = info.getKey();
            treeMap.put(infoKey, convertToRoleAuthTreeVO(info));
        }

        List<RoleAuthTreeVO> rootList = new ArrayList<>();
        for (AuthInfo info : collect) {
            String infoKey = info.getKey();
            RoleAuthTreeVO infoTreeNode = treeMap.get(infoKey);

            String parentKey = infoTreeNode.getParent();
            boolean hasParent = StringUtils.isNotBlank(parentKey) && treeMap.containsKey(parentKey);

            if (hasParent) {
                treeMap.get(parentKey).getChildren().add(infoTreeNode);
            } else {
                rootList.add(infoTreeNode);
            }
        }

        return filterEmptyCategory(rootList);
    }

    private static List<RoleAuthTreeVO> filterEmptyCategory(List<RoleAuthTreeVO> list) {
        List<RoleAuthTreeVO> result = new ArrayList<>();
        for (RoleAuthTreeVO treeVO : list) {
            if (treeVO.isCategory()) {
                List<RoleAuthTreeVO> children = filterEmptyCategory(treeVO.getChildren());
                if (!children.isEmpty()) {
                    treeVO.setChildren(children);
                    result.add(treeVO);
                }
            } else {
                result.add(treeVO);
            }
        }
        return result;
    }

    private static RoleAuthTreeVO convertToRoleAuthTreeVO(AuthInfo info) {
        RoleAuthTreeVO vo = new RoleAuthTreeVO();

        vo.setKey(info.getKey());
        vo.setParent(info.getAuthType() == AuthInfoType.Category ? info.getParent() : info.getCategory());
        vo.setCategory(info.getAuthType() == AuthInfoType.Category);
        vo.setI18nName(DmI18nUtils.getMessage(info.getKeyI18n()));
        vo.setMustSelectAndReadOnly(info.isMustSelectAndReadOnly());
        vo.setInclude(info.getInclude() == null ? new ArrayList<>() : new ArrayList<>(info.getInclude()));
        return vo;
    }

    public static RdpDsKvConfigVO convertToDsKvConfigVO(DsConfigKvDef config) {
        return convertToDsKvConfigVO(config, null);
    }

    public static RdpUserConfigVO convertToUserConfigVO(UserConfigKvDef config) {
        return convertToUserConfigVO(config, null);
    }

    public static RdpUserConfigVO convertToUserConfigVO(UserConfigKvDef config, DmSysUserConfDO configValue) {
        RdpUserConfigVO vo = new RdpUserConfigVO();
        String value = configValue == null ? config.getConfigValue() : configValue.getConfigValue();
        if (config.isSecret()) {
            vo.setSecret(true);
            vo.setSecretConfigured(configValue != null && StringUtils.isNotBlank(value));
            vo.setDefaultValue("");
        } else {
            vo.setConfigValue(value);
            vo.setDefaultValue(config.getDefaultValue());
        }

        vo.setDescription(DmI18nUtils.getMessage(config.getDescKey()));
        vo.setConfigName(config.getConfigName());
        vo.setUserConfigTagType(config.getUserConfigTagType());
        if (config.getUserConfigTagType() != null) {
            vo.setI18nOfTagType(DmI18nUtils.getMessage("USER_CONFIG_TAG_" + config.getUserConfigTagType().name()));
        }

        vo.setConfBelong(config.getConfBelong().getCloudAliasName());
        vo.setUid(config.getUid());
        vo.setReadOnly(config.isReadOnly());
        vo.setValueRange(config.getValueRange());
        vo.setConfValType(config.getConfValType() == null ? ConfigValType.TEXT : config.getConfValType());
        return vo;
    }

    public static RdpUserConfigVO convertToUserConfigVO(DmSysUserConfDO config) {
        RdpUserConfigVO vo = new RdpUserConfigVO();
        vo.setConfigValue(config.getConfigValue());
        vo.setConfigName(config.getConfigName());
        vo.setUid(config.getUid());
        return vo;
    }

    public static RdpDsKvConfigVO convertToDsKvConfigVO(DsConfigKvDef config, DmDsConfigKv4DmDO configValue) {
        RdpDsKvConfigVO vo = new RdpDsKvConfigVO();

        if (configValue == null) {
            vo.setConfigValue(config.getConfigValue());
        } else {
            vo.setId(configValue.getId());
            vo.setConfigValue(configValue.getConfigValue());
        }
        if (config.isSecret()) {
            vo.setConfigValue(null);
        }

        vo.setSecret(config.isSecret());
        vo.setLazy(config.isLazy());
        vo.setReadOnly(config.isReadOnly());
        vo.setDescription(DmI18nUtils.getMessage(config.getDescKey()));
        vo.setDefaultValue(config.getDefaultValue());
        vo.setValueRequire(config.isValueRequire());
        vo.setValueValidRegex(config.getValueValidRegex());

        if (config.getConfValType() != null) {
            vo.setConfValType(config.getConfValType());
        } else {
            vo.setConfValType(ConfigValType.TEXT);
        }

        vo.setConfigGroup(config.getConfigGroup());
        vo.setConfigName(config.getConfigName());
        return vo;
    }

    public static RdpAuthObjectVO convertToRdpAuthObjectVO(AuthBrowseObject dto) {
        RdpAuthObjectVO vo = new RdpAuthObjectVO();

        vo.setObjId(dto.getObjId());
        vo.setObjName(dto.getObjName());
        vo.setObjDesc(dto.getObjDesc());
        vo.setObjType(dto.getObjType().name());
        vo.setObjAttr(dto.getObjAttr());
        vo.setLeaf(dto.isLeaf());
        return vo;
    }

    public static DmAuthResDO convertToAuthDOFromInsert(String targetUid, ModifyAuthForAppend info, String instId, String instDesc, AuthKind authKind) {
        DmAuthResDO dsAuthDO = new DmAuthResDO();
        dsAuthDO.setResId(info.getResId());
        dsAuthDO.setResInstId(instId);
        dsAuthDO.setResDesc(instDesc);
        fillResPath(dsAuthDO, info.getResPaths());
        dsAuthDO.setAuthLabels(info.getAuthLabels());
        dsAuthDO.setKindType(authKind);
        dsAuthDO.setOwnerUid(targetUid);
        dsAuthDO.setStartTime(info.getStartTimeMs() == null ? null : new Date(info.getStartTimeMs()));
        dsAuthDO.setEndTime(info.getEndTimeMs() == null ? null : new Date(info.getEndTimeMs()));
        return dsAuthDO;
    }

    public static DmAuthResDO convertToAuthDOFromApply(String targetUid, ApplyAuth info, AuthKind authKind) {
        DmAuthResDO dsAuthDO = new DmAuthResDO();
        dsAuthDO.setResId(info.getResId());
        dsAuthDO.setResInstId(info.getResInstId());
        dsAuthDO.setResDesc(info.getResDesc());
        fillResPath(dsAuthDO, info.getResPaths());
        dsAuthDO.setAuthLabels(info.getAuthLabels());
        dsAuthDO.setKindType(authKind);
        dsAuthDO.setOwnerUid(targetUid);
        dsAuthDO.setStartTime(info.getStartTimeMs() == null ? null : new Date(info.getStartTimeMs()));
        dsAuthDO.setEndTime(info.getEndTimeMs() == null ? null : new Date(info.getEndTimeMs()));
        return dsAuthDO;
    }

    public static DmAuthResDO convertToAuthDOFromUpdate(String targetUid, ModifyAuthForUpdate info, String instId, String instDesc, AuthKind authKind) {
        DmAuthResDO dsAuthDO = new DmAuthResDO();
        dsAuthDO.setId(info.getAuthId());
        dsAuthDO.setResId(info.getResId());
        fillResPath(dsAuthDO, info.getResPaths());
        dsAuthDO.setResInstId(instId);
        dsAuthDO.setResDesc(instDesc);
        dsAuthDO.setAuthLabels(info.getAuthLabels());
        dsAuthDO.setKindType(authKind);
        dsAuthDO.setOwnerUid(targetUid);
        dsAuthDO.setStartTime(info.getStartTimeMs() == null ? null : new Date(info.getStartTimeMs()));
        dsAuthDO.setEndTime(info.getEndTimeMs() == null ? null : new Date(info.getEndTimeMs()));
        return dsAuthDO;
    }

    private static void fillResPath(DmAuthResDO dsAuthDO, List<String> resPaths) {
        if (resPaths == null) {
            resPaths = Collections.emptyList();
        }
        dsAuthDO.setResPath(RdpAuthUtils.genResPathByList(resPaths).getResPath());
        // default
        dsAuthDO.setLevelOne("/");
        switch (resPaths.size()) {
            case 4: {
                dsAuthDO.setLevelFour(resPaths.get(3));
            }
            case 3: {
                dsAuthDO.setLevelThree(resPaths.get(2));
            }
            case 2: {
                dsAuthDO.setLevelTwo(resPaths.get(1));
            }
            case 1: {
                dsAuthDO.setLevelOne(resPaths.get(0));
                break;
            }
        }
    }

    public static RdpAddAuthTicketFO readAuthTicket(String json) {
        ObjectNode ticket = JsonUtils.toObj(json, ObjectNode.class);
        // Legacy ticket snapshots have no timezone. Preserve their original JVM-timezone interpretation.
        for (JsonNode item : ticket.path("applyAuths")) {
            ObjectNode authorization = (ObjectNode) item;
            for (String field : List.of("startTime", "endTime")) {
                JsonNode legacyTime = authorization.remove(field);
                if (legacyTime == null || legacyTime.isNull() || authorization.has(field + "Ms")) {
                    continue;
                }

                Date time = parseData(legacyTime.asText());
                if (time != null) {
                    authorization.put(field + "Ms", time.getTime());
                }
            }
        }
        return JsonUtils.toObj(ticket.toString(), RdpAddAuthTicketFO.class);
    }

    private static Date parseData(String date) {
        if (StringUtils.isBlank(date)) {
            return null;
        }
        try {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").parse(date);
        } catch (Exception e) {
            throw ExceptionUtils.toRuntime(e);
        }
    }

    public static DmAuthResDO convertToAuthDOFromDelete(String targetUid, ModifyAuthForDelete info, AuthKind authKind) {
        DmAuthResDO dsAuthDO = new DmAuthResDO();
        dsAuthDO.setId(info.getAuthId());
        dsAuthDO.setResId(info.getResId());
        //dsAuthDO.setResInstId(dsDO.getInstanceId());
        //dsAuthDO.setResDesc(dsDO.getInstanceDesc());
        fillResPath(dsAuthDO, info.getResPaths());
        //dsAuthDO.setAuthLabels(info.getAuthLabels());
        dsAuthDO.setKindType(authKind);
        dsAuthDO.setOwnerUid(targetUid);
        //dsAuthDO.setStartTime(info.getStartTime());
        //dsAuthDO.setEndTime(info.getEndTime());
        return dsAuthDO;
    }

    public static DmAuthResDO convertToAuthDOByDataSource(DmDsDO rdpDatasourceDo, List<String> authLabels) {
        DmAuthResDO resAuthDO = new DmAuthResDO();
        resAuthDO.setResId(rdpDatasourceDo.getId());
        resAuthDO.setResInstId(rdpDatasourceDo.getInstanceId());
        resAuthDO.setResDesc(rdpDatasourceDo.getInstanceDesc());
        resAuthDO.setKindType(AuthKind.DataSource);
        resAuthDO.setAuthLabels(authLabels);
        return resAuthDO;
    }

    public static ConfigData convertToRdpConfigData(DmSysUserConfDO kvConfig) {
        ConfigData data = new ConfigData();
        data.setConfigName(kvConfig.getConfigName());
        data.setConfigValue(kvConfig.getConfigValue());
        return data;
    }

    public static RoleData convertToRdpRoleData(DmAuthRoleDO rdpRoleDO) {
        RoleData data = new RoleData();
        data.setRoleId(rdpRoleDO.getId());
        data.setRoleName(rdpRoleDO.getRoleName());
        data.setAliasName(rdpRoleDO.getAliasName());
        data.setInnerTag(rdpRoleDO.isInnerTag());
        data.setLabels(rdpRoleDO.getRoleAuthLabels());
        return data;
    }

    public static UserData convertToRdpUserData(DmAuthUserDO userDO) {
        UserData data = new UserData();
        data.setInternalUID(userDO.getUid());
        data.setUserName(userDO.getUsername());
        data.setEmail(userDO.getEmail());
        data.setPhone(userDO.getPhone());
        data.setAccount(userDO.getAccount());
        data.setRoleId(userDO.getRoleId());
        data.setExternalUID(userDO.getUnionId());
        data.setBindAccount(userDO.getBindAccount());
        return data;
    }

    public static DmAuthUserDO convertToRdpUserDO(LoginAuthType loginType, DmAuthUserDO primaryUser, UserData loginUser) {
        DmAuthUserDO user = new DmAuthUserDO();
        user.setUsername(loginUser.getUserName());
        user.setEmail(loginUser.getEmail());
        user.setPhone(loginUser.getPhone());
        user.setAccount(loginUser.getAccount());
        //user.setPassword(BCryptOneWayCryptService.getInstance().encrypt(Long.toHexString(System.currentTimeMillis())).getEncryptPassword());
        user.setLoginLocked(false);
        user.setAccountType(AccountType.SUB_ACCOUNT);
        user.setBindType(loginType.getBindType());
        user.setUnionId(loginUser.getExternalUID());
        user.setBindAccount(loginUser.getBindAccount());
        user.setAllowLocal(false);
        user.setDisable(false);
        user.setParentId(primaryUser.getId());
        user.setUserStatus(UserStatus.NORMAL);
        user.setRoleId(loginUser.getRoleId());
        user.setAccessToken(loginUser.getAccessToken());
        return user;
    }

    public static RdpTicketProcessVO convertToTicketProcessVO(DmApprovalProcessDO processDO) {
        RdpTicketProcessVO vo = new RdpTicketProcessVO();
        vo.setTicketProcessId(processDO.getId());
        vo.setGmtCreate(DateFormatType.s_yyyyMMdd_HHmmss.format(processDO.getGmtCreate()));
        vo.setGmtModified(DateFormatType.s_yyyyMMdd_HHmmss.format(processDO.getGmtModified()));
        vo.setTicketStage(processDO.getTicketStage());
        vo.setTicketStageTitle(DmI18nUtils.getMessage(processDO.getTicketStage().getI18nKey()));
        vo.setFinishTime(DateFormatType.s_yyyyMMdd_HHmmss.format(processDO.getFinishTime()));
        vo.setStageContext(processDO.getStageContext());
        vo.setTicketProcessStatus(processDO.getProcessStatus());
        return vo;
    }

    public static RdpTicketActivityVO convertToAnalysisActivityVO(ApprovalAnalysisStateMO item) {
        RdpTicketActivityVO vo = new RdpTicketActivityVO();
        vo.setActivityTitle(item.getAnalysisType());
        vo.setAnalysisPhase(item.getAnalysisPhase());
        vo.setDisplayOrder(item.getDisplayOrder());
        vo.setActivityStatus(switch (item.getAnalysisStatus()) {
            case ApprovalAnalysisStateMO.STATUS_RUNNING -> RdpTicketProcessActivityStatus.RUNNING;
            case ApprovalAnalysisStateMO.STATUS_FINISHED -> RdpTicketProcessActivityStatus.COMPLETED;
            case ApprovalAnalysisStateMO.STATUS_FAILED -> RdpTicketProcessActivityStatus.REFUSE;
            default -> RdpTicketProcessActivityStatus.NEW;
        });
        vo.setStartTimeUtc(item.getStartTimeUtc());
        vo.setFinishTimeUtc(item.getFinishTimeUtc());
        vo.setProcessedCount(item.getProcessedCount());
        vo.setProcessedBytes(item.getProcessedBytes());
        vo.setTotalBytes(item.getTotalBytes());
        vo.setTotalCount(item.getTotalCount());
        vo.setRemark(item.getErrorMessage());
        if (ApprovalAnalysisStateMO.TYPE_SQL_RECOGNITION.equals(item.getAnalysisType())) {
            vo.setStatementCount(item.getTotalCount());
            vo.setStatementTypeCounts(item.getStatementTypeCounts());
        } else if (ApprovalAnalysisStateMO.TYPE_BEHAVIOR_ANALYSIS.equals(item.getAnalysisType())) {
            vo.setStatementCount(item.getTotalCount());
            vo.setObjectCount(item.getBehaviors() == null ? null : (long) item.getBehaviors().size());
            vo.setBehaviorCount(item.getBehaviorCount());
            vo.setBehaviors(item.getBehaviors());
        } else if (ApprovalAnalysisStateMO.TYPE_SECURITY_RULE.equals(item.getAnalysisType())) {
            vo.setRuleCount(item.getCheckedInfo() == null ? null : (long) item.getCheckedInfo().size());
            vo.setRuleResults(item.getCheckedInfo());
        } else if (ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN.equals(item.getAnalysisType())) {
            vo.setStatementCount(item.getDmlStatementCount());
            vo.setDmlStatementCount(item.getDmlStatementCount());
            vo.setExecutedExplainCount(item.getExecutedExplainCount());
            vo.setSkippedBySizeLimit(item.getSkippedBySizeLimit());
            vo.setSkippedByCountLimit(item.getSkippedByCountLimit());
            vo.setFailedExplainCount(item.getFailedExplainCount());
            vo.setExplainResults(filterDmlExplainResults(item.getExplainResults()));
        } else if (ApprovalAnalysisStateMO.TYPE_AI_ANALYSIS.equals(item.getAnalysisType())) {
            vo.setAiAnalyzedStatements(item.getAiAnalyzedStatements());
            vo.setAiFindings(item.getAiFindings());
        }
        return vo;
    }

    private static List<SqlExplainResultMO> filterDmlExplainResults(List<SqlExplainResultMO> explainResults) {
        if (explainResults == null) {
            return null;
        }

        List<SqlExplainResultMO> dmlResults = new ArrayList<>();
        for (SqlExplainResultMO result : explainResults) {
            if (result == null || result.getActions() == null) {
                continue;
            }

            boolean hasAffectedRowAction = false;
            for (BehaviorAction action : result.getActions()) {
                if (ExplainPlanSpi.AFFECTED_ROW_ACTIONS.contains(action)) {
                    hasAffectedRowAction = true;
                    break;
                }
            }

            if (hasAffectedRowAction) {
                dmlResults.add(result);
            }
        }
        return dmlResults;
    }

    public static RdpTicketActivityVO convertToExecutionActivityVO(ApprovalExecutionStateMO item) {
        RdpTicketActivityVO vo = new RdpTicketActivityVO();
        vo.setActivityTitle(item.getExecutionType());
        vo.setDisplayOrder(item.getDisplayOrder());
        vo.setActivityStatus(switch (item.getExecutionStatus()) {
            case ApprovalExecutionStateMO.STATUS_RUNNING -> RdpTicketProcessActivityStatus.RUNNING;
            case ApprovalExecutionStateMO.STATUS_FINISHED -> RdpTicketProcessActivityStatus.COMPLETED;
            case ApprovalExecutionStateMO.STATUS_FAILED -> RdpTicketProcessActivityStatus.REFUSE;
            case ApprovalExecutionStateMO.STATUS_CANCELED -> RdpTicketProcessActivityStatus.CANCELED;
            default -> RdpTicketProcessActivityStatus.NEW;
        });
        vo.setStartTimeUtc(item.getStartTimeUtc());
        vo.setFinishTimeUtc(item.getFinishTimeUtc());
        vo.setProcessedCount(item.getProcessedCount());
        vo.setStatementCount(item.getTotalCount());
        vo.setRemark(item.getErrorMessage());
        return vo;
    }

    public static RdpTicketBasicVO convertToTicketBasicVO(DmApprovalDO ticketDO, String resourceType, DmAuthUserDO ownerUserDO) {
        RdpTicketBasicVO vo = new RdpTicketBasicVO();
        vo.setId(ticketDO.getId());
        vo.setBizId(ticketDO.getBizId());
        vo.setGmtCreate(DateFormatType.s_yyyyMMdd_HHmmss.format(ticketDO.getGmtCreate()));
        vo.setGmtModified(DateFormatType.s_yyyyMMdd_HHmmss.format(ticketDO.getGmtModified()));
        vo.setResId(ticketDO.getBindDsId());
        vo.setTargetInfo(ticketDO.getTargetInfo());
        vo.setApproType(ticketDO.getApproType());
        vo.setApproBiz(ticketDO.getApproBiz());
        vo.setApproTemplateName(ticketDO.getApproTemplateName());
        vo.setDescription(ticketDO.getDescription());
        vo.setTicketTitle(ticketDO.getTicketTitle());
        vo.setTicketStatus(ticketDO.getTicketStatus());
        vo.setFinishTime(DateFormatType.s_yyyyMMdd_HHmmss.format(ticketDO.getFinishTime()));
        if (ownerUserDO == null) {
            vo.setUserName(DmI18nUtils.getMessage(I18nRdpMsgKeys.USER_NOT_EXIST_ERROR.name()));
        } else if (StringUtils.isBlank(ownerUserDO.getUsername())) {
            vo.setUserName(ownerUserDO.getAccount());
        } else {
            vo.setUserName(ownerUserDO.getUsername());
        }
        vo.setResourceType(resourceType);
        return vo;
    }

    public static List<RdpTicketActivityVO> convertToTicketActivityVO(ApprovalProcessStatus processStatus, DmApprovalProcessActivityDO activityDO) {

        // not arrived nodes
        if (StringUtils.isEmpty(activityDO.getContext())) {
            if (activityDO.getOrderNumber() == -1) {
                return Collections.emptyList();
            }
            RdpTicketActivityVO vo = new RdpTicketActivityVO();
            vo.setProcessId(activityDO.getProcessId());
            vo.setTicketId(activityDO.getTicketId());
            vo.setActivityTitle(activityDO.getActivityTitle());
            vo.setGmtModified(DateFormatType.s_yyyyMMdd_HHmmss.format(activityDO.getGmtModified()));
            vo.setGmtCreate(DateFormatType.s_yyyyMMdd_HHmmss.format(activityDO.getGmtCreate()));

            if (processStatus == ApprovalProcessStatus.INIT) {
                vo.setActivityStatus(RdpTicketProcessActivityStatus.NEW);
            } else if (processStatus == ApprovalProcessStatus.REJECT) {
                vo.setActivityStatus(RdpTicketProcessActivityStatus.CANCELED);
            } else if (processStatus == ApprovalProcessStatus.CLOSED) {
                vo.setActivityStatus(RdpTicketProcessActivityStatus.CANCELED);
            }

            return Collections.singletonList(vo);
        } else {
            List<String> approvalUsers = new ArrayList<>();
            ArrayList<RdpTicketActivityVO> list = new ArrayList<>();
            List<ApprovalActivity> list1 = JsonUtils.toList(activityDO.getContext(), new TypeReference<List<ApprovalActivity>>() {});
            RdpTicketProcessActivityStatus status = null;

            for (ApprovalActivity task : list1) {
                if (task.getStatus() == ApprovalActivityStatus.NEW || task.getStatus() == null) {
                    continue;
                }

                if (task.getStatus() == ApprovalActivityStatus.RUNNING || task.getStatus() == ApprovalActivityStatus.CANCELED) {
                    approvalUsers.add(task.getUserName());
                    status = RdpTicketProcessActivityStatus.valueOf(task.getStatus().name());
                    continue;
                }

                if (task.getStatus() == ApprovalActivityStatus.CLOSE) {
                    continue;
                }
                RdpTicketActivityVO vo = new RdpTicketActivityVO();
                vo.setStartTime(DateFormatType.s_yyyyMMdd_HHmmss.format(task.getStartTime()));
                vo.setActivityTitle(activityDO.getActivityTitle());
                vo.setFinishTime(DateFormatType.s_yyyyMMdd_HHmmss.format(task.getFinishTime()));
                //                vo.setGmtModified(DateFormatType.s_yyyyMMdd_HHmmss.format(activityDO.getGmtModified()));
                //                vo.setGmtCreate(DateFormatType.s_yyyyMMdd_HHmmss.format(activityDO.getGmtCreate()));
                vo.setActivityStatus(RdpTicketProcessActivityStatus.valueOf(task.getStatus().name()));
                vo.setRemark(task.getRemark());
                vo.setApprovalUserList(Collections.singletonList(task.getUserName()));
                list.add(vo);
            }

            if (!approvalUsers.isEmpty()) {
                RdpTicketActivityVO vo = new RdpTicketActivityVO();
                vo.setActivityTitle(activityDO.getActivityTitle());
                vo.setGmtModified(DateFormatType.s_yyyyMMdd_HHmmss.format(activityDO.getGmtModified()));
                vo.setGmtCreate(DateFormatType.s_yyyyMMdd_HHmmss.format(activityDO.getGmtCreate()));
                vo.setApprovalUserList(approvalUsers);
                vo.setActivityStatus(status);
                list.add(vo);
            }

            return list;
        }
    }
}
