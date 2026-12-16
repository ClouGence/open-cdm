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
package com.clougence.clouddm.console.web.service.plugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.console.plugin.PluginStatus;
import com.clougence.clouddm.comm.constants.worker.WorkerConnStatus;
import com.clougence.clouddm.console.web.component.cluster.ConsoleClusterService;
import com.clougence.clouddm.console.web.component.plugin.ConsolePluginSyncService;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.model.fo.cluster.SetCommercialPluginActiveVersionFO;
import com.clougence.clouddm.console.web.model.vo.cluster.*;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysConsoleMapper;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysPluginMapper;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysPluginVersionMapper;
import com.clougence.clouddm.platform.dal.model.system.*;
import com.clougence.clouddm.platform.plugin.CommercialPluginInspector;
import com.clougence.clouddm.platform.plugin.CommercialPluginMetadata;
import com.clougence.clouddm.platform.plugin.PluginLoadResult;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.PluginType;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class CommercialPluginServiceImpl implements CommercialPluginService {

    private static final String        OFFLINE_STATUS = "OFFLINE";

    private static final String        UPLOAD_SUBDIR  = "upload";

    @Resource
    private SystemDal                  systemDal;

    @Resource
    private DmSysConsoleMapper         consoleMapper;

    @Resource
    private ConsoleClusterService      clusterService;

    @Resource
    private ConsolePluginSyncService   syncService;

    @Resource
    private PlatformTransactionManager transactionManager;

    @Override
    @Transactional(readOnly = true)
    public CommercialPluginOverviewVO getOverview(String puid) {
        boolean embedded = GlobalConfUtils.isAloneMode();
        String embeddedWsn = embedded ? syncService.getEmbeddedWsn() : null;
        String localConsoleStateKey = PluginType.CONSOLE + "/" + clusterService.getConsoleInstanceId();
        List<PluginInstanceVO> nodes = new ArrayList<>();
        for (DmSysConsoleDO console : consoleMapper.listConsolesWithStatus()) {
            PluginInstanceVO node = new PluginInstanceVO();
            node.setInstanceId(console.getConsoleInstanceId());
            node.setName(console.getConsoleInstanceId());
            node.setSdkVersion(console.getSdkVersion());
            node.setInstanceType(PluginType.CONSOLE);
            node.setOnline(!OFFLINE_STATUS.equalsIgnoreCase(console.getState()));
            nodes.add(node);
        }

        List<Long> clusterIds = new ArrayList<>();
        for (DmSysClusterDO cluster : systemDal.clusterMapper().listByCondition(puid, null, null, null, null)) {
            clusterIds.add(cluster.getId());
        }

        List<DmSysWorkerDO> workers = clusterIds.isEmpty() ? Collections.emptyList() : systemDal.workerMapper().queryByClusters(clusterIds);
        for (DmSysWorkerDO worker : workers) {
            boolean isEmbeddedWorker = embedded && Objects.equals(embeddedWsn, worker.getWorkerSeqNumber());
            PluginInstanceVO node = new PluginInstanceVO();
            node.setInstanceId(worker.getWorkerSeqNumber());
            node.setWorkerId(worker.getId());
            node.setName(StringUtils.isBlank(worker.getWorkerName()) ? worker.getWorkerSeqNumber() : worker.getWorkerName());
            node.setInstanceType(PluginType.SIDECAR);
            node.setOnline(worker.getConnStatus() == WorkerConnStatus.CONNECTED);
            if (isEmbeddedWorker) {
                node.setSdkVersion(GlobalConfUtils.getAppVersion());
            }

            nodes.add(node);
        }

        Set<Long> versionIds = new HashSet<>();
        Map<String, Map<String, DmSysPluginStateDO>> byNode = new HashMap<>();
        for (DmSysPluginStateDO state : systemDal.pluginStateMapper().listAll()) {
            String key = state.getInstanceType() + "/" + state.getInstanceId();
            byNode.computeIfAbsent(key, k -> new LinkedHashMap<>()).put(state.getPluginKey(), state);
        }

        List<DmSysPluginDO> plugins = systemDal.pluginMapper().listAllMetadata();
        for (DmSysPluginDO plugin : plugins) {
            if (plugin.getActiveVersionId() != null) {
                versionIds.add(plugin.getActiveVersionId());
            }
        }

        Map<Long, DmSysPluginVersionDO> versionsById = new HashMap<>();
        if (!versionIds.isEmpty()) {
            for (DmSysPluginVersionDO version : systemDal.pluginVersionMapper().listByIds(versionIds)) {
                versionsById.put(version.getId(), version);
            }
        }

        Set<String> knownPluginKeys = new HashSet<>();
        List<CommercialPluginVO> items = new ArrayList<>();
        for (DmSysPluginDO plugin : plugins) {
            knownPluginKeys.add(plugin.getPluginKey());
            DmSysPluginVersionDO target = plugin.getActiveVersionId() == null ? null : versionsById.get(plugin.getActiveVersionId());
            int effective = 0;
            int count = 0;
            for (PluginInstanceVO node : nodes) {
                if (!plugin.getPluginType().includes(node.getInstanceType())) {
                    continue;
                }

                String stateKey = resolveStateKey(node, embeddedWsn, localConsoleStateKey);
                Map<String, DmSysPluginStateDO> states = byNode.get(stateKey);
                DmSysPluginStateDO state = states == null ? null : states.get(plugin.getPluginKey());
                InstancePluginItemVO item = new InstancePluginItemVO();
                item.resolve(plugin, target, state, node);
                node.getPlugins().add(item);
                count++;
                if (item.getEffectiveStatus() == PluginStatus.EFFECTIVE) {
                    effective++;
                }
            }

            CommercialPluginVO vo = CommercialPluginVO.fromDO(plugin);
            vo.setInstanceCount(count);
            vo.setEffectiveCount(effective);
            if (target != null) {
                vo.setActiveVersion(target.getPluginVersion());
            }

            items.add(vo);
        }

        Map<String, PendingUninstallPluginVO> pending = new LinkedHashMap<>();
        for (PluginInstanceVO node : nodes) {
            if (embedded && node.getInstanceType() == PluginType.SIDECAR && Objects.equals(embeddedWsn, node.getInstanceId())) {
                continue;
            }

            String stateKey = resolveStateKey(node, embeddedWsn, localConsoleStateKey);
            for (DmSysPluginStateDO state : byNode.getOrDefault(stateKey, Collections.emptyMap()).values()) {
                if (knownPluginKeys.contains(state.getPluginKey()) || !state.isLoaded()) {
                    continue;
                }

                InstancePluginItemVO item = new InstancePluginItemVO();
                item.resolve(null, null, state, node);
                node.getPlugins().add(item);
                if (node.isOnline()) {
                    String pendingKey = state.getPluginKey() + "@" + StringUtils.defaultString(state.getPluginVersion());
                    pending.computeIfAbsent(pendingKey, k -> PendingUninstallPluginVO.fromDO(state)).getInstanceIds().add(node.getName());
                }
            }
        }

        CommercialPluginOverviewVO result = new CommercialPluginOverviewVO();
        result.setPlugins(items);
        result.setInstances(nodes);
        result.setEmbedded(embedded);
        result.setPendingUninstallPlugins(new ArrayList<>(pending.values()));
        return result;
    }

    @Override
    public CommercialPluginVersionVO uploadPlugin(String uid, MultipartFile file) {
        String fileName = normalizeJarFileName(file);
        Path staging = null;
        try {
            byte[] jarBytes = file.getBytes();
            Path uploadDir = Paths.get(GlobalConfUtils.getTempDataHome(), UPLOAD_SUBDIR);
            Files.createDirectories(uploadDir);
            staging = Files.createTempFile(uploadDir, ".plugin-", ".jar");
            Files.write(staging, jarBytes);

            CommercialPluginMetadata metadata;
            try {
                metadata = CommercialPluginInspector.inspect(staging.toFile());
            } catch (IllegalArgumentException | IOException e) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_INSPECT_FAILED.name(), e.getMessage()));
            }

            ensureNotShadowingStaticPlugins(metadata.getPluginKey());

            DmSysPluginVersionDO versionDO = new DmSysPluginVersionDO();
            versionDO.setPluginVersion(metadata.getVersion());
            versionDO.setSdkVersion(metadata.getSdkVersion());
            versionDO.setFileName(fileName);
            versionDO.setFileSize((long) jarBytes.length);
            versionDO.setFileSha256(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jarBytes)));
            versionDO.setJarContent(jarBytes);
            versionDO.setOperatorUid(uid);

            TransactionTemplate tx = new TransactionTemplate(this.transactionManager);
            return tx.execute(status -> persistVersion(uid, metadata, versionDO));
        } catch (ErrorMessageException e) {
            throw e;
        } catch (Exception e) {
            String msg = "[Commercial Plugin Service] Save commercial plugin version from " + fileName + " failed: " + ExceptionUtils.getRootCauseMessage(e);
            log.error(msg, e);
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_SAVE_FAILED.name(), e.getMessage()));
        } finally {
            deleteQuietly(staging);
        }
    }

    private CommercialPluginVersionVO persistVersion(String uid, CommercialPluginMetadata metadata, DmSysPluginVersionDO versionDO) {
        DmSysPluginMapper pluginMapper = this.systemDal.pluginMapper();
        DmSysPluginVersionMapper versionMapper = this.systemDal.pluginVersionMapper();
        DmSysPluginDO pluginDO = pluginMapper.lockMetadataByKey(metadata.getPluginKey());
        if (pluginDO == null) {
            pluginDO = new DmSysPluginDO();
            pluginDO.setPluginKey(metadata.getPluginKey());
            pluginDO.setPluginName(metadata.getPluginName());
            pluginDO.setEnabled(true);
            pluginDO.setPluginType(metadata.getPluginType());
            pluginDO.setOperatorUid(uid);
            pluginMapper.insert(pluginDO);
        } else if (pluginDO.getPluginType() != metadata.getPluginType()) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_INSPECT_FAILED.name(), "Plugin type cannot change between versions."));
        }

        for (DmSysPluginVersionDO savedDO : versionMapper.listByPluginId(pluginDO.getId())) {
            if (!savedDO.getPluginVersion().equals(versionDO.getPluginVersion())) {
                continue;
            }

            if (!savedDO.getFileSha256().equalsIgnoreCase(versionDO.getFileSha256())) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_VERSION_EXISTS.name(), versionDO.getPluginVersion()));
            }
            return CommercialPluginVersionVO.fromDO(savedDO);
        }

        versionDO.setPluginId(pluginDO.getId());
        versionMapper.insert(versionDO);
        return CommercialPluginVersionVO.fromDO(versionDO);
    }

    @Override
    public List<CommercialPluginVersionVO> listVersions(Long pluginId) {
        List<CommercialPluginVersionVO> versions = new ArrayList<>();
        for (DmSysPluginVersionDO version : systemDal.pluginVersionMapper().listByPluginId(pluginId)) {
            versions.add(CommercialPluginVersionVO.fromDO(version));
        }
        return versions;
    }

    @Override
    @Transactional
    public void setActiveVersion(String uid, SetCommercialPluginActiveVersionFO fo) {
        DmSysPluginMapper pluginMapper = this.systemDal.pluginMapper();
        Long pluginId = fo.getPluginId();
        Long versionId = fo.getVersionId();
        DmSysPluginDO pluginDO = pluginMapper.lockMetadataById(pluginId);
        if (pluginDO == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_NOT_FOUND.name()));
        }

        if (Objects.equals(pluginDO.getActiveVersionId(), versionId)) {
            return;
        }

        if (versionId != null) {
            List<DmSysPluginVersionDO> versions = systemDal.pluginVersionMapper().listByIds(Collections.singletonList(versionId));
            if (versions.isEmpty() || !pluginId.equals(versions.get(0).getPluginId())) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_VERSION_NOT_FOUND.name()));
            }
        }

        pluginMapper.updateActiveVersion(pluginId, versionId, uid);
    }

    @Override
    public void updatePluginEnabled(String uid, Long pluginId, boolean enabled) {
        int updated = this.systemDal.pluginMapper().updateEnabled(pluginId, enabled, uid);
        if (updated != 1) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_NOT_FOUND.name()));
        }
    }

    @Override
    @Transactional
    public void deletePlugin(String uid, Long pluginId) {
        DmSysPluginMapper pluginMapper = this.systemDal.pluginMapper();
        if (pluginMapper.lockMetadataById(pluginId) == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_NOT_FOUND.name()));
        }

        this.systemDal.pluginVersionMapper().deleteByPluginId(pluginId);
        pluginMapper.deleteById(pluginId);
    }

    @Override
    public void restartWorker(Long workerId) {
        syncService.restartWorker(systemDal.workerMapper().selectById(workerId));
    }

    @Override
    public void restartConsoleNode(String uid, String consoleInstanceId) {
        log.info("[Commercial Plugin Service] User {} requested restart for Console node '{}'.", uid, consoleInstanceId);
        this.syncService.requestNodeRestart(consoleInstanceId);
    }

    private String resolveStateKey(PluginInstanceVO node, String embeddedWsn, String localConsoleStateKey) {
        if (embeddedWsn != null && node.getInstanceType() == PluginType.SIDECAR && embeddedWsn.equals(node.getInstanceId())) {
            return localConsoleStateKey;
        }
        return node.getInstanceType() + "/" + node.getInstanceId();
    }

    private void ensureNotShadowingStaticPlugins(String pluginClass) {
        for (PluginLoadResult loaded : PluginManager.getPluginLoadResults()) {
            if (!pluginClass.equals(loaded.pluginClass())) {
                continue;
            }

            Path sourcePath = Paths.get(loaded.sourcePath()).toAbsolutePath().normalize();
            if (!this.syncService.isManagedPluginPath(sourcePath)) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_BUILTIN_CONFLICT.name(), pluginClass));
            }
        }
    }

    private String normalizeJarFileName(MultipartFile file) {
        if (file.isEmpty()) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_FILE_INVALID.name()));
        }

        String original = file.getOriginalFilename();
        if (original == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_FILE_INVALID.name()));
        }

        String normalized = original.replace('\\', '/');
        String fileName = normalized.substring(normalized.lastIndexOf('/') + 1).trim();
        if (fileName.isBlank() || !fileName.toLowerCase(Locale.ROOT).endsWith(".jar")) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_FILE_INVALID.name()));
        }
        return fileName;
    }

    private void deleteQuietly(Path file) {
        if (file == null) {
            return;
        }

        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("[Commercial Plugin Service] Delete plugin staging file failed: {}, reason: {}", file, ExceptionUtils.getRootCauseMessage(e));
        }
    }
}
