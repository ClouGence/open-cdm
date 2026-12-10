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
package com.clougence.clouddm.console.web.component.plugin;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.common.boot.UnifiedPostConstruct;
import com.clougence.clouddm.api.common.boot.UnifiedPostConstructOrder;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.console.web.component.cluster.ConsoleClusterService;
import com.clougence.clouddm.console.web.component.cluster.ConsoleInternalClient;
import com.clougence.clouddm.console.web.component.cluster.model.ConsoleInternalAction;
import com.clougence.clouddm.console.web.component.restart.AppRestartService;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysConsoleMapper;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysConsolePluginStateMapper;
import com.clougence.clouddm.platform.dal.model.system.DmSysConsolePluginDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysConsolePluginStateDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysConsolePluginVersionDO;
import com.clougence.clouddm.platform.plugin.PluginLoadResult;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@UnifiedPostConstructOrder(3)
public class ConsolePluginSyncService implements UnifiedPostConstruct {

    private static final String                          PLUGINS_DIR_NAME      = "plugins";

    private static final Pattern                         MANAGED_FILE_PATTERN  = Pattern.compile("^console-plugin-\\d+-v\\d+-[0-9a-f]{12}\\.jar$");

    private static final long                            PEER_SYNC_TIMEOUT_MS  = 5000L;

    private static final long                            RESTART_DELAY_MS      = 1500L;

    @Resource
    private SystemDal                                    systemDal;

    @Resource
    private DmSysConsoleMapper                           consoleMapper;

    @Resource
    private ConsoleClusterService                        clusterService;

    @Resource
    private ConsoleInternalClient                        internalClient;

    @Resource
    private AppRestartService                            appRestartService;

    @Resource
    private PlatformTransactionManager                   transactionManager;

    private final Map<String, DmSysConsolePluginStateDO> startupExpectedByPath = new HashMap<>();

    private final Map<String, DmSysConsolePluginStateDO> startupPreFailures    = new HashMap<>();

    @Override
    public void init() {
        this.appRestartService.clearStaleRestartFlag();

        List<DmSysConsolePluginStateDO> stateDOS = new ArrayList<>(collectBootLoadedStates().values());
        String instanceId = this.clusterService.getInstanceId();
        String consoleInstanceId = this.clusterService.getConsoleInstanceId();
        TransactionTemplate tx = new TransactionTemplate(this.transactionManager);
        tx.executeWithoutResult(status -> {
            this.consoleMapper.updateSdkVersion(instanceId, GlobalConfUtils.getAppVersion());

            DmSysConsolePluginStateMapper stateMapper = this.systemDal.consolePluginStateMapper();
            stateMapper.deleteByConsoleInstanceId(consoleInstanceId);
            if (!stateDOS.isEmpty()) {
                stateMapper.batchInsert(stateDOS);
            }
        });

        this.startupExpectedByPath.clear();
        this.startupPreFailures.clear();
    }

    public Path getPluginDir() { return Paths.get(GlobalConfUtils.getAppDataHome(), PLUGINS_DIR_NAME).toAbsolutePath().normalize(); }

    public boolean isManagedPluginPath(Path path) {
        return Objects.equals(getPluginDir(), path.getParent()) && isManagedFileName(path.getFileName().toString());
    }

    public void prepareCommercialPluginsForStartup() {
        Path pluginDir = getPluginDir();
        try {
            Files.createDirectories(pluginDir);
        } catch (IOException e) {
            throw new IllegalStateException("Create commercial plugin directory failed: " + pluginDir, e);
        }

        this.startupExpectedByPath.clear();
        this.startupPreFailures.clear();

        String consoleInstanceId = this.clusterService.getConsoleInstanceId();
        List<DmSysConsolePluginDO> pluginDOS = this.systemDal.consolePluginMapper().listAllMetadata();
        Map<Long, DmSysConsolePluginVersionDO> versions = getClusterVersions(pluginDOS);
        Set<String> expectedFileNames = new HashSet<>();
        for (DmSysConsolePluginDO pluginDO : pluginDOS) {
            DmSysConsolePluginVersionDO versionDO = versions.get(pluginDO.getId());
            if (!pluginDO.isEnabled() || versionDO == null) {
                continue;
            }

            String managedFileName = "console-plugin-" + versionDO.getPluginId() + "-v" + versionDO.getId() + "-" + versionDO.getFileSha256().substring(0, 12) + ".jar";
            Path targetPath = pluginDir.resolve(managedFileName);
            DmSysConsolePluginStateDO stateDO = DmSysConsolePluginStateDO.fromDO(consoleInstanceId, pluginDO, versionDO);
            try {
                syncSingleJarToDisk(versionDO, targetPath);
                expectedFileNames.add(targetPath.getFileName().toString());
                this.startupExpectedByPath.put(targetPath.toString(), stateDO);
            } catch (Exception e) {
                log.warn("[Console Plugin Sync Service] Prepare commercial plugin '{}' ({}) failed during startup: {}", //
                        pluginDO.getPluginName(), //
                        pluginDO.getPluginKey(), //
                        ExceptionUtils.getRootCauseMessage(e), //
                        e);
                this.startupPreFailures.put(pluginDO.getPluginKey(), stateDO);
            }
        }

        cleanupUnmanagedFiles(pluginDir, expectedFileNames);
    }

    public Map<Long, DmSysConsolePluginVersionDO> getClusterVersions(List<DmSysConsolePluginDO> pluginDOS) {
        List<Long> versionIds = new ArrayList<>();
        for (DmSysConsolePluginDO pluginDO : pluginDOS) {
            if (pluginDO.getActiveVersionId() != null) {
                versionIds.add(pluginDO.getActiveVersionId());
            }
        }

        if (versionIds.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<Long, DmSysConsolePluginVersionDO> versions = new HashMap<>();
        for (DmSysConsolePluginVersionDO versionDO : this.systemDal.consolePluginVersionMapper().listByIds(versionIds)) {
            versions.put(versionDO.getPluginId(), versionDO);
        }
        return versions;
    }

    private Map<String, DmSysConsolePluginStateDO> collectBootLoadedStates() {
        Map<String, DmSysConsolePluginStateDO> result = new LinkedHashMap<>();
        result.putAll(this.startupPreFailures);

        for (PluginLoadResult loadResult : PluginManager.getPluginLoadResults()) {
            String sourcePath = Paths.get(loadResult.sourcePath()).toAbsolutePath().normalize().toString();
            DmSysConsolePluginStateDO stateDO = this.startupExpectedByPath.get(sourcePath);
            if (stateDO == null) {
                continue;
            }

            stateDO.setLoaded(loadResult.loaded());
            result.put(stateDO.getPluginKey(), stateDO);
        }
        return result;
    }

    private void syncSingleJarToDisk(DmSysConsolePluginVersionDO versionDO, Path targetPath) throws IOException {
        String hostVersion = GlobalConfUtils.getAppVersion();
        if (!hostVersion.equals(versionDO.getSdkVersion())) {
            throw new IOException("Incompatible plugin SDK version: plugin requires " + versionDO.getSdkVersion() + ", host provides " + hostVersion);
        }

        if (Files.isRegularFile(targetPath)) {
            return;
        }

        DmSysConsolePluginVersionDO jarRow = this.systemDal.consolePluginVersionMapper().queryJarById(versionDO.getId());
        if (jarRow == null) {
            throw new IOException("Plugin JAR binary is missing in database for plugin " + versionDO.getPluginId());
        }

        Path tempFile = Files.createTempFile(targetPath.getParent(), ".sync-" + versionDO.getId() + "-", ".tmp");
        try {
            Files.write(tempFile, jarRow.getJarContent());
            Files.move(tempFile, targetPath, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    private void cleanupUnmanagedFiles(Path pluginDir, Set<String> expectedFileNames) {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(pluginDir)) {
            for (Path entry : stream) {
                String name = entry.getFileName().toString();
                if (!isManagedFileName(name) || expectedFileNames.contains(name)) {
                    continue;
                }

                try {
                    Files.deleteIfExists(entry);
                } catch (IOException e) {
                    log.warn("[Console Plugin Sync Service] Cannot remove unselected commercial plugin package {}: {}", name, ExceptionUtils.getRootCauseMessage(e));
                }
            }
        } catch (IOException e) {
            log.warn("[Console Plugin Sync Service] Scan commercial plugin directory failed: {}", ExceptionUtils.getRootCauseMessage(e));
        }
    }

    private boolean isManagedFileName(String name) {
        return MANAGED_FILE_PATTERN.matcher(name).matches();
    }

    public void requestNodeRestart(String consoleInstanceId) {
        if (this.clusterService.isLocal(consoleInstanceId)) {
            scheduleLocalRestart();
            return;
        }

        String normalizedId = StringUtils.trimToEmpty(consoleInstanceId);
        try {
            this.internalClient.dispatch(normalizedId, ConsoleInternalAction.RESTART_CONSOLE, Collections.emptyMap(), PEER_SYNC_TIMEOUT_MS);
        } catch (ErrorMessageException e) {
            throw e;
        } catch (Exception e) {
            throw new ErrorMessageException(DmI18nUtils.getMessage( //
                    I18nDmMsgKeys.CONSOLE_NODE_RESTART_FAILED.name(), //
                    normalizedId, //
                    ExceptionUtils.getRootCauseMessage(e)));
        }
    }

    public void scheduleLocalRestart() {
        try {
            this.appRestartService.scheduleRestart(RESTART_DELAY_MS);
        } catch (IOException e) {
            throw new ErrorMessageException(DmI18nUtils.getMessage( //
                    I18nDmMsgKeys.CONSOLE_NODE_RESTART_FAILED.name(), //
                    this.clusterService.getConsoleInstanceId(), //
                    ExceptionUtils.getRootCauseMessage(e)));
        }
    }

    @Override
    public void stop() {
    }
}
