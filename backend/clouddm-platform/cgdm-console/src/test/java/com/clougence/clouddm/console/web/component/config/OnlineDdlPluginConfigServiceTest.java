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
import java.util.Map;

import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.MockedStatic;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.base.metadata.ui.DsFeatureIDs;
import com.clougence.clouddm.console.web.component.config.RootUserConfig.Fields;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.model.vo.RdpUserConfigVO;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysUserConfMapper;
import com.clougence.clouddm.platform.dal.model.system.DmSysUserConfDO;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.service.ddl.DdlExecSpi;
import com.clougence.rdp.service.model.UserConfigMO;

public class OnlineDdlPluginConfigServiceTest {

    private final SystemDal                    systemDal = mock(SystemDal.class);
    private final OnlineDdlPluginConfigService service   = new OnlineDdlPluginConfigService(systemDal);

    @BeforeClass
    public static void initI18nBeforeMockingPluginManager() {
        assertNotNull(DmI18nUtils.getInstance());
    }

    @Test
    public void unavailablePluginOnlyMarksOnlineDdlSettingsReadOnly() {
        RdpUserConfigVO ddl = new RdpUserConfigVO();
        ddl.setConfigName(Fields.onlineDdlChunkSize);
        RdpUserConfigVO other = new RdpUserConfigVO();
        other.setConfigName(Fields.defaultLanguage);
        other.setReadOnly(false);

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            plugins.when(PluginManager::isReady).thenReturn(true);
            plugins.when(() -> PluginManager.hasFeature(DsFeatureIDs.FUNC_ONLINE_DDL_SUPPORT)).thenReturn(true);
            service.applyStatus(null, List.of(ddl, other));
            assertEquals(Boolean.FALSE, ddl.getPluginAvailable());
            assertEquals(Boolean.FALSE, ddl.getEffectiveEnabled());
            assertTrue(ddl.isReadOnly());
            assertFalse(other.isReadOnly());
            assertTrue(service.findEnabledConfig("owner").isEmpty());
            assertEquals(DdlExecSpi.ONLINE_DDL, service.pluginName());
            assertEquals(List.of(Fields.onlineDdlChunkSize, Fields.onlineDdlCutOverLockTimeoutSeconds, Fields.onlineDdlCutOverRetries, Fields.onlineDdlMaxLagMillis), service
                .unavailableConfigNames());
            verifyNoInteractions(systemDal);
        }
    }

    @Test
    public void readsStoredIntegersWithoutRecheckingSaveBounds() {
        DmSysUserConfMapper mapper = mock(DmSysUserConfMapper.class);
        when(systemDal.userConfMapper()).thenReturn(mapper);
        DmSysUserConfDO chunkSize = new DmSysUserConfDO();
        chunkSize.setConfigName(Fields.onlineDdlChunkSize);
        chunkSize.setConfigValue("2000");
        when(mapper.listByUidAndConfigNames(eq("owner"), anyList())).thenReturn(List.of()).thenReturn(List.of(chunkSize));

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            plugins.when(PluginManager::isReady).thenReturn(true);
            plugins.when(() -> PluginManager.findSpi(DdlExecSpi.class, DdlExecSpi.ONLINE_DDL)).thenReturn(mock(DdlExecSpi.class));

            assertTrue(service.unavailableConfigNames().isEmpty());
            assertEquals(Map.of("chunkSize", 1000, "cutOverLockTimeoutSeconds", 3, "cutOverRetries", 5, "maxLagMillis", 1500), service.findEnabledConfig("owner").orElseThrow());
            assertEquals(2000, service.findEnabledConfig("owner").orElseThrow().get("chunkSize"));
            chunkSize.setConfigValue("9");
            assertEquals(9, service.findEnabledConfig("owner").orElseThrow().get("chunkSize"));
        }
    }

    @Test
    public void validatesOnlyOnlineDdlSettingsDuringSave() {
        checkBounds(Fields.onlineDdlChunkSize, 10, 100000);
        checkBounds(Fields.onlineDdlCutOverLockTimeoutSeconds, 1, 60);
        checkBounds(Fields.onlineDdlCutOverRetries, 1, 100);
        checkBounds(Fields.onlineDdlMaxLagMillis, 0, Integer.MAX_VALUE);
        notifyChange(Fields.defaultLanguage, "zh_CN");
        assertRejected(() -> notifyChange(Fields.onlineDdlChunkSize, "1.5"));
        assertRejected(() -> notifyChange(Fields.onlineDdlChunkSize, null));
    }

    private void assertRejected(Runnable action) {
        try {
            action.run();
            fail("Expected invalid Online DDL settings to be rejected.");
        } catch (ErrorMessageException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    private void checkBounds(String name, int min, int max) {
        notifyChange(name, Integer.toString(min));
        notifyChange(name, Integer.toString(max));
        assertRejected(() -> notifyChange(name, Integer.toString(min - 1)));
        assertRejected(() -> notifyChange(name, Long.toString(max + 1L)));
    }

    private void notifyChange(String name, String value) {
        UserConfigMO change = new UserConfigMO();
        change.setConfig(name);
        change.setNewValue(value);
        service.notifyUserConfig("owner", List.of(change));
    }
}
