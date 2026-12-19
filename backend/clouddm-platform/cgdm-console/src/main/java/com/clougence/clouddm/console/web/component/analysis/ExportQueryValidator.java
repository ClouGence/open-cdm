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
package com.clougence.clouddm.console.web.component.analysis;

import java.util.Set;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.console.web.component.dsconfig.DmDsConfigService;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorAction;
import com.clougence.clouddm.sdk.sql.analysis.sysobj.SysObjectRegistrySpi;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;

public final class ExportQueryValidator {

    private final SysObjectRegistrySpi registry;
    private final String               version;

    public ExportQueryValidator(DmDsConfigService configService, DataSourceConfig dsConfig, String version){
        var engine = configService.fetchSqlEngineSpi(dsConfig);
        if (engine == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.QUERY_ANALYSIS_SQL_ENGINE_NOT_FOUND_ERROR.name(), dsConfig.getDataSourceType()));
        }

        this.registry = PluginManager.findSysObjectRegistry(dsConfig.getDataSourceType(), engine.name());
        this.version = version;
    }

    public void validate(QueryRequest query) {
        if (!Set.of(SplitQueryType.SELECT).equals(query.getQueryTypes())) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_EXPORT_READ_ONLY.name()));
        }

        // Only allow calls recognized as ordinary built-ins by the datasource registry.
        for (var resource : BehaviorRelations.flattenResource(registry, version, query.getRelations())) {
            if (resource.action() == BehaviorAction.CALL && resource.authKind() == null) {
                continue;
            }

            if (resource.action() != BehaviorAction.READ) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_EXPORT_READ_ONLY.name()));
            }
        }
    }
}
