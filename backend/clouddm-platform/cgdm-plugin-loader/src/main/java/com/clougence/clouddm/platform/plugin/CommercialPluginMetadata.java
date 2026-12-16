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
package com.clougence.clouddm.platform.plugin;

import com.clougence.clouddm.sdk.PluginType;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CommercialPluginMetadata {

    private PluginType pluginType;

    private String     pluginKey;

    private String     pluginName;

    private String     version;

    private String     sdkVersion;

    public CommercialPluginMetadata(String pluginKey, String pluginName, String version, String sdkVersion, PluginType pluginType){
        this.pluginKey = pluginKey;
        this.pluginName = pluginName;
        this.version = version;
        this.sdkVersion = sdkVersion;
        this.pluginType = pluginType;
    }
}
