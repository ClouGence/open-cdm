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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.clougence.clouddm.base.metadata.ds.*;
import com.clougence.clouddm.base.metadata.ui.form.UiPanel;
import com.clougence.clouddm.base.metadata.ui.form.UiPanelField;
import com.clougence.clouddm.base.metadata.ui.form.UiPanelFieldType;
import com.clougence.clouddm.base.metadata.ui.form.UiUtils;
import com.clougence.clouddm.base.metadata.ui.form.value.FieldOptionValueDef;
import com.clougence.clouddm.base.metadata.ui.form.value.ValueDef;
import com.clougence.clouddm.ds.snowflake.i18n.SfConfigI18nKeys;
import com.clougence.clouddm.dsfamily.dsconf.AbstractDsConfigSpi;
import com.clougence.clouddm.sdk.execute.dsconf.capability.ClientTimeZoneExtProperties;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.utils.StringUtils;

public class SfConfigSpi extends AbstractDsConfigSpi {

    private static final int                 DEFAULT_LOGIN_TIMEOUT_SEC     = 30;
    private static final int                 DEFAULT_NETWORK_TIMEOUT_SEC   = 60;
    private static final int                 DEFAULT_STATEMENT_TIMEOUT_SEC = 300;
    private static final int                 MAX_TIMEOUT_SEC               = Integer.MAX_VALUE / 1000;
    private static final Map<String, Object> DESCRIPTION_AS_POPOVER        = Map.of("descriptionAsPopover", true);

    @Override
    public String defaultPort() {
        return "443";
    }

    @Override
    public Class<? extends DataSourceConfig> newConfig() {
        return SfConfig.class;
    }

    @Override
    public DataSourceConfig fillConfig(DataSourceConfig dsConfig, Map<String, String> defaultConfig) {
        SfConfig config = (SfConfig) dsConfig;

        SfAuthType authType = SfAuthType.parse(defaultConfig.get(SfConfig.Fields.authType));
        if (authType == null) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_AUTH_CONFIG_ERROR);
        }

        SfResultFormat resultFormat = SfResultFormat.parse(defaultConfig.get(SfConfig.Fields.resultFormat));
        if (resultFormat == null) {
            resultFormat = SfResultFormat.AUTO;
        }

        int loginTimeoutSec = parseTimeoutSec(defaultConfig.get(SfConfig.Fields.loginTimeoutSec), DEFAULT_LOGIN_TIMEOUT_SEC);
        int networkTimeoutSec = parseTimeoutSec(defaultConfig.get(SfConfig.Fields.networkTimeoutSec), DEFAULT_NETWORK_TIMEOUT_SEC);
        int statementTimeoutSec = parseTimeoutSec(defaultConfig.get(SfConfig.Fields.statementTimeoutSec), DEFAULT_STATEMENT_TIMEOUT_SEC);

        config.setAuthType(authType.name());
        config.setPrivateKey(defaultConfig.get(SfConfig.Fields.privateKey));
        config.setPrivateKeyPassphrase(defaultConfig.get(SfConfig.Fields.privateKeyPassphrase));
        config.setWarehouse(StringUtils.trimToNull(defaultConfig.get(SfConfig.Fields.warehouse)));
        config.setRole(StringUtils.trimToNull(defaultConfig.get(SfConfig.Fields.role)));
        config.setDefaultCatalog(StringUtils.trimToNull(defaultConfig.get(SfConfig.Fields.defaultCatalog)));
        config.setDefaultSchema(StringUtils.trimToNull(defaultConfig.get(SfConfig.Fields.defaultSchema)));
        config.setClientTimeZone(StringUtils.trimToNull(defaultConfig.get(ClientTimeZoneExtProperties.CLIENT_TIME_ZONE_FIELD)));
        config.setJdbcUrl(StringUtils.trimToNull(defaultConfig.get(SfConfig.Fields.jdbcUrl)));
        config.setLoginTimeoutSec(loginTimeoutSec);
        config.setNetworkTimeoutSec(networkTimeoutSec);
        config.setStatementTimeoutSec(statementTimeoutSec);
        config.setResultFormat(resultFormat.name());
        return config;
    }

    @Override
    public List<SecurityType> securityTypes() {
        return List.of(SecurityType.USER_PASSWD, SecurityType.ONLY_USER);
    }

    @Override
    public boolean supportSSL() {
        // Snowflake always enforces HTTPS TLS 1.2+ on port 443.
        return false;
    }

    @Override
    public List<SslMode> sslModeSet() {
        return List.of();
    }

    @Override
    public boolean supportSSH() {
        return true;
    }

    @Override
    public boolean supportTx() {
        return true;
    }

    @Override
    public void customizePanels(Map<DsConfigGroup, UiPanel> panels) {
        customizeGeneralPanel(panels.get(DsConfigGroup.GENERAL));
        customizeAdvancedPanel(panels.get(DsConfigGroup.ADVANCED));
    }

    @Override
    public Map<String, String> configMapFromUi(Map<String, String> configMap, Map<String, String> uiMap) {
        if (uiMap == null || !uiMap.containsKey(SfConfig.Fields.authType)) {
            return Map.of();
        }

        SfAuthType authType = SfAuthType.parse(uiMap.get(SfConfig.Fields.authType));
        if (authType == null) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_AUTH_CONFIG_ERROR);
        }

        Map<String, String> mapped = new LinkedHashMap<>();
        mapped.put(SfConfig.Fields.authType, authType.name());
        if (authType == SfAuthType.KEY_PAIR) {
            mapped.put(DataSourceConfig.Fields.securityType, SecurityType.ONLY_USER.name());
            mapped.put(DataSourceConfig.Fields.password, "");
        } else {
            mapped.put(DataSourceConfig.Fields.securityType, SecurityType.USER_PASSWD.name());
            mapped.put(SfConfig.Fields.privateKey, "");
            mapped.put(SfConfig.Fields.privateKeyPassphrase, "");
        }
        return mapped;
    }

    private void customizeGeneralPanel(UiPanel general) {
        if (general == null) {
            return;
        }

        UiPanelField hostField = general.findField(DataSourceConfig.Fields.host);
        if (hostField != null) {
            hostField.setTitleI18N(SfConfigI18nKeys.CONFIG_SF_HOST_LABEL);
            hostField.setDescI18N(SfConfigI18nKeys.CONFIG_SF_HOST_DESC);
            hostField.setProps(DESCRIPTION_AS_POPOVER);
        }

        UiPanelField securityTypeField = general.findField(DataSourceConfig.Fields.securityType);
        UiPanelField authTypeField = general.findField(SfConfig.Fields.authType);
        UiPanelField privateKeyField = general.findField(SfConfig.Fields.privateKey);
        UiPanelField passphraseField = general.findField(SfConfig.Fields.privateKeyPassphrase);
        if (securityTypeField != null && authTypeField != null) {
            UiPanelField userTemplate = findChildInSecurityOptions(securityTypeField, DataSourceConfig.Fields.userName);
            UiPanelField passwordTemplate = findChildInSecurityOptions(securityTypeField, DataSourceConfig.Fields.password);

            general.removeField(DataSourceConfig.Fields.securityType);
            general.removeField(SfConfig.Fields.authType);
            general.removeField(SfConfig.Fields.privateKey);
            general.removeField(SfConfig.Fields.privateKeyPassphrase);

            String defaultAuth = stringDefaultValue(authTypeField);
            if (SfAuthType.parse(defaultAuth) == null) {
                defaultAuth = SfAuthType.PAT.name();
            }

            FieldOptionValueDef patOption = UiUtils.fieldOptionDef(SfConfigI18nKeys.CONFIG_SF_AUTH_TYPE_PAT, SfAuthType.PAT.name());
            patOption.addField(copyUserField(userTemplate));
            patOption
                .addField(copySecretField(passwordTemplate, DataSourceConfig.Fields.password, SfConfigI18nKeys.CONFIG_SF_PAT_LABEL, SfConfigI18nKeys.CONFIG_SF_PAT_DESC, true));

            FieldOptionValueDef keyPairOption = UiUtils.fieldOptionDef(SfConfigI18nKeys.CONFIG_SF_AUTH_TYPE_KEY_PAIR, SfAuthType.KEY_PAIR.name());
            keyPairOption.addField(copyUserField(userTemplate));
            keyPairOption
                .addField(copySecretField(privateKeyField, SfConfig.Fields.privateKey, SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_LABEL, SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_DESC, true));
            keyPairOption
                .addField(copySecretField(passphraseField, SfConfig.Fields.privateKeyPassphrase, SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_PASSPHRASE_LABEL, SfConfigI18nKeys.CONFIG_SF_PRIVATE_KEY_PASSPHRASE_DESC, false));

            FieldOptionValueDef passwordOption = UiUtils.fieldOptionDef(SfConfigI18nKeys.CONFIG_SF_AUTH_TYPE_PASSWORD, SfAuthType.PASSWORD.name());
            passwordOption.addField(copyUserField(userTemplate));
            passwordOption
                .addField(copySecretField(passwordTemplate, DataSourceConfig.Fields.password, ConfigI18nKey.CONFIG_RDB_PASSWORD_LABEL, ConfigI18nKey.CONFIG_RDB_PASSWORD_DESC, true));

            authTypeField.setType(UiPanelFieldType.Options);
            authTypeField.setRequire(true);
            authTypeField.setDefaultValue(UiUtils.strValueDef(defaultAuth));
            authTypeField.setOptions(List.of(patOption, keyPairOption, passwordOption));
            authTypeField.setProps(DESCRIPTION_AS_POPOVER);

            general.afterAddField(authTypeField, DataSourceConfig.Fields.host);
        }

        enableDescriptionPopovers(general, List.of(SfConfig.Fields.warehouse, SfConfig.Fields.role, SfConfig.Fields.defaultCatalog, SfConfig.Fields.defaultSchema));
    }

    private void customizeAdvancedPanel(UiPanel advanced) {
        if (advanced == null) {
            return;
        }

        UiPanelField resultFormatField = advanced.findField(SfConfig.Fields.resultFormat);
        if (resultFormatField != null) {
            String defaultFormat = stringDefaultValue(resultFormatField);
            if (SfResultFormat.parse(defaultFormat) == null) {
                defaultFormat = SfResultFormat.AUTO.name();
            }

            resultFormatField.setType(UiPanelFieldType.Options);
            resultFormatField.setDefaultValue(UiUtils.strValueDef(defaultFormat));
            resultFormatField.setOptions(List.of(UiUtils.fieldOptionDef(SfConfigI18nKeys.CONFIG_SF_RESULT_FORMAT_AUTO, SfResultFormat.AUTO.name()), UiUtils
                .fieldOptionDef(SfConfigI18nKeys.CONFIG_SF_RESULT_FORMAT_ARROW, SfResultFormat.ARROW.name()), UiUtils
                    .fieldOptionDef(SfConfigI18nKeys.CONFIG_SF_RESULT_FORMAT_JSON, SfResultFormat.JSON.name())));
        }

        enableDescriptionPopovers(advanced, List
            .of(SfConfig.Fields.jdbcUrl, SfConfig.Fields.loginTimeoutSec, SfConfig.Fields.networkTimeoutSec, SfConfig.Fields.statementTimeoutSec, SfConfig.Fields.resultFormat));
    }

    private static void enableDescriptionPopovers(UiPanel panel, List<String> fieldNames) {
        for (String fieldName : fieldNames) {
            UiPanelField field = panel.findField(fieldName);
            if (field != null) {
                field.setProps(DESCRIPTION_AS_POPOVER);
            }
        }
    }

    private static UiPanelField findChildInSecurityOptions(UiPanelField securityField, String targetFieldName) {
        if (securityField.getOptions() == null) {
            return null;
        }

        for (ValueDef option : securityField.getOptions()) {
            if (!(option instanceof FieldOptionValueDef optionDef) || optionDef.getChildren() == null) {
                continue;
            }

            for (UiPanelField child : optionDef.getChildren()) {
                if (child != null && targetFieldName.equals(child.getField())) {
                    return child;
                }
            }
        }
        return null;
    }

    private static UiPanelField copyUserField(UiPanelField template) {
        String defaultVal = stringDefaultValue(template);
        return UiPanelField.builder()
            .field(DataSourceConfig.Fields.userName)
            .type(UiPanelFieldType.Input)
            .require(true)
            .readOnly(template != null && template.isReadOnly())
            .defaultValue(UiUtils.strValueDef(defaultVal == null ? "" : defaultVal))
            .titleI18N(ConfigI18nKey.CONFIG_RDB_USERNAME_LABEL)
            .descI18N(ConfigI18nKey.CONFIG_RDB_USERNAME_DESC)
            .build();
    }

    // Keep secret fields as Password type so edit mode allows leaving saved secrets blank.
    private static UiPanelField copySecretField(UiPanelField template, String fieldName, String titleKey, String descKey, boolean required) {
        return UiPanelField.builder()
            .field(fieldName)
            .type(UiPanelFieldType.Password)
            .require(required)
            .readOnly(template != null && template.isReadOnly())
            .defaultValue(UiUtils.strValueDef(""))
            .props(DESCRIPTION_AS_POPOVER)
            .titleI18N(titleKey)
            .descI18N(descKey)
            .build();
    }

    private static String stringDefaultValue(UiPanelField field) {
        if (field == null || field.getDefaultValue() == null || field.getDefaultValue().asValue() == null) {
            return null;
        }

        return String.valueOf(field.getDefaultValue().asValue());
    }

    private static int parseTimeoutSec(String rawValue, int defaultValue) {
        if (StringUtils.isBlank(rawValue)) {
            return defaultValue;
        }

        try {
            int parsed = Integer.parseInt(rawValue.trim());
            if (parsed < 0 || parsed > MAX_TIMEOUT_SEC) {
                throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_TIMEOUT_ERROR);
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_TIMEOUT_ERROR);
        }
    }
}
