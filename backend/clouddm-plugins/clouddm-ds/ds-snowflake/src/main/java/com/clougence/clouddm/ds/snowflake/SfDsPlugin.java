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
package com.clougence.clouddm.ds.snowflake;

import com.clougence.adapter.snowflake.SfTypes;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.ds.snowflake.definition.secrules.SfSecRulesSupportSpi;
import com.clougence.clouddm.ds.snowflake.definition.ui.browser.SfDsBrowseSpi;
import com.clougence.clouddm.ds.snowflake.definition.ui.editor.data.SfDataEditorSpi;
import com.clougence.clouddm.ds.snowflake.definition.ui.exception.SfDetermineExceptionSpi;
import com.clougence.clouddm.ds.snowflake.definition.ui.template.SfCmdTemplateSpi;
import com.clougence.clouddm.ds.snowflake.dialect.SfDialect;
import com.clougence.clouddm.ds.snowflake.dsconf.SfConfigSpi;
import com.clougence.clouddm.ds.snowflake.dsconf.SfSerializationSpi;
import com.clougence.clouddm.ds.snowflake.execute.SfSessionFactory;
import com.clougence.clouddm.ds.snowflake.execute.SfSessionSpi;
import com.clougence.clouddm.ds.snowflake.execute.SfSupportSpi;
import com.clougence.clouddm.ds.snowflake.execute.explain.SfExplainPlanSpi;
import com.clougence.clouddm.ds.snowflake.i18n.SfConfigI18nKeys;
import com.clougence.clouddm.ds.snowflake.i18n.SfDsI18nKeys;
import com.clougence.clouddm.ds.snowflake.language.SfLanguageSpi;
import com.clougence.clouddm.ds.snowflake.resource.SfEditorResourceSpi;
import com.clougence.clouddm.dsfamily.definition.TypeMapUtils;
import com.clougence.clouddm.sdk.DsPlugin;
import com.clougence.clouddm.sdk.DsPluginBinder;
import com.clougence.clouddm.sdk.Plugin;
import com.clougence.clouddm.sdk.service.execute.MetaService;
import com.clougence.schema.DsType;
import com.clougence.schema.SchemaBinder;
import com.clougence.schema.SchemaFramework;
import com.clougence.schema.SchemaPlugin;
import com.clougence.sql.snowflake.SfSqlEngineSpi;

@Plugin(name = "i18n::" + SfDsI18nKeys.PLUGIN_NAME_SNOWFLAKE,             //
        includePackages = { "com.clougence.clouddm.dsfamily.execute.*",   //
                            "com.clougence.clouddm.ds.snowflake.execute.*" //
        }, dsProduct = DataSourceType.Snowflake, display = false)
public class SfDsPlugin implements DsPlugin, SchemaPlugin {

    public static final String DRIVER_FAMILY = "Snowflake JDBC";

    @Override
    public void init(SchemaBinder binder) {
        binder.initMappingService(DsType.Snowflake);
        binder.bindTypes(DsType.Snowflake, SfTypes.values(), SfTypes::valueOfCode);
        TypeMapUtils.addColumnTypes(DataSourceType.Snowflake, SfTypes.values());
    }

    @Override
    public void loadPlugin(DsPluginBinder dsPlugin) {
        SchemaFramework.install(this);

        dsPlugin.bindPluginI18n(SfDsI18nKeys.class);
        dsPlugin.bindPluginI18n(SfConfigI18nKeys.class);
        dsPlugin.bindDsSessionFactory(SfSessionFactory.class);
        dsPlugin.bindDsDriverFamily(DRIVER_FAMILY);
        dsPlugin.bindSqlEngine(SfSqlEngineSpi.NAME);
        dsPlugin.bindDsDialect(SfDialect.INSTANCE);

        dsPlugin.addPluginSpi(new SfConfigSpi());
        dsPlugin.addPluginSpi(new SfSerializationSpi(dsPlugin.getPluginClassLoader()));
        dsPlugin.addPluginSpi(new SfSessionSpi());
        dsPlugin.addPluginSpi(new SfSupportSpi());
        dsPlugin.addPluginSpi(new SfExplainPlanSpi());
        dsPlugin.addPluginSpi(new SfDsBrowseSpi());
        dsPlugin.addPluginSpi(new SfDataEditorSpi());
        dsPlugin.addPluginSpi(new SfCmdTemplateSpi());
        dsPlugin.addPluginSpi(new SfDetermineExceptionSpi());
        dsPlugin.addPluginSpi(new SfLanguageSpi(dsPlugin.findGlobalService(MetaService.class)));
        dsPlugin.addPluginSpi(new SfEditorResourceSpi(dsPlugin.getPluginClassLoader()));
        dsPlugin.addPluginSpi(new SfSecRulesSupportSpi());
    }
}
