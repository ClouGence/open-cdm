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

import java.util.*;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.console.web.component.config.RootUserConfig.Fields;
import com.clougence.clouddm.console.web.model.vo.RdpUserConfigVO;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysUserConfDO;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.rollback.DataRollbackSpi;
import com.clougence.clouddm.sdk.rollback.RollbackPolicyConfig;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;

@Service
public class DataRollbackPluginConfigService implements PluginConfigService<RollbackPolicyConfig> {

    private static final List<String> CONFIG_NAMES = List.of( //
            Fields.dataRollbackEnabled, //
            Fields.dataRollbackMaxPayloadMb, //
            Fields.dataRollbackTtlHours //
    );

    @Resource
    private SystemDal                 systemDal;

    @Override
    public void applyStatus(DmAuthUserDO owner, Collection<RdpUserConfigVO> configs) {
        boolean pluginAvailable = isPluginAvailable();
        boolean effectiveEnabled;
        if (pluginAvailable && owner != null) {
            effectiveEnabled = isEnabledForOwner(owner.getUid());
        } else {
            effectiveEnabled = false;
        }

        for (RdpUserConfigVO config : configs) {
            if (!CONFIG_NAMES.contains(config.getConfigName())) {
                continue;
            }

            config.setPluginAvailable(pluginAvailable);
            config.setEffectiveEnabled(effectiveEnabled);
            if (!pluginAvailable) {
                config.setReadOnly(true);
            }
        }
    }

    @Override
    public String pluginName() {
        return DataRollbackSpi.NAME;
    }

    @Override
    public List<String> configNames() {
        return CONFIG_NAMES;
    }

    @Override
    public boolean isPluginAvailable() { return PluginManager.isReady() && PluginManager.findSpi(DataRollbackSpi.class, pluginName()) != null; }

    public boolean isEnabledForOwner(String primaryUid) {
        return findEnabledConfig(primaryUid).isPresent();
    }

    @Override
    public Optional<RollbackPolicyConfig> findEnabledConfig(String ownerUid) {
        if (!isPluginAvailable() || StringUtils.isBlank(ownerUid)) {
            return Optional.empty();
        }

        Map<String, String> values = loadValues(ownerUid);
        if (!Boolean.parseBoolean(values.get(Fields.dataRollbackEnabled))) {
            return Optional.empty();
        }

        int maxPayloadMb = parsePositiveInt(values.get(Fields.dataRollbackMaxPayloadMb), RollbackPolicyConfig.DEFAULT_MAX_PAYLOAD_MB);
        int ttlHours = parsePositiveInt(values.get(Fields.dataRollbackTtlHours), RollbackPolicyConfig.DEFAULT_TTL_HOURS);
        return Optional.of(new RollbackPolicyConfig(maxPayloadMb, ttlHours));
    }

    private Map<String, String> loadValues(String primaryUid) {
        List<DmSysUserConfDO> list = this.systemDal.userConfMapper().listByUidAndConfigNames(primaryUid, CONFIG_NAMES);
        Map<String, String> result = new HashMap<>();
        if (list == null) {
            return result;
        }

        for (DmSysUserConfDO item : list) {
            if (item != null && StringUtils.isNotBlank(item.getConfigName())) {
                result.put(item.getConfigName(), item.getConfigValue());
            }
        }
        return result;
    }

    private int parsePositiveInt(String raw, int fallback) {
        if (StringUtils.isBlank(raw)) {
            return fallback;
        }

        try {
            int val = Integer.parseInt(raw.trim());
            return val > 0 ? val : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
