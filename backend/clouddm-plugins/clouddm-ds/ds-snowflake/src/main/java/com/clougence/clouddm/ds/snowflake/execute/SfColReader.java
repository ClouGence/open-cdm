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

import com.clougence.clouddm.base.metadata.ds.ColMetaData;
import com.clougence.clouddm.ds.snowflake.execute.fetcher.SfTimeValueFetcher;
import com.clougence.clouddm.ds.snowflake.execute.fetcher.SfTimestampWithZoneValueFetcher;
import com.clougence.clouddm.dsfamily.execute.AbstractColReader;
import com.clougence.clouddm.sdk.execute.session.result.fetcher.ValueFetcher;
import com.clougence.utils.StringUtils;

/**
 * Column value reader for Snowflake JDBC results (both Arrow and JSON transport formats).
 * Keeps 38-digit NUMBER / DECFLOAT exact as strings, reads BINARY via {@code getBytes} (Snowflake JDBC
 * does not support {@code getBinaryStream}), preserves TIME(9) and TIMESTAMP_TZ/LTZ(9) nanoseconds, and
 * reads semi-structured / geospatial / VECTOR types as strings.
 */
public class SfColReader extends AbstractColReader {

    private static final ValueFetcher SF_TIME_VALUE_FETCHER                = new SfTimeValueFetcher();
    private static final ValueFetcher SF_TIMESTAMP_WITH_ZONE_VALUE_FETCHER = new SfTimestampWithZoneValueFetcher();

    @Override
    public ValueFetcher readColumn(String col, ColMetaData colMetaData) {
        String colType = normalizeType(colMetaData.getColumnType());
        if (!colType.isEmpty()) {
            ValueFetcher byType = resolveByTypeName(colType);
            if (byType != null) {
                return byType;
            }
        }
        return resolveByJdbcType(colMetaData.getJdbcType());
    }

    private static ValueFetcher resolveByTypeName(String colType) {
        return switch (colType) {
            case "boolean" -> BOOLEAN_VALUE_FETCHER;
            case "number", "decimal", "dec", "numeric", "fixed", "int", "integer", "bigint", "smallint", "tinyint", "byteint", "decfloat" -> STRING_VALUE_FETCHER;
            case "float", "float4", "float8", "double", "double precision", "real" -> DOUBLE_VALUE_FETCHER;
            case "varchar", "char", "character", "char varying", "character varying", "string", "text", "nchar", "nvarchar", "nvarchar2", "nchar varying" -> STRING_VALUE_FETCHER;
            case "binary", "varbinary" -> BYTES_VALUE_FETCHER;
            case "date" -> DATE_VALUE_FETCHER;
            case "time" -> SF_TIME_VALUE_FETCHER;
            case "timestamp", "timestamp_ntz", "timestampntz", "timestamp without time zone", "datetime" -> DATETIME_VALUE_FETCHER;
            case "timestamp_ltz", "timestampltz", "timestamp with local time zone", "timestamp_tz", "timestamptz", "timestamp with time zone" ->
                SF_TIMESTAMP_WITH_ZONE_VALUE_FETCHER;
            case "variant", "object", "array", "geography", "geometry", "vector" -> STRING_VALUE_FETCHER;
            default -> null;
        };
    }

    private static ValueFetcher resolveByJdbcType(JDBCType jdbcType) {
        if (jdbcType == null) {
            return STRING_VALUE_FETCHER;
        }
        return switch (jdbcType) {
            case BOOLEAN, BIT -> BOOLEAN_VALUE_FETCHER;
            case FLOAT, DOUBLE, REAL -> DOUBLE_VALUE_FETCHER;
            case BINARY, VARBINARY, LONGVARBINARY, BLOB -> BYTES_VALUE_FETCHER;
            case DATE -> DATE_VALUE_FETCHER;
            case TIME, TIME_WITH_TIMEZONE -> SF_TIME_VALUE_FETCHER;
            case TIMESTAMP -> DATETIME_VALUE_FETCHER;
            case TIMESTAMP_WITH_TIMEZONE -> SF_TIMESTAMP_WITH_ZONE_VALUE_FETCHER;
            default -> STRING_VALUE_FETCHER;
        };
    }

    private static String normalizeType(String rawType) {
        if (StringUtils.isBlank(rawType)) {
            return "";
        }
        String trimmed = rawType.trim();
        int parenIndex = trimmed.indexOf('(');
        if (parenIndex > 0) {
            trimmed = trimmed.substring(0, parenIndex).trim();
        }
        return trimmed.replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
