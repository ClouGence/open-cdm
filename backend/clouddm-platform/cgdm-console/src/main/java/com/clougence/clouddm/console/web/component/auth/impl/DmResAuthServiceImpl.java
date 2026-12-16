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
package com.clougence.clouddm.console.web.component.auth.impl;

import static com.clougence.clouddm.sdk.security.auth.def.SecDataAuthLabel.DM_DAUTH_QUERY;

import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.console.web.component.auth.DmAuthServiceForBiz;
import com.clougence.clouddm.console.web.component.auth.DmAuthServiceForManage;
import com.clougence.clouddm.console.web.component.auth.DmResAuthService;
import com.clougence.clouddm.console.web.component.auth.model.ResourceAccessInfo;
import com.clougence.clouddm.console.web.component.auth.model.RoleResScope;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsLevels;
import com.clougence.clouddm.console.web.util.DsResPath;
import com.clougence.clouddm.console.web.model.vo.RdpAuthObjectVO;
import com.clougence.clouddm.console.web.model.vo.browse.BrowseLevelsVO;
import com.clougence.clouddm.console.web.util.DmConvertUtils;
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.access.DataSourceDal;
import com.clougence.clouddm.platform.dal.access.ObjectQueryDao;
import com.clougence.clouddm.platform.dal.model.auth.AccountType;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthResDO;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthRoleDO;
import com.clougence.clouddm.platform.dal.model.auth.RsRoleResPathObj;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysEnvDO;
import com.clougence.clouddm.sdk.security.auth.AuthInfo;
import com.clougence.clouddm.sdk.security.auth.AuthKind;
import com.clougence.clouddm.sdk.security.auth.def.SecDataAuthLabel;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

/**
 * @author bucketli 2021/1/13 10:50
 */
@Service
@Slf4j
public class DmResAuthServiceImpl implements DmResAuthService {
    @Resource
    private DataSourceDal             dsDal;
    @Resource
    private AuthDal                   authDal;
    @Resource
    private ObjectQueryDao            objectQueryDao;
    @Resource
    private DmAuthServiceForBiz       authServiceForBiz;
    @Resource
    private DmAuthServiceForManage    authServiceForManage;

    private static final List<String> DM_DS_ANY_AUTH = Arrays
        .asList(DM_DAUTH_QUERY, SecDataAuthLabel.DM_DAUTH_DML, SecDataAuthLabel.DM_DAUTH_DDL, SecDataAuthLabel.DM_DAUTH_CALL, SecDataAuthLabel.DM_DAUTH_PROGRAM, SecDataAuthLabel.DM_DAUTH_MANAGE, SecDataAuthLabel.DM_DAUTH_MAINTAIN);

    @Override
    public boolean checkResAuth(String puid, String uid, long dsId, DsResPath dsObj, String resAuth) {
        return this.authServiceForBiz.checkResAuthWithoutError(puid, uid, dsId, dsObj, resAuth, AuthKind.DataSource);
    }

    @Override
    public List<Long> listResByUser(String targetUid, AuthKind authKind) {
        if (authKind == AuthKind.DataSource) {
            DmAuthUserDO userDO = authDal.userMapper().queryByUid(targetUid);
            if (userDO.getAccountType() == AccountType.PRIMARY_ACCOUNT) {
                List<DmDsDO> dsDOs = this.dsDal.dsMapper().listByUserWithGmtOrder(AuthDal.ROOT_USER_UID);
                return dsDOs.stream().map(DmDsDO::getId).collect(Collectors.toList());
            } else if (CollectionUtils.isNotEmpty(this.authServiceForManage.listEffectiveGlobalAuth(targetUid, AuthKind.DataSource))) {
                List<DmDsDO> dsDOs = this.dsDal.dsMapper().listByUserWithGmtOrder(AuthDal.ROOT_USER_UID);
                return dsDOs.stream().map(DmDsDO::getId).collect(Collectors.toList());
            } else {
                List<DmAuthResDO> result = this.authDal.resMapper().listByKind(targetUid, AuthKind.DataSource);
                return result.stream()
                    .filter(r -> CollectionUtils.containsAny(r.getAuthLabels(), DM_DS_ANY_AUTH) && r.isEffective())
                    .map(DmAuthResDO::getResId)
                    .distinct()
                    .collect(Collectors.toList());
            }
        } else {
            return Collections.emptyList();
        }
    }

    @Override
    public List<Long> listResByUserContainAnyAuth(String targetUid, AuthKind authKind) {
        if (authKind == AuthKind.DataSource) {
            DmAuthUserDO userDO = authDal.userMapper().queryByUid(targetUid);
            if (userDO.getAccountType() == AccountType.PRIMARY_ACCOUNT) {
                List<DmDsDO> dsDOs = this.dsDal.dsMapper().listByUserWithGmtOrder(AuthDal.ROOT_USER_UID);
                return dsDOs.stream().map(DmDsDO::getId).collect(Collectors.toList());
            } else if (CollectionUtils.isNotEmpty(this.authServiceForManage.listEffectiveGlobalAuth(targetUid, AuthKind.DataSource))) {
                List<DmDsDO> dsDOs = this.dsDal.dsMapper().listByUserWithGmtOrder(AuthDal.ROOT_USER_UID);
                return dsDOs.stream().map(DmDsDO::getId).collect(Collectors.toList());
            } else {
                List<DmAuthResDO> result = this.authDal.resMapper().listByKind(targetUid, AuthKind.DataSource);
                return result.stream()
                    .filter(r -> CollectionUtils.isNotEmpty(r.getAuthLabels()) && r.isEffective())
                    .map(DmAuthResDO::getResId)
                    .distinct()
                    .collect(Collectors.toList());
            }
        } else {
            return Collections.emptyList();
        }
    }

    @Override
    public List<DmAuthResDO> listAuthByUser(String targetUid, AuthKind authKind) {
        return this.authServiceForBiz.listAuthByUser(targetUid, authKind);
    }

    @Override
    public List<DmAuthResDO> listAuthByUser(long dsId, String targetUid, AuthKind authKind, List<String> resPathList) {
        List<DmAuthResDO> resAuthDOList = this.authDal.resMapper().queryByPathLike(dsId, targetUid, authKind, resPathList);
        return resAuthDOList.stream().filter(authDO -> {
            return authDO.isEffective() && authDO.getAuthLabels().contains(SecDataAuthLabel.DM_DAUTH_SENSITIVE);
        }).collect(Collectors.toList());
    }

    @Override
    public <T extends DsResPath> List<T> filterAuthByUser(String puid, String uid, long dsId, List<T> dsResource, String resAuth) {
        // primary not check
        if (StringUtils.equals(puid, uid)) {
            return dsResource;
        }

        if (this.authServiceForManage.hasGlobalAuth(uid, AuthKind.DataSource, resAuth)) {
            return dsResource;
        }

        // filter resAuth in dsObjs
        List<Predicate<String>> authedPathNames = new ArrayList<>();
        List<String> queryPathList = dsResource.stream().map(DsResPath::getResPath).collect(Collectors.toList());
        List<DmAuthResDO> dsAuthDOList = this.authDal.resMapper().queryByPathLike(dsId, uid, AuthKind.DataSource, queryPathList);
        for (DmAuthResDO dsAuthDO : dsAuthDOList) {
            // filter resAuth
            if (dsAuthDO.getAuthLabels() == null || !dsAuthDO.getAuthLabels().contains(resAuth)) {
                continue;
            }

            // diffuse
            authedPathNames.add(s -> dsAuthDO.getResPath().startsWith(s) || s.startsWith(dsAuthDO.getResPath()));
        }

        List<T> result = new ArrayList<>();
        for (T dsSchema : dsResource) {
            for (Predicate<String> authedPath : authedPathNames) {
                if (authedPath.test(dsSchema.getResPath())) {
                    result.add(dsSchema);
                }
            }
        }
        return result;
    }

    @Override
    public ResourceAccessInfo getAllowBrowseInfo(DsLevels levels, String uid) {
        return this.getAllowBrowseInfo(levels.dsDO().getId(), uid, levels.dbLevels());
    }

    @Override
    public ResourceAccessInfo getAllowBrowseInfo(long dataSourceId, String uid, List<String> resourcePath) {
        DmAuthUserDO userDO = authDal.userMapper().queryByUid(uid);
        if (userDO == null || userDO.isDisable()) {
            return new ResourceAccessInfo(Set.of());
        }
        if (userDO.getAccountType() == AccountType.PRIMARY_ACCOUNT || this.authServiceForManage.hasGlobalAuth(uid, AuthKind.DataSource, DM_DAUTH_QUERY)) {
            return new ResourceAccessInfo(true);
        }

        List<DmAuthResDO> grants = this.authDal.resMapper().queryByPathLike(dataSourceId, uid, AuthKind.DataSource, List.of());
        Set<String> allowQueryList = new HashSet<>();
        for (DmAuthResDO grant : grants) {
            if (grant.getAuthLabels() == null || !grant.getAuthLabels().contains(DM_DAUTH_QUERY) || !grant.isEffective()) {
                continue;
            }
            if ("/".equals(grant.getResPath())) {
                return new ResourceAccessInfo(true);
            }

            // Compare the stored levels literally, including names containing SQL wildcard characters.
            List<String> grantPath = Stream.of(grant.getLevelOne(), grant.getLevelTwo(), grant.getLevelThree(), grant.getLevelFour()).takeWhile(Objects::nonNull).toList();
            int commonLength = Math.min(grantPath.size(), resourcePath.size());
            if (grantPath.isEmpty() || !grantPath.subList(0, commonLength).equals(resourcePath.subList(0, commonLength))) {
                continue;
            }
            if (grantPath.size() <= resourcePath.size()) {
                return new ResourceAccessInfo(true);
            }
            allowQueryList.add(grantPath.get(resourcePath.size()));
        }

        return new ResourceAccessInfo(allowQueryList);
    }

    @Override
    public RoleResScope getRoleResScope(String uid) {
        DmAuthUserDO userDO = authDal.userMapper().queryByUid(uid);
        if (userDO.getAccountType() == AccountType.PRIMARY_ACCOUNT) {
            return null;
        }

        DmAuthRoleDO roleDO = authDal.roleMapper().selectById(userDO.getRoleId());
        if (roleDO == null || roleDO.isInnerTag() || CollectionUtils.isEmpty(roleDO.getRoleResPaths())) {
            return null;
        }

        // 1. Selection records: environments are one level, nodes below a data source are another
        Set<Long> envIds = new HashSet<>();
        Map<Long, List<List<String>>> dsPaths = new HashMap<>();
        for (RsRoleResPathObj resPath : roleDO.getRoleResPaths()) {
            // Selecting "All" is the same as having no restriction
            if (resPath.isAll()) {
                return null;
            }
            if (resPath.getEnvId() != null) {
                envIds.add(resPath.getEnvId());
            }
            if (resPath.getDsId() != null) {
                List<String> path = resPath.getPath();
                if (path == null) {
                    path = Collections.emptyList();
                }
                dsPaths.computeIfAbsent(resPath.getDsId(), key -> new ArrayList<>()).add(path);
            }
        }

        // 2. Data sources created by the sub-account itself are not limited by the configuration. They are recognized by the RDP_DAUTH_DS_CREATOR permission recorded for the creator when the data source is created
        Set<Long> visibleDsIds = new HashSet<>(dsPaths.keySet());
        List<DmAuthResDO> authOfUser = authDal.resMapper().listByKind(uid, AuthKind.DataSource);
        for (DmAuthResDO authDO : authOfUser) {
            if (authDO.getAuthLabels().contains(SecDataAuthLabel.RDP_DAUTH_DS_CREATOR)) {
                visibleDsIds.add(authDO.getResId());
                dsPaths.remove(authDO.getResId());
            }
        }
        return new RoleResScope(envIds, dsPaths, visibleDsIds);
    }

    @Override
    public List<BrowseLevelsVO> filterEnvByRoleRes(RoleResScope scope, List<DmSysEnvDO> envs) {
        if (scope == null) {
            return envs.stream().map(DmConvertUtils::convertToBrowseLevelsVO).toList();
        }

        Set<Long> envIds = new HashSet<>(scope.getEnvIds());
        if (!scope.getVisibleDsIds().isEmpty()) {
            List<DmDsDO> dsDOs = this.dsDal.dsMapper().listByIds(new ArrayList<>(scope.getVisibleDsIds()));
            for (DmDsDO dsDO : dsDOs) {
                envIds.add(dsDO.getDsEnvId());
            }
        }
        return envs.stream().filter(envDO -> envIds.contains(envDO.getId())).map(DmConvertUtils::convertToBrowseLevelsVO).toList();
    }

    @Override
    public List<RdpAuthObjectVO> filterInstanceByRoleRes(RoleResScope scope, long envId, List<RdpAuthObjectVO> instances) {
        if (scope == null) {
            return instances;
        }

        // The configuration follows the data source: it still applies after the data source moves to another environment, so the data source does not have to stay in the environment that was selected
        return instances.stream().filter(instance -> {
            if (scope.getEnvIds().contains(envId)) {
                return true;
            }
            return scope.getVisibleDsIds().contains(instance.getObjId());
        }).toList();
    }

    @Override
    public ResourceAccessInfo getRoleResBrowseInfo(RoleResScope scope, DsLevels levels) {
        long dsId = levels.dsDO().getId();
        List<String> path = levels.dbLevels();

        List<List<String>> resPaths = scope.getDsPaths().get(dsId);
        // A data source is visible although it has no selection record: it was created by the sub-account itself, or its environment is selected as a whole
        if (resPaths == null || scope.getEnvIds().contains(Long.parseLong(levels.envId()))) {
            return new ResourceAccessInfo(true);
        }

        // 1. The current node or one of its parents is selected: show everything below
        for (List<String> resPath : resPaths) {
            if (resPath.size() <= path.size() && resPath.equals(path.subList(0, resPath.size()))) {
                return new ResourceAccessInfo(true);
            }
        }

        // 2. A descendant is selected: show only the next level that leads to it
        Set<String> allowList = new HashSet<>();
        for (List<String> resPath : resPaths) {
            if (resPath.size() > path.size() && resPath.subList(0, path.size()).equals(path)) {
                allowList.add(resPath.get(path.size()));
            }
        }
        return new ResourceAccessInfo(allowList);
    }

    @Override
    public List<BrowseLevelsVO> filterDsByRoleRes(RoleResScope scope, List<BrowseLevelsVO> dsList) {
        if (scope == null) {
            return dsList;
        }

        return dsList.stream().filter(ds -> {
            if (scope.getVisibleDsIds().contains(Long.parseLong(ds.getObjId()))) {
                return true;
            }
            return scope.getEnvIds().contains(ds.getObjAttr().get("dsEnvId"));
        }).toList();
    }

    @Override
    public List<BrowseLevelsVO> filterLevelsByRoleRes(RoleResScope scope, DsLevels levels, List<BrowseLevelsVO> vos) {
        if (scope == null) {
            return vos;
        }

        ResourceAccessInfo accessInfo = this.getRoleResBrowseInfo(scope, levels);
        if (accessInfo.isAllAllow()) {
            return vos;
        }
        return vos.stream().filter(vo -> accessInfo.getAllowQueryList().contains(vo.getObjName())).toList();
    }

    @Override
    public AuthInfo getAuthInfo(String authKey) {
        return this.authServiceForManage.getAuthLabel(authKey);
    }
}
