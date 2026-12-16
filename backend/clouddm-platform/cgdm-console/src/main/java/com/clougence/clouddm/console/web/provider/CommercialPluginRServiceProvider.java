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
package com.clougence.clouddm.console.web.provider;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clougence.clouddm.api.console.plugin.CommercialPluginRService;
import com.clougence.clouddm.api.console.plugin.PluginPackageDTO;
import com.clougence.clouddm.api.console.plugin.WorkerPluginStateDTO;
import com.clougence.clouddm.comm.RSocketApiClass;
import com.clougence.clouddm.comm.constants.worker.WorkerConnStatus;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;
import com.clougence.clouddm.platform.dal.model.system.DmSysPluginDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysPluginStateDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysPluginVersionDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysWorkerDO;
import com.clougence.clouddm.sdk.PluginType;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RSocketApiClass
public class CommercialPluginRServiceProvider extends AbstractBasicProvider implements CommercialPluginRService {

    @Override
    @Transactional(readOnly = true)
    public List<PluginPackageDTO> fetchPluginManifest(WorkerIdentity identity) {
        if (!checkAccessKey(identity)) {
            throw new IllegalStateException("Worker authentication failed");
        }

        List<DmSysPluginDO> targets = new ArrayList<>();
        List<Long> versionIds = new ArrayList<>();
        for (DmSysPluginDO plugin : systemDal.pluginMapper().listAllMetadata()) {
            if (!plugin.isEnabled() || plugin.getActiveVersionId() == null || !plugin.getPluginType().includes(PluginType.SIDECAR)) {
                continue;
            }

            targets.add(plugin);
            versionIds.add(plugin.getActiveVersionId());
        }

        if (versionIds.isEmpty()) {
            return new ArrayList<>();
        }

        Map<Long, DmSysPluginVersionDO> versionsById = new HashMap<>();
        for (DmSysPluginVersionDO version : systemDal.pluginVersionMapper().listByIds(versionIds)) {
            versionsById.put(version.getId(), version);
        }

        List<PluginPackageDTO> packages = new ArrayList<>();
        for (DmSysPluginDO plugin : targets) {
            DmSysPluginVersionDO version = versionsById.get(plugin.getActiveVersionId());
            if (version == null) {
                log.warn("[Commercial Plugin] Skip plugin {} because active version {} is missing", plugin.getPluginKey(), plugin.getActiveVersionId());
                continue;
            }

            packages.add(version.toPackage(plugin));
        }
        return packages;
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] readPluginPackage(WorkerIdentity identity, long pluginId, long versionId, long offset, int length) {
        if (!checkAccessKey(identity) || length < 1 || length > BLOCK_SIZE || offset < 0 || offset > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid worker or plugin range");
        }

        DmSysPluginDO plugin = systemDal.pluginMapper().selectById(pluginId);
        if (plugin == null || !plugin.isEnabled() || !Objects.equals(plugin.getActiveVersionId(), versionId) || !plugin.getPluginType().includes(PluginType.SIDECAR)) {
            throw new IllegalStateException("Plugin version is not active on Sidecar");
        }

        DmSysPluginVersionDO chunk = systemDal.pluginVersionMapper().readChunk(versionId, offset + 1, length);
        if (chunk == null || chunk.getJarContent() == null || chunk.getJarContent().length != length) {
            throw new IllegalStateException("Incomplete plugin package");
        }
        return chunk.getJarContent();
    }

    @Override
    @Transactional(rollbackFor = Throwable.class)
    public void reportPluginState(WorkerIdentity identity, List<WorkerPluginStateDTO> states) {
        if (!checkAccessKey(identity) || states == null) {
            throw new IllegalStateException("Invalid plugin report");
        }

        String wsn = identity.getWorkerSeqNumber();
        DmSysWorkerDO worker = systemDal.workerMapper().lockByWsn(wsn);
        if (worker == null || worker.getConnStatus() != WorkerConnStatus.CONNECTED || worker.getConnectionGeneration() != identity.getConnectionGeneration()
            || !Objects.equals(worker.getOwnerInstanceId(), identity.getOwnerConsoleId())) {
            throw new IllegalStateException("Stale worker plugin report");
        }

        List<DmSysPluginStateDO> rows = new ArrayList<>();
        for (WorkerPluginStateDTO state : states) {
            rows.add(DmSysPluginStateDO.forSidecar(wsn, state));
        }

        systemDal.pluginStateMapper().deleteByInstance(PluginType.SIDECAR, wsn);
        if (!rows.isEmpty()) {
            systemDal.pluginStateMapper().batchInsert(rows);
        }
    }
}
