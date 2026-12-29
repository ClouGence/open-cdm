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
package com.clougence.clouddm.ds.snowflake.definition.ui.browser;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import com.clougence.clouddm.ds.snowflake.dialect.SfDialect;
import com.clougence.clouddm.dsfamily.definition.ui.browser.AbstractDsBrowseSpi;
import com.clougence.clouddm.dsfamily.definition.ui.browser.RdbUiMenuDef;
import com.clougence.clouddm.sdk.ui.browser.DsCaseType;
import com.clougence.clouddm.sdk.ui.menus.DsMenuType;
import com.clougence.schema.dialect.Dialect;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.utils.CollectionUtils;

/** Snowflake object tree hierarchy and right-click menu declarations. */
public class SfDsBrowseSpi extends AbstractDsBrowseSpi {

    @Override
    public List<UmiTypes> getLevels() { return Arrays.asList(UmiTypes.Catalog, UmiTypes.Schema); }

    @Override
    public Map<UmiTypes, List<UmiTypes>> getLeafGroupMap() {
        List<UmiTypes> schemaLeaves = Arrays.asList(UmiTypes.Table, UmiTypes.View, UmiTypes.Materialized, UmiTypes.Sequence, UmiTypes.Function, UmiTypes.Procedure);
        return CollectionUtils.asMap(UmiTypes.Schema, schemaLeaves);
    }

    @Override
    protected Dialect dialect() {
        return SfDialect.INSTANCE;
    }

    @Override
    public DsCaseType getCaseType() { return DsCaseType.UpperCase; }

    @Override
    public List<UmiTypes> getLeafExpand() { return Arrays.asList(UmiTypes.Table, UmiTypes.View, UmiTypes.Materialized, UmiTypes.Function, UmiTypes.Procedure); }

    @Override
    public List<String> getMenus(DsMenuType targetType) {
        switch (targetType) {
            case Instance:
                return RdbUiMenuDef.DEFAULT_RDB_INSTANCE_THREE_LAYERS;
            case RdbCatalog:
                return RdbUiMenuDef.DEFAULT_RDB_CATALOG;
            case RdbSchema:
                // Visual table designer is deferred to Phase 3; users create tables via SQL Console.
                return filterMenus(RdbUiMenuDef.DEFAULT_RDB_SCHEMA, List.of(MENU_BROWSE_TABLE_CREATE));
            case RdbTable:
                return List
                    .of(MENU_BROWSE_TABLE_RENAME, MENU_BROWSE_TABLE_DATA, MENU_BROWSE_TABLE_EXPORT, MENU_BROWSE_COPY_NAME, MENU_BROWSE_REFRESH, MENU_BROWSE_PERMISSIONS, MENU_SEPARATOR, MENU_BROWSE_TABLE_TRUNCATE, MENU_BROWSE_TABLE_DROP, MENU_SEPARATOR, MENU_BROWSE_TABLE_REQUEST);
            case RdbView:
                return List
                    .of(MENU_BROWSE_VIEW_RENAME, MENU_BROWSE_VIEW_DATA, MENU_BROWSE_COPY_NAME, MENU_BROWSE_REFRESH, MENU_BROWSE_PERMISSIONS, MENU_SEPARATOR, MENU_BROWSE_VIEW_DROP, MENU_SEPARATOR, MENU_BROWSE_VIEW_REQUEST);
            case RdbMaterialized:
                return List
                    .of(MENU_BROWSE_COPY_NAME, MENU_BROWSE_REFRESH, MENU_BROWSE_PERMISSIONS, MENU_SEPARATOR, MENU_BROWSE_MATERIALIZED_DROP, MENU_SEPARATOR, MENU_BROWSE_MATERIALIZED_REQUEST);
            case RdbSequence:
                return List
                    .of(MENU_BROWSE_COPY_NAME, MENU_BROWSE_REFRESH, MENU_BROWSE_PERMISSIONS, MENU_SEPARATOR, MENU_BROWSE_SEQUENCE_DROP, MENU_SEPARATOR, MENU_BROWSE_SEQUENCE_REQUEST);
            case RDBFunction:
                return List
                    .of(MENU_BROWSE_COPY_NAME, MENU_BROWSE_REFRESH, MENU_BROWSE_PERMISSIONS, MENU_SEPARATOR, MENU_BROWSE_FUNCTION_DROP, MENU_SEPARATOR, MENU_BROWSE_FUNCTION_REQUEST);
            case RDBProcedure:
                return List
                    .of(MENU_BROWSE_COPY_NAME, MENU_BROWSE_REFRESH, MENU_BROWSE_PERMISSIONS, MENU_SEPARATOR, MENU_BROWSE_PROCEDURE_DROP, MENU_SEPARATOR, MENU_BROWSE_PROCEDURE_REQUEST);
            default:
                return super.getMenus(targetType);
        }
    }
}
