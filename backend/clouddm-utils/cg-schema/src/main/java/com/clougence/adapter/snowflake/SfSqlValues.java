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

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.StringJoiner;

/** SQL literals shared by the Snowflake data editor and SQL export. */
public final class SfSqlValues {

    private SfSqlValues(){
    }

    /**
     * Snowflake INSERT ... VALUES restricts complex function calls such as PARSE_JSON or TO_GEOGRAPHY;
     * statements containing these types must use INSERT INTO ... SELECT ... syntax.
     */
    public static boolean requiresSelectInsert(SfTypes type) {
        if (type == null) {
            return false;
        }
        return type == SfTypes.VARIANT || type == SfTypes.OBJECT || type == SfTypes.ARRAY || type == SfTypes.GEOGRAPHY || type == SfTypes.GEOMETRY || type == SfTypes.VECTOR;
    }

    public static String literal(SfTypes type, String value) {
        if (value == null) {
            return "NULL";
        }
        if (type == null) {
            throw new IllegalArgumentException("Snowflake column type is required");
        }
        switch (type) {
            case NUMBER:
            case DECFLOAT:
                return new BigDecimal(value.trim()).toPlainString();
            case FLOAT:
                return formatFloat(value.trim());
            case BOOLEAN:
                return formatBoolean(value.trim());
            case VARCHAR:
                return quoteString(value);
            case BINARY:
                return formatBinary(value.trim());
            case DATE:
                return "TO_DATE('" + LocalDate.parse(value.trim()) + "', 'YYYY-MM-DD')";
            case TIME:
                LocalTime.parse(value.trim());
                return "TO_TIME(" + quoteString(value.trim()) + ")";
            case TIMESTAMP_NTZ:
                validateTimestampNoZone(value.trim());
                return "TO_TIMESTAMP_NTZ(" + quoteString(value.trim()) + ")";
            case TIMESTAMP_LTZ:
                validateTimestampWithOptionalZone(value.trim());
                return "TO_TIMESTAMP_LTZ(" + quoteString(value.trim()) + ")";
            case TIMESTAMP_TZ:
                validateTimestampWithOptionalZone(value.trim());
                return "TO_TIMESTAMP_TZ(" + quoteString(value.trim()) + ")";
            case VARIANT:
                return "PARSE_JSON(" + quoteString(value) + ")";
            case OBJECT:
                return "PARSE_JSON(" + quoteString(value) + ")::OBJECT";
            case ARRAY:
                return "PARSE_JSON(" + quoteString(value) + ")::ARRAY";
            case GEOGRAPHY:
                return "TO_GEOGRAPHY(" + quoteString(value) + ")";
            case GEOMETRY:
                return "TO_GEOMETRY(" + quoteString(value) + ")";
            default:
                throw new IllegalArgumentException("Unsupported Snowflake literal type: " + type);
        }
    }

    /**
     * Formats a Snowflake VECTOR(FLOAT|INT, dim) literal such as {@code [1.5, 2.5]::VECTOR(FLOAT, 2)}.
     */
    public static String vectorLiteral(String value, String elementType, Integer dimension) {
        if (value == null) {
            return "NULL";
        }
        if (elementType == null || dimension == null || dimension <= 0) {
            throw new IllegalArgumentException("Snowflake VECTOR requires element type and positive dimension");
        }
        String elemUpper = elementType.trim().toUpperCase(Locale.ROOT);
        if (!"FLOAT".equals(elemUpper) && !"INT".equals(elemUpper)) {
            throw new IllegalArgumentException("Unsupported Snowflake VECTOR element type: " + elementType);
        }

        String trimmed = value.trim();
        if (!trimmed.startsWith("[") || !trimmed.endsWith("]")) {
            throw new IllegalArgumentException("Snowflake VECTOR value must be a bracketed array");
        }
        String inner = trimmed.substring(1, trimmed.length() - 1).trim();
        if (inner.isEmpty()) {
            throw new IllegalArgumentException("Snowflake VECTOR value cannot be empty");
        }

        String[] parts = inner.split(",");
        if (parts.length != dimension) {
            throw new IllegalArgumentException("Snowflake VECTOR dimension mismatch: expected " + dimension + ", got " + parts.length);
        }

        StringJoiner joiner = new StringJoiner(", ", "[", "]");
        for (String part : parts) {
            String token = part.trim();
            if ("INT".equals(elemUpper)) {
                joiner.add(new BigInteger(token).toString());
            } else {
                joiner.add(new BigDecimal(token).toString());
            }
        }
        return joiner + "::VECTOR(" + elemUpper + ", " + dimension + ")";
    }

    /**
     * Escapes backslashes, single quotes, and line breaks for Snowflake string literals.
     * Snowflake interprets backslash as an escape character inside single-quoted strings by default.
     */
    public static String quoteString(String value) {
        return "'" + value.replace("\\", "\\\\").replace("'", "''").replace("\r", "\\r").replace("\n", "\\n") + "'";
    }

    private static String formatFloat(String value) {
        if ("NaN".equalsIgnoreCase(value)) {
            return "'NaN'::FLOAT";
        }
        if ("Infinity".equalsIgnoreCase(value) || "inf".equalsIgnoreCase(value) || "+Infinity".equalsIgnoreCase(value) || "+inf".equalsIgnoreCase(value)) {
            return "'inf'::FLOAT";
        }
        if ("-Infinity".equalsIgnoreCase(value) || "-inf".equalsIgnoreCase(value)) {
            return "'-inf'::FLOAT";
        }
        return new BigDecimal(value).toString();
    }

    private static String formatBoolean(String value) {
        if ("true".equalsIgnoreCase(value) || "1".equals(value)) {
            return "TRUE";
        }
        if ("false".equalsIgnoreCase(value) || "0".equals(value)) {
            return "FALSE";
        }
        throw new IllegalArgumentException("Invalid Snowflake boolean value: " + value);
    }

    private static String formatBinary(String value) {
        String hex = value.replaceFirst("^0[xX]", "");
        if (hex.length() % 2 != 0 || !hex.matches("[0-9a-fA-F]*")) {
            throw new IllegalArgumentException("Snowflake binary values require hexadecimal byte pairs");
        }
        return "TO_BINARY('" + hex + "', 'HEX')";
    }

    private static void validateTimestampNoZone(String value) {
        LocalDateTime.parse(value.replace(' ', 'T'));
    }

    private static void validateTimestampWithOptionalZone(String value) {
        // Normalize first date/time separator space to 'T' and remove any space preceding timezone offset or 'Z'.
        String isoCandidate = value.replaceFirst("\\s+", "T").replaceFirst("\\s+([+-]\\d{2}(:?\\d{2})?|[Zz])$", "$1");
        // Support Snowflake numeric offsets without colon such as +0800 or -0700.
        if (isoCandidate.matches(".*[+-]\\d{4}$")) {
            int offsetStart = isoCandidate.length() - 5;
            isoCandidate = isoCandidate.substring(0, offsetStart + 3) + ":" + isoCandidate.substring(offsetStart + 3);
        } else if (isoCandidate.matches(".*T.*[+-]\\d{2}$")) {
            isoCandidate = isoCandidate + ":00";
        }
        try {
            OffsetDateTime.parse(isoCandidate);
        } catch (DateTimeParseException ignored) {
            LocalDateTime.parse(isoCandidate);
        }
    }
}
