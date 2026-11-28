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

import java.nio.charset.StandardCharsets;
import java.util.*;

import org.springframework.beans.factory.ObjectProvider;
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

    private static final String                       ENABLED      = "sqlAuditKafkaEnabled";
    private static final String                       ADDR         = "sqlAuditKafkaAddr";
    private static final String                       TOPIC        = "sqlAuditKafkaTopic";
    private static final String                       CREDENTIAL   = "sqlAuditKafkaCredential";
    private static final List<String>                 CONFIG_NAMES = List.of(ENABLED, ADDR, TOPIC, CREDENTIAL);

    private final UserConfigService                   userConfigService;
    private final ObjectProvider<SqlAuditOutboxStore> outboxStores;

    public ConsoleSqlAuditExportService(UserConfigService userConfigService, ObjectProvider<SqlAuditOutboxStore> outboxStores){
        this.userConfigService = userConfigService;
        this.outboxStores = outboxStores;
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

        String credential = values.get(CREDENTIAL);
        if (StringUtils.isNotBlank(credential)) {
            credential = CryptService.INSTANCE.decryptUseDefaultKeyAndSalt(credential);
        }

        String destinationVersion = UUID.nameUUIDFromBytes((addr + "\n" + topic).getBytes(StandardCharsets.UTF_8)).toString();
        return Optional.of(new SqlAuditExportConfig(addr, topic, credential, destinationVersion));
    }

    @Override
    public List<SqlAuditExportTask> claimPendingTasks(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("The SQL audit export claim limit must be positive.");
        }

        if (!isKafkaExporterReady()) {
            return List.of();
        }

        SqlAuditOutboxStore outboxStore = this.outboxStores.getIfAvailable();
        if (outboxStore == null) {
            return List.of();
        }

        return outboxStore.claimPendingTasks(limit);
    }

    @Override
    public boolean confirmDelivery(String primaryUid, String eventId, String leaseToken) {
        SqlAuditOutboxStore outboxStore = this.outboxStores.getIfAvailable();
        return outboxStore != null && outboxStore.confirmDelivery(primaryUid, eventId, leaseToken);
    }

    private static boolean isKafkaExporterReady() { return PluginManager.isReady() && PluginManager.findSpi(SqlAuditExporterSpi.class, SqlAuditExporterSpi.KAFKA_NAME) != null; }
}
