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

import java.util.List;
import java.util.Map;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ConsolePluginOverviewVO {

    private List<ConsolePluginVO>                          plugins;

    private List<ConsolePendingUninstallPluginVO>          pendingUninstallPlugins;

    private Map<String, List<ConsoleInstancePluginItemVO>> instancePlugins;

    public static ConsolePluginOverviewVO of(List<ConsolePluginVO> plugins, //
                                             List<ConsolePendingUninstallPluginVO> pendingUninstallPlugins, //
                                             Map<String, List<ConsoleInstancePluginItemVO>> instancePlugins) {
        ConsolePluginOverviewVO vo = new ConsolePluginOverviewVO();
        vo.setPlugins(plugins);
        vo.setPendingUninstallPlugins(pendingUninstallPlugins);
        vo.setInstancePlugins(instancePlugins);
        return vo;
    }
}
