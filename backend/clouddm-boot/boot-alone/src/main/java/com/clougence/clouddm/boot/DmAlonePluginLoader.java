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
package com.clougence.clouddm.boot;

import java.io.File;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.console.web.component.plugin.ConsolePluginSyncService;
import com.clougence.clouddm.console.web.service.sdk.ConsoleCacheServiceImpl;
import com.clougence.clouddm.platform.plugin.CommercialPluginInstaller;
import com.clougence.clouddm.platform.plugin.PluginLoadHelper;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.audit.SqlAuditExportService;
import com.clougence.clouddm.sdk.openapi.account.OpenApiAccountService;
import com.clougence.clouddm.sdk.openapi.data.OpenApiDataService;
import com.clougence.clouddm.sdk.openapi.datasource.OpenApiDataSourceService;
import com.clougence.clouddm.sdk.openapi.metadata.OpenApiMetadataService;
import com.clougence.clouddm.sdk.openapi.role.OpenApiRoleService;
import com.clougence.clouddm.sdk.service.approval.ApprovalRefreshService;
import com.clougence.clouddm.sdk.service.cache.CacheService;
import com.clougence.clouddm.sdk.service.config.ConfigService;
import com.clougence.clouddm.sdk.service.config.ConsoleConfigService;
import com.clougence.clouddm.sdk.service.execute.MetaService;
import com.clougence.clouddm.sdk.service.execute.SessionService;
import com.clougence.clouddm.worker.component.report.ReportService;
import com.clougence.clouddm.worker.services.SidecarConfigServiceImpl;
import com.clougence.clouddm.worker.services.SidecarSessionServicesImpl;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class DmAlonePluginLoader {

    @Resource
    private ReportService              reportService;
    @Resource
    private ConsoleCacheServiceImpl    cacheService;
    @Resource
    private ApprovalRefreshService     refreshService;
    @Resource
    private ConsoleConfigService       consoleConfigService;
    @Resource
    private SidecarConfigServiceImpl   sidecarConfigService;
    @Resource
    private MetaService                metaService;
    @Resource
    private OpenApiMetadataService     openApiMetadataService;
    @Resource
    private OpenApiDataSourceService   openApiDataSourceService;
    @Resource
    private OpenApiAccountService      openApiAccountService;
    @Resource
    private OpenApiRoleService         openApiRoleService;
    @Resource
    private OpenApiDataService         openApiDataService;
    @Resource
    private SqlAuditExportService      sqlAuditExportService;
    @Resource
    private SidecarSessionServicesImpl sessionServices;
    @Resource
    private ConsolePluginSyncService   consolePluginSyncService;

    public void loadPlugin(ClassLoader parentClassLoader) throws Exception {
        this.cacheService.init();
        this.reportService.init();
        PluginManager.putService(SessionService.class, this.sessionServices);
        PluginManager.putService(ConfigService.class, this.sidecarConfigService);
        PluginManager.putService(CacheService.class, this.cacheService);
        PluginManager.putService(MetaService.class, this.metaService);
        PluginManager.putService(OpenApiMetadataService.class, this.openApiMetadataService);
        PluginManager.putService(OpenApiDataSourceService.class, this.openApiDataSourceService);
        PluginManager.putService(OpenApiAccountService.class, this.openApiAccountService);
        PluginManager.putService(OpenApiRoleService.class, this.openApiRoleService);
        PluginManager.putService(OpenApiDataService.class, this.openApiDataService);
        PluginManager.putService(SqlAuditExportService.class, this.sqlAuditExportService);
        PluginManager.putService(ApprovalRefreshService.class, this.refreshService);
        PluginManager.putService(ConsoleConfigService.class, this.consoleConfigService);

        // load Plugins
        File pluginPath1 = new File(GlobalConfUtils.getPluginDir("plugins"));
        File pluginPath2 = new File(GlobalConfUtils.getAppDataHome(), "plugins");
        File pluginPath3 = new File(pluginPath2, CommercialPluginInstaller.PLUS_DIR_NAME);
        this.consolePluginSyncService.prepareCommercialPluginsForStartup();
        PluginLoadHelper.loadPlugins(parentClassLoader, pluginPath1, pluginPath2, pluginPath3);
    }
}
