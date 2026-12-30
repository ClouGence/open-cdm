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
package com.clougence.clouddm.console.web.component.auth;

import java.util.List;

import com.clougence.clouddm.console.web.component.auth.model.ResourceAccessInfo;
import com.clougence.clouddm.console.web.component.auth.model.RoleResScope;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsLevels;
import com.clougence.clouddm.console.web.util.DsResPath;
import com.clougence.clouddm.console.web.model.vo.RdpAuthObjectVO;
import com.clougence.clouddm.console.web.model.vo.browse.BrowseLevelsVO;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthResDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysEnvDO;
import com.clougence.clouddm.sdk.security.auth.AuthInfo;
import com.clougence.clouddm.sdk.security.auth.AuthKind;

/**
 * @author mode 2020/12/8 15:21
 */
public interface DmResAuthService {

    List<DmAuthResDO> listAuthByUser(String targetUid, AuthKind authKind);

    List<DmAuthResDO> listAuthByUser(long dsId, String targetUid, AuthKind authKind, List<String> path);

    List<Long> listResByUser(String targetUid, AuthKind authKind);

    List<Long> listResByUserContainAnyAuth(String targetUid, AuthKind authKind);

    boolean checkResAuth(String puid, String uid, long dsId, DsResPath dsObj, String resAuth);

    /** The permissions of resources and functions are verified at the same time */
    <T extends DsResPath> List<T> filterAuthByUser(String puid, String uid, long dsId, List<T> dsResource, String resAuth);

    AuthInfo getAuthInfo(String authKey);

    ResourceAccessInfo getAllowBrowseInfo(DsLevels levels, String uid);

    ResourceAccessInfo getAllowBrowseInfo(long dataSourceId, String uid, List<String> resourcePath);

    /**
     * Resource scope configured on the role of a sub-account. Returns null, meaning no restriction, for the primary account, built-in roles, roles without configuration, or when "All" is selected.
     */
    RoleResScope getRoleResScope(String uid);

    /** Environment level: returns, as browse levels, the environments that are selected as a whole and those that have a visible data source below. A null scope means no restriction. */
    List<BrowseLevelsVO> filterEnvByRoleRes(RoleResScope scope, List<DmSysEnvDO> envs);

    /** Data source level: keeps the data sources whose environment is selected as a whole, those that have a selection record, and those created by the sub-account itself. A null scope means no restriction. */
    List<RdpAuthObjectVO> filterInstanceByRoleRes(RoleResScope scope, long envId, List<RdpAuthObjectVO> instances);

    /** A level below the data source: shows everything when the current path is already covered by a selection, otherwise only the names that lead to the selected nodes. */
    ResourceAccessInfo getRoleResBrowseInfo(RoleResScope scope, DsLevels levels);

    /** Data source level for a flat data source list of all environments: keeps the data sources kept by {@link #filterInstanceByRoleRes(RoleResScope, long, List)}. A null scope means no restriction. */
    List<BrowseLevelsVO> filterDsByRoleRes(RoleResScope scope, List<BrowseLevelsVO> dsList);

    /** A level below the data source, applied to browse levels: keeps the children allowed by {@link #getRoleResBrowseInfo(RoleResScope, DsLevels)}. A null scope means no restriction. */
    List<BrowseLevelsVO> filterLevelsByRoleRes(RoleResScope scope, DsLevels levels, List<BrowseLevelsVO> vos);

}
