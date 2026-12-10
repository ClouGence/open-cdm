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

import java.util.ArrayList;
import java.util.List;

import com.clougence.clouddm.platform.dal.model.system.DmSysConsolePluginStateDO;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ConsolePendingUninstallPluginVO {

    private String       pluginKey;

    private String       pluginName;

    private String       loadedVersion;

    private List<String> consoleInstanceIds;

    public static ConsolePendingUninstallPluginVO fromDO(DmSysConsolePluginStateDO stateDO) {
        ConsolePendingUninstallPluginVO vo = new ConsolePendingUninstallPluginVO();
        vo.setPluginKey(stateDO.getPluginKey());
        vo.setPluginName(stateDO.getPluginName());
        vo.setLoadedVersion(stateDO.getPluginVersion());
        vo.setConsoleInstanceIds(new ArrayList<>());
        return vo;
    }
}
