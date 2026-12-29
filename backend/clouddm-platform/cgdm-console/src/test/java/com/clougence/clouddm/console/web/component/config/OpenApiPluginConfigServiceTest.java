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

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import java.util.List;

import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.MockedStatic;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.console.web.component.config.RootUserConfig.Fields;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.model.vo.RdpUserConfigVO;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysUserConfMapper;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysUserConfDO;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.mcp.McpSpi;
import com.clougence.clouddm.sdk.openapi.OpenApiSpi;
import com.clougence.rdp.service.model.UserConfigMO;

public class OpenApiPluginConfigServiceTest {

    @BeforeClass
    public static void initI18nBeforeMockingPluginManager() {
        assertNotNull(DmI18nUtils.getInstance());
    }

    @Test
    public void applyStatusMarksReadOnlyWhenPluginUnavailable() {
        SystemDal systemDal = mock(SystemDal.class);
        OpenApiPluginConfigService service = new OpenApiPluginConfigService(systemDal);
        DmAuthUserDO owner = new DmAuthUserDO();
        owner.setUid("pri-1");

        RdpUserConfigVO openApiVo = configVo(Fields.openApiEnabled, "true");
        RdpUserConfigVO mcpVo = configVo(Fields.mcpEnabled, "true");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            plugins.when(PluginManager::isReady).thenReturn(true);
            plugins.when(() -> PluginManager.findSpi(OpenApiSpi.class, OpenApiSpi.NAME)).thenReturn(null);
            plugins.when(() -> PluginManager.findSpi(McpSpi.class, McpSpi.NAME)).thenReturn(null);

            service.applyStatus(owner, List.of(openApiVo, mcpVo));
        }

        assertEquals(Boolean.FALSE, openApiVo.getPluginAvailable());
        assertEquals(Boolean.FALSE, openApiVo.getEffectiveEnabled());
        assertTrue(openApiVo.isReadOnly());

        assertEquals(Boolean.FALSE, mcpVo.getPluginAvailable());
        assertEquals(Boolean.FALSE, mcpVo.getEffectiveEnabled());
        assertTrue(mcpVo.isReadOnly());
    }

    @Test
    public void applyStatusMarksEffectiveWhenPluginAvailableAndEnabled() {
        SystemDal systemDal = mock(SystemDal.class);
        OpenApiPluginConfigService service = new OpenApiPluginConfigService(systemDal);
        DmAuthUserDO owner = new DmAuthUserDO();
        owner.setUid("pri-1");

        RdpUserConfigVO openApiVo = configVo(Fields.openApiEnabled, "true");
        RdpUserConfigVO mcpVo = configVo(Fields.mcpEnabled, "false");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            plugins.when(PluginManager::isReady).thenReturn(true);
            plugins.when(() -> PluginManager.findSpi(OpenApiSpi.class, OpenApiSpi.NAME)).thenReturn(mock(OpenApiSpi.class));
            plugins.when(() -> PluginManager.findSpi(McpSpi.class, McpSpi.NAME)).thenReturn(mock(McpSpi.class));

            service.applyStatus(owner, List.of(openApiVo, mcpVo));
        }

        assertEquals(Boolean.TRUE, openApiVo.getPluginAvailable());
        assertEquals(Boolean.TRUE, openApiVo.getEffectiveEnabled());
        assertFalse(openApiVo.isReadOnly());

        assertEquals(Boolean.TRUE, mcpVo.getPluginAvailable());
        assertEquals(Boolean.FALSE, mcpVo.getEffectiveEnabled());
        assertFalse(mcpVo.isReadOnly());
    }

    @Test
    public void isEnabledDefaultsToFalseAndHonorsSavedSwitch() {
        SystemDal systemDal = mock(SystemDal.class);
        DmSysUserConfMapper mapper = mock(DmSysUserConfMapper.class);
        when(systemDal.userConfMapper()).thenReturn(mapper);

        DmSysUserConfDO enabled = new DmSysUserConfDO();
        enabled.setConfigValue("true");
        when(mapper.queryByUidAndConfigName("pri-1", Fields.openApiEnabled)).thenReturn(enabled);
        when(mapper.queryByUidAndConfigName("pri-1", Fields.mcpEnabled)).thenReturn(null);

        OpenApiPluginConfigService service = new OpenApiPluginConfigService(systemDal);

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            plugins.when(PluginManager::isReady).thenReturn(true);
            plugins.when(() -> PluginManager.findSpi(OpenApiSpi.class, OpenApiSpi.NAME)).thenReturn(mock(OpenApiSpi.class));
            plugins.when(() -> PluginManager.findSpi(McpSpi.class, McpSpi.NAME)).thenReturn(mock(McpSpi.class));

            assertTrue(service.isOpenApiEnabled("pri-1"));
            assertFalse(service.isMcpEnabled("pri-1"));
            assertTrue(service.findEnabledConfig("pri-1").isPresent());
            assertTrue(service.findEnabledConfig("pri-1").get().isOpenApiEnabled());
            assertFalse(service.findEnabledConfig("pri-1").get().isMcpEnabled());
        }
    }

    @Test
    public void notifyUserConfigRejectsWhenPluginUnavailableOrNonBoolean() {
        SystemDal systemDal = mock(SystemDal.class);
        OpenApiPluginConfigService service = new OpenApiPluginConfigService(systemDal);

        UserConfigMO mcpEnable = new UserConfigMO();
        mcpEnable.setConfig(Fields.mcpEnabled);
        mcpEnable.setNewValue("true");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            plugins.when(PluginManager::isReady).thenReturn(true);
            plugins.when(() -> PluginManager.findSpi(McpSpi.class, McpSpi.NAME)).thenReturn(null);

            try {
                service.notifyUserConfig("pri-1", List.of(mcpEnable));
                fail("Expected ErrorMessageException when MCP plugin is unavailable.");
            } catch (ErrorMessageException ignored) {
                // expected
            }
        }

        UserConfigMO invalidBoolean = new UserConfigMO();
        invalidBoolean.setConfig(Fields.openApiEnabled);
        invalidBoolean.setNewValue("yes");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            plugins.when(PluginManager::isReady).thenReturn(true);
            plugins.when(() -> PluginManager.findSpi(OpenApiSpi.class, OpenApiSpi.NAME)).thenReturn(mock(OpenApiSpi.class));

            try {
                service.notifyUserConfig("pri-1", List.of(invalidBoolean));
                fail("Expected ErrorMessageException for non-boolean config value.");
            } catch (ErrorMessageException ignored) {
                // expected
            }
        }
    }

    @Test
    public void requireEnabledRejectsDisabledSwitch() {
        SystemDal systemDal = mock(SystemDal.class);
        DmSysUserConfMapper mapper = mock(DmSysUserConfMapper.class);
        when(systemDal.userConfMapper()).thenReturn(mapper);
        when(mapper.queryByUidAndConfigName("pri-1", Fields.mcpEnabled)).thenReturn(null);

        OpenApiPluginConfigService service = new OpenApiPluginConfigService(systemDal);

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            plugins.when(PluginManager::isReady).thenReturn(true);
            plugins.when(() -> PluginManager.findSpi(McpSpi.class, McpSpi.NAME)).thenReturn(mock(McpSpi.class));

            try {
                service.requireMcpEnabled("pri-1");
                fail("Expected ErrorMessageException when MCP access is disabled.");
            } catch (ErrorMessageException ignored) {
                // expected
            }
        }
    }

    @Test
    public void resolveDefaultLanguageFallsBackToZhCnAndHonorsSavedPreference() {
        SystemDal systemDal = mock(SystemDal.class);
        DmSysUserConfMapper mapper = mock(DmSysUserConfMapper.class);
        when(systemDal.userConfMapper()).thenReturn(mapper);

        DmSysUserConfDO english = new DmSysUserConfDO();
        english.setConfigValue("en_US");
        when(mapper.queryByUidAndConfigName("pri-en", Fields.defaultLanguage)).thenReturn(english);
        when(mapper.queryByUidAndConfigName("pri-default", Fields.defaultLanguage)).thenReturn(null);

        OpenApiPluginConfigService service = new OpenApiPluginConfigService(systemDal);
        assertEquals("en_US", service.resolveDefaultLanguage("pri-en"));
        assertEquals("zh_CN", service.resolveDefaultLanguage("pri-default"));
        assertEquals("zh_CN", service.resolveDefaultLanguage(null));
    }

    @Test
    public void resolvesAndValidatesOnlineMaxRowsAndApiMaxResponseSize() {
        SystemDal systemDal = mock(SystemDal.class);
        DmSysUserConfMapper mapper = mock(DmSysUserConfMapper.class);
        when(systemDal.userConfMapper()).thenReturn(mapper);

        DmSysUserConfDO customRows = new DmSysUserConfDO();
        customRows.setConfigValue("5000");
        DmSysUserConfDO unlimitedRows = new DmSysUserConfDO();
        unlimitedRows.setConfigValue("-1");
        DmSysUserConfDO customResponseMb = new DmSysUserConfDO();
        customResponseMb.setConfigValue("8");
        DmSysUserConfDO oversizedResponseMb = new DmSysUserConfDO();
        oversizedResponseMb.setConfigValue("64");

        when(mapper.queryByUidAndConfigName("pri-custom", Fields.onlineMaxRecordCount)).thenReturn(customRows);
        when(mapper.queryByUidAndConfigName("pri-unlimited", Fields.onlineMaxRecordCount)).thenReturn(unlimitedRows);
        when(mapper.queryByUidAndConfigName("pri-default", Fields.onlineMaxRecordCount)).thenReturn(null);
        when(mapper.queryByUidAndConfigName("pri-custom", Fields.apiMaxResponseMegaByte)).thenReturn(customResponseMb);
        when(mapper.queryByUidAndConfigName("pri-oversized", Fields.apiMaxResponseMegaByte)).thenReturn(oversizedResponseMb);
        when(mapper.queryByUidAndConfigName("pri-default", Fields.apiMaxResponseMegaByte)).thenReturn(null);

        OpenApiPluginConfigService service = new OpenApiPluginConfigService(systemDal);
        assertEquals(5000, service.resolveOnlineMaxRecordCount("pri-custom"));
        assertEquals(-1, service.resolveOnlineMaxRecordCount("pri-unlimited"));
        assertEquals(1000, service.resolveOnlineMaxRecordCount("pri-default"));
        assertEquals(8 * 1024 * 1024, service.resolveApiMaxResponseBytes("pri-custom"));
        assertEquals(16 * 1024 * 1024, service.resolveApiMaxResponseBytes("pri-oversized"));
        assertEquals(4 * 1024 * 1024, service.resolveApiMaxResponseBytes("pri-default"));

        UserConfigMO outOfRange = new UserConfigMO();
        outOfRange.setConfig(Fields.apiMaxResponseMegaByte);
        outOfRange.setNewValue("32");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            plugins.when(PluginManager::isReady).thenReturn(true);
            plugins.when(() -> PluginManager.findSpi(OpenApiSpi.class, OpenApiSpi.NAME)).thenReturn(mock(OpenApiSpi.class));
            plugins.when(() -> PluginManager.findSpi(McpSpi.class, McpSpi.NAME)).thenReturn(mock(McpSpi.class));

            try {
                service.notifyUserConfig("pri-custom", List.of(outOfRange));
                fail("Expected ErrorMessageException when apiMaxResponseMegaByte exceeds 16 MB.");
            } catch (ErrorMessageException ignored) {
                // expected
            }
        }
    }

    private static RdpUserConfigVO configVo(String name, String value) {
        RdpUserConfigVO vo = new RdpUserConfigVO();
        vo.setConfigName(name);
        vo.setConfigValue(value);
        vo.setReadOnly(false);
        return vo;
    }
}
