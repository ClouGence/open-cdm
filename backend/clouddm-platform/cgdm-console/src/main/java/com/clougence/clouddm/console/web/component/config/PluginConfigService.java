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
package com.clougence.clouddm.console.web.component.config;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.clougence.clouddm.console.web.model.vo.RdpUserConfigVO;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;

public interface PluginConfigService<C> {

    /** Stable, unique key for plugin availability in the console settings. */
    String pluginName();

    /** Configuration keys managed by this plugin. */
    List<String> configNames();

    /** Returns the configuration keys that the console must hide while their plugins are unavailable. */
    List<String> unavailableConfigNames();

    /** Applies plugin status to the account's displayed settings. */
    void applyStatus(DmAuthUserDO owner, Collection<RdpUserConfigVO> configs);

    boolean isPluginAvailable();

    Optional<C> findEnabledConfig(String primaryUid);
}
