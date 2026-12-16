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
package com.clougence.clouddm.platform.dal.model.system;

import java.util.Date;

import com.baomidou.mybatisplus.annotation.*;
import com.clougence.clouddm.api.console.plugin.PluginStatus;
import com.clougence.clouddm.api.console.plugin.WorkerPluginStateDTO;
import com.clougence.clouddm.sdk.PluginType;
import com.clougence.utils.StringUtils;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("dm_sys_plugin_state")
public class DmSysPluginStateDO {

    @TableId(type = IdType.AUTO)
    private Long         id;

    @TableField(insertStrategy = FieldStrategy.NOT_NULL, updateStrategy = FieldStrategy.NOT_NULL)
    private Date         gmtCreate;

    @TableField(insertStrategy = FieldStrategy.NOT_NULL, updateStrategy = FieldStrategy.NOT_NULL)
    private Date         gmtModified;

    /** Console instance ID for CONSOLE, or worker sequence number (wsn) for SIDECAR. */
    private String       instanceId;

    private PluginType   instanceType;

    private PluginStatus pluginStatus;

    private String       errorMessage;

    private String       pluginKey;

    private String       pluginName;

    private Long         versionId;

    private String       pluginVersion;

    private boolean      loaded;

    public static DmSysPluginStateDO forConsole(String instanceId, DmSysPluginDO pluginDO, DmSysPluginVersionDO versionDO) {
        DmSysPluginStateDO stateDO = new DmSysPluginStateDO();
        stateDO.setInstanceId(instanceId);
        stateDO.setInstanceType(PluginType.CONSOLE);
        stateDO.setPluginKey(pluginDO.getPluginKey());
        stateDO.setPluginName(pluginDO.getPluginName());
        stateDO.setVersionId(versionDO.getId());
        stateDO.setPluginVersion(versionDO.getPluginVersion());
        stateDO.setLoaded(false);
        return stateDO;
    }

    public static DmSysPluginStateDO forSidecar(String wsn, WorkerPluginStateDTO state) {
        DmSysPluginStateDO row = new DmSysPluginStateDO();
        row.setInstanceType(PluginType.SIDECAR);
        row.setInstanceId(wsn);
        row.setPluginKey(state.getPluginKey());
        row.setPluginName(state.getPluginName());
        row.setVersionId(state.getVersionId());
        row.setPluginVersion(state.getPluginVersion());
        row.setLoaded(state.isLoaded());
        row.setPluginStatus(state.getPluginStatus());
        row.setErrorMessage(StringUtils.left(state.getErrorMessage(), 1024));
        return row;
    }
}
