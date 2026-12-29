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
package com.clougence.clouddm.platform.dal.mapper.auth;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthRoleDO;

/**
 * @author wanshao create time is 2021/1/5
 **/
public interface DmAuthRoleMapper extends BaseMapper<DmAuthRoleDO> {

    List<DmAuthRoleDO> queryByOwnerUid(String uid);

    List<DmAuthRoleDO> queryByRoleName(String uid, String roleName);

    DmAuthRoleDO lockById(long roleId);

    int updateRole(long roleId, String roleName, String newLabels, String newResPaths);

    void updateInnerRoleByName(String roleName, String newLabels);

    List<DmAuthRoleDO> listByIds(List<Long> ids);
}
