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
package com.clougence.clouddm.ds.halo;

import com.clougence.adapter.postgre.PostgresTypes;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.base.metadata.ui.DsFeatureIDs;
import com.clougence.clouddm.ds.halo.definition.HaloDefService;
import com.clougence.clouddm.ds.halo.definition.secrules.HaloSecRulesSupportSpi;
import com.clougence.clouddm.ds.halo.definition.ui.ddl.HaloConvertTableDDLSpi;
import com.clougence.clouddm.ds.halo.dsconf.HaloConfigSpi;
import com.clougence.clouddm.ds.halo.dsconf.HaloSerializationSpi;
import com.clougence.clouddm.ds.halo.execute.HaloSessionFactory;
import com.clougence.clouddm.ds.halo.execute.explain.HaloExplainPlanSpi;
import com.clougence.clouddm.ds.halo.i18n.HaloDsI18nKeys;
import com.clougence.clouddm.ds.halo.resource.HaloEditorResourceSpi;
import com.clougence.clouddm.dsfamily.definition.TypeMapUtils;
import com.clougence.clouddm.dsfamily.postgres.definition.ui.browser.PgDsBrowseSpi;
import com.clougence.clouddm.dsfamily.postgres.definition.ui.editor.data.PgDataEditorSpi;
import com.clougence.clouddm.dsfamily.postgres.definition.ui.editor.table.PgEditorProvider;
import com.clougence.clouddm.dsfamily.postgres.definition.ui.editor.table.PgTableEditorUiDataSpi;
import com.clougence.clouddm.dsfamily.postgres.definition.ui.exception.PgDetermineExceptionSpi;
import com.clougence.clouddm.dsfamily.postgres.definition.ui.template.PgCmdTemplateSpi;
import com.clougence.clouddm.dsfamily.postgres.dialect.PostgreDialect;
import com.clougence.clouddm.dsfamily.postgres.execute.PgSessionSpi;
import com.clougence.clouddm.dsfamily.postgres.execute.PgSupportSpi;
import com.clougence.clouddm.dsfamily.postgres.language.PgLanguageSpi;
import com.clougence.clouddm.sdk.DsPlugin;
import com.clougence.clouddm.sdk.DsPluginBinder;
import com.clougence.clouddm.sdk.Plugin;
import com.clougence.clouddm.sdk.service.execute.MetaService;
import com.clougence.schema.DsType;
import com.clougence.schema.SchemaBinder;
import com.clougence.schema.SchemaFramework;
import com.clougence.schema.SchemaPlugin;

@Plugin(name = "i18n::" + HaloDsI18nKeys.PLUGIN_NAME_HALO,                    //
        includePackages = { "com.clougence.clouddm.dsfamily.execute.*",        //
                            "com.clougence.clouddm.dsfamily.postgres.execute.*",//
                            "com.clougence.clouddm.ds.halo.execute.*",         //
                            "com.clougence.clouddm.ds.halo.execute.dsfactory.*"//
        }, dsProduct = DataSourceType.Halo)
public class HaloDsPlugin implements DsPlugin, SchemaPlugin, DsFeatureIDs {

    @Override
    public void init(SchemaBinder binder) {
        binder.initMappingService(DsType.PostgreSQL);
        binder.bindTypes(DsType.PostgreSQL, PostgresTypes.values(), PostgresTypes::valueOfCode);
        TypeMapUtils.addColumnTypes(DataSourceType.Halo, PostgresTypes.values());
    }

    @Override
    public void loadPlugin(DsPluginBinder dsPlugin) {
        SchemaFramework.install(this);

        this.configBasic(dsPlugin);
        this.configExecute(dsPlugin);
        this.configUi(dsPlugin);
        this.configEditor(dsPlugin);
        this.configTeam(dsPlugin);
        this.configFeature(dsPlugin);
    }

    private void configBasic(DsPluginBinder dsPlugin) {
        dsPlugin.addPluginSpi(new HaloConfigSpi());
        dsPlugin.addPluginSpi(new HaloSerializationSpi(dsPlugin.getPluginClassLoader()));
    }

    private void configExecute(DsPluginBinder dsPlugin) {
        dsPlugin.bindDsSessionFactory(HaloSessionFactory.class);
        dsPlugin.bindDsDriverFamily("Halo JDBC Driver");
        dsPlugin.bindSqlEngine("PG SQL", "ISO-SQL-92", "ISO-SQL-99", "ISO-SQL-2003");

        dsPlugin.addPluginSpi(new PgSessionSpi());
        dsPlugin.addPluginSpi(new PgSupportSpi());
        dsPlugin.addPluginSpi(new HaloExplainPlanSpi());
    }

    private void configUi(DsPluginBinder dsPlugin) {
        dsPlugin.bindPluginI18n(HaloDsI18nKeys.class);
        dsPlugin.bindDsSqlBuilder(PgEditorProvider.INSTANCE);
        dsPlugin.bindDsDialect(PostgreDialect.INSTANCE);

        dsPlugin.addPluginSpi(new PgDsBrowseSpi());
        dsPlugin.addPluginSpi(new HaloDefService());
        dsPlugin.addPluginSpi(new PgTableEditorUiDataSpi());
        dsPlugin.addPluginSpi(new PgCmdTemplateSpi());
        dsPlugin.addPluginSpi(new PgDataEditorSpi());
        dsPlugin.addPluginSpi(new HaloConvertTableDDLSpi());
        dsPlugin.addPluginSpi(new PgDetermineExceptionSpi());
    }

    private void configEditor(DsPluginBinder dsPlugin) {
        dsPlugin.addPluginSpi(new PgLanguageSpi(dsPlugin.findGlobalService(MetaService.class)));
        dsPlugin.addPluginSpi(new HaloEditorResourceSpi(dsPlugin.getPluginClassLoader()));
    }

    private void configTeam(DsPluginBinder dsPlugin) {
        dsPlugin.addPluginSpi(new HaloSecRulesSupportSpi());
    }

    private void configFeature(DsPluginBinder dsPlugin) {
        dsPlugin.addPluginFeature(FUNC_LINES_SUPPORT);
    }
}
