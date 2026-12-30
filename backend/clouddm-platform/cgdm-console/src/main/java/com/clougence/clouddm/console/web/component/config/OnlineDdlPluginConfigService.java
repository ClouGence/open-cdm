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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.base.metadata.ui.DsFeatureIDs;
import com.clougence.clouddm.console.web.component.config.RootUserConfig.Fields;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.model.vo.RdpUserConfigVO;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysUserConfDO;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.rdp.service.RdpNotifyService;
import com.clougence.rdp.service.model.UserConfigMO;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class OnlineDdlPluginConfigService implements PluginConfigService<Map<String, Object>>, RdpNotifyService {

    private static final List<String> CONFIG_NAMES = List
        .of(Fields.onlineDdlChunkSize, Fields.onlineDdlCutOverLockTimeoutSeconds, Fields.onlineDdlCutOverRetries, Fields.onlineDdlMaxLagMillis);

    private final SystemDal           systemDal;

    @Override
    public void applyStatus(DmAuthUserDO owner, Collection<RdpUserConfigVO> configs) {
        boolean available = isPluginAvailable();
        for (RdpUserConfigVO config : configs) {
            if (CONFIG_NAMES.contains(config.getConfigName())) {
                config.setPluginAvailable(available);
                config.setEffectiveEnabled(available);
                if (!available) {
                    config.setReadOnly(true);
                }
            }
        }
    }

    @Override
    public boolean isPluginAvailable() { return PluginManager.isReady() && PluginManager.hasFeature(DsFeatureIDs.FUNC_ONLINE_DDL_SUPPORT); }

    @Override
    public Optional<Map<String, Object>> findEnabledConfig(String primaryUid) {
        if (!isPluginAvailable()) {
            return Optional.empty();
        }

        Map<String, Integer> saved = new HashMap<>();
        for (DmSysUserConfDO setting : this.systemDal.userConfMapper().listByUidAndConfigNames(primaryUid, CONFIG_NAMES)) {
            String name = setting.getConfigName();
            saved.put(name, parseValue(name, setting.getConfigValue()));
        }

        return Optional.of(Map.of("chunkSize", saved.getOrDefault(Fields.onlineDdlChunkSize, 1000), //
                "cutOverLockTimeoutSeconds", saved.getOrDefault(Fields.onlineDdlCutOverLockTimeoutSeconds, 3), //
                "cutOverRetries", saved.getOrDefault(Fields.onlineDdlCutOverRetries, 5), //
                "maxLagMillis", saved.getOrDefault(Fields.onlineDdlMaxLagMillis, 1500)));
    }

    @Override
    public void notifyUserConfig(String ownerUid, List<UserConfigMO> configList) {
        for (UserConfigMO config : configList) {
            if (CONFIG_NAMES.contains(config.getConfig())) {
                parseValue(config.getConfig(), config.getNewValue());
            }
        }
    }

    private static int parseValue(String name, String value) {
        try {
            return switch (name) {
                case Fields.onlineDdlChunkSize -> boundedInteger(value, 10, 100000);
                case Fields.onlineDdlCutOverLockTimeoutSeconds -> boundedInteger(value, 1, 60);
                case Fields.onlineDdlCutOverRetries -> boundedInteger(value, 1, 100);
                case Fields.onlineDdlMaxLagMillis -> boundedInteger(value, 0, Integer.MAX_VALUE);
                default -> throw new IllegalArgumentException("Unknown Online DDL option");
            };
        } catch (IllegalArgumentException e) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.SYS_CONFIG_VERIFICATION_ERROR.name(), name));
        }
    }

    private static int boundedInteger(String value, int min, int max) {
        int number = Integer.parseInt(value);
        if (number < min || number > max) {
            throw new IllegalArgumentException("Configuration value out of range");
        }
        return number;
    }
}
