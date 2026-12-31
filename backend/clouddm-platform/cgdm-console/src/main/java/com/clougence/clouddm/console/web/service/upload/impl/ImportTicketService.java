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
package com.clougence.clouddm.console.web.service.upload.impl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.component.dataimport.metadata.ImportTarget;
import com.clougence.clouddm.component.dataimport.model.ImportColumnMO;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsLevels;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.service.browse.BrowseService;
import com.clougence.clouddm.console.web.service.browse.model.rdb.BrowseColumnMO;
import com.clougence.clouddm.console.web.service.browse.model.rdb.BrowseObjectMO;
import com.clougence.clouddm.console.web.service.browse.model.rdb.BrowseTableMO;
import com.clougence.clouddm.console.web.service.upload.model.ImportSpecFO;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.plugin.DsPluginInfo;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.sql.value.ValueHandler;
import com.clougence.schema.dialect.Dialect;
import com.clougence.schema.umi.struts.UmiTypes;

import jakarta.annotation.Resource;

@Service
public class ImportTicketService {
    @Resource
    private ImportDraftService importDraftService;

    @Resource
    private BrowseService      browseService;

    public long convertToSql(String puid, String uid, DsLevels levels, long id, ImportSpecFO spec) {
        if (spec == null || spec.getOptions() == null || spec.getMapping() == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_INVALID.name()));
        }

        DmDsDO ds = levels.dsDO();
        DataSourceType type = ds.getDataSourceType();
        String name = spec.getTable();
        if (invalidSegment(name) || levels.dbLevels().isEmpty()) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_INVALID.name()));
        }

        String environment = String.valueOf(ds.getDsEnvId());
        int depth = levels.levelsDef().size();
        if (!environment.equals(levels.envId()) || depth != levels.dbLevels().size()) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_INVALID.name()));
        }

        for (String level : levels.dbLevels()) {
            if (invalidSegment(level)) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_INVALID.name()));
            }
        }

        DsPluginInfo plugin = PluginManager.findDsPlugin(type);
        Dialect dialect = plugin == null ? null : plugin.getDsDialect();
        if (dialect == null || dialect.leftQualifier().isBlank() || dialect.rightQualifier().isBlank()) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_UNSUPPORTED.name(), type));
        }

        BrowseObjectMO detail = browseService.rdbObjectDetail(puid, uid, levels, UmiTypes.Table, name, true);
        if (!(detail instanceof BrowseTableMO table) || !name.equals(table.getName())) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.DS_TABLE_NOT_EXIST_ERROR.name(), name));
        }

        ImportTarget target = build(table, spec.getMapping());
        return this.importDraftService.convertToSql(uid, id, spec.getOptions(), levels.dbLevels(), target, dialect, ValueHandler.forType(type));
    }

    private ImportTarget build(BrowseTableMO table, Map<String, String> mapping) {
        Map<String, ImportColumnMO> available = new HashMap<>();
        for (BrowseColumnMO column : table.getColumns()) {
            available.put(column.getName(), new ImportColumnMO(column.getName(), column.getDbType()));
        }

        List<ImportColumnMO> columns = new ArrayList<>();
        for (String name : mapping.values()) {
            if (name == null) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_INVALID.name()));
            }

            if (name.isEmpty()) {
                continue;
            }

            ImportColumnMO column = available.remove(name);
            if (column == null) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_COLUMN.name(), name));
            }

            columns.add(column);
        }

        if (columns.isEmpty()) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_IMPORT_INVALID.name()));
        }
        return new ImportTarget(table.getName(), columns, mapping);
    }

    private boolean invalidSegment(String name) {
        if (name == null || name.isBlank()) {
            return true;
        }
        return name.contains("/") || name.contains("\0");
    }
}
