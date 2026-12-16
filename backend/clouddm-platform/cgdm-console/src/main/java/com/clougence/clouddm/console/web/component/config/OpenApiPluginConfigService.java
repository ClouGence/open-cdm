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
import com.clougence.clouddm.sdk.mcp.McpSpi;
import com.clougence.clouddm.sdk.openapi.OpenApiSpi;
import com.clougence.rdp.service.RdpNotifyService;
import com.clougence.rdp.service.model.UserConfigMO;
import com.clougence.utils.StringUtils;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class OpenApiPluginConfigService implements PluginConfigService<OpenApiAccessConfig>, RdpNotifyService {

    private static final String DEFAULT_LANGUAGE = "zh_CN";

    private final SystemDal     systemDal;

    @Override
    public void applyStatus(DmAuthUserDO owner, Collection<RdpUserConfigVO> configs) {
        boolean openApiAvailable = isPluginAvailable();
        boolean mcpAvailable = isMcpPluginAvailable();
        for (RdpUserConfigVO config : configs) {
            if (Fields.openApiEnabled.equals(config.getConfigName())) {
                config.setPluginAvailable(openApiAvailable);
                config.setEffectiveEnabled(openApiAvailable && owner != null && Boolean.parseBoolean(config.getConfigValue()));
                if (!openApiAvailable) {
                    config.setReadOnly(true);
                }
            } else if (Fields.mcpEnabled.equals(config.getConfigName())) {
                config.setPluginAvailable(mcpAvailable);
                config.setEffectiveEnabled(mcpAvailable && owner != null && Boolean.parseBoolean(config.getConfigValue()));
                if (!mcpAvailable) {
                    config.setReadOnly(true);
                }
            }
        }
    }

    @Override
    public boolean isPluginAvailable() { return PluginManager.isReady() && PluginManager.findSpi(OpenApiSpi.class, OpenApiSpi.NAME) != null; }

    public boolean isMcpPluginAvailable() { return PluginManager.isReady() && PluginManager.findSpi(McpSpi.class, McpSpi.NAME) != null; }

    public boolean isOpenApiEnabled(String primaryUid) {
        return isPluginAvailable() && isSwitchEnabled(primaryUid, Fields.openApiEnabled);
    }

    public boolean isMcpEnabled(String primaryUid) {
        return isMcpPluginAvailable() && isSwitchEnabled(primaryUid, Fields.mcpEnabled);
    }

    public String resolveDefaultLanguage(String primaryUid) {
        if (StringUtils.isBlank(primaryUid)) {
            return DEFAULT_LANGUAGE;
        }

        DmSysUserConfDO record = this.systemDal.userConfMapper().queryByUidAndConfigName(primaryUid, Fields.defaultLanguage);
        if (record == null || StringUtils.isBlank(record.getConfigValue())) {
            return DEFAULT_LANGUAGE;
        }

        return record.getConfigValue().trim();
    }

    public void requireOpenApiEnabled(String primaryUid) {
        requireOpenApiPluginAvailable();
        if (!isSwitchEnabled(primaryUid, Fields.openApiEnabled)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.OPENAPI_ACCESS_DISABLED));
        }
    }

    public void requireMcpEnabled(String primaryUid) {
        requireMcpPluginAvailable();
        if (!isSwitchEnabled(primaryUid, Fields.mcpEnabled)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.MCP_ACCESS_DISABLED));
        }
    }

    @Override
    public void notifyUserConfig(String ownerUid, List<UserConfigMO> configList) {
        for (UserConfigMO config : configList) {
            if (Fields.openApiEnabled.equals(config.getConfig())) {
                requireOpenApiPluginAvailable();
                validateBooleanValue(config.getNewValue(), I18nUserConfigMsgKeys.OPENAPI_ENABLED);
            } else if (Fields.mcpEnabled.equals(config.getConfig())) {
                requireMcpPluginAvailable();
                validateBooleanValue(config.getNewValue(), I18nUserConfigMsgKeys.MCP_ENABLED);
            }
        }
    }

    @Override
    public Optional<OpenApiAccessConfig> findEnabledConfig(String primaryUid) {
        boolean openApiEnabled = isOpenApiEnabled(primaryUid);
        boolean mcpEnabled = isMcpEnabled(primaryUid);
        if (!openApiEnabled && !mcpEnabled) {
            return Optional.empty();
        }
        return Optional.of(new OpenApiAccessConfig(openApiEnabled, mcpEnabled));
    }

    private void requireOpenApiPluginAvailable() {
        if (!isPluginAvailable()) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.OPENAPI_PLUGIN_UNAVAILABLE));
        }
    }

    private void requireMcpPluginAvailable() {
        if (!isMcpPluginAvailable()) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.MCP_PLUGIN_UNAVAILABLE));
        }
    }

    private boolean isSwitchEnabled(String primaryUid, String configName) {
        if (StringUtils.isBlank(primaryUid)) {
            return false;
        }
        DmSysUserConfDO record = this.systemDal.userConfMapper().queryByUidAndConfigName(primaryUid, configName);
        if (record == null) {
            return false;
        }
        return Boolean.parseBoolean(record.getConfigValue());
    }

    private static void validateBooleanValue(String value, I18nUserConfigMsgKeys label) {
        if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.SYS_CONFIG_VERIFICATION_ERROR, DmI18nUtils.getMessage(label)));
        }
    }
}
