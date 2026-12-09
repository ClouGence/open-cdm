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
     * 子账号所用角色的资源配置。主账号、内置角色、没有配置或勾了“全部”时返回 null，表示不限制。
     */
    RoleResScope getRoleResScope(String uid);

    /** 环境这一层：只留被整个勾选的环境，以及下面有可见数据源的环境。scope 为 null 表示不限制，原样返回。 */
    List<DmSysEnvDO> filterEnvByRoleRes(RoleResScope scope, List<DmSysEnvDO> envs);

    /** 数据源这一层：只留环境被整个勾选的、有勾选记录的，以及子账号自己创建的数据源。scope 为 null 表示不限制，原样返回。 */
    List<RdpAuthObjectVO> filterInstanceByRoleRes(RoleResScope scope, long envId, List<RdpAuthObjectVO> instances);

    /** 数据源下面的某一层：当前路径已被勾选覆盖时全部显示，否则只显示通往勾选节点的名称。 */
    ResourceAccessInfo getRoleResBrowseInfo(RoleResScope scope, DsLevels levels);

}
