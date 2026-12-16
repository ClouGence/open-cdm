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

import com.clougence.clouddm.api.console.plugin.PluginStatus;
import com.clougence.clouddm.platform.dal.model.system.DmSysPluginDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysPluginStateDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysPluginVersionDO;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class InstancePluginItemVO {

    private Long         pluginId;

    private String       pluginName;

    private String       targetVersion;

    private String       loadedVersion;

    private String       errorMessage;

    private boolean      uninstalled;

    private PluginStatus effectiveStatus;

    public void resolve(DmSysPluginDO plugin, DmSysPluginVersionDO target, DmSysPluginStateDO state, PluginInstanceVO node) {
        if (plugin != null) {
            pluginId = plugin.getId();
            pluginName = plugin.getPluginName();
        } else {
            pluginName = state.getPluginName();
            uninstalled = true;
        }

        Long targetVersionId = null;
        if (target != null && plugin.isEnabled()) {
            targetVersionId = target.getId();
            targetVersion = target.getPluginVersion();
        }

        if (state != null && state.isLoaded()) {
            loadedVersion = state.getPluginVersion();
        }

        if (!node.isOnline()) {
            effectiveStatus = PluginStatus.OFFLINE;
        } else if (targetVersionId == null) {
            if (state != null && state.isLoaded()) {
                effectiveStatus = PluginStatus.PENDING_UNINSTALL;
            } else {
                effectiveStatus = PluginStatus.DISABLED;
            }
        } else if (node.getSdkVersion() != null && !node.getSdkVersion().equals(target.getSdkVersion())) {
            effectiveStatus = PluginStatus.INCOMPATIBLE;
            errorMessage = "Plugin SDK " + target.getSdkVersion() + ", host SDK " + node.getSdkVersion();
        } else if (state != null && state.getPluginStatus() == PluginStatus.INCOMPATIBLE) {
            effectiveStatus = PluginStatus.INCOMPATIBLE;
            errorMessage = state.getErrorMessage();
        } else if (state != null && state.isLoaded() && targetVersionId.equals(state.getVersionId())) {
            effectiveStatus = PluginStatus.EFFECTIVE;
        } else if (state != null && !state.isLoaded() && targetVersionId.equals(state.getVersionId())) {
            effectiveStatus = PluginStatus.LOAD_FAILED;
            errorMessage = state.getErrorMessage();
        } else {
            effectiveStatus = PluginStatus.PENDING_RESTART;
        }
    }
}
