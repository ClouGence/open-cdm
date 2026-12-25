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
package com.clougence.clouddm.console.web.model.vo;

import com.clougence.clouddm.platform.dal.model.auth.AccountBindType;
import com.clougence.clouddm.platform.dal.model.auth.MfaStatus;

import lombok.Getter;
import lombok.Setter;

/**
 * @author bucketli 2021/1/8 21:42
 */
@Getter
@Setter
public class ListUserVO {

    private String          uid;

    private String          email;

    private String          username;

    private String          phone;

    private String          account;

    private AccountBindType bindType;

    private String          bindAccount;

    private boolean         allowLocal;

    private Long            roleId;

    private String          roleName;

    private boolean         innerRole;

    private boolean         disable;

    private boolean         loginLocked;

    private String          lastTryLoginTime;

    private boolean         useMfa;

    private MfaStatus       mfaStatus;

    private String          mfaAccountType;

    private boolean         canManageOpenApiCredentials;

    private boolean         canManageMcpCredentials;

    private boolean         showOpenApiCredentials;

    private boolean         showMcpCredentials;
}
