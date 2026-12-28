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
package com.clougence.clouddm.ds.snowflake.execute;

import java.sql.*;
import java.util.*;

import com.clougence.adapter.snowflake.SfAttributeNames;
import com.clougence.adapter.snowflake.SfConstraintType;
import com.clougence.adapter.snowflake.SfSqlValues;
import com.clougence.adapter.snowflake.SfTableType;
import com.clougence.clouddm.ds.snowflake.dialect.SfDialect;
import com.clougence.clouddm.dsfamily.execute.AbstractMetadataProvider;
import com.clougence.schema.metadata.MetaDataService;
import com.clougence.schema.umi.service.RdbTableUtils;
import com.clougence.schema.umi.service.RdbTableUtilsInfo;
import com.clougence.schema.umi.special.rdb.*;
import com.clougence.schema.umi.struts.UmiConstraint;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.schema.umi.struts.Value;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;

/**
 * Cloud Services zero-credit metadata provider for Snowflake.
 * All catalog, schema, object, column, and constraint queries run via Snowflake {@code SHOW} / {@code DESCRIBE}
 * / {@code GET_DDL} commands without requiring an active Virtual Warehouse.
 */
@Slf4j
public class SfMetaProviderDm extends AbstractMetadataProvider implements MetaDataService {

    private static final int SHOW_PAGE_SIZE = 10000;

    public SfMetaProviderDm(Connection connection){
        super(connection);
    }

    @Override
    public String getVersion() throws SQLException {
        try (Connection conn = this.connectSupplier.eGet(); Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery("SELECT CURRENT_VERSION()")) {
            if (!rs.next()) {
                return null;
            }
            return rs.getString(1);
        }
    }

    public List<Value> selectCatalogs() throws SQLException {
        try (Connection conn = this.connectSupplier.eGet()) {
            List<Map<String, String>> rows = queryShowPaginated(conn, "SHOW DATABASES", "name");
            List<Value> result = new ArrayList<>(rows.size());
            for (Map<String, String> row : rows) {
                result.add(toCatalogValue(row));
            }
            return result;
        }
    }

    public Value selectCatalog(String catalog) throws SQLException {
        if (StringUtils.isBlank(catalog)) {
            return null;
        }
        try (Connection conn = this.connectSupplier.eGet()) {
            String sql = "SHOW DATABASES LIKE " + quoteLikeExact(catalog);
            for (Map<String, String> row : queryShow(conn, sql)) {
                if (catalog.equals(row.get("name"))) {
                    return toCatalogValue(row);
                }
            }
            return null;
        }
    }

    public List<Value> selectSchemas(String catalog) throws SQLException {
        if (StringUtils.isBlank(catalog)) {
            return Collections.emptyList();
        }
        try (Connection conn = this.connectSupplier.eGet()) {
            String baseSql = "SHOW SCHEMAS IN DATABASE " + quoteIdent(catalog);
            List<Map<String, String>> rows = queryShowPaginated(conn, baseSql, "name");
            List<Value> result = new ArrayList<>(rows.size());
            for (Map<String, String> row : rows) {
                result.add(toSchemaValue(row));
            }
            return result;
        }
    }

    public Value selectSchema(String catalog, String schema) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema)) {
            return null;
        }
        try (Connection conn = this.connectSupplier.eGet()) {
            String sql = "SHOW SCHEMAS LIKE " + quoteLikeExact(schema) + " IN DATABASE " + quoteIdent(catalog);
            for (Map<String, String> row : queryShow(conn, sql)) {
                if (schema.equals(row.get("name"))) {
                    return toSchemaValue(row);
                }
            }
            return null;
        }
    }

    public List<Value> selectTables(String catalog, String schema) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema)) {
            return Collections.emptyList();
        }
        try (Connection conn = this.connectSupplier.eGet()) {
            String baseSql = "SHOW TABLES IN SCHEMA " + quoteSchema(catalog, schema);
            List<Map<String, String>> rows = queryShowPaginated(conn, baseSql, "name");
            List<Value> result = new ArrayList<>(rows.size());
            for (Map<String, String> row : rows) {
                if (!matchesScope(row, catalog, schema)) {
                    continue;
                }
                result.add(toTableSummaryValue(row));
            }
            return result;
        }
    }

    public List<Value> selectViews(String catalog, String schema) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema)) {
            return Collections.emptyList();
        }
        try (Connection conn = this.connectSupplier.eGet()) {
            String baseSql = "SHOW VIEWS IN SCHEMA " + quoteSchema(catalog, schema);
            List<Map<String, String>> rows = queryShowPaginated(conn, baseSql, "name");
            List<Value> result = new ArrayList<>();
            for (Map<String, String> row : rows) {
                if (!matchesScope(row, catalog, schema)) {
                    continue;
                }
                // SHOW VIEWS also includes materialized views; keep them exclusively under UmiTypes.Materialized.
                if (SfMetaProviderUtils.isTrueFlag(row.get("is_materialized"))) {
                    continue;
                }
                RdbValue val = new RdbValue();
                val.setValue(row.get("name"));
                val.setUmiType(UmiTypes.View);
                setIfNotBlank(val, RdbAttributeNames.COMMENT, row.get("comment"));
                val.setAttribute(SfAttributeNames.IS_SECURE, Boolean.toString(SfMetaProviderUtils.isTrueFlag(row.get("is_secure"))));
                val.setAttribute(SfAttributeNames.IS_MATERIALIZED, "false");
                result.add(val);
            }
            return result;
        }
    }

    public List<Value> selectMaterialized(String catalog, String schema) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema)) {
            return Collections.emptyList();
        }
        try (Connection conn = this.connectSupplier.eGet()) {
            String baseSql = "SHOW MATERIALIZED VIEWS IN SCHEMA " + quoteSchema(catalog, schema);
            List<Map<String, String>> rows = queryShowPaginated(conn, baseSql, "name");
            List<Value> result = new ArrayList<>(rows.size());
            for (Map<String, String> row : rows) {
                if (!matchesScope(row, catalog, schema)) {
                    continue;
                }
                RdbValue val = new RdbValue();
                val.setValue(row.get("name"));
                val.setUmiType(UmiTypes.Materialized);
                setIfNotBlank(val, RdbAttributeNames.COMMENT, row.get("comment"));
                val.setAttribute(SfAttributeNames.IS_SECURE, Boolean.toString(SfMetaProviderUtils.isTrueFlag(row.get("is_secure"))));
                val.setAttribute(SfAttributeNames.IS_MATERIALIZED, "true");
                result.add(val);
            }
            return result;
        }
    }

    public List<Value> selectSequences(String catalog, String schema) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema)) {
            return Collections.emptyList();
        }
        try (Connection conn = this.connectSupplier.eGet()) {
            String baseSql = "SHOW SEQUENCES IN SCHEMA " + quoteSchema(catalog, schema);
            List<Map<String, String>> rows = queryShowPaginated(conn, baseSql, "name");
            List<Value> result = new ArrayList<>(rows.size());
            for (Map<String, String> row : rows) {
                if (!matchesScope(row, catalog, schema)) {
                    continue;
                }
                RdbValue val = new RdbValue();
                val.setValue(row.get("name"));
                val.setUmiType(UmiTypes.Sequence);
                setIfNotBlank(val, RdbAttributeNames.COMMENT, row.get("comment"));
                result.add(val);
            }
            return result;
        }
    }

    public RdbSequence loadSequence(String catalog, String schema, String sequenceName) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema) || StringUtils.isBlank(sequenceName)) {
            return null;
        }
        try (Connection conn = this.connectSupplier.eGet()) {
            String sql = "SHOW SEQUENCES LIKE " + quoteLikeExact(sequenceName) + " IN SCHEMA " + quoteSchema(catalog, schema);
            for (Map<String, String> row : queryShow(conn, sql)) {
                if (!matchesScope(row, catalog, schema) || !sequenceName.equals(row.get("name"))) {
                    continue;
                }
                RdbSequence seq = new RdbSequence();
                seq.setSchema(schema);
                seq.setName(row.get("name"));
                seq.setMinValue(row.get("next_value"));
                seq.setIncrementBy(row.get("interval"));
                setIfNotBlank(seq, RdbAttributeNames.CATALOG, catalog);
                setIfNotBlank(seq, RdbAttributeNames.COMMENT, row.get("comment"));
                setIfNotBlank(seq, SfAttributeNames.OWNER, row.get("owner"));
                setIfNotBlank(seq, SfAttributeNames.CREATE_TIME, row.get("created_on"));
                return seq;
            }
            return null;
        }
    }

    public List<Value> selectFunctions(String catalog, String schema) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema)) {
            return Collections.emptyList();
        }
        try (Connection conn = this.connectSupplier.eGet()) {
            String sql = "SHOW USER FUNCTIONS IN SCHEMA " + quoteSchema(catalog, schema);
            List<Map<String, String>> rows = queryShow(conn, sql);
            List<Value> result = new ArrayList<>();
            for (Map<String, String> row : rows) {
                if (!matchesRoutineScope(row, catalog, schema)) {
                    continue;
                }
                String rawName = row.get("name");
                String arguments = row.get("arguments");
                String sigName = SfMetaProviderUtils.extractRoutineSignatureName(rawName, arguments);
                String returnType = SfMetaProviderUtils.extractRoutineReturnType(arguments);

                RdbValue val = new RdbValue();
                val.setValue(sigName);
                val.setUmiType(UmiTypes.Function);
                val.setAttribute(SfAttributeNames.ARGUMENTS_SIGNATURE, sigName);
                setIfNotBlank(val, RdbAttributeNames.FUNC_RETURN_TYPE, returnType);
                setIfNotBlank(val, SfAttributeNames.RETURN_TYPE, returnType);
                setIfNotBlank(val, SfAttributeNames.LANGUAGE, row.get("language"));
                val.setAttribute(SfAttributeNames.IS_TABLE_FUNCTION, Boolean.toString(SfMetaProviderUtils.isTrueFlag(row.get("is_table_function"))));
                setIfNotBlank(val, RdbAttributeNames.COMMENT, row.get("description"));
                result.add(val);
            }
            result.sort(Comparator.comparing(Value::asValue));
            return result;
        }
    }

    public List<RdbFunction> loadFunctions(String catalog, String schema, List<String> names) throws SQLException {
        List<String> targets = stringArray2List(names);
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema) || targets.isEmpty()) {
            return Collections.emptyList();
        }
        try (Connection conn = this.connectSupplier.eGet()) {
            String sql = "SHOW USER FUNCTIONS IN SCHEMA " + quoteSchema(catalog, schema);
            List<Map<String, String>> rows = queryShow(conn, sql);
            List<RdbFunction> result = new ArrayList<>();
            for (String target : targets) {
                Map<String, String> matched = matchRoutineRow(rows, catalog, schema, target);
                if (matched == null) {
                    continue;
                }
                result.add(buildFunctionDetail(conn, catalog, schema, matched));
            }
            return result;
        }
    }

    public List<Value> selectProcedures(String catalog, String schema) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema)) {
            return Collections.emptyList();
        }
        try (Connection conn = this.connectSupplier.eGet()) {
            String sql = "SHOW USER PROCEDURES IN SCHEMA " + quoteSchema(catalog, schema);
            List<Map<String, String>> rows = queryShow(conn, sql);
            List<Value> result = new ArrayList<>();
            for (Map<String, String> row : rows) {
                if (!matchesRoutineScope(row, catalog, schema)) {
                    continue;
                }
                String rawName = row.get("name");
                String arguments = row.get("arguments");
                String sigName = SfMetaProviderUtils.extractRoutineSignatureName(rawName, arguments);
                String returnType = SfMetaProviderUtils.extractRoutineReturnType(arguments);

                RdbValue val = new RdbValue();
                val.setValue(sigName);
                val.setUmiType(UmiTypes.Procedure);
                val.setAttribute(SfAttributeNames.ARGUMENTS_SIGNATURE, sigName);
                setIfNotBlank(val, SfAttributeNames.RETURN_TYPE, returnType);
                setIfNotBlank(val, RdbAttributeNames.COMMENT, row.get("description"));
                result.add(val);
            }
            result.sort(Comparator.comparing(Value::asValue));
            return result;
        }
    }

    public List<RdbProcedure> loadProcedures(String catalog, String schema, List<String> names) throws SQLException {
        List<String> targets = stringArray2List(names);
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema) || targets.isEmpty()) {
            return Collections.emptyList();
        }
        try (Connection conn = this.connectSupplier.eGet()) {
            String sql = "SHOW USER PROCEDURES IN SCHEMA " + quoteSchema(catalog, schema);
            List<Map<String, String>> rows = queryShow(conn, sql);
            List<RdbProcedure> result = new ArrayList<>();
            for (String target : targets) {
                Map<String, String> matched = matchRoutineRow(rows, catalog, schema, target);
                if (matched == null) {
                    continue;
                }
                result.add(buildProcedureDetail(conn, catalog, schema, matched));
            }
            return result;
        }
    }

    @Override
    public List<RdbTable> loadViews(String catalog, String schema, List<String> views) throws SQLException {
        return loadViewLike(catalog, schema, views, false);
    }

    @Override
    public List<RdbTable> loadMaterialized(String catalog, String schema, List<String> views) throws SQLException {
        return loadViewLike(catalog, schema, views, true);
    }

    private List<RdbTable> loadViewLike(String catalog, String schema, List<String> views, boolean materialized) throws SQLException {
        List<String> targets = stringArray2List(views);
        if (targets.isEmpty()) {
            return Collections.emptyList();
        }
        List<RdbTable> result = new ArrayList<>();
        try (Connection conn = this.connectSupplier.eGet()) {
            for (List<String> part : CollectionUtils.splitList(targets, defaultGroupSize())) {
                List<RdbTable> rdbViews;
                if (materialized) {
                    rdbViews = this.fetchMaterializedByPart(conn, catalog, schema, part);
                } else {
                    rdbViews = this.fetchViewByPart(conn, catalog, schema, part);
                }
                if (CollectionUtils.isEmpty(rdbViews)) {
                    continue;
                }
                RdbTableUtilsInfo batchInfo = new RdbTableUtilsInfo();
                batchInfo.setAllColumns(this.fetchTableColumns(conn, catalog, schema, part));
                batchInfo.setPkUkMap(Collections.emptyMap());
                batchInfo.setFkMap(Collections.emptyMap());
                batchInfo.setIndexMap(Collections.emptyMap());
                result.addAll(RdbTableUtils.fillRdbTable(rdbViews, batchInfo));
            }
        }
        return result;
    }

    @Override
    public Value loadSelectObject(String catalog, String schema, String table) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema) || StringUtils.isBlank(table)) {
            return null;
        }
        List<String> names = Collections.singletonList(table);
        try (Connection conn = this.connectSupplier.eGet()) {
            List<RdbTable> objects = fetchTableByPart(conn, catalog, schema, names);
            if (objects.isEmpty()) {
                objects = fetchViewByPart(conn, catalog, schema, names);
            }
            if (objects.isEmpty()) {
                objects = fetchMaterializedByPart(conn, catalog, schema, names);
            }
            if (objects.isEmpty()) {
                return null;
            }
            RdbTable result = objects.get(0);
            Map<String, List<RdbColumn>> colMap = fetchTableColumns(conn, catalog, schema, names);
            Map<String, RdbColumn> byName = new LinkedHashMap<>();
            for (RdbColumn col : colMap.getOrDefault(table, Collections.emptyList())) {
                byName.put(col.getName(), col);
            }
            result.setColumns(byName);
            return result;
        }
    }

    public List<String> requestObjectScript(String catalog, String schema, UmiTypes leafType, String leafName) throws SQLException {
        try (Connection conn = this.connectSupplier.eGet()) {
            String ddlType;
            String targetRef;
            switch (leafType) {
                case Table:
                    ddlType = "TABLE";
                    targetRef = SfDialect.INSTANCE.fmtTableName(true, catalog, schema, leafName);
                    break;
                case View:
                case Materialized:
                    ddlType = "VIEW";
                    targetRef = SfDialect.INSTANCE.fmtTableName(true, catalog, schema, leafName);
                    break;
                case Sequence:
                    ddlType = "SEQUENCE";
                    targetRef = SfDialect.INSTANCE.fmtTableName(true, catalog, schema, leafName);
                    break;
                case Function:
                    ddlType = "FUNCTION";
                    targetRef = resolveQualifiedRoutineRef(conn, catalog, schema, leafName, true);
                    break;
                case Procedure:
                    ddlType = "PROCEDURE";
                    targetRef = resolveQualifiedRoutineRef(conn, catalog, schema, leafName, false);
                    break;
                default:
                    throw new UnsupportedOperationException("Snowflake GET_DDL does not support " + leafType);
            }

            try (PreparedStatement ps = conn.prepareStatement("SELECT GET_DDL(?, ?, TRUE)")) {
                ps.setString(1, ddlType);
                ps.setString(2, targetRef);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Collections.emptyList();
                    }
                    String ddl = rs.getString(1);
                    if (StringUtils.isBlank(ddl)) {
                        return Collections.emptyList();
                    }
                    return Collections.singletonList(ddl);
                }
            }
        }
    }

    @Override
    protected List<RdbTable> fetchTableByPart(Connection conn, String catalog, String schema, List<String> tabs) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema) || CollectionUtils.isEmpty(tabs)) {
            return Collections.emptyList();
        }

        boolean importedDb = isImportedCatalog(conn, catalog);
        List<Map<String, String>> rows;
        if (tabs.size() == 1) {
            rows = queryShow(conn, "SHOW TABLES LIKE " + quoteLikeExact(tabs.get(0)) + " IN SCHEMA " + quoteSchema(catalog, schema));
        } else {
            rows = queryShowPaginated(conn, "SHOW TABLES IN SCHEMA " + quoteSchema(catalog, schema), "name");
        }

        Set<String> targetSet = new HashSet<>(tabs);
        List<RdbTable> result = new ArrayList<>();
        for (Map<String, String> row : rows) {
            if (!matchesScope(row, catalog, schema)) {
                continue;
            }
            String name = row.get("name");
            if (!targetSet.contains(name)) {
                continue;
            }
            result.add(toRdbTable(row, importedDb));
        }
        return result;
    }

    @Override
    protected List<RdbTable> fetchViewByPart(Connection conn, String catalog, String schema, List<String> tabs) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema) || CollectionUtils.isEmpty(tabs)) {
            return Collections.emptyList();
        }

        List<Map<String, String>> rows;
        if (tabs.size() == 1) {
            rows = queryShow(conn, "SHOW VIEWS LIKE " + quoteLikeExact(tabs.get(0)) + " IN SCHEMA " + quoteSchema(catalog, schema));
        } else {
            rows = queryShowPaginated(conn, "SHOW VIEWS IN SCHEMA " + quoteSchema(catalog, schema), "name");
        }

        Set<String> targetSet = new HashSet<>(tabs);
        List<RdbTable> result = new ArrayList<>();
        for (Map<String, String> row : rows) {
            if (!matchesScope(row, catalog, schema) || SfMetaProviderUtils.isTrueFlag(row.get("is_materialized"))) {
                continue;
            }

            String name = row.get("name");
            if (!targetSet.contains(name)) {
                continue;
            }

            RdbView view = new RdbView();
            view.setCatalog(catalog);
            view.setSchema(schema);
            view.setName(name);
            view.setComment(row.get("comment"));
            view.setTableType("VIEW");
            view.setSql(row.get("text"));
            view.setAttribute(SfAttributeNames.IS_SECURE, Boolean.toString(SfMetaProviderUtils.isTrueFlag(row.get("is_secure"))));
            view.setAttribute(SfAttributeNames.IS_MATERIALIZED, "false");
            setIfNotBlank(view, SfAttributeNames.OWNER, row.get("owner"));
            setIfNotBlank(view, SfAttributeNames.CREATE_TIME, row.get("created_on"));
            result.add(view);
        }
        return result;
    }

    @Override
    protected List<RdbTable> fetchMaterializedByPart(Connection conn, String catalog, String schema, List<String> tabs) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema) || CollectionUtils.isEmpty(tabs)) {
            return Collections.emptyList();
        }

        List<Map<String, String>> rows;
        if (tabs.size() == 1) {
            rows = queryShow(conn, "SHOW MATERIALIZED VIEWS LIKE " + quoteLikeExact(tabs.get(0)) + " IN SCHEMA " + quoteSchema(catalog, schema));
        } else {
            rows = queryShowPaginated(conn, "SHOW MATERIALIZED VIEWS IN SCHEMA " + quoteSchema(catalog, schema), "name");
        }

        Set<String> targetSet = new HashSet<>(tabs);
        List<RdbTable> result = new ArrayList<>();
        for (Map<String, String> row : rows) {
            if (!matchesScope(row, catalog, schema)) {
                continue;
            }

            String name = row.get("name");
            if (!targetSet.contains(name)) {
                continue;
            }

            RdbView view = new RdbView();
            view.setUmiType(UmiTypes.Materialized);
            view.setCatalog(catalog);
            view.setSchema(schema);
            view.setName(name);
            view.setComment(row.get("comment"));
            view.setTableType("MATERIALIZED VIEW");
            view.setSql(row.get("text"));
            view.setAttribute(SfAttributeNames.IS_SECURE, Boolean.toString(SfMetaProviderUtils.isTrueFlag(row.get("is_secure"))));
            view.setAttribute(SfAttributeNames.IS_MATERIALIZED, "true");
            setIfNotBlank(view, SfAttributeNames.CLUSTER_BY, row.get("cluster_by"));
            setIfNotBlank(view, SfAttributeNames.OWNER, row.get("owner"));
            setIfNotBlank(view, SfAttributeNames.ROW_COUNT, row.get("rows"));
            setIfNotBlank(view, SfAttributeNames.BYTES, row.get("bytes"));
            setIfNotBlank(view, SfAttributeNames.CREATE_TIME, row.get("created_on"));
            result.add(view);
        }
        return result;
    }

    @Override
    protected Map<String, List<RdbColumn>> fetchTableColumns(Connection conn, String catalog, String schema, List<String> tabs) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema) || CollectionUtils.isEmpty(tabs)) {
            return Collections.emptyMap();
        }

        String sql;
        if (tabs.size() == 1) {
            sql = "SHOW COLUMNS IN TABLE " + SfDialect.INSTANCE.fmtTableName(true, catalog, schema, tabs.get(0));
        } else {
            sql = "SHOW COLUMNS IN SCHEMA " + quoteSchema(catalog, schema);
        }

        Set<String> targetSet = new HashSet<>(tabs);
        Map<String, List<RdbColumn>> result = new LinkedHashMap<>();
        Map<String, Integer> ordinalByTable = new HashMap<>();

        for (Map<String, String> row : queryShow(conn, sql)) {
            if (!matchesScope(row, catalog, schema)) {
                continue;
            }

            String tableName = row.get("table_name");
            if (!targetSet.contains(tableName)) {
                continue;
            }

            int ordinal = ordinalByTable.getOrDefault(tableName, 0) + 1;
            ordinalByTable.put(tableName, ordinal);

            RdbColumn col = new RdbColumn();
            col.setCatalog(catalog);
            col.setSchema(schema);
            col.setTable(tableName);
            col.setName(row.get("column_name"));
            col.setComment(row.get("comment"));
            col.setIndex(ordinal);
            col.setAttribute(RdbAttributeNames.INDEX, Integer.toString(ordinal));

            SfMetaProviderUtils.applyShowColumnDataType(row.get("data_type"), row.get("null?"), col);

            String defaultVal = row.get("default");
            if (StringUtils.isNotBlank(defaultVal)) {
                col.setDefaultValue(defaultVal);
                col.setAttribute(RdbAttributeNames.DEFAULT, defaultVal);
            }

            String autoIncrement = row.get("autoincrement");
            if (StringUtils.isNotBlank(autoIncrement)) {
                col.setAttribute(RdbAttributeNames.AUTO_INCREMENT, "true");
            }

            String kind = row.get("kind");
            String expression = row.get("expression");
            if ("VIRTUAL_COLUMN".equalsIgnoreCase(kind) || StringUtils.isNotBlank(expression)) {
                col.setAttribute(RdbAttributeNames.GENERATED, "true");
                setIfNotBlank(col, SfAttributeNames.GENERATION_EXPRESSION, expression);
            }

            result.computeIfAbsent(tableName, k -> new ArrayList<>()).add(col);
        }
        return result;
    }

    @Override
    protected Map<String, Map<String, UmiConstraint>> fetchPrimaryUnique(Connection conn, String catalog, String schema, List<String> tabs) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema) || CollectionUtils.isEmpty(tabs)) {
            return Collections.emptyMap();
        }

        Set<String> targetSet = new HashSet<>(tabs);
        Map<String, Map<String, UmiConstraint>> result = new LinkedHashMap<>();

        String pkSql;
        String ukSql;
        if (tabs.size() == 1) {
            String qualifiedTable = SfDialect.INSTANCE.fmtTableName(true, catalog, schema, tabs.get(0));
            pkSql = "SHOW PRIMARY KEYS IN TABLE " + qualifiedTable;
            ukSql = "SHOW UNIQUE KEYS IN TABLE " + qualifiedTable;
        } else {
            String qualifiedSchema = quoteSchema(catalog, schema);
            pkSql = "SHOW PRIMARY KEYS IN SCHEMA " + qualifiedSchema;
            ukSql = "SHOW UNIQUE KEYS IN SCHEMA " + qualifiedSchema;
        }

        collectKeyConstraints(conn, pkSql, catalog, schema, targetSet, true, result);
        collectKeyConstraints(conn, ukSql, catalog, schema, targetSet, false, result);
        return result;
    }

    @Override
    protected Map<String, List<RdbForeignKey>> fetchForeignKeys(Connection conn, String catalog, String schema, List<String> tabs) throws SQLException {
        if (StringUtils.isBlank(catalog) || StringUtils.isBlank(schema) || CollectionUtils.isEmpty(tabs)) {
            return Collections.emptyMap();
        }

        Set<String> targetSet = new HashSet<>(tabs);
        String sql;
        if (tabs.size() == 1) {
            sql = "SHOW IMPORTED KEYS IN TABLE " + SfDialect.INSTANCE.fmtTableName(true, catalog, schema, tabs.get(0));
        } else {
            sql = "SHOW IMPORTED KEYS IN SCHEMA " + quoteSchema(catalog, schema);
        }

        Map<String, List<Map<String, String>>> grouped = new LinkedHashMap<>();
        for (Map<String, String> row : queryShow(conn, sql)) {
            if (!catalog.equals(row.get("fk_database_name")) || !schema.equals(row.get("fk_schema_name"))) {
                continue;
            }
            String fkTable = row.get("fk_table_name");
            if (!targetSet.contains(fkTable)) {
                continue;
            }
            String fkName = row.get("fk_name");
            String key = fkTable + "\0" + fkName;
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
        }

        Map<String, List<RdbForeignKey>> result = new LinkedHashMap<>();
        for (List<Map<String, String>> groupRows : grouped.values()) {
            groupRows.sort(Comparator.comparingInt(r -> parseKeySeq(r.get("key_sequence"))));
            Map<String, String> first = groupRows.get(0);
            String fkTable = first.get("fk_table_name");

            RdbForeignKey fk = new RdbForeignKey();
            fk.setName(first.get("fk_name"));
            fk.setReferenceCatalog(first.get("pk_database_name"));
            fk.setReferenceSchema(first.get("pk_schema_name"));
            fk.setReferenceTable(first.get("pk_table_name"));
            fk.setUpdateRule(SfMetaProviderUtils.parseForeignKeyRule(first.get("update_rule")));
            fk.setDeleteRule(SfMetaProviderUtils.parseForeignKeyRule(first.get("delete_rule")));
            fk.setAttribute(SfAttributeNames.CONSTRAINT_TYPE, SfConstraintType.FOREIGN_KEY.getTypeName());
            fk.setAttribute(SfAttributeNames.RELY, Boolean.toString(SfMetaProviderUtils.isTrueFlag(first.get("rely"))));
            for (Map<String, String> row : groupRows) {
                fk.addColumn(row.get("fk_column_name"), row.get("pk_column_name"));
            }
            result.computeIfAbsent(fkTable, k -> new ArrayList<>()).add(fk);
        }
        return result;
    }

    @Override
    protected Map<String, List<RdbIndex>> fetchIndexes(Connection conn, String catalog, String schema, List<String> tabs) {
        return Collections.emptyMap();
    }

    private void collectKeyConstraints(Connection conn, String sql, String catalog, String schema, Set<String> targetSet, boolean primary,
                                       Map<String, Map<String, UmiConstraint>> result) throws SQLException {
        Map<String, List<Map<String, String>>> grouped = new LinkedHashMap<>();
        for (Map<String, String> row : queryShow(conn, sql)) {
            if (!matchesScope(row, catalog, schema)) {
                continue;
            }
            String tableName = row.get("table_name");
            if (!targetSet.contains(tableName)) {
                continue;
            }
            String constraintName = row.get("constraint_name");
            String key = tableName + "\0" + constraintName;
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
        }

        for (List<Map<String, String>> groupRows : grouped.values()) {
            // Snowflake SHOW PRIMARY/UNIQUE KEYS is not guaranteed to be ordered by key_sequence.
            groupRows.sort(Comparator.comparingInt(r -> parseKeySeq(r.get("key_sequence"))));
            Map<String, String> first = groupRows.get(0);
            String tableName = first.get("table_name");
            String constraintName = first.get("constraint_name");

            if (primary) {
                RdbPrimaryKey pk = new RdbPrimaryKey();
                pk.setName(constraintName);
                pk.setAttribute(SfAttributeNames.CONSTRAINT_TYPE, SfConstraintType.PRIMARY_KEY.getTypeName());
                pk.setAttribute(SfAttributeNames.RELY, Boolean.toString(SfMetaProviderUtils.isTrueFlag(first.get("rely"))));
                for (Map<String, String> row : groupRows) {
                    pk.addColumn(row.get("column_name"));
                }
                result.computeIfAbsent(tableName, k -> new LinkedHashMap<>()).put(constraintName, pk);
            } else {
                RdbUniqueKey uk = new RdbUniqueKey();
                uk.setName(constraintName);
                uk.setAttribute(SfAttributeNames.CONSTRAINT_TYPE, SfConstraintType.UNIQUE.getTypeName());
                uk.setAttribute(SfAttributeNames.RELY, Boolean.toString(SfMetaProviderUtils.isTrueFlag(first.get("rely"))));
                for (Map<String, String> row : groupRows) {
                    uk.addColumn(row.get("column_name"));
                }
                result.computeIfAbsent(tableName, k -> new LinkedHashMap<>()).put(constraintName, uk);
            }
        }
    }

    private RdbFunction buildFunctionDetail(Connection conn, String catalog, String schema, Map<String, String> showRow) throws SQLException {
        String rawName = showRow.get("name");
        String arguments = showRow.get("arguments");
        String argTypes = SfMetaProviderUtils.extractRoutineArgTypeList(arguments);
        String sigName = SfMetaProviderUtils.extractRoutineSignatureName(rawName, arguments);
        String returnType = SfMetaProviderUtils.extractRoutineReturnType(arguments);

        RdbFunction fn = new RdbFunction();
        fn.setCatalog(catalog);
        fn.setSchema(schema);
        fn.setName(sigName);
        fn.setComment(showRow.get("description"));
        fn.setAttribute(SfAttributeNames.ARGUMENTS_SIGNATURE, sigName);
        setIfNotBlank(fn, SfAttributeNames.LANGUAGE, showRow.get("language"));
        fn.setAttribute(SfAttributeNames.IS_TABLE_FUNCTION, Boolean.toString(SfMetaProviderUtils.isTrueFlag(showRow.get("is_table_function"))));
        if (StringUtils.isNotBlank(returnType)) {
            fn.setReturn(returnType);
            fn.setAttribute(SfAttributeNames.RETURN_TYPE, returnType);
        }

        String qualifiedRef = SfMetaProviderUtils.formatQualifiedRoutine(catalog, schema, rawName, argTypes);
        Map<String, String> props = queryDescribeProperties(conn, "DESCRIBE FUNCTION " + qualifiedRef);
        populateRoutineParams(fn, props.get("signature"), argTypes);
        if (StringUtils.isNotBlank(props.get("returns"))) {
            fn.setReturn(props.get("returns"));
            fn.setAttribute(SfAttributeNames.RETURN_TYPE, props.get("returns"));
        }
        setIfNotBlank(fn, SfAttributeNames.LANGUAGE, props.get("language"));
        fn.setSql(props.get("body"));
        return fn;
    }

    private RdbProcedure buildProcedureDetail(Connection conn, String catalog, String schema, Map<String, String> showRow) throws SQLException {
        String rawName = showRow.get("name");
        String arguments = showRow.get("arguments");
        String argTypes = SfMetaProviderUtils.extractRoutineArgTypeList(arguments);
        String sigName = SfMetaProviderUtils.extractRoutineSignatureName(rawName, arguments);
        String returnType = SfMetaProviderUtils.extractRoutineReturnType(arguments);

        RdbProcedure proc = new RdbProcedure();
        proc.setCatalog(catalog);
        proc.setSchema(schema);
        proc.setName(sigName);
        proc.setComment(showRow.get("description"));
        proc.setAttribute(SfAttributeNames.ARGUMENTS_SIGNATURE, sigName);
        setIfNotBlank(proc, SfAttributeNames.RETURN_TYPE, returnType);

        String qualifiedRef = SfMetaProviderUtils.formatQualifiedRoutine(catalog, schema, rawName, argTypes);
        Map<String, String> props = queryDescribeProperties(conn, "DESCRIBE PROCEDURE " + qualifiedRef);
        populateRoutineParams(proc, props.get("signature"), argTypes);
        setIfNotBlank(proc, SfAttributeNames.RETURN_TYPE, props.get("returns"));
        setIfNotBlank(proc, SfAttributeNames.LANGUAGE, props.get("language"));
        proc.setSql(props.get("body"));
        return proc;
    }

    private String resolveQualifiedRoutineRef(Connection conn, String catalog, String schema, String leafName, boolean isFunction) throws SQLException {
        String[] split = SfMetaProviderUtils.splitRoutineLeafName(leafName);
        if (split[1] != null) {
            return SfMetaProviderUtils.formatQualifiedRoutine(catalog, schema, split[0], split[1]);
        }
        String showSql;
        if (isFunction) {
            showSql = "SHOW USER FUNCTIONS LIKE " + quoteLikeExact(split[0]) + " IN SCHEMA " + quoteSchema(catalog, schema);
        } else {
            showSql = "SHOW USER PROCEDURES LIKE " + quoteLikeExact(split[0]) + " IN SCHEMA " + quoteSchema(catalog, schema);
        }
        List<Map<String, String>> rows = queryShow(conn, showSql);
        Map<String, String> matched = matchRoutineRow(rows, catalog, schema, leafName);
        if (matched == null) {
            return SfMetaProviderUtils.formatQualifiedRoutine(catalog, schema, split[0], "()");
        }
        String argTypes = SfMetaProviderUtils.extractRoutineArgTypeList(matched.get("arguments"));
        return SfMetaProviderUtils.formatQualifiedRoutine(catalog, schema, matched.get("name"), argTypes);
    }

    private static Map<String, String> matchRoutineRow(List<Map<String, String>> rows, String catalog, String schema, String target) {
        String[] split = SfMetaProviderUtils.splitRoutineLeafName(target);
        Map<String, String> bareFallback = null;
        for (Map<String, String> row : rows) {
            if (!matchesRoutineScope(row, catalog, schema)) {
                continue;
            }
            String rawName = row.get("name");
            String sigName = SfMetaProviderUtils.extractRoutineSignatureName(rawName, row.get("arguments"));
            if (target.equals(sigName)) {
                return row;
            }
            if (split[1] != null && split[0].equals(rawName)) {
                String rowArgs = SfMetaProviderUtils.extractRoutineArgTypeList(row.get("arguments"));
                if (normalizeSignatureSpaces(split[1]).equalsIgnoreCase(normalizeSignatureSpaces(rowArgs))) {
                    return row;
                }
            } else if (split[1] == null && split[0].equals(rawName) && bareFallback == null) {
                bareFallback = row;
            }
        }
        return bareFallback;
    }

    private static void populateRoutineParams(com.clougence.schema.umi.struts.RoutineUmiData routine, String describeSignature, String fallbackArgTypes) {
        String source = describeSignature;
        if (StringUtils.isBlank(source)) {
            source = fallbackArgTypes;
        }
        if (StringUtils.isBlank(source)) {
            return;
        }
        String inner = source.trim();
        if (inner.startsWith("(") && inner.endsWith(")")) {
            inner = inner.substring(1, inner.length() - 1).trim();
        }
        if (inner.isEmpty()) {
            return;
        }
        List<String> parts = splitTopLevelComma(inner);
        int ordinal = 1;
        for (String part : parts) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int spaceIdx = findFirstSpaceOutsideQuotes(trimmed);
            if (spaceIdx > 0) {
                String paramName = trimmed.substring(0, spaceIdx).trim();
                String paramType = trimmed.substring(spaceIdx + 1).trim();
                routine.addParam(ordinal, paramName, paramType, RdbParamMode.IN);
            } else {
                routine.addParam(ordinal, "arg" + ordinal, trimmed, RdbParamMode.IN);
            }
            ordinal++;
        }
    }

    private Map<String, String> queryDescribeProperties(Connection conn, String sql) throws SQLException {
        Map<String, String> props = new LinkedHashMap<>();
        try (Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                String key = rs.getString("property");
                if (key != null) {
                    props.put(key.toLowerCase(Locale.ROOT), rs.getString("value"));
                }
            }
        }
        return props;
    }

    private boolean isImportedCatalog(Connection conn, String catalog) throws SQLException {
        String sql = "SHOW DATABASES LIKE " + quoteLikeExact(catalog);
        for (Map<String, String> row : queryShow(conn, sql)) {
            if (catalog.equals(row.get("name"))) {
                return isImportedDatabaseRow(row);
            }
        }
        return false;
    }

    private static boolean isImportedDatabaseRow(Map<String, String> row) {
        String kind = StringUtils.trimToEmpty(row.get("kind")).toUpperCase(Locale.ROOT);
        String origin = StringUtils.trimToEmpty(row.get("origin"));
        return "IMPORTED DATABASE".equals(kind) || "APPLICATION".equals(kind) || !origin.isEmpty();
    }

    private static RdbValue toCatalogValue(Map<String, String> row) {
        RdbValue val = new RdbValue();
        val.setValue(row.get("name"));
        val.setUmiType(UmiTypes.Catalog);
        setIfNotBlank(val, RdbAttributeNames.COMMENT, row.get("comment"));
        setIfNotBlank(val, SfAttributeNames.DATABASE_KIND, row.get("kind"));
        val.setAttribute(SfAttributeNames.IS_IMPORTED_DATABASE, Boolean.toString(isImportedDatabaseRow(row)));
        setIfNotBlank(val, SfAttributeNames.OWNER, row.get("owner"));
        setIfNotBlank(val, SfAttributeNames.RETENTION_TIME, row.get("retention_time"));
        setIfNotBlank(val, SfAttributeNames.CREATE_TIME, row.get("created_on"));
        return val;
    }

    private static RdbValue toSchemaValue(Map<String, String> row) {
        RdbValue val = new RdbValue();
        val.setValue(row.get("name"));
        val.setUmiType(UmiTypes.Schema);
        setIfNotBlank(val, RdbAttributeNames.COMMENT, row.get("comment"));
        setIfNotBlank(val, SfAttributeNames.OWNER, row.get("owner"));
        setIfNotBlank(val, SfAttributeNames.RETENTION_TIME, row.get("retention_time"));
        setIfNotBlank(val, SfAttributeNames.CREATE_TIME, row.get("created_on"));
        return val;
    }

    private static RdbValue toTableSummaryValue(Map<String, String> row) {
        boolean hybrid = SfMetaProviderUtils.isTrueFlag(row.get("is_hybrid"));
        boolean external = SfMetaProviderUtils.isTrueFlag(row.get("is_external"));
        boolean dynamic = SfMetaProviderUtils.isTrueFlag(row.get("is_dynamic"));
        boolean iceberg = SfMetaProviderUtils.isTrueFlag(row.get("is_iceberg"));
        boolean event = SfMetaProviderUtils.isTrueFlag(row.get("is_event"));
        SfTableType tableType = SfMetaProviderUtils.resolveTableType(row.get("kind"), hybrid, external, dynamic, iceberg, event);

        RdbValue val = new RdbValue();
        val.setValue(row.get("name"));
        val.setUmiType(UmiTypes.Table);
        setIfNotBlank(val, RdbAttributeNames.COMMENT, row.get("comment"));
        val.setAttribute(SfAttributeNames.TABLE_TYPE, tableType.getTypeName());
        val.setAttribute(SfAttributeNames.IS_HYBRID, Boolean.toString(hybrid));
        val.setAttribute(SfAttributeNames.IS_EXTERNAL, Boolean.toString(external));
        val.setAttribute(SfAttributeNames.IS_DYNAMIC, Boolean.toString(dynamic));
        val.setAttribute(SfAttributeNames.IS_ICEBERG, Boolean.toString(iceberg));
        return val;
    }

    private static RdbTable toRdbTable(Map<String, String> row, boolean importedDb) {
        boolean hybrid = SfMetaProviderUtils.isTrueFlag(row.get("is_hybrid"));
        boolean external = SfMetaProviderUtils.isTrueFlag(row.get("is_external"));
        boolean dynamic = SfMetaProviderUtils.isTrueFlag(row.get("is_dynamic"));
        boolean iceberg = SfMetaProviderUtils.isTrueFlag(row.get("is_iceberg"));
        boolean event = SfMetaProviderUtils.isTrueFlag(row.get("is_event"));
        SfTableType tableType = SfMetaProviderUtils.resolveTableType(row.get("kind"), hybrid, external, dynamic, iceberg, event);

        RdbTable table = new RdbTable();
        table.setCatalog(row.get("database_name"));
        table.setSchema(row.get("schema_name"));
        table.setName(row.get("name"));
        table.setComment(row.get("comment"));
        table.setTableType(tableType.getTypeName());
        table.setAttribute(SfAttributeNames.TABLE_TYPE, tableType.getTypeName());
        table.setAttribute(SfAttributeNames.IS_HYBRID, Boolean.toString(hybrid));
        table.setAttribute(SfAttributeNames.IS_EXTERNAL, Boolean.toString(external));
        table.setAttribute(SfAttributeNames.IS_DYNAMIC, Boolean.toString(dynamic));
        table.setAttribute(SfAttributeNames.IS_ICEBERG, Boolean.toString(iceberg));
        table.setAttribute(SfAttributeNames.IS_IMPORTED_DATABASE, Boolean.toString(importedDb));
        setIfNotBlank(table, SfAttributeNames.CLUSTER_BY, row.get("cluster_by"));
        setIfNotBlank(table, SfAttributeNames.RETENTION_TIME, row.get("retention_time"));
        setIfNotBlank(table, SfAttributeNames.CHANGE_TRACKING, row.get("change_tracking"));
        setIfNotBlank(table, SfAttributeNames.AUTOMATIC_CLUSTERING, row.get("automatic_clustering"));
        setIfNotBlank(table, SfAttributeNames.SEARCH_OPTIMIZATION, row.get("search_optimization"));
        setIfNotBlank(table, SfAttributeNames.OWNER, row.get("owner"));
        setIfNotBlank(table, SfAttributeNames.ROW_COUNT, row.get("rows"));
        setIfNotBlank(table, SfAttributeNames.BYTES, row.get("bytes"));
        setIfNotBlank(table, SfAttributeNames.CREATE_TIME, row.get("created_on"));
        return table;
    }

    /**
     * Paginates Snowflake {@code SHOW ...} commands using {@code LIMIT 10000 FROM '<last>'} so catalogs or schemas
     * exceeding Snowflake's 10,000-row SHOW cap are collected completely.
     */
    private List<Map<String, String>> queryShowPaginated(Connection conn, String baseShowSql, String cursorColumn) throws SQLException {
        List<Map<String, String>> allRows = new ArrayList<>();
        String fromCursor = null;
        while (true) {
            StringBuilder sql = new StringBuilder(baseShowSql);
            sql.append(" LIMIT ").append(SHOW_PAGE_SIZE);
            if (fromCursor != null) {
                sql.append(" FROM ").append(SfSqlValues.quoteString(fromCursor));
            }
            List<Map<String, String>> page = queryShow(conn, sql.toString());
            allRows.addAll(page);
            if (page.size() < SHOW_PAGE_SIZE) {
                break;
            }
            String nextCursor = page.get(page.size() - 1).get(cursorColumn);
            if (StringUtils.isBlank(nextCursor) || nextCursor.equals(fromCursor)) {
                break;
            }
            fromCursor = nextCursor;
        }
        return allRows;
    }

    private List<Map<String, String>> queryShow(Connection conn, String sql) throws SQLException {
        List<Map<String, String>> rows = new ArrayList<>();
        try (Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            ResultSetMetaData meta = rs.getMetaData();
            int colCount = meta.getColumnCount();
            String[] colNames = new String[colCount];
            for (int i = 0; i < colCount; i++) {
                String label = meta.getColumnLabel(i + 1);
                if (StringUtils.isBlank(label)) {
                    label = meta.getColumnName(i + 1);
                }
                colNames[i] = label.toLowerCase(Locale.ROOT);
            }
            while (rs.next()) {
                Map<String, String> row = new HashMap<>(colCount * 2);
                for (int i = 0; i < colCount; i++) {
                    row.put(colNames[i], rs.getString(i + 1));
                }
                rows.add(row);
            }
        }
        return rows;
    }

    private static boolean matchesScope(Map<String, String> row, String catalog, String schema) {
        return catalog.equals(row.get("database_name")) && schema.equals(row.get("schema_name"));
    }

    private static boolean matchesRoutineScope(Map<String, String> row, String catalog, String schema) {
        return catalog.equals(row.get("catalog_name")) && schema.equals(row.get("schema_name"));
    }

    private static String quoteIdent(String name) {
        return SfDialect.INSTANCE.fmtName(true, name);
    }

    private static String quoteSchema(String catalog, String schema) {
        return quoteIdent(catalog) + "." + quoteIdent(schema);
    }

    private static String quoteLikeExact(String exactName) {
        // Escape LIKE wildcards (% and _) as well as backslash and single quotes for exact SHOW ... LIKE match.
        String escaped = exactName.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_").replace("'", "''");
        return "'" + escaped + "'";
    }

    private static int parseKeySeq(String raw) {
        if (StringUtils.isBlank(raw)) {
            return Integer.MAX_VALUE;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return Integer.MAX_VALUE;
        }
    }

    private static String normalizeSignatureSpaces(String sig) {
        return sig.replaceAll("\\s+", " ").replace("( ", "(").replace(" )", ")").replace(" ,", ",").trim();
    }

    private static List<String> splitTopLevelComma(String text) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        boolean inQuotes = false;
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (!inQuotes) {
                if (c == '(') {
                    depth++;
                } else if (c == ')' && depth > 0) {
                    depth--;
                } else if (c == ',' && depth == 0) {
                    parts.add(text.substring(start, i));
                    start = i + 1;
                }
            }
        }
        parts.add(text.substring(start));
        return parts;
    }

    private static int findFirstSpaceOutsideQuotes(String text) {
        boolean inQuotes = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (!inQuotes && Character.isWhitespace(c)) {
                return i;
            }
        }
        return -1;
    }

    private static void setIfNotBlank(com.clougence.schema.umi.struts.AttributeUmiData target, com.clougence.schema.umi.struts.UmiAttributeNames key, String value) {
        if (StringUtils.isNotBlank(value)) {
            target.setAttribute(key, value);
        }
    }
}
