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
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.clougence.clouddm.api.common.AppRestarter;
import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.common.boot.UnifiedPostConstruct;
import com.clougence.clouddm.api.common.boot.UnifiedPostConstructOrder;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.console.plugin.PluginPackageDTO;
import com.clougence.clouddm.api.sidecar.plugin.WorkerPluginRService;
import com.clougence.clouddm.comm.constants.worker.WorkerConnStatus;
import com.clougence.clouddm.comm.model.RSocketSendDTO;
import com.clougence.clouddm.comm.model.RSocketSendType;
import com.clougence.clouddm.console.web.component.cluster.ConsoleClusterService;
import com.clougence.clouddm.console.web.component.cluster.ConsoleInternalClient;
import com.clougence.clouddm.console.web.component.cluster.model.ConsoleInternalAction;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysConsoleMapper;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysPluginStateMapper;
import com.clougence.clouddm.platform.dal.model.system.DmSysPluginDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysPluginStateDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysPluginVersionDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysWorkerDO;
import com.clougence.clouddm.platform.plugin.CommercialPluginInstaller;
import com.clougence.clouddm.platform.plugin.PluginLoadResult;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.PluginType;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@UnifiedPostConstructOrder(3)
public class ConsolePluginSyncService implements UnifiedPostConstruct {

    private static final long                     PEER_SYNC_TIMEOUT_MS  = 5000L;

    private static final long                     RESTART_DELAY_MS      = 1500L;

    private final CommercialPluginInstaller       installer             = new CommercialPluginInstaller();

    private final Map<Path, DmSysPluginStateDO>   startupExpectedByPath = new HashMap<>();

    private final Map<String, DmSysPluginStateDO> startupPreFailures    = new HashMap<>();

    @Resource
    private WorkerPluginRService                  workerPluginRService;

    @Resource
    private SystemDal                             systemDal;

    @Resource
    private DmSysConsoleMapper                    consoleMapper;

    @Resource
    private ConsoleClusterService                 clusterService;

    @Resource
    private ConsoleInternalClient                 internalClient;

    @Resource
    private PlatformTransactionManager            transactionManager;

    @Override
    public void init() {
        AppRestarter.clearStaleRestartFlag();

        List<DmSysPluginStateDO> stateDOS = collectBootLoadedStates();
        String instanceId = this.clusterService.getInstanceId();
        String consoleInstanceId = this.clusterService.getConsoleInstanceId();
        TransactionTemplate tx = new TransactionTemplate(this.transactionManager);
        tx.executeWithoutResult(status -> {
            this.consoleMapper.updateSdkVersion(instanceId, GlobalConfUtils.getAppVersion());

            DmSysPluginStateMapper stateMapper = this.systemDal.pluginStateMapper();
            stateMapper.deleteByInstance(PluginType.CONSOLE, consoleInstanceId);
            if (!stateDOS.isEmpty()) {
                stateMapper.batchInsert(stateDOS);
            }
        });

        this.startupExpectedByPath.clear();
        this.startupPreFailures.clear();
    }

    public boolean isManagedPluginPath(Path path) {
        return installer.isManaged(path);
    }

    public void prepareCommercialPluginsForStartup() {
        boolean aloneMode = GlobalConfUtils.isAloneMode();
        Path pluginDir = installer.getDirectory();
        try {
            Files.createDirectories(pluginDir);
            try (DirectoryStream<Path> temps = Files.newDirectoryStream(pluginDir, ".sync-*.tmp")) {
                for (Path temp : temps) {
                    Files.deleteIfExists(temp);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot prepare commercial plugins", e);
        }

        List<DmSysPluginDO> plugins = systemDal.pluginMapper().listAllMetadata();
        Map<Long, DmSysPluginVersionDO> versions = getClusterVersions(plugins);
        for (DmSysPluginDO plugin : plugins) {
            PluginType pluginType = plugin.getPluginType();
            DmSysPluginVersionDO version = versions.get(plugin.getId());
            if (!plugin.isEnabled() || version == null || (!aloneMode && pluginType == PluginType.SIDECAR)) {
                continue;
            }

            PluginPackageDTO pkg = version.toPackage(plugin);
            if (!GlobalConfUtils.getAppVersion().equals(pkg.getSdkVersion())) {
                log.warn("Skip incompatible plugin {} requiring SDK {}", plugin.getPluginKey(), pkg.getSdkVersion());
                continue;
            }

            PluginType role = pluginType == PluginType.SIDECAR ? PluginType.SIDECAR : PluginType.CONSOLE;
            DmSysPluginStateDO state = DmSysPluginStateDO.forConsole(clusterService.getConsoleInstanceId(), plugin, version);
            try {
                Path target = installer.target(pkg);
                if (!installer.matches(target, pkg)) {
                    Path temp = Files.createTempFile(pluginDir, ".sync-" + version.getId() + "-", ".tmp");
                    try {
                        Files.write(temp, systemDal.pluginVersionMapper().queryJarById(version.getId()).getJarContent());
                        installer.verify(temp, pkg, role);
                        installer.publish(temp, target);
                    } finally {
                        Files.deleteIfExists(temp);
                    }
                }

                startupExpectedByPath.put(target, state);
            } catch (Exception e) {
                log.warn("Prepare plugin {} failed", plugin.getPluginKey(), e);
                state.setErrorMessage(StringUtils.left(ExceptionUtils.getRootCauseMessage(e), 1024));
                startupPreFailures.put(plugin.getPluginKey(), state);
            }
        }

        try {
            installer.removeObsolete(startupExpectedByPath.keySet());
        } catch (IOException e) {
            throw new IllegalStateException("Cannot remove obsolete plugins before loading", e);
        }
    }

    private Map<Long, DmSysPluginVersionDO> getClusterVersions(List<DmSysPluginDO> pluginDOS) {
        List<Long> versionIds = new ArrayList<>();
        for (DmSysPluginDO pluginDO : pluginDOS) {
            if (pluginDO.getActiveVersionId() != null) {
                versionIds.add(pluginDO.getActiveVersionId());
            }
        }

        if (versionIds.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<Long, DmSysPluginVersionDO> versions = new HashMap<>();
        for (DmSysPluginVersionDO versionDO : this.systemDal.pluginVersionMapper().listByIds(versionIds)) {
            versions.put(versionDO.getPluginId(), versionDO);
        }
        return versions;
    }

    private List<DmSysPluginStateDO> collectBootLoadedStates() {
        for (PluginLoadResult loadResult : PluginManager.getPluginLoadResults()) {
            Path sourcePath = Paths.get(loadResult.sourcePath()).toAbsolutePath().normalize();
            DmSysPluginStateDO stateDO = this.startupExpectedByPath.get(sourcePath);
            if (stateDO == null) {
                continue;
            }

            stateDO.setLoaded(loadResult.loaded());
            stateDO.setErrorMessage(StringUtils.left(loadResult.failureReason(), 1024));
        }

        List<DmSysPluginStateDO> result = new ArrayList<>(this.startupPreFailures.values());
        result.addAll(this.startupExpectedByPath.values());
        return result;
    }

    public void restartWorker(DmSysWorkerDO worker) {
        if (GlobalConfUtils.isAloneMode()) {
            if (worker == null || !worker.getWorkerSeqNumber().equals(getEmbeddedWsn())) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.WORKER_PLUGIN_UNSUPPORTED.name()));
            }

            scheduleLocalRestart();
            return;
        }

        RSocketSendDTO dto = buildWorkerSendDTO(worker);
        try {
            workerPluginRService.restartWorker(dto);
        } catch (Exception e) {
            String msg = "[Console Plugin Sync] Restart worker " + worker.getWorkerSeqNumber() + " failed: " + ExceptionUtils.getRootCauseMessage(e);
            log.error(msg, e);
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.WORKER_RESTART_FAILED.name()));
        }
    }

    private RSocketSendDTO buildWorkerSendDTO(DmSysWorkerDO worker) {
        if (worker == null || worker.getConnStatus() != WorkerConnStatus.CONNECTED) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.WORKER_PLUGIN_OFFLINE.name()));
        }

        RSocketSendDTO dto = new RSocketSendDTO();
        dto.setClusterId(worker.getClusterId());
        dto.setWorkerSeqNumber(worker.getWorkerSeqNumber());
        dto.setWorkerIP(worker.getWorkerIp());
        dto.setUid(worker.getUid());
        dto.setRSocketSendType(RSocketSendType.SPECIFIED);
        return dto;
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
            AppRestarter.scheduleRestart(RESTART_DELAY_MS);
        } catch (IOException e) {
            throw new ErrorMessageException(DmI18nUtils.getMessage( //
                    I18nDmMsgKeys.CONSOLE_NODE_RESTART_FAILED.name(), //
                    this.clusterService.getConsoleInstanceId(), //
                    ExceptionUtils.getRootCauseMessage(e)));
        }
    }

    public String getEmbeddedWsn() {
        try {
            return GlobalConfUtils.loadGlobalConf().getWsn();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load embedded worker config", e);
        }
    }

    @Override
    public void stop() {
    }
}
