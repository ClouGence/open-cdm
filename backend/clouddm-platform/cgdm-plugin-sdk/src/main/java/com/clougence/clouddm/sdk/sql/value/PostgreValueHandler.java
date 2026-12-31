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
package com.clougence.clouddm.sdk.sql.value;

import java.io.IOException;
import java.util.UUID;

import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;

public class PostgreValueHandler extends ValueHandler {

    private static final JsonFactory ARRAYS = new JsonFactory();

    public PostgreValueHandler(DataSourceType dsType){
        super(dsType);
    }

    @Override
    public Object convertImportValue(String type, Object value) {
        if (type.endsWith("[]")) {
            return postgresArray(value);
        }

        String text = value.toString();
        switch (type) {
            case "FLOAT", "DOUBLE", "REAL", "DOUBLE PRECISION", "FLOAT4", "FLOAT8", "NUMERIC", "DECIMAL", "DEC":
                boolean special = "NaN".equals(text) || "Infinity".equals(text) || "-Infinity".equals(text);
                return special ? text : null;
            case "BIT", "BIT VARYING", "VARBIT":
                if (!text.matches("[01]*")) {
                    throw new IllegalArgumentException();
                }
                return text;
            case "INTERVAL", "CIDR", "INET", "MACADDR", "MACADDR8", "TSVECTOR", "TSQUERY", "XML", "INT4RANGE", "INT8RANGE", "NUMRANGE", "TSRANGE", "TSTZRANGE", "DATERANGE",
                    "PG_LSN", "TXID_SNAPSHOT", "NAME":
                if (value instanceof byte[]) {
                    throw new IllegalArgumentException();
                }
                return text;
            case "UUID", "UNIQUEIDENTIFIER":
                UUID uuid = UUID.fromString(text);
                if (!uuid.toString().equalsIgnoreCase(text)) {
                    throw new IllegalArgumentException();
                }
                return uuid;
        }
        return null;
    }

    @Override
    public String fmtLiteral(Object value) {
        if (value instanceof Boolean flag) {
            return flag ? "TRUE" : "FALSE";
        }

        if (value instanceof String text && text.contains("\\")) {
            return "E" + quote(text.replace("\\", "\\\\"));
        }
        return super.fmtLiteral(value);
    }

    @Override
    protected String fmtBinary(String hex) {
        return "decode('" + hex + "','hex')";
    }

    private String postgresArray(Object value) {
        if (!(value instanceof String text)) {
            throw new IllegalArgumentException();
        }

        boolean bracket = text.startsWith("[") && text.length() > 1;
        boolean hasBounds = bracket && (text.charAt(1) == '-' || Character.isDigit(text.charAt(1)));
        if (text.startsWith("{") || hasBounds) {
            if (!text.endsWith("}")) {
                throw new IllegalArgumentException();
            }
            return text;
        }

        // Older exports stored each element as a grid cell. Never restore truncated cells.
        StringBuilder array = new StringBuilder("{");
        try (JsonParser parser = ARRAYS.createParser(text)) {
            if (parser.nextToken() != JsonToken.START_ARRAY) {
                throw new IllegalArgumentException();
            }

            while (parser.nextToken() == JsonToken.START_OBJECT) {
                if (!"m".equals(parser.nextFieldName()) || !"V".equals(parser.nextTextValue()) || !"v".equals(parser.nextFieldName())) {
                    throw new IllegalArgumentException();
                }

                if (array.length() > 1) {
                    array.append(',');
                }

                JsonToken token = parser.nextToken();
                if (token == JsonToken.VALUE_NULL) {
                    array.append("NULL");
                } else if (token == JsonToken.VALUE_STRING) {
                    String escaped = parser.getText().replace("\\", "\\\\").replace("\"", "\\\"");
                    array.append('"').append(escaped).append('"');
                } else {
                    throw new IllegalArgumentException();
                }

                if (!"t".equals(parser.nextFieldName()) || !"F".equals(parser.nextTextValue()) || parser.nextToken() != JsonToken.END_OBJECT) {
                    throw new IllegalArgumentException();
                }
            }

            if (parser.currentToken() != JsonToken.END_ARRAY || parser.nextToken() != null) {
                throw new IllegalArgumentException();
            }
        } catch (IOException invalid) {
            throw new IllegalArgumentException(invalid);
        }
        return array.append('}').toString();
    }
}
