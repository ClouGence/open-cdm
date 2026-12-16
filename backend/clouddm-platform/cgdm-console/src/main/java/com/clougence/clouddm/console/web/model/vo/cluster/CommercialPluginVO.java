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

import java.util.Date;

import com.clougence.clouddm.platform.dal.model.system.DmSysPluginDO;
import com.clougence.clouddm.sdk.PluginType;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CommercialPluginVO {

    private PluginType pluginType;

    private String     activeVersion;

    private int        effectiveCount;

    private int        instanceCount;

    private Long       id;

    private String     pluginName;

    private Long       activeVersionId;

    private boolean    enabled;

    private Date       gmtModified;

    public static CommercialPluginVO fromDO(DmSysPluginDO pluginDO) {
        CommercialPluginVO vo = new CommercialPluginVO();
        vo.setPluginType(pluginDO.getPluginType());
        vo.setId(pluginDO.getId());
        vo.setPluginName(pluginDO.getPluginName());
        vo.setActiveVersionId(pluginDO.getActiveVersionId());
        vo.setEnabled(pluginDO.isEnabled());
        vo.setGmtModified(pluginDO.getGmtModified());
        return vo;
    }
}
