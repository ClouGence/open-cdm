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
package com.clougence.clouddm.component.dataimport.convert;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.*;
import java.util.*;

import com.clougence.clouddm.component.dataimport.exception.DataImportException;
import com.clougence.clouddm.component.dataimport.exception.ImportErrorCode;
import com.clougence.clouddm.component.dataimport.metadata.ImportTarget;
import com.clougence.clouddm.component.dataimport.model.ImportColumnMO;
import com.clougence.clouddm.component.dataimport.model.ImportOptionsMO;
import com.clougence.clouddm.component.dataimport.model.ImportReportMO;
import com.clougence.clouddm.component.dataimport.reader.ImportReader;
import com.clougence.clouddm.component.dataimport.reader.ImportRowConsumer;
import com.clougence.clouddm.component.dataimport.reader.json.NestedJson;
import com.clougence.clouddm.sdk.sql.value.ValueHandler;

public class ImportValues {
    private Map<String, ImportColumnMO> targets;

    private DataImportException         failure;

    private ImportValues(){
    }

    public static ImportReportMO convert(ImportReader reader, Path path, ImportOptionsMO options, ImportTarget target, ValueHandler handler,
                                         ImportRowConsumer sink) throws IOException {
        ImportValues validator = new ImportValues();
        Map<String, String> mapping = target.getMapping();
        ImportReportMO report = reader.scan(path, options, (row, position, values) -> {
            if (row == 1) {
                // A mapped key missing from the first JSON object must still fail on that row.
                Set<String> sources = new LinkedHashSet<>(values.keySet());
                sources.retainAll(mapping.keySet());
                sources.addAll(mapping.keySet());
                validator.targets = target.bind(sources);
            }

            if (validator.failure != null) {
                return;
            }

            try {
                Map<String, Object> converted = convertRow(validator.targets, values, handler, position);
                sink.accept(row, position, converted);
            } catch (DataImportException failure) {
                // Finish checking file structure before reporting the first invalid value.
                validator.failure = failure;
            }
        });

        if (!mapping.keySet().equals(new HashSet<>(report.getColumns()))) {
            throw new DataImportException(ImportErrorCode.MAPPING, 0, 0);
        }

        if (validator.failure != null) {
            throw validator.failure;
        }
        return report;
    }

    private static Map<String, Object> convertRow(Map<String, ImportColumnMO> targets, Map<String, Object> values, ValueHandler handler, long position) throws DataImportException {
        Map<String, Object> converted = new LinkedHashMap<>();
        int index = 0;
        for (Map.Entry<String, ImportColumnMO> entry : targets.entrySet()) {
            index++;
            String source = entry.getKey();
            ImportColumnMO column = entry.getValue();
            if (!values.containsKey(source)) {
                throw new DataImportException(ImportErrorCode.MISSING_KEY, position, index);
            }

            try {
                Object value = convertValue(values.get(source), column, handler);
                converted.put(column.getName(), value);
            } catch (IllegalArgumentException | DateTimeException invalid) {
                throw new DataImportException(ImportErrorCode.TYPE, position, index);
            }
        }
        return converted;
    }

    private static Object convertValue(Object value, ImportColumnMO column, ValueHandler handler) {
        if (value == null) {
            return null;
        }

        if (value instanceof NestedJson json) {
            return json.text();
        }

        String type = column.getType().toUpperCase(Locale.ROOT);
        if (value instanceof LocalDate date && isTimestamp(type)) {
            return date.atStartOfDay();
        }

        if (value instanceof LocalDateTime timestamp && "DATE".equals(type) && timestamp.toLocalTime().equals(LocalTime.MIDNIGHT)) {
            return timestamp.toLocalDate();
        }

        Object nativeValue = handler.convertImportValue(type, value);
        return nativeValue != null ? nativeValue : scalar(value, value.toString(), type);
    }

    private static boolean isTimestamp(String type) {
        return switch (type) {
            case "SMALLDATETIME", "TIMESTAMP", "TIMESTAMP WITHOUT TIME ZONE", "DATETIME", "DATETIME2", "DATETIMEV2" -> true;
            default -> false;
        };
    }

    private static boolean bit(String text) {
        if ("1".equals(text) || "true".equalsIgnoreCase(text)) {
            return true;
        }

        if ("0".equals(text) || "false".equalsIgnoreCase(text)) {
            return false;
        }

        throw new IllegalArgumentException();
    }

    private static byte[] binary(Object value, String text) {
        if (value instanceof byte[] bytes) {
            return bytes;
        }

        // Result-cache binary values are raw hex in CSV and JSON, prefixed in Excel.
        boolean prefixed = text.startsWith("0x") || text.startsWith("0X");
        if (!(value instanceof String)) {
            throw new IllegalArgumentException();
        }
        return HexFormat.of().parseHex(prefixed ? text.substring(2) : text);
    }

    private static Object scalar(Object value, String text, String type) {
        switch (type) {
            case "TINYINT", "INT1", "SMALLINT", "INT2", "MEDIUMINT", "INT", "INTEGER", "INT4", "BIGINT", "INT8", "SMALLSERIAL", "SERIAL", "BIGSERIAL", "LARGEINT":
            case "NUMBER", "NUMBER BIGINT", "NUMBER DECIMAL", "MONEY", "SMALLMONEY", "DECIMAL", "DECIMALV3", "NUMERIC", "DEC":
            case "BINARY FLOAT", "BINARY DOUBLE", "FLOAT", "DOUBLE", "REAL", "DOUBLE PRECISION", "FLOAT4", "FLOAT8", "YEAR", "OID":
                return value instanceof BigDecimal ? value : new BigDecimal(text);
            case "DATE", "DATEV2":
                return LocalDate.parse(text);
            case "TIME WITH TIME ZONE", "TIMETZ":
                return OffsetTime.parse(text);
            case "TIMESTAMP WITH TIME ZONE", "TIMESTAMPTZ", "DATETIMEOFFSET":
                return OffsetDateTime.parse(text.replace(" +", "+").replace(" -", "-").replace(' ', 'T'));
            case "TIME", "TIME WITHOUT TIME ZONE":
                return LocalTime.parse(text);
            case "SMALLDATETIME", "TIMESTAMP", "TIMESTAMP WITHOUT TIME ZONE", "DATETIME", "DATETIME2", "DATETIMEV2":
                return LocalDateTime.parse(text.replace(' ', 'T'));
            case "UUID", "UNIQUEIDENTIFIER":
                UUID uuid = UUID.fromString(text);
                if (!uuid.toString().equalsIgnoreCase(text)) {
                    throw new IllegalArgumentException();
                }
                return uuid.toString();
            case "BOOL", "BOOLEAN", "BIT":
                return bit(text);
            case "TINYBLOB", "IMAGE", "LONG RAW", "BINARY", "VARBINARY", "BLOB", "BYTEA", "RAW", "LONGBLOB", "MEDIUMBLOB":
                return binary(value, text);
            default:
                return text;
        }
    }
}
