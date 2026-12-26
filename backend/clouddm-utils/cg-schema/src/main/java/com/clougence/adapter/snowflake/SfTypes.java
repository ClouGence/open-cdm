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
package com.clougence.adapter.snowflake;

import java.sql.JDBCType;
import java.util.Locale;
import java.util.Map;

import com.clougence.schema.DsType;
import com.clougence.schema.metadata.FieldType;
import com.clougence.utils.StringUtils;
import com.clougence.utils.ref.LinkedCaseInsensitiveMap;

/**
 * Snowflake canonical data types.
 * Reference: https://docs.snowflake.com/en/sql-reference/intro-summary-data-types
 */
public enum SfTypes implements FieldType {

    // Numeric
    NUMBER("NUMBER", JDBCType.DECIMAL),
    DECFLOAT("DECFLOAT", JDBCType.DECIMAL),
    FLOAT("FLOAT", JDBCType.DOUBLE),

    // Logical
    BOOLEAN("BOOLEAN", JDBCType.BOOLEAN),

    // String & Binary
    VARCHAR("VARCHAR", JDBCType.VARCHAR),
    BINARY("BINARY", JDBCType.BINARY),

    // Date & Time
    DATE("DATE", JDBCType.DATE),
    TIME("TIME", JDBCType.TIME),
    TIMESTAMP_NTZ("TIMESTAMP_NTZ", JDBCType.TIMESTAMP),
    TIMESTAMP_LTZ("TIMESTAMP_LTZ", JDBCType.TIMESTAMP_WITH_TIMEZONE),
    TIMESTAMP_TZ("TIMESTAMP_TZ", JDBCType.TIMESTAMP_WITH_TIMEZONE),

    // Semi-structured
    VARIANT("VARIANT", JDBCType.OTHER),
    OBJECT("OBJECT", JDBCType.OTHER),
    ARRAY("ARRAY", JDBCType.ARRAY),

    // Geospatial & Vector
    GEOGRAPHY("GEOGRAPHY", JDBCType.OTHER),
    GEOMETRY("GEOMETRY", JDBCType.OTHER),
    VECTOR("VECTOR", JDBCType.OTHER);

    public static final Map<String, String> ALIAS_NAMES_MAP = new LinkedCaseInsensitiveMap<>();

    static {
        // Numeric synonyms (Snowflake stores integer and decimal synonyms as NUMBER)
        ALIAS_NAMES_MAP.put("FIXED", "NUMBER");
        ALIAS_NAMES_MAP.put("DECIMAL", "NUMBER");
        ALIAS_NAMES_MAP.put("DEC", "NUMBER");
        ALIAS_NAMES_MAP.put("NUMERIC", "NUMBER");
        ALIAS_NAMES_MAP.put("INT", "NUMBER");
        ALIAS_NAMES_MAP.put("INTEGER", "NUMBER");
        ALIAS_NAMES_MAP.put("BIGINT", "NUMBER");
        ALIAS_NAMES_MAP.put("SMALLINT", "NUMBER");
        ALIAS_NAMES_MAP.put("TINYINT", "NUMBER");
        ALIAS_NAMES_MAP.put("BYTEINT", "NUMBER");
        ALIAS_NAMES_MAP.put("FLOAT4", "FLOAT");
        ALIAS_NAMES_MAP.put("FLOAT8", "FLOAT");
        ALIAS_NAMES_MAP.put("DOUBLE", "FLOAT");
        ALIAS_NAMES_MAP.put("DOUBLE PRECISION", "FLOAT");
        ALIAS_NAMES_MAP.put("REAL", "FLOAT");

        // String & binary synonyms
        ALIAS_NAMES_MAP.put("TEXT", "VARCHAR");
        ALIAS_NAMES_MAP.put("STRING", "VARCHAR");
        ALIAS_NAMES_MAP.put("CHAR", "VARCHAR");
        ALIAS_NAMES_MAP.put("CHARACTER", "VARCHAR");
        ALIAS_NAMES_MAP.put("CHAR VARYING", "VARCHAR");
        ALIAS_NAMES_MAP.put("CHARACTER VARYING", "VARCHAR");
        ALIAS_NAMES_MAP.put("NCHAR", "VARCHAR");
        ALIAS_NAMES_MAP.put("NVARCHAR", "VARCHAR");
        ALIAS_NAMES_MAP.put("NVARCHAR2", "VARCHAR");
        ALIAS_NAMES_MAP.put("NCHAR VARYING", "VARCHAR");
        ALIAS_NAMES_MAP.put("VARBINARY", "BINARY");

        // Timestamp synonyms
        ALIAS_NAMES_MAP.put("DATETIME", "TIMESTAMP_NTZ");
        ALIAS_NAMES_MAP.put("TIMESTAMP", "TIMESTAMP_NTZ");
        ALIAS_NAMES_MAP.put("TIMESTAMPNTZ", "TIMESTAMP_NTZ");
        ALIAS_NAMES_MAP.put("TIMESTAMP WITHOUT TIME ZONE", "TIMESTAMP_NTZ");
        ALIAS_NAMES_MAP.put("TIMESTAMPLTZ", "TIMESTAMP_LTZ");
        ALIAS_NAMES_MAP.put("TIMESTAMP WITH LOCAL TIME ZONE", "TIMESTAMP_LTZ");
        ALIAS_NAMES_MAP.put("TIMESTAMPTZ", "TIMESTAMP_TZ");
        ALIAS_NAMES_MAP.put("TIMESTAMP WITH TIME ZONE", "TIMESTAMP_TZ");
    }

    private final String   codeKey;
    private final JDBCType jdbcType;

    SfTypes(String codeKey, JDBCType jdbcType){
        this.codeKey = codeKey;
        this.jdbcType = jdbcType;
    }

    public static SfTypes valueOfCode(String code) {
        if (StringUtils.isBlank(code)) {
            throw new UnsupportedOperationException("Unsupported Snowflake columnType: " + code);
        }
        String normalized = normalizeTypeName(code);
        String realCode = ALIAS_NAMES_MAP.get(normalized);
        if (StringUtils.isBlank(realCode)) {
            realCode = normalized;
        }
        for (SfTypes type : SfTypes.values()) {
            if (type.codeKey.equalsIgnoreCase(realCode)) {
                return type;
            }
        }
        throw new UnsupportedOperationException("Unsupported Snowflake columnType: " + code);
    }

    private static String normalizeTypeName(String rawCode) {
        String trimmed = rawCode.trim();
        int parenIndex = trimmed.indexOf('(');
        if (parenIndex > 0) {
            trimmed = trimmed.substring(0, parenIndex).trim();
        }
        return trimmed.replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    @Override
    public String getCodeKey() { return this.codeKey; }

    @Override
    public int getCodeNum() { return ordinal(); }

    @Override
    public DsType getDsType() { return DsType.Snowflake; }

    @Override
    public boolean isReadOnly() { return false; }

    @Override
    public boolean hasApproximate() {
        return this == FLOAT;
    }

    @Override
    public boolean isArray() { return this == ARRAY || this == VECTOR; }

    @Override
    public boolean isStruct() { return this == VARIANT || this == OBJECT; }

    @Override
    public boolean isNumber() { return this == NUMBER || this == DECFLOAT || this == FLOAT; }

    @Override
    public boolean isAccurateDecimal() { return this == NUMBER || this == DECFLOAT; }

    @Override
    public boolean isBinary() { return this == BINARY; }

    @Override
    public boolean isString() { return this == VARCHAR; }

    @Override
    public boolean isDataOrTime() { return this == DATE || this == TIME || this == TIMESTAMP_NTZ || this == TIMESTAMP_LTZ || this == TIMESTAMP_TZ; }

    @Override
    public boolean isGeometry() { return this == GEOGRAPHY || this == GEOMETRY; }

    @Override
    public boolean isBoolean() { return this == BOOLEAN; }

    @Override
    public boolean hasFixedChar() {
        return false;
    }

    @Override
    public boolean hasDate() {
        return this == DATE || this == TIMESTAMP_NTZ || this == TIMESTAMP_LTZ || this == TIMESTAMP_TZ;
    }

    @Override
    public boolean hasTime() {
        return this == TIME || this == TIMESTAMP_NTZ || this == TIMESTAMP_LTZ || this == TIMESTAMP_TZ;
    }

    @Override
    public boolean hasZone() {
        return this == TIMESTAMP_LTZ || this == TIMESTAMP_TZ;
    }

    @Override
    public Integer getJdbcType() { return this.jdbcType.getVendorTypeNumber(); }

    @Override
    public JDBCType toJDBCType() {
        return this.jdbcType;
    }
}
