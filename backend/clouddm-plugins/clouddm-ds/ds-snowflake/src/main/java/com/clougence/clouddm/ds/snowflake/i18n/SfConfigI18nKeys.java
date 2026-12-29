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
package com.clougence.clouddm.ds.snowflake.i18n;

import com.clougence.clouddm.base.metadata.ds.ConfigI18nKey;
import com.clougence.utils.i18n.I18nResource;

@I18nResource("/META-INF/clougence/i18n/sf-config")
public interface SfConfigI18nKeys extends ConfigI18nKey {

    String CONFIG_SF_HOST_LABEL                   = "CONFIG_SF_HOST_LABEL";
    String CONFIG_SF_HOST_DESC                    = "CONFIG_SF_HOST_DESC";

    String CONFIG_SF_AUTH_TYPE_LABEL              = "CONFIG_SF_AUTH_TYPE_LABEL";
    String CONFIG_SF_AUTH_TYPE_DESC               = "CONFIG_SF_AUTH_TYPE_DESC";
    String CONFIG_SF_AUTH_TYPE_PAT                = "CONFIG_SF_AUTH_TYPE_PAT";
    String CONFIG_SF_AUTH_TYPE_KEY_PAIR           = "CONFIG_SF_AUTH_TYPE_KEY_PAIR";
    String CONFIG_SF_AUTH_TYPE_PASSWORD           = "CONFIG_SF_AUTH_TYPE_PASSWORD";

    String CONFIG_SF_PAT_LABEL                    = "CONFIG_SF_PAT_LABEL";
    String CONFIG_SF_PAT_DESC                     = "CONFIG_SF_PAT_DESC";
    String CONFIG_SF_PRIVATE_KEY_LABEL            = "CONFIG_SF_PRIVATE_KEY_LABEL";
    String CONFIG_SF_PRIVATE_KEY_DESC             = "CONFIG_SF_PRIVATE_KEY_DESC";
    String CONFIG_SF_PRIVATE_KEY_PASSPHRASE_LABEL = "CONFIG_SF_PRIVATE_KEY_PASSPHRASE_LABEL";
    String CONFIG_SF_PRIVATE_KEY_PASSPHRASE_DESC  = "CONFIG_SF_PRIVATE_KEY_PASSPHRASE_DESC";

    String CONFIG_SF_WAREHOUSE_LABEL              = "CONFIG_SF_WAREHOUSE_LABEL";
    String CONFIG_SF_WAREHOUSE_DESC               = "CONFIG_SF_WAREHOUSE_DESC";
    String CONFIG_SF_ROLE_LABEL                   = "CONFIG_SF_ROLE_LABEL";
    String CONFIG_SF_ROLE_DESC                    = "CONFIG_SF_ROLE_DESC";
    String CONFIG_SF_DATABASE_LABEL               = "CONFIG_SF_DATABASE_LABEL";
    String CONFIG_SF_DATABASE_DESC                = "CONFIG_SF_DATABASE_DESC";

    String CONFIG_SF_URL_LABEL                    = "CONFIG_SF_URL_LABEL";
    String CONFIG_SF_URL_DESC                     = "CONFIG_SF_URL_DESC";
    String CONFIG_SF_LOGIN_TIMEOUT_SEC_LABEL      = "CONFIG_SF_LOGIN_TIMEOUT_SEC_LABEL";
    String CONFIG_SF_LOGIN_TIMEOUT_SEC_DESC       = "CONFIG_SF_LOGIN_TIMEOUT_SEC_DESC";
    String CONFIG_SF_NETWORK_TIMEOUT_SEC_LABEL    = "CONFIG_SF_NETWORK_TIMEOUT_SEC_LABEL";
    String CONFIG_SF_NETWORK_TIMEOUT_SEC_DESC     = "CONFIG_SF_NETWORK_TIMEOUT_SEC_DESC";
    String CONFIG_SF_STATEMENT_TIMEOUT_SEC_LABEL  = "CONFIG_SF_STATEMENT_TIMEOUT_SEC_LABEL";
    String CONFIG_SF_STATEMENT_TIMEOUT_SEC_DESC   = "CONFIG_SF_STATEMENT_TIMEOUT_SEC_DESC";

    String CONFIG_SF_RESULT_FORMAT_LABEL          = "CONFIG_SF_RESULT_FORMAT_LABEL";
    String CONFIG_SF_RESULT_FORMAT_DESC           = "CONFIG_SF_RESULT_FORMAT_DESC";
    String CONFIG_SF_RESULT_FORMAT_AUTO           = "CONFIG_SF_RESULT_FORMAT_AUTO";
    String CONFIG_SF_RESULT_FORMAT_ARROW          = "CONFIG_SF_RESULT_FORMAT_ARROW";
    String CONFIG_SF_RESULT_FORMAT_JSON           = "CONFIG_SF_RESULT_FORMAT_JSON";

    String CONFIG_SF_DECODE_ERROR                 = "CONFIG_SF_DECODE_ERROR";
    String CONFIG_SF_TIMEOUT_ERROR                = "CONFIG_SF_TIMEOUT_ERROR";
    String CONFIG_SF_URL_ERROR                    = "CONFIG_SF_URL_ERROR";
    String CONFIG_SF_URL_SSH_ERROR                = "CONFIG_SF_URL_SSH_ERROR";
    String CONFIG_SF_AUTH_CONFIG_ERROR            = "CONFIG_SF_AUTH_CONFIG_ERROR";
    String CONFIG_SF_PRIVATE_KEY_ERROR            = "CONFIG_SF_PRIVATE_KEY_ERROR";
    String CONFIG_SF_ISOLATION_UNSUPPORTED        = "CONFIG_SF_ISOLATION_UNSUPPORTED";
    String CONFIG_SF_READONLY_UNSUPPORTED         = "CONFIG_SF_READONLY_UNSUPPORTED";
    String CONFIG_SF_CANCEL_IN_PROGRESS           = "CONFIG_SF_CANCEL_IN_PROGRESS";
}
