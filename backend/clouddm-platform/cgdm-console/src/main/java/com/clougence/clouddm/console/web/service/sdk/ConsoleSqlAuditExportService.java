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

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.boot.UnifiedPostConstruct;
import com.clougence.clouddm.console.web.component.config.PluginConfigService;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.audit.SqlAuditExportConfig;
import com.clougence.clouddm.sdk.audit.SqlAuditExportService;
import com.clougence.clouddm.sdk.audit.SqlAuditExportTask;
import com.clougence.clouddm.sdk.audit.SqlAuditExporterSpi;

@Service
public class ConsoleSqlAuditExportService implements SqlAuditExportService, UnifiedPostConstruct {

    private final PluginConfigService<SqlAuditExportConfig> pluginConfigService;
    private final SqlAuditOutboxStore                       outboxStore;
    private SqlAuditExporterSpi                             exporter;

    public ConsoleSqlAuditExportService(PluginConfigService<SqlAuditExportConfig> pluginConfigService, SqlAuditOutboxStore outboxStore){
        this.pluginConfigService = pluginConfigService;
        this.outboxStore = outboxStore;
    }

    @Override
    public void init() {
        this.exporter = PluginManager.findSpi(SqlAuditExporterSpi.class, SqlAuditExporterSpi.KAFKA_NAME);
        if (this.exporter != null) {
            this.exporter.start(this);
        }
    }

    @Override
    public void stop() {
        if (this.exporter != null) {
            this.exporter.stop();
        }
    }

    @Override
    public Optional<SqlAuditExportConfig> findEnabledConfig(String primaryUid) {
        return this.pluginConfigService.findEnabledConfig(primaryUid);
    }

    @Override
    public List<SqlAuditExportTask> claimPendingTasks(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("The SQL audit export claim limit must be positive.");
        }

        if (!this.pluginConfigService.isPluginAvailable()) {
            return List.of();
        }

        return this.outboxStore.claimPendingTasks(limit);
    }

    @Override
    public boolean confirmDelivery(String primaryUid, String eventId, String leaseToken) {
        return this.outboxStore.confirmDelivery(primaryUid, eventId, leaseToken);
    }

    @Override
    public boolean scheduleRetry(String primaryUid, String eventId, String leaseToken) {
        return this.outboxStore.scheduleRetry(primaryUid, eventId, leaseToken);
    }
}
