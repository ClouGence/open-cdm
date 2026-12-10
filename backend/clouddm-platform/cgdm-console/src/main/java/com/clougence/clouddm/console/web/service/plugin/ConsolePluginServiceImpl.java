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
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.console.web.component.plugin.ConsolePluginSyncService;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.model.fo.cluster.SetConsolePluginActiveVersionFO;
import com.clougence.clouddm.console.web.model.vo.cluster.*;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysConsoleMapper;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysConsolePluginMapper;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysConsolePluginVersionMapper;
import com.clougence.clouddm.platform.dal.model.system.DmSysConsoleDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysConsolePluginDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysConsolePluginStateDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysConsolePluginVersionDO;
import com.clougence.clouddm.platform.plugin.CommercialPluginInspector;
import com.clougence.clouddm.platform.plugin.CommercialPluginMetadata;
import com.clougence.clouddm.platform.plugin.PluginLoadResult;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class ConsolePluginServiceImpl implements ConsolePluginService {

    private static final String        OFFLINE_STATUS = "OFFLINE";

    private static final String        UPLOAD_SUBDIR  = "upload";

    @Resource
    private SystemDal                  systemDal;

    @Resource
    private DmSysConsoleMapper         consoleMapper;

    @Resource
    private ConsolePluginSyncService   syncService;

    @Resource
    private PlatformTransactionManager transactionManager;

    @Override
    @Transactional(readOnly = true)
    public ConsolePluginOverviewVO getOverview() {
        List<DmSysConsoleDO> consoleDOS = this.consoleMapper.listConsolesWithStatus();
        List<DmSysConsolePluginDO> pluginDOS = this.systemDal.consolePluginMapper().listAllMetadata();
        List<DmSysConsolePluginStateDO> stateDOS = this.systemDal.consolePluginStateMapper().listAll();
        Map<Long, DmSysConsolePluginVersionDO> clusterVersions = this.syncService.getClusterVersions(pluginDOS);

        Set<String> pluginKeys = new HashSet<>();
        for (DmSysConsolePluginDO pluginDO : pluginDOS) {
            pluginKeys.add(pluginDO.getPluginKey());
        }

        Map<String, Map<String, DmSysConsolePluginStateDO>> statesByConsole = new HashMap<>();
        for (DmSysConsolePluginStateDO stateDO : stateDOS) {
            statesByConsole //
                .computeIfAbsent(stateDO.getConsoleInstanceId(), key -> new LinkedHashMap<>()) //
                .put(stateDO.getPluginKey(), stateDO);
        }

        Map<Long, Set<String>> effectiveVersions = new HashMap<>();
        Map<String, ConsolePendingUninstallPluginVO> pendingUninstallMap = new LinkedHashMap<>();
        Map<String, List<ConsoleInstancePluginItemVO>> instancePlugins = new LinkedHashMap<>();

        for (DmSysConsoleDO consoleDO : consoleDOS) {
            String consoleInstanceId = consoleDO.getConsoleInstanceId();
            boolean isAlive = !OFFLINE_STATUS.equalsIgnoreCase(consoleDO.getState());
            Map<String, DmSysConsolePluginStateDO> stateByKey = statesByConsole.getOrDefault(consoleInstanceId, Collections.emptyMap());

            List<ConsoleInstancePluginItemVO> itemVOS = new ArrayList<>();
            for (DmSysConsolePluginDO pluginDO : pluginDOS) {
                DmSysConsolePluginStateDO stateDO = stateByKey.get(pluginDO.getPluginKey());
                DmSysConsolePluginVersionDO targetVersionDO = clusterVersions.get(pluginDO.getId());
                ConsoleInstancePluginItemVO itemVO = ConsoleInstancePluginItemVO.fromPlugin( //
                        pluginDO, //
                        targetVersionDO, //
                        stateDO, //
                        isAlive);
                itemVOS.add(itemVO);

                if (isAlive && StringUtils.isNotBlank(itemVO.getLoadedVersion())) {
                    effectiveVersions.computeIfAbsent(pluginDO.getId(), id -> new TreeSet<>()).add(itemVO.getLoadedVersion());
                }
            }

            for (DmSysConsolePluginStateDO stateDO : stateByKey.values()) {
                if (pluginKeys.contains(stateDO.getPluginKey()) || !stateDO.isLoaded()) {
                    continue;
                }

                itemVOS.add(ConsoleInstancePluginItemVO.pendingUninstall(stateDO, isAlive));

                if (isAlive) {
                    ConsolePendingUninstallPluginVO pendingVO = pendingUninstallMap.computeIfAbsent( //
                            stateDO.getPluginKey(), //
                            key -> ConsolePendingUninstallPluginVO.fromDO(stateDO));
                    pendingVO.getConsoleInstanceIds().add(consoleInstanceId);
                }
            }

            instancePlugins.put(consoleInstanceId, itemVOS);
        }

        List<ConsolePluginVO> pluginVOS = new ArrayList<>();
        for (DmSysConsolePluginDO pluginDO : pluginDOS) {
            Set<String> versions = effectiveVersions.getOrDefault(pluginDO.getId(), Collections.emptySet());
            pluginVOS.add(ConsolePluginVO.fromDO(pluginDO, versions));
        }

        return ConsolePluginOverviewVO.of(pluginVOS, new ArrayList<>(pendingUninstallMap.values()), instancePlugins);
    }

    @Override
    public ConsolePluginVersionVO uploadPlugin(String uid, MultipartFile file) {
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

            DmSysConsolePluginVersionDO versionDO = new DmSysConsolePluginVersionDO();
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
            String msg = "[Console Plugin Service] Save commercial plugin version from " + fileName + " failed: " + ExceptionUtils.getRootCauseMessage(e);
            log.error(msg, e);
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_SAVE_FAILED.name(), e.getMessage()));
        } finally {
            deleteQuietly(staging);
        }
    }

    private ConsolePluginVersionVO persistVersion(String uid, CommercialPluginMetadata metadata, DmSysConsolePluginVersionDO versionDO) {
        DmSysConsolePluginMapper pluginMapper = this.systemDal.consolePluginMapper();
        DmSysConsolePluginVersionMapper versionMapper = this.systemDal.consolePluginVersionMapper();
        DmSysConsolePluginDO pluginDO = pluginMapper.lockMetadataByKey(metadata.getPluginKey());
        if (pluginDO == null) {
            pluginDO = new DmSysConsolePluginDO();
            pluginDO.setPluginKey(metadata.getPluginKey());
            pluginDO.setPluginName(metadata.getPluginName());
            pluginDO.setEnabled(true);
            pluginDO.setOperatorUid(uid);
            pluginMapper.insert(pluginDO);
        }

        for (DmSysConsolePluginVersionDO savedDO : versionMapper.listByPluginId(pluginDO.getId())) {
            if (!savedDO.getPluginVersion().equals(versionDO.getPluginVersion())) {
                continue;
            }

            if (!savedDO.getFileSha256().equalsIgnoreCase(versionDO.getFileSha256())) {
                throw new ErrorMessageException(DmI18nUtils.getMessage( //
                        I18nDmMsgKeys.CONSOLE_PLUGIN_VERSION_EXISTS.name(), //
                        versionDO.getPluginVersion()));
            }
            return ConsolePluginVersionVO.fromDO(savedDO);
        }

        versionDO.setPluginId(pluginDO.getId());
        versionMapper.insert(versionDO);
        return ConsolePluginVersionVO.fromDO(versionDO);
    }

    @Override
    public List<ConsolePluginVersionVO> listVersions(Long pluginId) {
        return this.systemDal.consolePluginVersionMapper()
            .listByPluginId(pluginId) //
            .stream() //
            .map(ConsolePluginVersionVO::fromDO) //
            .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public void setActiveVersion(String uid, SetConsolePluginActiveVersionFO fo) {
        DmSysConsolePluginMapper pluginMapper = this.systemDal.consolePluginMapper();
        Long pluginId = fo.getPluginId();
        Long versionId = fo.getVersionId();
        DmSysConsolePluginDO pluginDO = pluginMapper.lockMetadataById(pluginId);
        if (pluginDO == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_NOT_FOUND.name()));
        }

        if (Objects.equals(pluginDO.getActiveVersionId(), versionId)) {
            return;
        }

        if (versionId != null && this.systemDal.consolePluginVersionMapper().listByPluginId(pluginId).stream().noneMatch(versionDO -> versionId.equals(versionDO.getId()))) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_VERSION_NOT_FOUND.name()));
        }

        pluginMapper.updateActiveVersion(pluginId, versionId, uid);
    }

    @Override
    public void updatePluginEnabled(String uid, Long pluginId, boolean enabled) {
        int updated = this.systemDal.consolePluginMapper().updateEnabled(pluginId, enabled, uid);
        if (updated != 1) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_NOT_FOUND.name()));
        }
    }

    @Override
    @Transactional
    public void deletePlugin(String uid, Long pluginId) {
        DmSysConsolePluginMapper pluginMapper = this.systemDal.consolePluginMapper();
        if (pluginMapper.lockMetadataById(pluginId) == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_PLUGIN_NOT_FOUND.name()));
        }

        this.systemDal.consolePluginVersionMapper().deleteByPluginId(pluginId);
        pluginMapper.deleteById(pluginId);
    }

    @Override
    public void restartConsoleNode(String uid, String consoleInstanceId) {
        log.info("[Console Plugin Service] User {} requested restart for Console node '{}'.", uid, consoleInstanceId);
        this.syncService.requestNodeRestart(consoleInstanceId);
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
            log.warn("[Console Plugin Service] Delete plugin staging file failed: {}, reason: {}", file, ExceptionUtils.getRootCauseMessage(e));
        }
    }
}
