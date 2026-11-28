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
package com.clougence.clouddm.console.web.service.sdk;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.crypt.CryptService;
import com.clougence.clouddm.console.web.component.config.UserConfigService;
import com.clougence.clouddm.platform.dal.model.system.DmSysUserConfDO;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.audit.SqlAuditExportConfig;
import com.clougence.clouddm.sdk.audit.SqlAuditExportService;
import com.clougence.clouddm.sdk.audit.SqlAuditExportTask;
import com.clougence.clouddm.sdk.audit.SqlAuditExporterSpi;
import com.clougence.utils.StringUtils;

@Service
public class ConsoleSqlAuditExportService implements SqlAuditExportService {

    private static final String       ENABLED           = "sqlAuditKafkaEnabled";
    private static final String       ADDR              = "sqlAuditKafkaAddr";
    private static final String       TOPIC             = "sqlAuditKafkaTopic";
    private static final String       SECURITY_PROTOCOL = "sqlAuditKafkaSecurityProtocol";
    private static final String       SASL_MECHANISM    = "sqlAuditKafkaSaslMechanism";
    private static final String       USERNAME          = "sqlAuditKafkaUsername";
    private static final String       PASSWORD          = "sqlAuditKafkaPassword";
    private static final List<String> CONFIG_NAMES      = List.of(ENABLED, ADDR, TOPIC, SECURITY_PROTOCOL, SASL_MECHANISM, USERNAME, PASSWORD);

    private final UserConfigService   userConfigService;
    private final SqlAuditOutboxStore outboxStore;

    public ConsoleSqlAuditExportService(UserConfigService userConfigService, SqlAuditOutboxStore outboxStore){
        this.userConfigService = userConfigService;
        this.outboxStore = outboxStore;
    }

    @Override
    public Optional<SqlAuditExportConfig> findEnabledConfig(String primaryUid) {
        if (!isKafkaExporterReady()) {
            return Optional.empty();
        }

        Map<String, String> values = new HashMap<>();
        for (DmSysUserConfDO config : this.userConfigService.getSpecifiedConfigs(primaryUid, CONFIG_NAMES)) {
            values.put(config.getConfigName(), config.getConfigValue());
        }

        String addr = values.get(ADDR);
        String topic = values.get(TOPIC);
        if (!Boolean.parseBoolean(values.get(ENABLED)) || StringUtils.isBlank(addr) || StringUtils.isBlank(topic)) {
            return Optional.empty();
        }

        String securityProtocol = values.get(SECURITY_PROTOCOL);
        String saslMechanism = values.get(SASL_MECHANISM);
        String username = values.get(USERNAME);
        String password = values.get(PASSWORD);
        if (StringUtils.isNotBlank(password)) {
            password = CryptService.INSTANCE.decryptUseDefaultKeyAndSalt(password);
        }

        return Optional.of(new SqlAuditExportConfig(addr, topic, securityProtocol, saslMechanism, username, password));
    }

    @Override
    public List<SqlAuditExportTask> claimPendingTasks(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("The SQL audit export claim limit must be positive.");
        }

        if (!isKafkaExporterReady()) {
            return List.of();
        }

        return this.outboxStore.claimPendingTasks(limit);
    }

    @Override
    public boolean confirmDelivery(String primaryUid, String eventId, String leaseToken) {
        return this.outboxStore.confirmDelivery(primaryUid, eventId, leaseToken);
    }

    private static boolean isKafkaExporterReady() { return PluginManager.isReady() && PluginManager.findSpi(SqlAuditExporterSpi.class, SqlAuditExporterSpi.KAFKA_NAME) != null; }
}
