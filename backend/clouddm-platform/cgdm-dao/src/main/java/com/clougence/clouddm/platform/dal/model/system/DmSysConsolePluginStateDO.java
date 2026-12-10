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

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("dm_sys_console_plugin_state")
public class DmSysConsolePluginStateDO {

    @TableId(type = IdType.AUTO)
    private Long    id;

    @TableField(insertStrategy = FieldStrategy.NOT_NULL, updateStrategy = FieldStrategy.NOT_NULL)
    private Date    gmtCreate;

    @TableField(insertStrategy = FieldStrategy.NOT_NULL, updateStrategy = FieldStrategy.NOT_NULL)
    private Date    gmtModified;

    private String  consoleInstanceId;

    private String  pluginKey;

    private String  pluginName;

    private Long    versionId;

    private String  pluginVersion;

    private boolean loaded;

    public static DmSysConsolePluginStateDO fromDO(String consoleInstanceId, DmSysConsolePluginDO pluginDO, DmSysConsolePluginVersionDO versionDO) {
        DmSysConsolePluginStateDO stateDO = new DmSysConsolePluginStateDO();
        stateDO.setConsoleInstanceId(consoleInstanceId);
        stateDO.setPluginKey(pluginDO.getPluginKey());
        stateDO.setPluginName(pluginDO.getPluginName());
        stateDO.setVersionId(versionDO.getId());
        stateDO.setPluginVersion(versionDO.getPluginVersion());
        stateDO.setLoaded(false);
        return stateDO;
    }
}
