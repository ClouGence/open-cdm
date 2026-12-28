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
package com.clougence.clouddm.ds.snowflake.dsconf;

import java.util.Properties;

import com.clougence.clouddm.base.metadata.ds.ConfigDef;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.base.metadata.ds.DsConfigGroup;
import com.clougence.clouddm.ds.snowflake.i18n.SfConfigI18nKeys;
import com.clougence.clouddm.sdk.execute.dsconf.Serialization;
import com.clougence.clouddm.sdk.execute.dsconf.capability.ClientTimeZoneExtProperties;
import com.clougence.drivers.DsConfigKeys;
import com.clougence.utils.StringUtils;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import lombok.Getter;
import lombok.Setter;
import lombok.experimental.FieldNameConstants;

@Getter
@Setter
@FieldNameConstants
@Serialization(provider = SfSerializationSpi.PROVIDER_NAME)
@JsonIgnoreProperties(ignoreUnknown = true)
public class SfConfig extends DataSourceConfig implements ClientTimeZoneExtProperties {

    // ------------------------------------------------------------------------------------------------------------------------ GENERAL
    @ConfigDef(name = Fields.authType, defaultValue = "PAT", //
            group = DsConfigGroup.GENERAL, labelKey = SfConfigI18nKeys.CONFIG_SF_AUTH_TYPE_LABEL, descKey = SfConfigI18nKeys.CONFIG_SF_AUTH_TYPE_DESC, readOnly = false)
    private String  authType;
    @ConfigDef(name = Fields.privateKey, //
            group = DsConfigGroup.GENERAL, labelKey = SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_LABEL, descKey = SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_DESC, isSecret = true, readOnly = false)
    private String  privateKey;
    @ConfigDef(name = Fields.privateKeyPassphrase, //
            group = DsConfigGroup.GENERAL, labelKey = SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_PASSPHRASE_LABEL, descKey = SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_PASSPHRASE_DESC, isSecret = true, readOnly = false)
    private String  privateKeyPassphrase;
    @ConfigDef(name = Fields.warehouse, //
            group = DsConfigGroup.GENERAL, labelKey = SfConfigI18nKeys.CONFIG_SF_WAREHOUSE_LABEL, descKey = SfConfigI18nKeys.CONFIG_SF_WAREHOUSE_DESC, readOnly = false)
    private String  warehouse;
    @ConfigDef(name = Fields.role, //
            group = DsConfigGroup.GENERAL, labelKey = SfConfigI18nKeys.CONFIG_SF_ROLE_LABEL, descKey = SfConfigI18nKeys.CONFIG_SF_ROLE_DESC, readOnly = false)
    private String  role;
    @ConfigDef(name = Fields.defaultCatalog, //
            group = DsConfigGroup.GENERAL, labelKey = SfConfigI18nKeys.CONFIG_SF_DATABASE_LABEL, descKey = SfConfigI18nKeys.CONFIG_SF_DATABASE_DESC, readOnly = false)
    private String  defaultCatalog;
    @ConfigDef(name = Fields.defaultSchema, //
            group = DsConfigGroup.GENERAL, labelKey = SfConfigI18nKeys.CONFIG_RDB_DEFAULT_SCHEMA_LABEL, descKey = SfConfigI18nKeys.CONFIG_RDB_DEFAULT_SCHEMA_DESC, readOnly = false)
    private String  defaultSchema;

    // ------------------------------------------------------------------------------------------------------------------------ OPTIONS
    @ConfigDef(name = ClientTimeZoneExtProperties.CLIENT_TIME_ZONE_FIELD, //
            group = DsConfigGroup.OPTIONS, labelKey = SfConfigI18nKeys.CONFIG_RDB_CLIENT_TIME_ZONE_LABEL, descKey = SfConfigI18nKeys.CONFIG_RDB_CLIENT_TIME_ZONE_DESC, readOnly = false)
    private String  clientTimeZone;

    // ------------------------------------------------------------------------------------------------------------------------ ADVANCED
    @ConfigDef(name = Fields.jdbcUrl, //
            group = DsConfigGroup.ADVANCED, labelKey = SfConfigI18nKeys.CONFIG_SF_URL_LABEL, descKey = SfConfigI18nKeys.CONFIG_SF_URL_DESC, readOnly = false)
    private String  jdbcUrl;
    @ConfigDef(name = Fields.loginTimeoutSec, defaultValue = "30", //
            group = DsConfigGroup.ADVANCED, labelKey = SfConfigI18nKeys.CONFIG_SF_LOGIN_TIMEOUT_SEC_LABEL, descKey = SfConfigI18nKeys.CONFIG_SF_LOGIN_TIMEOUT_SEC_DESC, readOnly = false)
    private Integer loginTimeoutSec;
    @ConfigDef(name = Fields.networkTimeoutSec, defaultValue = "60", //
            group = DsConfigGroup.ADVANCED, labelKey = SfConfigI18nKeys.CONFIG_SF_NETWORK_TIMEOUT_SEC_LABEL, descKey = SfConfigI18nKeys.CONFIG_SF_NETWORK_TIMEOUT_SEC_DESC, readOnly = false)
    private Integer networkTimeoutSec;
    @ConfigDef(name = Fields.statementTimeoutSec, defaultValue = "300", //
            group = DsConfigGroup.ADVANCED, labelKey = SfConfigI18nKeys.CONFIG_SF_STATEMENT_TIMEOUT_SEC_LABEL, descKey = SfConfigI18nKeys.CONFIG_SF_STATEMENT_TIMEOUT_SEC_DESC, readOnly = false)
    private Integer statementTimeoutSec;
    @ConfigDef(name = Fields.resultFormat, defaultValue = "AUTO", //
            group = DsConfigGroup.ADVANCED, labelKey = SfConfigI18nKeys.CONFIG_SF_RESULT_FORMAT_LABEL, descKey = SfConfigI18nKeys.CONFIG_SF_RESULT_FORMAT_DESC, readOnly = false)
    private String  resultFormat;

    public SfConfig(){
        setDataSourceType(DataSourceType.Snowflake);
    }

    @Override
    public Properties asDriverProperties() {
        Properties properties = new Properties();
        properties.setProperty(DsConfigKeys.ID.getConfigKey(), safeStr(this.getInstanceId()));
        properties.setProperty(DsConfigKeys.HOST.getConfigKey(), safeStr(this.getHost()));
        properties.setProperty(DsConfigKeys.USER.getConfigKey(), safeStr(this.getUserName()));
        properties.setProperty(DsConfigKeys.PASSWORD.getConfigKey(), safeStr(this.getPassword()));
        properties.setProperty(DsConfigKeys.DEFAULT_DATABASE.getConfigKey(), safeStr(this.getDefaultCatalog()));
        properties.setProperty(DsConfigKeys.DEFAULT_SCHEMA.getConfigKey(), safeStr(this.getDefaultSchema()));
        properties.setProperty(DsConfigKeys.CUSTOM_URL.getConfigKey(), safeStr(this.getJdbcUrl()));
        properties.setProperty(DsConfigKeys.AUTO_COMMIT.getConfigKey(), safeStr(StringUtils.toString(this.getAutoCommit())));
        properties.setProperty(DsConfigKeys.CLIENT_TIME_ZONE.getConfigKey(), safeStr(this.getClientTimeZone()));
        properties.setProperty(DsConfigKeys.LOGIN_TIMEOUT_MS.getConfigKey(), toLoginTimeoutMillis(this.getLoginTimeoutSec()));
        properties.setProperty(DsConfigKeys.SO_TIMEOUT_SEC.getConfigKey(), safeStr(StringUtils.toString(this.getNetworkTimeoutSec())));
        properties.setProperty(DsConfigKeys.SF_WAREHOUSE.getConfigKey(), safeStr(this.getWarehouse()));
        properties.setProperty(DsConfigKeys.SF_ROLE.getConfigKey(), safeStr(this.getRole()));
        properties.setProperty(DsConfigKeys.SF_AUTH_TYPE.getConfigKey(), safeStr(this.getAuthType()));
        properties.setProperty(DsConfigKeys.SF_PRIVATE_KEY.getConfigKey(), safeStr(this.getPrivateKey()));
        properties.setProperty(DsConfigKeys.SF_PRIVATE_KEY_PASSPHRASE.getConfigKey(), safeStr(this.getPrivateKeyPassphrase()));
        properties.setProperty(DsConfigKeys.SF_RESULT_FORMAT.getConfigKey(), safeStr(this.getResultFormat()));
        properties.setProperty(DsConfigKeys.SF_STATEMENT_TIMEOUT_SEC.getConfigKey(), safeStr(StringUtils.toString(this.getStatementTimeoutSec())));
        properties.setProperty(DataSourceConfig.Fields.sshProxyEnabled, Boolean.toString(Boolean.TRUE.equals(this.getSshProxyEnabled())));
        return properties;
    }

    private static String toLoginTimeoutMillis(Integer loginTimeoutSec) {
        if (loginTimeoutSec == null) {
            return "";
        }
        return Long.toString(loginTimeoutSec.longValue() * 1000L);
    }
}
