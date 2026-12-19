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
package com.clougence.clouddm.file.convert;

import com.clougence.clouddm.base.metadata.ui.DsFeatureIDs;
import com.clougence.clouddm.file.convert.csv.CsvFileFormatConvert;
import com.clougence.clouddm.file.convert.i18n.ConvertI18nKeys;
import com.clougence.clouddm.file.convert.json.JsonFileFormatConvert;
import com.clougence.clouddm.file.convert.sql.SqlFileFormatConvert;
import com.clougence.clouddm.file.convert.xlsx.MsExcelFileFormatConvert;
import com.clougence.clouddm.sdk.DsPlugin;
import com.clougence.clouddm.sdk.DsPluginBinder;
import com.clougence.clouddm.sdk.Plugin;
import com.clougence.clouddm.sdk.service.config.ConfigService;
import com.clougence.clouddm.sdk.service.execute.SessionService;

/**
 * @author mode create time is 2023/05/21 13:27
 **/
@Plugin(name = "i18n::" + ConvertI18nKeys.PLUGIN_NAME_FILE_CONVERT)
public class FileConvertPlugin implements DsPlugin, DsFeatureIDs {

    @Override
    public void loadPlugin(DsPluginBinder dsPlugin) {
        // initI18n
        dsPlugin.bindGlobalI18n(ConvertI18nKeys.class);

        // spi
        SessionService sessionService = dsPlugin.findGlobalService(SessionService.class);
        ConfigService configService = dsPlugin.findGlobalService(ConfigService.class);
        dsPlugin.addGlobalSpi(new MsExcelFileFormatConvert(sessionService));
        dsPlugin.addGlobalSpi(new JsonFileFormatConvert(sessionService));
        dsPlugin.addGlobalSpi(new SqlFileFormatConvert(sessionService, configService));
        dsPlugin.addGlobalSpi(new CsvFileFormatConvert(sessionService));
    }
}
