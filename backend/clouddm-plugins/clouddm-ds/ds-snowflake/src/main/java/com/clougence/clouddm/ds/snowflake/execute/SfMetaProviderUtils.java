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

import java.sql.JDBCType;
import java.util.Locale;

import com.clougence.adapter.snowflake.SfAttributeNames;
import com.clougence.adapter.snowflake.SfTableType;
import com.clougence.adapter.snowflake.SfTypes;
import com.clougence.clouddm.ds.snowflake.dialect.SfDialect;
import com.clougence.schema.umi.special.rdb.RdbAttributeNames;
import com.clougence.schema.umi.special.rdb.RdbColumn;
import com.clougence.schema.umi.special.rdb.RdbForeignKeyRule;
import com.clougence.schema.umi.struts.constraint.NonNull;
import com.clougence.utils.StringUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class SfMetaProviderUtils {

    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private SfMetaProviderUtils(){
    }

    public static boolean isTrueFlag(String value) {
        if (StringUtils.isBlank(value)) {
            return false;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        return "Y".equals(normalized) || "YES".equals(normalized) || "TRUE".equals(normalized) || "ON".equals(normalized);
    }

    public static SfTableType resolveTableType(String kind, boolean hybrid, boolean external, boolean dynamic, boolean iceberg, boolean event) {
        if (hybrid) {
            return SfTableType.HYBRID;
        }
        if (external) {
            return SfTableType.EXTERNAL;
        }
        if (dynamic) {
            return SfTableType.DYNAMIC;
        }
        if (iceberg) {
            return SfTableType.ICEBERG;
        }
        if (event) {
            return SfTableType.EVENT;
        }

        if (StringUtils.isNotBlank(kind)) {
            String upper = kind.trim().toUpperCase(Locale.ROOT);
            if (upper.contains("TEMPORARY")) {
                return SfTableType.TEMPORARY;
            }
            if (upper.contains("TRANSIENT")) {
                return SfTableType.TRANSIENT;
            }
            if (upper.contains("EXTERNAL")) {
                return SfTableType.EXTERNAL;
            }
            if (upper.contains("HYBRID")) {
                return SfTableType.HYBRID;
            }
            if (upper.contains("DYNAMIC")) {
                return SfTableType.DYNAMIC;
            }
            if (upper.contains("ICEBERG")) {
                return SfTableType.ICEBERG;
            }
            if (upper.contains("EVENT")) {
                return SfTableType.EVENT;
            }
        }
        return SfTableType.TABLE;
    }

    /**
     * Parses the JSON string in Snowflake's {@code SHOW COLUMNS} {@code data_type} column and fills
     * type, precision/scale, length, collation, nullability, and vector metadata on {@code column}.
     */
    public static void applyShowColumnDataType(String dataTypeJson, String nullFlag, RdbColumn column) {
        boolean notNullFromFlag = "NOT_NULL".equalsIgnoreCase(StringUtils.trimToEmpty(nullFlag)) || "false".equalsIgnoreCase(StringUtils.trimToEmpty(nullFlag));
        if (StringUtils.isBlank(dataTypeJson)) {
            if (notNullFromFlag) {
                column.addConstraint(new NonNull());
                column.setAttribute(RdbAttributeNames.NULLABLE, "false");
            } else {
                column.setAttribute(RdbAttributeNames.NULLABLE, "true");
            }
            column.setSqlType(SfTypes.VARCHAR);
            column.setAttribute(RdbAttributeNames.JDBC_TYPE, JDBCType.VARCHAR.getName());
            return;
        }

        try {
            JsonNode root = JSON_MAPPER.readTree(dataTypeJson);
            String rawType = textOrNull(root, "type");
            SfTypes sfType = mapShowColumnType(rawType);
            column.setSqlType(sfType);
            column.setAttribute(SfAttributeNames.DATA_TYPE, sfType.getCodeKey());
            column.setAttribute(RdbAttributeNames.JDBC_TYPE, sfType.toJDBCType().getName());

            boolean nullable = !notNullFromFlag;
            if (root.has("nullable") && root.get("nullable").isBoolean()) {
                nullable = root.get("nullable").asBoolean();
            }
            if (!nullable) {
                column.addConstraint(new NonNull());
            }
            column.setAttribute(RdbAttributeNames.NULLABLE, Boolean.toString(nullable));

            applyTypeDimensions(root, sfType, column);
            column.setAttribute(SfAttributeNames.COLUMN_TYPE, formatColumnTypeDisplay(root, sfType, column));
        } catch (Exception e) {
            log.warn("Failed to parse Snowflake SHOW COLUMNS data_type JSON: {}", dataTypeJson, e);
            column.setSqlType(SfTypes.VARCHAR);
            column.setAttribute(SfAttributeNames.DATA_TYPE, SfTypes.VARCHAR.getCodeKey());
            column.setAttribute(SfAttributeNames.COLUMN_TYPE, dataTypeJson);
            column.setAttribute(RdbAttributeNames.JDBC_TYPE, JDBCType.VARCHAR.getName());
            if (notNullFromFlag) {
                column.addConstraint(new NonNull());
                column.setAttribute(RdbAttributeNames.NULLABLE, "false");
            } else {
                column.setAttribute(RdbAttributeNames.NULLABLE, "true");
            }
        }
    }

    private static void applyTypeDimensions(JsonNode root, SfTypes sfType, RdbColumn column) {
        if (sfType == SfTypes.NUMBER) {
            Integer precision = intOrNull(root, "precision");
            Integer scale = intOrNull(root, "scale");
            if (precision != null) {
                column.setNumericPrecision(precision);
                column.setAttribute(RdbAttributeNames.NUMERIC_PRECISION, precision.toString());
            }
            if (scale != null) {
                column.setNumericScale(scale);
                column.setAttribute(RdbAttributeNames.NUMERIC_SCALE, scale.toString());
            }
            return;
        }

        if (sfType == SfTypes.VARCHAR) {
            Long length = longOrNull(root, "length");
            Long byteLength = longOrNull(root, "byteLength");
            if (length != null) {
                column.setCharLength(length);
                column.setAttribute(SfAttributeNames.CHARACTERS_MAX_LENGTH, length.toString());
            }
            if (byteLength != null) {
                column.setByteLength(byteLength);
                column.setAttribute(SfAttributeNames.BYTES_MAX_LENGTH, byteLength.toString());
            }
            String collation = textOrNull(root, "collation");
            if (StringUtils.isNotBlank(collation)) {
                column.setAttribute(SfAttributeNames.COLLATE, collation);
            }
            return;
        }

        if (sfType == SfTypes.BINARY) {
            Long length = longOrNull(root, "length");
            if (length != null) {
                column.setByteLength(length);
                column.setAttribute(SfAttributeNames.BYTES_MAX_LENGTH, length.toString());
            }
            return;
        }

        if (sfType == SfTypes.TIME || sfType == SfTypes.TIMESTAMP_NTZ || sfType == SfTypes.TIMESTAMP_LTZ || sfType == SfTypes.TIMESTAMP_TZ) {
            Integer scale = intOrNull(root, "scale");
            if (scale != null) {
                column.setDatetimePrecision(scale);
                column.setAttribute(RdbAttributeNames.DATETIME_PRECISION, scale.toString());
            }
            return;
        }

        if (sfType == SfTypes.VECTOR) {
            Integer dim = intOrNull(root, "dimension");
            JsonNode elemNode = root.get("vectorElementType");
            String elemType = null;
            if (elemNode != null && elemNode.isObject()) {
                String rawElem = textOrNull(elemNode, "type");
                if ("REAL".equalsIgnoreCase(rawElem)) {
                    elemType = "FLOAT";
                } else if ("FIXED".equalsIgnoreCase(rawElem)) {
                    elemType = "INT";
                } else {
                    elemType = rawElem;
                }
            }
            if (StringUtils.isNotBlank(elemType)) {
                column.setAttribute(SfAttributeNames.VECTOR_ELEMENT_TYPE, elemType);
                column.setAttribute(RdbAttributeNames.LLM_VECTOR_TYPE, elemType);
            }
            if (dim != null) {
                column.setAttribute(SfAttributeNames.VECTOR_DIMENSION, dim.toString());
                column.setAttribute(RdbAttributeNames.LLM_VECTOR_DIM, dim.toString());
            }
        }
    }

    private static String formatColumnTypeDisplay(JsonNode root, SfTypes sfType, RdbColumn column) {
        if (sfType == SfTypes.NUMBER && column.getNumericPrecision() != null) {
            int scale = column.getNumericScale() == null ? 0 : column.getNumericScale();
            return "NUMBER(" + column.getNumericPrecision() + "," + scale + ")";
        }
        if (sfType == SfTypes.VARCHAR && column.getCharLength() != null) {
            return "VARCHAR(" + column.getCharLength() + ")";
        }
        if (sfType == SfTypes.BINARY && column.getByteLength() != null) {
            return "BINARY(" + column.getByteLength() + ")";
        }
        if ((sfType == SfTypes.TIME || sfType == SfTypes.TIMESTAMP_NTZ || sfType == SfTypes.TIMESTAMP_LTZ || sfType == SfTypes.TIMESTAMP_TZ)
            && column.getDatetimePrecision() != null) {
            return sfType.getCodeKey() + "(" + column.getDatetimePrecision() + ")";
        }
        if (sfType == SfTypes.VECTOR) {
            String elem = column.getAttribute(SfAttributeNames.VECTOR_ELEMENT_TYPE);
            String dim = column.getAttribute(SfAttributeNames.VECTOR_DIMENSION);
            if (StringUtils.isNotBlank(elem) && StringUtils.isNotBlank(dim)) {
                return "VECTOR(" + elem + "," + dim + ")";
            }
        }
        return sfType.getCodeKey();
    }

    private static SfTypes mapShowColumnType(String rawType) {
        if (StringUtils.isBlank(rawType)) {
            return SfTypes.VARCHAR;
        }
        String upper = rawType.trim().toUpperCase(Locale.ROOT);
        if ("FIXED".equals(upper)) {
            return SfTypes.NUMBER;
        }
        if ("TEXT".equals(upper)) {
            return SfTypes.VARCHAR;
        }
        if ("REAL".equals(upper)) {
            return SfTypes.FLOAT;
        }
        try {
            return SfTypes.valueOfCode(upper);
        } catch (UnsupportedOperationException ignored) {
            return SfTypes.VARCHAR;
        }
    }

    /**
     * Extracts the overload-safe signature name (e.g. {@code ADD_NUM(NUMBER, NUMBER)}) from Snowflake's
     * {@code SHOW USER FUNCTIONS / PROCEDURES} {@code arguments} column (e.g. {@code ADD_NUM(NUMBER, NUMBER) RETURN NUMBER}).
     */
    public static String extractRoutineSignatureName(String rawName, String argumentsCol) {
        String argTypes = extractRoutineArgTypeList(argumentsCol);
        return rawName + argTypes;
    }

    /** Extracts the parenthesized parameter type list (e.g. {@code (NUMBER, NUMBER)} or {@code ()}). */
    public static String extractRoutineArgTypeList(String argumentsCol) {
        if (StringUtils.isBlank(argumentsCol)) {
            return "()";
        }
        String head = stripReturnClause(argumentsCol);
        int openIdx = head.indexOf('(');
        int closeIdx = head.lastIndexOf(')');
        if (openIdx >= 0 && closeIdx > openIdx) {
            return head.substring(openIdx, closeIdx + 1).trim();
        }
        return "()";
    }

    public static String extractRoutineReturnType(String argumentsCol) {
        if (StringUtils.isBlank(argumentsCol)) {
            return null;
        }
        int idx = indexOfReturnClause(argumentsCol);
        if (idx < 0) {
            return null;
        }
        return argumentsCol.substring(idx + 8).trim();
    }

    /**
     * Splits a routine leaf name such as {@code ADD_NUM(NUMBER, NUMBER)} or {@code "MixedFn"(VARCHAR)}
     * into {@code [bareName, "(NUMBER, NUMBER)"]} where {@code bareName} is unquoted.
     */
    public static String[] splitRoutineLeafName(String leafName) {
        String trimmed = StringUtils.trimToEmpty(leafName);
        int openIdx = findSignatureParenIndex(trimmed);
        if (openIdx < 0) {
            return new String[] { unquoteIfQuoted(trimmed), null };
        }
        String bare = unquoteIfQuoted(trimmed.substring(0, openIdx).trim());
        String sig = trimmed.substring(openIdx).trim();
        return new String[] { bare, sig };
    }

    /**
     * Formats {@code "catalog"."schema"."routineName"(argTypes)} for {@code GET_DDL}, {@code DESCRIBE}, and {@code DROP}.
     */
    public static String formatQualifiedRoutine(String catalog, String schema, String bareName, String argTypes) {
        String qualifiedName = SfDialect.INSTANCE.fmtTableName(true, catalog, schema, bareName);
        if (StringUtils.isBlank(argTypes)) {
            return qualifiedName + "()";
        }
        return qualifiedName + argTypes.trim();
    }

    public static RdbForeignKeyRule parseForeignKeyRule(String rule) {
        if (StringUtils.isBlank(rule)) {
            return RdbForeignKeyRule.NoAction;
        }
        RdbForeignKeyRule parsed = RdbForeignKeyRule.valueOfCode(rule.trim().toUpperCase(Locale.ROOT));
        if (parsed == null) {
            return RdbForeignKeyRule.NoAction;
        }
        return parsed;
    }

    private static String stripReturnClause(String argumentsCol) {
        int idx = indexOfReturnClause(argumentsCol);
        if (idx < 0) {
            return argumentsCol.trim();
        }
        return argumentsCol.substring(0, idx).trim();
    }

    private static int indexOfReturnClause(String argumentsCol) {
        String upper = argumentsCol.toUpperCase(Locale.ROOT);
        int depth = 0;
        for (int i = 0; i < upper.length(); i++) {
            char c = upper.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')' && depth > 0) {
                depth--;
            } else if (depth == 0 && upper.startsWith(" RETURN ", i)) {
                return i;
            }
        }
        return -1;
    }

    private static int findSignatureParenIndex(String leafName) {
        boolean inQuotes = false;
        for (int i = 0; i < leafName.length(); i++) {
            char c = leafName.charAt(i);
            if (c == '"') {
                if (inQuotes && i + 1 < leafName.length() && leafName.charAt(i + 1) == '"') {
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (!inQuotes && c == '(') {
                return i;
            }
        }
        return -1;
    }

    private static String unquoteIfQuoted(String name) {
        if (name.length() >= 2 && name.startsWith("\"") && name.endsWith("\"")) {
            return name.substring(1, name.length() - 1).replace("\"\"", "\"");
        }
        return name;
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode val = node.get(field);
        if (val == null || val.isNull()) {
            return null;
        }
        return val.asText();
    }

    private static Integer intOrNull(JsonNode node, String field) {
        JsonNode val = node.get(field);
        if (val == null || val.isNull() || !val.isNumber()) {
            return null;
        }
        return val.asInt();
    }

    private static Long longOrNull(JsonNode node, String field) {
        JsonNode val = node.get(field);
        if (val == null || val.isNull() || !val.isNumber()) {
            return null;
        }
        return val.asLong();
    }
}
