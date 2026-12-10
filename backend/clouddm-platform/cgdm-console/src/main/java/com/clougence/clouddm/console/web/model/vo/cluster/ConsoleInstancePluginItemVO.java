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
package com.clougence.clouddm.console.web.model.vo.cluster;

import com.clougence.clouddm.console.web.component.plugin.ConsolePluginEffectiveStatus;
import com.clougence.clouddm.platform.dal.model.system.DmSysConsolePluginDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysConsolePluginStateDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysConsolePluginVersionDO;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ConsoleInstancePluginItemVO {

    private String  pluginName;

    private Long    targetVersionId;

    private String  targetVersion;

    private String  loadedVersion;

    private boolean uninstalled;

    private String  effectiveStatus;

    public static ConsoleInstancePluginItemVO fromPlugin(DmSysConsolePluginDO pluginDO, DmSysConsolePluginVersionDO targetVersionDO, //
                                                         DmSysConsolePluginStateDO stateDO, boolean isAlive) {
        ConsoleInstancePluginItemVO vo = new ConsoleInstancePluginItemVO();
        vo.setPluginName(pluginDO.getPluginName());
        if (targetVersionDO != null) {
            vo.setTargetVersionId(targetVersionDO.getId());
            vo.setTargetVersion(targetVersionDO.getPluginVersion());
        }

        boolean isEnabled = pluginDO.isEnabled();
        Long desiredId = isEnabled && targetVersionDO != null ? targetVersionDO.getId() : null;
        boolean isLoaded = stateDO != null && stateDO.isLoaded();
        if (isLoaded) {
            vo.setLoadedVersion(stateDO.getPluginVersion());
        }

        boolean isMatchingLoad = stateDO != null && desiredId != null && desiredId.equals(stateDO.getVersionId());
        ConsolePluginEffectiveStatus effectiveStatus;
        if (!isAlive) {
            effectiveStatus = ConsolePluginEffectiveStatus.OFFLINE;
        } else if (isLoaded && isMatchingLoad) {
            effectiveStatus = ConsolePluginEffectiveStatus.EFFECTIVE;
        } else if (isMatchingLoad) {
            effectiveStatus = ConsolePluginEffectiveStatus.LOAD_FAILED;
        } else if (desiredId != null || isLoaded) {
            effectiveStatus = ConsolePluginEffectiveStatus.PENDING_RESTART;
        } else {
            effectiveStatus = ConsolePluginEffectiveStatus.DISABLED;
        }

        vo.setEffectiveStatus(effectiveStatus.name());
        return vo;
    }

    public static ConsoleInstancePluginItemVO pendingUninstall(DmSysConsolePluginStateDO stateDO, boolean isAlive) {
        ConsoleInstancePluginItemVO vo = new ConsoleInstancePluginItemVO();
        vo.setPluginName(stateDO.getPluginName());
        vo.setLoadedVersion(stateDO.getPluginVersion());
        vo.setUninstalled(true);
        vo.setEffectiveStatus(isAlive ? ConsolePluginEffectiveStatus.PENDING_RESTART.name() : ConsolePluginEffectiveStatus.OFFLINE.name());
        return vo;
    }
}
