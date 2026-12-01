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
import com.clougence.clouddm.console.web.component.config.RootUserConfig.Fields;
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

    private static final List<String> KAFKA_CONFIG_NAMES = List
        .of(Fields.sqlAuditKafkaEnabled, Fields.sqlAuditKafkaAddr, Fields.sqlAuditKafkaTopic, Fields.sqlAuditKafkaSecurityProtocol, Fields.sqlAuditKafkaSaslMechanism, Fields.sqlAuditKafkaUsername, Fields.sqlAuditKafkaPassword, Fields.sqlAuditKafkaTrustStoreMode, Fields.sqlAuditKafkaTrustCertificatesPem);
    private static final Set<String>  SASL_MECHANISMS    = Set.of("PLAIN", "SCRAM-SHA-256", "SCRAM-SHA-512");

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
    public boolean isPluginAvailable() { return PluginManager.isReady() && PluginManager.findSpi(SqlAuditExporterSpi.class, SqlAuditExporterSpi.KAFKA_NAME) != null; }

    @Override
    public void notifyUserConfig(String ownerUid, List<UserConfigMO> configList) {
        boolean changed = configList.stream()
            .anyMatch(config -> KAFKA_CONFIG_NAMES.contains(config.getConfig())
                                && (config.isInsert() || config.isDelete() || !Objects.equals(config.getOldValue(), config.getNewValue())));
        if (!changed) {
            return;
        }

        boolean valid = false;
        if (isPluginAvailable()) {
            Map<String, DmSysUserConfDO> configs = configsByName(this.systemDal.userConfMapper().listByUidAndConfigNames(ownerUid, KAFKA_CONFIG_NAMES));
            valid = isDeliveryConfigured(configs, securityProtocol(configs));
        }

        this.authDal.userMapper().updateAuditExportValid(ownerUid, valid);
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

        return Optional
            .of(new SqlAuditExportConfig(configValue(configs, Fields.sqlAuditKafkaAddr), configValue(configs, Fields.sqlAuditKafkaTopic), protocol, mechanism, username, password));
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
            || StringUtils.isBlank(configValue(configs, Fields.sqlAuditKafkaTopic))) {
            return false;
        }

        if (!usesSasl(protocol)) {
            return "PLAINTEXT".equals(protocol) || "SSL".equals(protocol);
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

    private static String configValue(Map<String, DmSysUserConfDO> configs, String configName) {
        DmSysUserConfDO config = configs.get(configName);
        if (config == null) {
            return null;
        }
        return config.getConfigValue();
    }
}
