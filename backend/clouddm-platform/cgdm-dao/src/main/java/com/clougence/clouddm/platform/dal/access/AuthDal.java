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
package com.clougence.clouddm.platform.dal.access;

import com.clougence.clouddm.platform.dal.mapper.auth.*;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;

public interface AuthDal {

    String ROOT_USER_UID = "9999999999999999";

    DmAuthApprovalMapper approvalMapper();

    DmAuthCsrfTokenMapper csrfTokenMapper();

    DmAuthMfaChallengeMapper mfaChallengeMapper();

    DmAuthMFAMapper mfaMapper();

    DmAuthResMapper resMapper();

    DmAuthSessionMapper sessionMapper();

    DmOpenApiAuthMapper openApiAuthMapper();

    DmMcpCredentialMapper mcpCredentialMapper();

    DmAuthRoleMapper roleMapper();

    DmAuthUserMapper userMapper();

    DmAuthVerifyMapper verifyMapper();

    // ---------- dal service methods ----------

    DmAuthUserDO queryRootUser();

    boolean isRootUser(String uid);

    DmAuthUserDO queryLocalUserByLoginText(String loginText);
}
