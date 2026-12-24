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
package com.clougence.clouddm.file.convert.json;

import java.io.IOException;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.clougence.clouddm.file.convert.AbstractResultFileFormatConvert;
import com.clougence.clouddm.file.convert.ResultExportRows;
import com.clougence.clouddm.file.convert.config.ExportColumn;
import com.clougence.clouddm.file.convert.config.ExportOption;
import com.clougence.clouddm.file.convert.i18n.ConvertI18nKeys;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultType;
import com.clougence.clouddm.sdk.service.execute.SessionService;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.StreamWriteFeature;

public class JsonFileFormatConvert extends AbstractResultFileFormatConvert {

    private static final JsonFactory JSON = JsonFactory.builder().disable(StreamWriteFeature.AUTO_CLOSE_TARGET).build();

    public JsonFileFormatConvert(SessionService service){
        super(service);
    }

    @Override
    public String name() {
        return "application/json";
    }

    @Override
    public String extension() {
        return "json";
    }

    @Override
    public String descriptionI18n() {
        return ConvertI18nKeys.FORMAT_RESULT_SET_TO_JSON_DESC;
    }

    @Override
    public String iconName() {
        return "icon-v2-FileJson";
    }

    @Override
    protected void writeRows(OutputStream output, ResultExportRows rows, ExportOption option) throws IOException {
        String[] keys = columnKeys(option.getColumns());
        try (JsonGenerator json = JSON.createGenerator(output)) {
            json.writeStartArray();
            while (rows.next()) {
                json.writeStartObject();
                for (int i = 0; i < keys.length; i++) {
                    if (keys[i] != null) {
                        json.writeFieldName(keys[i]);
                        writeValue(json, rows.getTypes()[i], rows.getValues().get(i));
                    }
                }

                json.writeEndObject();
            }

            json.writeEndArray();
        }
    }

    private String[] columnKeys(List<ExportColumn> columns) {
        // Reserve explicit names before resolving duplicates, including names such as id_2.
        Map<String, Integer> suffixes = new HashMap<>();
        for (ExportColumn column : columns) {
            if (column.isExport()) {
                suffixes.put(column.getColumnName(), 1);
            }
        }

        String[] keys = new String[columns.size()];
        for (int i = 0; i < columns.size(); i++) {
            ExportColumn column = columns.get(i);
            if (!column.isExport()) {
                continue;
            }

            String name = column.getColumnName();
            int suffix = suffixes.get(name);
            String key = name;
            if (suffix > 1) {
                do {
                    key = name + "_" + suffix++;
                } while (suffixes.putIfAbsent(key, 1) != null);
            } else {
                suffix++;
            }

            suffixes.put(name, suffix);
            keys[i] = key;
        }

        return keys;
    }

    private void writeValue(JsonGenerator json, byte type, String value) throws IOException {
        if (value == null) {
            json.writeNull();
            return;
        }

        switch (type) {
            case ResultType.Boolean -> json.writeBoolean(Boolean.parseBoolean(value));
            case ResultType.Byte, ResultType.Short, ResultType.Integer, ResultType.Long, ResultType.BigInteger, ResultType.BigDecimal -> json.writeNumber(value);
            case ResultType.Float, ResultType.Double -> {
                if (Double.isFinite(Double.parseDouble(value))) {
                    json.writeNumber(value);
                } else {
                    json.writeString(value);
                }
            }
            case ResultType.JsonDoc -> {
                // Validate exactly one JSON value and retain the original precision of nested numbers.
                try (JsonParser parser = JSON.createParser(value)) {
                    if (parser.nextToken() == null || parser.skipChildren().nextToken() != null) {
                        throw new IOException("Expected a single JSON document");
                    }
                }

                json.writeRawValue(value);
            }
            default -> json.writeString(value);
        }
    }
}
