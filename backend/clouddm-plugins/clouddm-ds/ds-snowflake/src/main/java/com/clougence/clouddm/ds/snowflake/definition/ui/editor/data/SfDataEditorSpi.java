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
package com.clougence.clouddm.ds.snowflake.definition.ui.editor.data;

import java.util.*;
import java.util.stream.Collectors;

import com.clougence.clouddm.ds.snowflake.dialect.SfDialect;
import com.clougence.clouddm.ds.snowflake.i18n.SfDsI18nKeys;
import com.clougence.clouddm.dsfamily.definition.ui.editor.data.DsFamilyDataEditorSpi;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorColumn;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorSqlType;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorUiStyle;
import com.clougence.clouddm.sdk.ui.editor.data.reload.EditorResultSet;
import com.clougence.clouddm.sdk.ui.editor.data.reload.Reload;
import com.clougence.clouddm.sdk.ui.editor.data.reload.SqlData;
import com.clougence.schema.dialect.Dialect;
import com.clougence.schema.umi.special.rdb.RdbAttributeNames;
import com.clougence.schema.umi.special.rdb.RdbColumn;
import com.clougence.schema.umi.special.rdb.RdbTable;
import com.clougence.utils.StringUtils;
import com.clougence.utils.i18n.I18nUtils;

/**
 * Snowflake data editor SPI.
 * - Hybrid tables (enforced PRIMARY KEY): direct single-row INSERT / UPDATE / DELETE via PK predicate.
 * - Standard / Transient / Temporary tables (unenforced PK/UK): full INSERT / UPDATE / DELETE guarded by an
 *   atomic same-snapshot uniqueness check {@code AND (SELECT COUNT(*) FROM T WHERE ...) = 1} so duplicate rows
 *   never cause unintended multi-row modification or deletion.
 * - Views, Materialized Views, External / Dynamic / Iceberg / Event / Imported DB tables, or tables without
 *   any exact-comparable scalar column: read-only.
 */
public class SfDataEditorSpi extends DsFamilyDataEditorSpi {

    @Override
    protected Dialect getDialect() { return SfDialect.INSTANCE; }

    @Override
    public boolean requiresServerMetadata() {
        return true;
    }

    @Override
    public boolean isReadOnly(RdbTable tableMeta) {
        return SfDataEditorUtils.isTableReadOnly(tableMeta);
    }

    @Override
    public void configTableHeader(RdbTable table, List<DataEditorColumn> headers, Map<String, RdbColumn> columns, I18nUtils i18nUtils) {
        boolean tableReadOnly = isReadOnly(table);
        List<String> whereCols = tableReadOnly ? Collections.emptyList() : SfDataEditorUtils.whereColumns(table);

        for (DataEditorColumn header : headers) {
            RdbColumn column = columns.get(header.getColumn());
            boolean colLocked = tableReadOnly || column == null || SfDataEditorUtils.generated(column) || !SfDataEditorUtils.editable(column);

            header.setSpareWhere(false);
            header.setWhereKey(!tableReadOnly && column != null && whereCols.contains(column.getName()));
            header.setInsertReadOnly(colLocked);
            header.setUpdateReadOnly(colLocked);

            // Preserve sub-second nanosecond precision and timezone offsets for Snowflake temporal columns.
            if (column != null && column.getSqlType() != null && (column.getSqlType().hasDate() || column.getSqlType().hasTime())) {
                header.setUiType(DataEditorUiStyle.INPUT);
            }
        }
    }

    @Override
    public String buildSelect(RdbTable table, String condition, String orderBy, Integer offset, Integer limit) {
        if (limit != null && limit < 0 || offset != null && offset < 0) {
            throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_PAGE_RANGE_INVALID);
        }

        if (StringUtils.isBlank(orderBy)) {
            List<String> keyCols = SfDataEditorUtils.keyColumns(table);
            if (!keyCols.isEmpty()) {
                orderBy = keyCols.stream().map(name -> getDialect().fmtName(true, name)).collect(Collectors.joining(", "));
            }
        }

        String sql = super.buildSelect(table, condition, orderBy, offset, limit);
        if (limit != null) {
            sql += " LIMIT " + limit;
            if (offset != null) {
                sql += " OFFSET " + offset;
            }
        } else if (offset != null) {
            sql += " LIMIT NULL OFFSET " + offset;
        }
        return sql;
    }

    @Override
    public String buildInsert(RdbTable table, Map<String, String> data) {
        if (isReadOnly(table)) {
            throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_TABLE_READ_ONLY);
        }

        Dialect dialect = getDialect();
        String tableName = dialect.fmtTableName(true, table.getCatalog(), table.getSchema(), table.getName());
        Map<String, String> valuesMap = data == null ? Collections.emptyMap() : data;

        StringJoiner columns = new StringJoiner(", ");
        StringJoiner values = new StringJoiner(", ");
        boolean useSelectInsert = false;

        for (Map.Entry<String, String> entry : valuesMap.entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue();
            RdbColumn column = table.getColumns().get(name);
            if (column == null) {
                throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_COLUMN_UNKNOWN, name);
            }
            if (SfDataEditorUtils.generated(column) || !SfDataEditorUtils.editable(column)) {
                if (value == null) {
                    continue;
                }
                throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_COLUMN_READ_ONLY, name);
            }

            columns.add(dialect.fmtName(true, name));
            values.add(SfDataEditorUtils.literal(column, value));
            if (SfDataEditorUtils.requiresSelectInsert(column, value)) {
                useSelectInsert = true;
            }
        }

        if (columns.length() == 0) {
            RdbColumn defaultCol = findDefaultInsertColumn(table);
            return "INSERT INTO " + tableName + " (" + dialect.fmtName(true, defaultCol.getName()) + ") VALUES (DEFAULT)";
        }

        if (useSelectInsert) {
            return "INSERT INTO " + tableName + " (" + columns + ") SELECT " + values;
        }
        return "INSERT INTO " + tableName + " (" + columns + ") VALUES (" + values + ")";
    }

    @Override
    public String buildUpdate(RdbTable table, Map<String, String> whereData, Map<String, String> setData) {
        if (isReadOnly(table)) {
            throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_TABLE_READ_ONLY);
        }

        Dialect dialect = getDialect();
        StringBuilder setSql = buildSet(dialect, table, setData);
        StringBuilder whereSql = buildWhere(dialect, table, whereData);
        String tableName = dialect.fmtTableName(true, table.getCatalog(), table.getSchema(), table.getName());

        if (SfDataEditorUtils.isEnforcedPrimaryKey(table)) {
            return "UPDATE " + tableName + " SET " + setSql + " WHERE " + whereSql;
        }
        return "UPDATE " + tableName + " SET " + setSql + " WHERE " + whereSql + " AND (SELECT COUNT(*) FROM " + tableName + " WHERE " + whereSql + ") = 1";
    }

    @Override
    public String buildDelete(RdbTable table, Map<String, String> whereData) {
        if (isReadOnly(table)) {
            throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_TABLE_READ_ONLY);
        }

        Dialect dialect = getDialect();
        StringBuilder whereSql = buildWhere(dialect, table, whereData);
        String tableName = dialect.fmtTableName(true, table.getCatalog(), table.getSchema(), table.getName());

        if (SfDataEditorUtils.isEnforcedPrimaryKey(table)) {
            return "DELETE FROM " + tableName + " WHERE " + whereSql;
        }
        return "DELETE FROM " + tableName + " WHERE " + whereSql + " AND (SELECT COUNT(*) FROM " + tableName + " WHERE " + whereSql + ") = 1";
    }

    @Override
    protected StringBuilder buildSet(Dialect dialect, RdbTable table, Map<String, String> data) {
        Map<String, String> setMap = data == null ? Collections.emptyMap() : data;
        StringJoiner assignments = new StringJoiner(", ");
        for (Map.Entry<String, String> entry : setMap.entrySet()) {
            String name = entry.getKey();
            RdbColumn column = table.getColumns().get(name);
            if (column == null) {
                throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_COLUMN_UNKNOWN, name);
            }
            if (SfDataEditorUtils.generated(column) || !SfDataEditorUtils.editable(column)) {
                throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_COLUMN_READ_ONLY, name);
            }
            assignments.add(dialect.fmtName(true, name) + " = " + SfDataEditorUtils.literal(column, entry.getValue()));
        }
        if (assignments.length() == 0) {
            throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_NO_UPDATE_COLUMN);
        }
        return new StringBuilder(assignments.toString());
    }

    @Override
    protected StringBuilder buildWhere(Dialect dialect, RdbTable table, Map<String, String> data) {
        List<String> whereCols = SfDataEditorUtils.whereColumns(table);
        if (whereCols.isEmpty()) {
            throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_ROW_KEY_REQUIRED);
        }

        boolean enforcedPk = SfDataEditorUtils.isEnforcedPrimaryKey(table);
        Map<String, String> whereMap = data == null ? Collections.emptyMap() : data;
        StringJoiner predicates = new StringJoiner(" AND ");
        for (String colName : whereCols) {
            String value = whereMap.get(colName);
            if (!whereMap.containsKey(colName) || enforcedPk && value == null) {
                throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_ROW_KEY_MISSING, colName);
            }
            RdbColumn column = table.getColumns().get(colName);
            if (column == null) {
                throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_COLUMN_UNKNOWN, colName);
            }
            String quoted = dialect.fmtName(true, colName);
            if (value == null) {
                predicates.add(quoted + " IS NULL");
            } else {
                predicates.add(quoted + " = " + SfDataEditorUtils.literal(column, value));
            }
        }

        return new StringBuilder(predicates.toString());
    }

    @Override
    public void beforeExecute(RdbTable tableMeta, DataEditorSqlType dmlType, QueryRequest request) {
        // Snowflake JDBC does not support Statement.RETURN_GENERATED_KEYS.
    }

    @Override
    public void validateUpdateCount(long updateCount) {
        if (updateCount == 0) {
            throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_ROW_NOT_UNIQUE_OR_MISSING);
        }
        if (updateCount != 1) {
            throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_AFFECTED_ROWS_UNEXPECTED, updateCount);
        }
    }

    @Override
    public Reload afterExecute(RdbTable table, QueryRequest request, EditorResultSet result, SqlData data) {
        List<String> keys = SfDataEditorUtils.keyColumns(table);
        if (keys.isEmpty()) {
            return Reload.success(result);
        }

        Map<String, String> row = new HashMap<>();
        if (data.getWhereData() != null) {
            row.putAll(data.getWhereData());
        }
        if (data.getUpdateData() != null) {
            row.putAll(data.getUpdateData());
        }
        if (keys.stream().anyMatch(key -> row.get(key) == null)) {
            return Reload.success(result);
        }

        Dialect dialect = getDialect();
        String tableName = dialect.fmtTableName(true, table.getCatalog(), table.getSchema(), table.getName());
        String sql = "SELECT " + buildSelect(dialect, table) + " FROM " + tableName + " WHERE " + buildWhere(dialect, table, row) + " LIMIT 1";
        return Reload.reload(sql);
    }

    private static RdbColumn findDefaultInsertColumn(RdbTable table) {
        RdbColumn fallback = null;
        for (RdbColumn column : table.getColumns().values()) {
            if (SfDataEditorUtils.generated(column) || !SfDataEditorUtils.editable(column)) {
                continue;
            }
            if (Boolean.parseBoolean(column.getAttribute(RdbAttributeNames.AUTO_INCREMENT)) || column.getDefaultValue() != null) {
                return column;
            }
            if (fallback == null) {
                fallback = column;
            }
        }

        if (fallback != null) {
            return fallback;
        }

        throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_NO_INSERT_COLUMN);
    }
}
