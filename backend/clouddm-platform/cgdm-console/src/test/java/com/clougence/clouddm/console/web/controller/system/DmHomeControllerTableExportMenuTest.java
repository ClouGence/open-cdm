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
package com.clougence.clouddm.console.web.controller.system;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import java.util.*;
import java.util.stream.Collectors;

import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import com.clougence.clouddm.api.common.rpc.ResWebData;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.base.metadata.ui.DsFeatureIDs;
import com.clougence.clouddm.console.web.component.auth.DmAuthServiceForBiz;
import com.clougence.clouddm.console.web.component.config.UserConfigService;
import com.clougence.clouddm.console.web.component.dsconfig.DmDsConfigService;
import com.clougence.clouddm.console.web.component.dsconfig.impl.DsMenuUtils;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsConfig;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsMenu;
import com.clougence.clouddm.console.web.component.whitelist.impl.WhiteListServiceForBasic;
import com.clougence.clouddm.console.web.model.vo.ConsoleSettingsVO;
import com.clougence.clouddm.console.web.service.auth.RdpUserService;
import com.clougence.clouddm.dsfamily.definition.ui.browser.RdbUiMenuDef;
import com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel;
import com.clougence.clouddm.sdk.ui.menus.DsMenuType;

public class DmHomeControllerTableExportMenuTest {

    @Test
    public void defaultRdbTablePlacesExportRightBelowEditData() {
        int editDataIndex = RdbUiMenuDef.DEFAULT_RDB_TABLE.indexOf(DsFeatureIDs.MENU_BROWSE_TABLE_DATA);
        int exportIndex = RdbUiMenuDef.DEFAULT_RDB_TABLE.indexOf(DsFeatureIDs.MENU_BROWSE_TABLE_EXPORT);

        assertTrue(editDataIndex >= 0);
        assertEquals(editDataIndex + 1, exportIndex);
        assertEquals(editDataIndex - 1, RdbUiMenuDef.DEFAULT_RDB_TABLE.indexOf(DsFeatureIDs.MENU_BROWSE_TABLE_IMPORT));
        assertTrue(DsMenuUtils.NEED_TARGET_MENU_IDS.contains(DsFeatureIDs.MENU_BROWSE_TABLE_EXPORT));
    }

    @Test
    public void basicWhiteListEnablesTableExportForAllBrowseRoles() throws Exception {
        WhiteListServiceForBasic whiteList = new WhiteListServiceForBasic();
        whiteList.init();

        assertTrue(whiteList.checkMenuQuery(DsFeatureIDs.MENU_BROWSE_TABLE_EXPORT));
        assertTrue(whiteList.checkMenuManager(DsFeatureIDs.MENU_BROWSE_TABLE_EXPORT));
        assertTrue(whiteList.checkMenuMaintenance(DsFeatureIDs.MENU_BROWSE_TABLE_EXPORT));
    }

    @Test
    public void filterMenuByAllowsSupportedDialectFamiliesOnlyWhenTicketRequestAllowed() throws Exception {
        WhiteListServiceForBasic whiteList = new WhiteListServiceForBasic();
        whiteList.init();

        DmDsConfigService dsConfigService = mock(DmDsConfigService.class);
        when(dsConfigService.dsConstantSettings()).thenAnswer(invocation -> buildSampleDsConfigs(//
                DataSourceType.MySQL, //
                DataSourceType.MariaDB, //
                DataSourceType.TiDB, //
                DataSourceType.Doris, //
                DataSourceType.PostgreSQL, //
                DataSourceType.GaussDB, //
                DataSourceType.SQLServer, //
                DataSourceType.KingbaseESSQLServer, //
                DataSourceType.Oracle, //
                DataSourceType.ObForOracle, //
                DataSourceType.ClickHouse, //
                DataSourceType.Dameng, //
                DataSourceType.Db2, //
                DataSourceType.Hana, //
                DataSourceType.MongoDB));

        DmHomeController controller = spy(new DmHomeController());
        doReturn(true).when(controller).supportsDataEditor(any());
        ReflectionTestUtils.setField(controller, "dmDsConfigService", dsConfigService);

        Map<DataSourceType, DsConfig> allowed = controller.filterMenuBy(m -> whiteList.checkMenuMaintenance(m.getMenuId()), false, true);
        for (DataSourceType supported : Arrays.asList(//
                DataSourceType.MySQL, DataSourceType.MariaDB, DataSourceType.TiDB, DataSourceType.Doris, //
                DataSourceType.PostgreSQL, DataSourceType.GaussDB, DataSourceType.SQLServer, //
                DataSourceType.KingbaseESSQLServer, DataSourceType.Oracle, DataSourceType.ObForOracle)) {
            List<String> menuIds = tableMenuIds(allowed.get(supported));
            assertTrue(menuIds.contains(DsFeatureIDs.MENU_BROWSE_TABLE_IMPORT));
            assertTrue("Expected export menu for " + supported, menuIds.contains(DsFeatureIDs.MENU_BROWSE_TABLE_EXPORT));
            assertEquals(menuIds.indexOf(DsFeatureIDs.MENU_BROWSE_TABLE_DATA) + 1, menuIds.indexOf(DsFeatureIDs.MENU_BROWSE_TABLE_EXPORT));
            assertEquals(DsFeatureIDs.MENU_BROWSE_COPY_NAME, menuIds.get(menuIds.indexOf(DsFeatureIDs.MENU_BROWSE_TABLE_EXPORT) + 1));
        }

        for (DataSourceType unsupported : Arrays.asList(//
                DataSourceType.ClickHouse, DataSourceType.Dameng, DataSourceType.Db2, DataSourceType.Hana, DataSourceType.MongoDB)) {
            List<String> menuIds = tableMenuIds(allowed.get(unsupported));
            assertFalse(menuIds.contains(DsFeatureIDs.MENU_BROWSE_TABLE_IMPORT));
            assertFalse("Unexpected export menu for " + unsupported, menuIds.contains(DsFeatureIDs.MENU_BROWSE_TABLE_EXPORT));
        }

        Map<DataSourceType, DsConfig> denied = controller.filterMenuBy(m -> whiteList.checkMenuMaintenance(m.getMenuId()), true, false);
        for (DataSourceType supported : Arrays.asList(DataSourceType.MySQL, DataSourceType.PostgreSQL, DataSourceType.SQLServer, DataSourceType.Oracle)) {
            List<String> menuIds = tableMenuIds(denied.get(supported));
            assertFalse(menuIds.contains(DsFeatureIDs.MENU_BROWSE_TABLE_IMPORT));
            assertFalse("Expected export menu hidden without ticket request auth for " + supported, menuIds.contains(DsFeatureIDs.MENU_BROWSE_TABLE_EXPORT));
        }
    }

    @Test
    public void dmConsoleSettingsChecksTicketRequestPermissionForExportMenu() throws Exception {
        WhiteListServiceForBasic whiteList = new WhiteListServiceForBasic();
        whiteList.init();

        DmAuthServiceForBiz authService = mock(DmAuthServiceForBiz.class);
        when(authService.checkRoleAuth("root", "sub", SecRoleAuthLabel.DM_DS_MAINTENANCE)).thenReturn(false);
        when(authService.checkRoleAuth("root", "sub", SecRoleAuthLabel.DM_OBJECT_MANAGER)).thenReturn(false);
        when(authService.checkRoleAuth("root", "sub", SecRoleAuthLabel.RDP_WORKER_ORDER_REQUEST)).thenReturn(false);

        DmDsConfigService dsConfigService = mock(DmDsConfigService.class);
        when(dsConfigService.dsConstantSettings()).thenAnswer(invocation -> buildSampleDsConfigs(DataSourceType.MySQL, DataSourceType.Oracle));

        UserConfigService userConfigService = mock(UserConfigService.class);
        when(userConfigService.sqlFileMaxSize()).thenReturn(20);
        when(userConfigService.languageMaxRequestKiloByte()).thenReturn(1024);
        when(userConfigService.approvalExplainMaxSize()).thenReturn(1024);

        DmHomeController controller = spy(new DmHomeController());
        doReturn(true).when(controller).supportsDataEditor(any());
        ReflectionTestUtils.setField(controller, "authServiceForBiz", authService);
        ReflectionTestUtils.setField(controller, "whiteListService", whiteList);
        ReflectionTestUtils.setField(controller, "dmDsConfigService", dsConfigService);
        ReflectionTestUtils.setField(controller, "userConfigService", userConfigService);
        ReflectionTestUtils.setField(controller, "pluginConfigServices", List.of());

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(RdpUserService.PUID, "root");
        request.setAttribute(RdpUserService.UID, "sub");

        ResWebData<?> deniedRes = controller.dmConsoleSettings(request);
        ConsoleSettingsVO deniedVo = (ConsoleSettingsVO) deniedRes.getData();
        assertFalse(tableMenuIds(deniedVo.getDsSettingDef().get(DataSourceType.MySQL)).contains(DsFeatureIDs.MENU_BROWSE_TABLE_EXPORT));

        when(authService.checkRoleAuth("root", "sub", SecRoleAuthLabel.RDP_WORKER_ORDER_REQUEST)).thenReturn(true);
        ResWebData<?> allowedRes = controller.dmConsoleSettings(request);
        ConsoleSettingsVO allowedVo = (ConsoleSettingsVO) allowedRes.getData();
        assertTrue(tableMenuIds(allowedVo.getDsSettingDef().get(DataSourceType.MySQL)).contains(DsFeatureIDs.MENU_BROWSE_TABLE_EXPORT));
        assertTrue(tableMenuIds(allowedVo.getDsSettingDef().get(DataSourceType.Oracle)).contains(DsFeatureIDs.MENU_BROWSE_TABLE_EXPORT));
    }

    private Map<DataSourceType, DsConfig> buildSampleDsConfigs(DataSourceType... dsTypes) {
        Map<DataSourceType, DsConfig> result = new LinkedHashMap<>();
        for (DataSourceType dsType : dsTypes) {
            DsConfig config = new DsConfig();
            config.setMenus(new HashMap<>());
            config.getMenus().put(DsMenuType.RdbTable.getTypeName(), DsMenuUtils.generationDsMenus(RdbUiMenuDef.DEFAULT_RDB_TABLE));
            result.put(dsType, config);
        }
        return result;
    }

    private List<String> tableMenuIds(DsConfig config) {
        assertNotNull(config);
        List<DsMenu> menus = config.getMenus().get(DsMenuType.RdbTable.getTypeName());
        assertNotNull(menus);
        return menus.stream().map(DsMenu::getMenuId).collect(Collectors.toList());
    }
}
