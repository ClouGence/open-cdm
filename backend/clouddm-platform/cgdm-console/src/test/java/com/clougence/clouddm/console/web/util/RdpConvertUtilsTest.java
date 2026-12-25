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

import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.RDP_OPENAPI_CREDENTIAL_MANAGE;
import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.RDP_USER_READ;
import static org.junit.Assert.*;

import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.clougence.clouddm.console.web.model.vo.ListUserVO;
import com.clougence.clouddm.platform.dal.model.auth.AccountType;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthRoleDO;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;

public class RdpConvertUtilsTest {

    @Test
    public void listUserVoSeparatesCredentialVisibilityFromPreferenceToggle() {
        DmAuthUserDO primary = user(1L, "pri-1", AccountType.PRIMARY_ACCOUNT, null, 1L, false);
        DmAuthUserDO operator = user(2L, "sub-op", AccountType.SUB_ACCOUNT, 1L, 2L, false);
        DmAuthUserDO target = user(3L, "sub-target", AccountType.SUB_ACCOUNT, 1L, 3L, false);
        DmAuthUserDO noPermOperator = user(4L, "sub-noperm", AccountType.SUB_ACCOUNT, 1L, 3L, false);

        DmAuthRoleDO opRole = role(2L, "pri-1", List.of(RDP_USER_READ, RDP_OPENAPI_CREDENTIAL_MANAGE));
        DmAuthRoleDO targetRole = role(3L, "pri-1", List.of(RDP_USER_READ));
        Map<Long, DmAuthRoleDO> roleMap = Map.of(2L, opRole, 3L, targetRole);

        // Authorized operator with both switches OFF: buttons stay visible (disabled) instead of disappearing.
        ListUserVO disabledVo = RdpConvertUtils.convertToListUserVO(target, primary, operator, roleMap, false, false);
        assertTrue(disabledVo.isShowOpenApiCredentials());
        assertTrue(disabledVo.isShowMcpCredentials());
        assertFalse(disabledVo.isCanManageOpenApiCredentials());
        assertFalse(disabledVo.isCanManageMcpCredentials());

        // Authorized operator with OpenAPI ON and MCP OFF: OpenAPI active, MCP visible but disabled.
        ListUserVO mixedVo = RdpConvertUtils.convertToListUserVO(target, primary, operator, roleMap, true, false);
        assertTrue(mixedVo.isShowOpenApiCredentials());
        assertTrue(mixedVo.isCanManageOpenApiCredentials());
        assertTrue(mixedVo.isShowMcpCredentials());
        assertFalse(mixedVo.isCanManageMcpCredentials());

        // Unauthorized operator even when switches are ON: buttons remain hidden.
        ListUserVO unauthorizedVo = RdpConvertUtils.convertToListUserVO(target, primary, noPermOperator, roleMap, true, true);
        assertFalse(unauthorizedVo.isShowOpenApiCredentials());
        assertFalse(unauthorizedVo.isShowMcpCredentials());
        assertFalse(unauthorizedVo.isCanManageOpenApiCredentials());
        assertFalse(unauthorizedVo.isCanManageMcpCredentials());
    }

    private static DmAuthUserDO user(long id, String uid, AccountType type, Long parentId, Long roleId, boolean maintainer) {
        DmAuthUserDO user = new DmAuthUserDO();
        user.setId(id);
        user.setUid(uid);
        user.setAccountType(type);
        user.setParentId(parentId);
        user.setRoleId(roleId);
        user.setMaintainer(maintainer);
        user.setDisable(false);
        return user;
    }

    private static DmAuthRoleDO role(long id, String ownerUid, List<String> labels) {
        DmAuthRoleDO role = new DmAuthRoleDO();
        role.setId(id);
        role.setOwnerUid(ownerUid);
        role.setRoleName("role-" + id);
        role.setAliasName("role-" + id);
        role.setInnerTag(false);
        role.setRoleAuthLabels(labels);
        return role;
    }
}
