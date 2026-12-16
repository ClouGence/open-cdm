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
import com.clougence.clouddm.api.console.plugin.PluginPackageDTO;

import lombok.Data;

@Data
@TableName("dm_sys_plugin_version")
public class DmSysPluginVersionDO {

    @TableId(type = IdType.AUTO)
    private Long   id;

    @TableField(insertStrategy = FieldStrategy.NOT_NULL, updateStrategy = FieldStrategy.NOT_NULL)
    private Date   gmtCreate;

    @TableField(insertStrategy = FieldStrategy.NOT_NULL, updateStrategy = FieldStrategy.NOT_NULL)
    private Date   gmtModified;

    private Long   pluginId;

    private String pluginVersion;

    private String sdkVersion;

    private String fileName;

    private Long   fileSize;

    private String fileSha256;

    private String operatorUid;

    private byte[] jarContent;

    public PluginPackageDTO toPackage(DmSysPluginDO plugin) {
        PluginPackageDTO pkg = new PluginPackageDTO();
        pkg.setPluginId(pluginId);
        pkg.setPluginKey(plugin.getPluginKey());
        pkg.setPluginName(plugin.getPluginName());
        pkg.setVersionId(id);
        pkg.setPluginVersion(pluginVersion);
        pkg.setSdkVersion(sdkVersion);
        pkg.setFileSize(fileSize);
        pkg.setFileSha256(fileSha256);
        return pkg;
    }

}
