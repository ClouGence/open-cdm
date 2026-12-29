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

import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.clougence.adapter.snowflake.SfAttributeNames;
import com.clougence.adapter.snowflake.SfSqlValues;
import com.clougence.adapter.snowflake.SfTableType;
import com.clougence.adapter.snowflake.SfTypes;
import com.clougence.clouddm.ds.snowflake.i18n.SfDsI18nKeys;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.schema.umi.special.rdb.RdbAttributeNames;
import com.clougence.schema.umi.special.rdb.RdbColumn;
import com.clougence.schema.umi.special.rdb.RdbTable;
import com.clougence.schema.umi.special.rdb.RdbUniqueKey;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.schema.umi.struts.constraint.GeneralConstraintType;
import com.clougence.schema.umi.struts.constraint.NonNull;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.StringUtils;

/** Shared policy, row-identification, and literal formatting helpers for the Snowflake data editor. */
public final class SfDataEditorUtils {

    private SfDataEditorUtils(){
    }

    public static boolean isTableReadOnly(RdbTable table) {
        if (table == null || table.getUmiType() != UmiTypes.Table) {
            return true;
        }
        if (Boolean.parseBoolean(table.getAttribute(SfAttributeNames.IS_IMPORTED_DATABASE))) {
            return true;
        }
        if (Boolean.parseBoolean(table.getAttribute(SfAttributeNames.IS_EXTERNAL)) || Boolean.parseBoolean(table.getAttribute(SfAttributeNames.IS_DYNAMIC))
            || Boolean.parseBoolean(table.getAttribute(SfAttributeNames.IS_ICEBERG))) {
            return true;
        }

        SfTableType tableType = resolveTableType(table);
        if (tableType == SfTableType.EXTERNAL || tableType == SfTableType.DYNAMIC || tableType == SfTableType.ICEBERG || tableType == SfTableType.EVENT) {
            return true;
        }
        return whereColumns(table).isEmpty();
    }

    public static boolean isHybridTable(RdbTable table) {
        if (table == null || table.getUmiType() != UmiTypes.Table) {
            return false;
        }
        if (Boolean.parseBoolean(table.getAttribute(SfAttributeNames.IS_HYBRID))) {
            return true;
        }
        return resolveTableType(table) == SfTableType.HYBRID;
    }

    /** Only Snowflake Hybrid Tables enforce PRIMARY KEY uniqueness natively. */
    public static boolean isEnforcedPrimaryKey(RdbTable table) {
        return isHybridTable(table) && !primaryKeyColumns(table).isEmpty();
    }

    /**
     * Returns declared PRIMARY KEY or non-null UNIQUE KEY columns whose types support exact equality
     * comparison in Snowflake WHERE predicates.
     */
    public static List<String> keyColumns(RdbTable table) {
        if (table == null || table.getColumns() == null || table.getColumns().isEmpty()) {
            return Collections.emptyList();
        }
        List<String> pkCols = primaryKeyColumns(table);
        if (!pkCols.isEmpty() && allComparable(table, pkCols)) {
            return pkCols;
        }

        List<RdbUniqueKey> uniqueKeys = new ArrayList<>();
        if (table.getUniqueConstraints() != null) {
            uniqueKeys.addAll(table.getUniqueConstraints());
        }
        if (table.getUniqueKeys() != null) {
            uniqueKeys.addAll(table.getUniqueKeys());
        }
        for (RdbUniqueKey key : uniqueKeys) {
            List<String> cols = key.getColumnList();
            if (CollectionUtils.isNotEmpty(cols) && allNonNullAndComparable(table, cols)) {
                return cols;
            }
        }
        return Collections.emptyList();
    }

    /** Exact-comparable non-generated scalar columns used to locate rows when no PK/UK is declared. */
    public static List<String> fallbackWhereColumns(RdbTable table) {
        if (table == null || table.getColumns() == null || table.getColumns().isEmpty()) {
            return Collections.emptyList();
        }

        List<String> cols = new ArrayList<>();
        for (RdbColumn column : table.getColumns().values()) {
            if (!generated(column) && comparableForWhere(column)) {
                cols.add(column.getName());
            }
        }
        return cols;
    }

    public static List<String> whereColumns(RdbTable table) {
        if (table == null || table.getUmiType() != UmiTypes.Table) {
            return Collections.emptyList();
        }

        List<String> keys = keyColumns(table);
        if (!keys.isEmpty()) {
            return keys;
        }
        return fallbackWhereColumns(table);
    }

    public static List<String> primaryKeyColumns(RdbTable table) {
        if (table == null) {
            return Collections.emptyList();
        }
        if (table.getPrimaryKey() != null && CollectionUtils.isNotEmpty(table.getPrimaryKey().getColumnList())) {
            return table.getPrimaryKey().getColumnList();
        }
        if (table.getColumns() == null || table.getColumns().isEmpty()) {
            return Collections.emptyList();
        }

        List<String> keys = new ArrayList<>();
        for (RdbColumn column : table.getColumns().values()) {
            if (column.hasConstraint(GeneralConstraintType.Primary)) {
                keys.add(column.getName());
            }
        }
        return keys;
    }

    public static boolean comparableForWhere(RdbColumn column) {
        if (column == null || !(column.getSqlType() instanceof SfTypes type)) {
            return false;
        }

        return switch (type) {
            case NUMBER, DECFLOAT, BOOLEAN, VARCHAR, BINARY, DATE, TIME, TIMESTAMP_NTZ, TIMESTAMP_LTZ, TIMESTAMP_TZ -> true;
            default -> false;
        };
    }

    public static boolean generated(RdbColumn column) {
        if (column == null) {
            return false;
        }
        return Boolean.parseBoolean(column.getAttribute(RdbAttributeNames.GENERATED)) || StringUtils.isNotBlank(column.getAttribute(SfAttributeNames.GENERATION_EXPRESSION));
    }

    public static boolean editable(RdbColumn column) {
        if (column == null || !(column.getSqlType() instanceof SfTypes type)) {
            return false;
        }
        if (type == SfTypes.VECTOR) {
            return hasValidVectorMetadata(column);
        }
        return true;
    }

    public static boolean requiresSelectInsert(RdbColumn column, String value) {
        if (value == null || column == null || !(column.getSqlType() instanceof SfTypes type)) {
            return false;
        }
        return SfSqlValues.requiresSelectInsert(type);
    }

    public static String literal(RdbColumn column, String value) {
        if (value == null) {
            return "NULL";
        }
        if (!(column.getSqlType() instanceof SfTypes type)) {
            throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_COLUMN_READ_ONLY, column.getName());
        }

        try {
            if (type == SfTypes.VECTOR) {
                String elemType = column.getAttribute(SfAttributeNames.VECTOR_ELEMENT_TYPE);
                Integer dim = parsePositiveInt(column.getAttribute(SfAttributeNames.VECTOR_DIMENSION));
                return SfSqlValues.vectorLiteral(value, elemType, dim);
            }
            return SfSqlValues.literal(type, value);
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_DATA_EDITOR_VALUE_INVALID, column.getName(), e.getMessage());
        }
    }

    private static boolean allComparable(RdbTable table, List<String> names) {
        for (String name : names) {
            if (!comparableForWhere(table.getColumns().get(name))) {
                return false;
            }
        }
        return true;
    }

    private static boolean allNonNullAndComparable(RdbTable table, List<String> names) {
        for (String name : names) {
            RdbColumn column = table.getColumns().get(name);
            if (column == null || !column.hasConstraint(NonNull.class) || !comparableForWhere(column)) {
                return false;
            }
        }
        return true;
    }

    private static SfTableType resolveTableType(RdbTable table) {
        String raw = table.getAttribute(SfAttributeNames.TABLE_TYPE);
        if (StringUtils.isBlank(raw)) {
            raw = table.getTableType();
        }
        return SfTableType.valueOfCode(raw);
    }

    private static boolean hasValidVectorMetadata(RdbColumn column) {
        String elemType = column.getAttribute(SfAttributeNames.VECTOR_ELEMENT_TYPE);
        Integer dim = parsePositiveInt(column.getAttribute(SfAttributeNames.VECTOR_DIMENSION));
        if (dim == null || StringUtils.isBlank(elemType)) {
            return false;
        }
        return "FLOAT".equalsIgnoreCase(elemType.trim()) || "INT".equalsIgnoreCase(elemType.trim());
    }

    private static Integer parsePositiveInt(String raw) {
        if (StringUtils.isBlank(raw)) {
            return null;
        }

        try {
            int parsed = Integer.parseInt(raw.trim());
            return parsed > 0 ? parsed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
