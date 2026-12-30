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
package com.clougence.clouddm.console.web.component.config;

import java.util.*;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.crypt.CryptService;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.console.web.component.config.RootUserConfig.Fields;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.global.i18n.I18nRdpMsgKeys;
import com.clougence.clouddm.console.web.global.i18n.I18nUserConfigMsgKeys;
import com.clougence.clouddm.console.web.model.fo.UpsertUserConfigFO;
import com.clougence.clouddm.console.web.model.vo.RdpUserConfigVO;
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysUserConfDO;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.audit.SqlAuditExportConfig;
import com.clougence.clouddm.sdk.audit.SqlAuditExporterSpi;
import com.clougence.rdp.service.RdpNotifyService;
import com.clougence.rdp.service.model.UserConfigMO;
import com.clougence.utils.StringUtils;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class SqlAuditExportPluginConfigService implements PluginConfigService<SqlAuditExportConfig>, RdpNotifyService {

    private static final List<String> KAFKA_CONFIG_NAMES = List.of( //
            Fields.sqlAuditKafkaEnabled, //
            Fields.sqlAuditKafkaAddr, //
            Fields.sqlAuditKafkaTopic, //
            Fields.sqlAuditKafkaSecurityProtocol, //
            Fields.sqlAuditKafkaSaslMechanism, //
            Fields.sqlAuditKafkaUsername, //
            Fields.sqlAuditKafkaPassword, //
            Fields.sqlAuditKafkaTrustStoreMode, //
            Fields.sqlAuditKafkaTrustCertificatesPem //
    );

    private static final List<String> TRUST_CONFIG_NAMES = List.of( //
            Fields.sqlAuditKafkaSecurityProtocol, //
            Fields.sqlAuditKafkaTrustStoreMode, //
            Fields.sqlAuditKafkaTrustCertificatesPem //
    );

    private static final Set<String>  SASL_MECHANISMS    = Set.of("PLAIN", "SCRAM-SHA-256", "SCRAM-SHA-512");

    private static final String       JVM_DEFAULT        = "JVM_DEFAULT";

    private static final String       PKCS12             = "PKCS12";

    private final AuthDal             authDal;

    private final SystemDal           systemDal;

    @Override
    public void applyStatus(DmAuthUserDO owner, Collection<RdpUserConfigVO> configs) {
        boolean pluginAvailable = isPluginAvailable();
        boolean effectiveEnabled = pluginAvailable && owner != null && Boolean.TRUE.equals(owner.getAuditExportValid());
        for (RdpUserConfigVO config : configs) {
            if (!KAFKA_CONFIG_NAMES.contains(config.getConfigName())) {
                continue;
            }

            config.setPluginAvailable(pluginAvailable);
            config.setEffectiveEnabled(effectiveEnabled);
            if (!pluginAvailable) {
                config.setReadOnly(true);
            }
        }
    }

    @Override
    public String pluginName() {
        return SqlAuditExporterSpi.KAFKA_NAME;
    }

    @Override
    public List<String> configNames() {
        return KAFKA_CONFIG_NAMES;
    }

    @Override
    public List<String> unavailableConfigNames() {
        return isPluginAvailable() ? List.of() : configNames();
    }

    @Override
    public boolean isPluginAvailable() { return PluginManager.isReady() && PluginManager.findSpi(SqlAuditExporterSpi.class, pluginName()) != null; }

    public void requireAvailable() {
        if (!isPluginAvailable()) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.SQL_AUDIT_EXPORT_PLUGIN_UNAVAILABLE));
        }
    }

    /** Resolves the requested changes while the caller holds the primary account row lock. */
    Map<String, String> resolveConfigChanges(String ownerUid, UpsertUserConfigFO config, String trustCertificatesPem) {
        Map<String, String> changes = new LinkedHashMap<>();
        if (config.getUpdateConfigs() != null) {
            changes.putAll(config.getUpdateConfigs());
        }

        if (config.getNeedCreateConfigs() != null) {
            changes.putAll(config.getNeedCreateConfigs());
        }
        if (!KAFKA_CONFIG_NAMES.containsAll(changes.keySet()) || changes.containsKey(Fields.sqlAuditKafkaTrustCertificatesPem)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.SQL_AUDIT_EXPORT_CONFIG_FIELDS_INVALID));
        }
        if (StringUtils.isBlank(changes.get(Fields.sqlAuditKafkaPassword))) {
            changes.remove(Fields.sqlAuditKafkaPassword);
        }
        if (changes.isEmpty() && trustCertificatesPem == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nRdpMsgKeys.UPDATE_USER_CONFIG_PARAMS_ARE_EMPTY));
        }

        Map<String, DmSysUserConfDO> saved = configsByName(this.systemDal.userConfMapper().listByUidAndConfigNames(ownerUid, TRUST_CONFIG_NAMES));
        String protocol = securityProtocol(saved);
        if (changes.containsKey(Fields.sqlAuditKafkaSecurityProtocol)) {
            protocol = StringUtils.trim(changes.get(Fields.sqlAuditKafkaSecurityProtocol));
            if (!isSupportedProtocol(protocol)) {
                throw invalidConfigValue(I18nUserConfigMsgKeys.SQL_AUDIT_KAFKA_SECURITY_PROTOCOL);
            }
        }
        String mode = trustStoreMode(saved);
        if (changes.containsKey(Fields.sqlAuditKafkaTrustStoreMode)) {
            mode = StringUtils.trim(changes.get(Fields.sqlAuditKafkaTrustStoreMode));
            if (!JVM_DEFAULT.equals(mode) && !PKCS12.equals(mode)) {
                throw invalidConfigValue(I18nUserConfigMsgKeys.SQL_AUDIT_KAFKA_TRUST_STORE_MODE);
            }
        }

        boolean hasSavedCertificates = StringUtils.isNotBlank(configValue(saved, Fields.sqlAuditKafkaTrustCertificatesPem));
        if (trustCertificatesPem != null) {
            if (!usesTls(protocol) || !PKCS12.equals(mode)) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.SQL_AUDIT_EXPORT_TRUST_STORE_REQUIRES_PKCS12_TLS));
            }
            changes.put(Fields.sqlAuditKafkaTrustCertificatesPem, trustCertificatesPem);
        } else if (usesTls(protocol) && PKCS12.equals(mode) && !hasSavedCertificates) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.SQL_AUDIT_EXPORT_TRUST_STORE_FILE_REQUIRED));
        } else if (JVM_DEFAULT.equals(mode) && changes.containsKey(Fields.sqlAuditKafkaTrustStoreMode) && hasSavedCertificates) {
            changes.put(Fields.sqlAuditKafkaTrustCertificatesPem, null);
        }
        return changes;
    }

    @Override
    public void notifyUserConfig(String ownerUid, List<UserConfigMO> configList) {
        if (configList.stream().noneMatch(config -> KAFKA_CONFIG_NAMES.contains(config.getConfig()))) {
            return;
        }

        requireAvailable();
        Map<String, DmSysUserConfDO> configs = configsByName(this.systemDal.userConfMapper().listByUidAndConfigNames(ownerUid, KAFKA_CONFIG_NAMES));
        this.authDal.userMapper().updateAuditExportValid(ownerUid, isDeliveryConfigured(configs, securityProtocol(configs)));
    }

    @Override
    public Optional<SqlAuditExportConfig> findEnabledConfig(String primaryUid) {
        if (!isPluginAvailable()) {
            return Optional.empty();
        }

        List<DmSysUserConfDO> records = this.systemDal.userConfMapper().listValidSqlAuditExportConfigs(primaryUid, KAFKA_CONFIG_NAMES);
        if (records.isEmpty()) {
            return Optional.empty();
        }

        Map<String, DmSysUserConfDO> configs = configsByName(records);
        String protocol = securityProtocol(configs);
        String mechanism = null;
        String username = null;
        String password = null;
        if (usesSasl(protocol)) {
            mechanism = configValue(configs, Fields.sqlAuditKafkaSaslMechanism);
            username = configValue(configs, Fields.sqlAuditKafkaUsername);
            password = CryptService.INSTANCE.decryptUseDefaultKeyAndSalt(configValue(configs, Fields.sqlAuditKafkaPassword));
        }

        String trustCertificatesPem = null;
        if (usesTls(protocol) && PKCS12.equals(trustStoreMode(configs))) {
            trustCertificatesPem = CryptService.INSTANCE.decryptUseDefaultKeyAndSalt(configValue(configs, Fields.sqlAuditKafkaTrustCertificatesPem));
        }

        return Optional.of(new SqlAuditExportConfig(configValue(configs, Fields.sqlAuditKafkaAddr),
            configValue(configs, Fields.sqlAuditKafkaTopic),
            protocol,
            mechanism,
            username,
            password,
            trustCertificatesPem));
    }

    private static Map<String, DmSysUserConfDO> configsByName(List<DmSysUserConfDO> records) {
        Map<String, DmSysUserConfDO> configs = new HashMap<>();
        for (DmSysUserConfDO config : records) {
            configs.put(config.getConfigName(), config);
        }
        return configs;
    }

    private static boolean isDeliveryConfigured(Map<String, DmSysUserConfDO> configs, String protocol) {
        if (!Boolean.parseBoolean(configValue(configs, Fields.sqlAuditKafkaEnabled)) || StringUtils.isBlank(configValue(configs, Fields.sqlAuditKafkaAddr))
            || StringUtils.isBlank(configValue(configs, Fields.sqlAuditKafkaTopic)) || !isSupportedProtocol(protocol)) {
            return false;
        }

        if (usesTls(protocol)) {
            String mode = trustStoreMode(configs);
            if (!JVM_DEFAULT.equals(mode) && (!PKCS12.equals(mode) || StringUtils.isBlank(configValue(configs, Fields.sqlAuditKafkaTrustCertificatesPem)))) {
                return false;
            }
        }
        if (!usesSasl(protocol)) {
            return true;
        }

        String mechanism = configValue(configs, Fields.sqlAuditKafkaSaslMechanism);
        return mechanism != null && SASL_MECHANISMS.contains(mechanism) && StringUtils.isNotBlank(configValue(configs, Fields.sqlAuditKafkaUsername))
               && StringUtils.isNotBlank(configValue(configs, Fields.sqlAuditKafkaPassword));
    }

    private static String securityProtocol(Map<String, DmSysUserConfDO> configs) {
        DmSysUserConfDO savedProtocol = configs.get(Fields.sqlAuditKafkaSecurityProtocol);
        if (savedProtocol == null) {
            return "PLAINTEXT";
        }
        return savedProtocol.getConfigValue();
    }

    private static boolean usesSasl(String protocol) {
        return "SASL_PLAINTEXT".equals(protocol) || "SASL_SSL".equals(protocol);
    }

    private static boolean usesTls(String protocol) {
        return "SSL".equals(protocol) || "SASL_SSL".equals(protocol);
    }

    private static boolean isSupportedProtocol(String protocol) {
        return "PLAINTEXT".equals(protocol) || usesTls(protocol) || "SASL_PLAINTEXT".equals(protocol);
    }

    private static String trustStoreMode(Map<String, DmSysUserConfDO> configs) {
        return StringUtils.defaultIfBlank(configValue(configs, Fields.sqlAuditKafkaTrustStoreMode), JVM_DEFAULT);
    }

    private static ErrorMessageException invalidConfigValue(I18nUserConfigMsgKeys label) {
        return new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.SYS_CONFIG_VERIFICATION_ERROR, DmI18nUtils.getMessage(label)));
    }

    private static String configValue(Map<String, DmSysUserConfDO> configs, String configName) {
        DmSysUserConfDO config = configs.get(configName);
        if (config == null) {
            return null;
        }
        return config.getConfigValue();
    }
}
