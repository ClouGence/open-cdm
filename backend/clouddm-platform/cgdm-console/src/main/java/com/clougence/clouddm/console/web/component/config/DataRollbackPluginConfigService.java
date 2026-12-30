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

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.console.web.component.config.RootUserConfig.Fields;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.global.i18n.I18nUserConfigMsgKeys;
import com.clougence.clouddm.console.web.model.vo.RdpUserConfigVO;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysUserConfDO;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.rollback.DataRollbackSpi;
import com.clougence.clouddm.sdk.rollback.RollbackPolicyConfig;
import com.clougence.rdp.service.RdpNotifyService;
import com.clougence.rdp.service.model.UserConfigMO;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;

@Service
public class DataRollbackPluginConfigService implements PluginConfigService<RollbackPolicyConfig>, RdpNotifyService {

    public static final int           MIN_MAX_PAYLOAD_MB = 1;

    public static final int           MAX_MAX_PAYLOAD_MB = 2048;

    public static final int           MIN_TTL_HOURS      = 1;

    public static final int           MAX_TTL_HOURS      = 8760;

    private static final List<String> CONFIG_NAMES       = List.of( //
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
    public List<String> unavailableConfigNames() {
        return isPluginAvailable() ? List.of() : configNames();
    }

    @Override
    public boolean isPluginAvailable() { return PluginManager.isReady() && PluginManager.findSpi(DataRollbackSpi.class, pluginName()) != null; }

    public boolean isEnabledForOwner(String primaryUid) {
        return findEnabledConfig(primaryUid).isPresent();
    }

    @Override
    public void notifyUserConfig(String ownerUid, List<UserConfigMO> configList) {
        if (configList == null) {
            return;
        }

        for (UserConfigMO config : configList) {
            if (config == null) {
                continue;
            }

            String name = config.getConfig();
            if (Fields.dataRollbackMaxPayloadMb.equals(name)) {
                validateIntRange(config.getNewValue(), MIN_MAX_PAYLOAD_MB, MAX_MAX_PAYLOAD_MB, I18nUserConfigMsgKeys.DATA_ROLLBACK_MAX_PAYLOAD_MB);
            } else if (Fields.dataRollbackTtlHours.equals(name)) {
                validateIntRange(config.getNewValue(), MIN_TTL_HOURS, MAX_TTL_HOURS, I18nUserConfigMsgKeys.DATA_ROLLBACK_TTL_HOURS);
            }
        }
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

        int maxPayloadMb = parseIntInRange(values.get(Fields.dataRollbackMaxPayloadMb), MIN_MAX_PAYLOAD_MB, MAX_MAX_PAYLOAD_MB, RollbackPolicyConfig.DEFAULT_MAX_PAYLOAD_MB);
        int ttlHours = parseIntInRange(values.get(Fields.dataRollbackTtlHours), MIN_TTL_HOURS, MAX_TTL_HOURS, RollbackPolicyConfig.DEFAULT_TTL_HOURS);
        return Optional.of(new RollbackPolicyConfig(maxPayloadMb, ttlHours));
    }

    private void validateIntRange(String raw, int min, int max, I18nUserConfigMsgKeys label) {
        if (StringUtils.isBlank(raw)) {
            throw invalidConfigValue(label);
        }

        int value;
        try {
            value = Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            throw invalidConfigValue(label);
        }

        if (value < min || value > max) {
            throw invalidConfigValue(label);
        }
    }

    private ErrorMessageException invalidConfigValue(I18nUserConfigMsgKeys label) {
        return new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.SYS_CONFIG_VERIFICATION_ERROR, DmI18nUtils.getMessage(label)));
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

    private int parseIntInRange(String raw, int min, int max, int fallback) {
        if (StringUtils.isBlank(raw)) {
            return fallback;
        }

        try {
            int val = Integer.parseInt(raw.trim());
            if (val < min || val > max) {
                return fallback;
            }
            return val;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
