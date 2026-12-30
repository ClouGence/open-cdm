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
package com.clougence.clouddm.component.dataimport.reader.json;

import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.util.LinkedHashMap;
import java.util.Map;

import com.clougence.clouddm.component.dataimport.exception.DataImportException;
import com.clougence.clouddm.component.dataimport.exception.ImportErrorCode;
import com.clougence.clouddm.component.dataimport.reader.ImportReader;
import com.fasterxml.jackson.core.*;

public class JsonImportReader {
    private final JsonFactory  factory;

    private final ImportReader result;

    private long               record;

    private long               start;

    public JsonImportReader(ImportReader result){
        this.result = result;
        int limit = result.getMaxRecord();
        StreamReadConstraints limits = StreamReadConstraints.builder().maxNestingDepth(32).maxNameLength(limit).maxNumberLength(limit).maxStringLength(limit).build();
        this.factory = JsonFactory.builder().streamReadConstraints(limits).enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
    }

    public void read(Reader input) throws IOException {
        try (JsonParser parser = factory.createParser(input)) {
            if (parser.nextToken() != JsonToken.START_ARRAY) {
                throw invalid(parser);
            }

            while (parser.nextToken() != JsonToken.END_ARRAY) {
                readObject(parser);
            }

            if (parser.nextToken() != null) {
                throw invalid(parser);
            }
        } catch (JsonProcessingException e) {
            throw new DataImportException(ImportErrorCode.JSON, Math.max(1, record), e.getLocation() == null ? 0 : e.getLocation().getColumnNr());
        }
    }

    private Object value(JsonParser parser) throws IOException {
        return switch (parser.nextToken()) {
            case VALUE_NULL -> null;
            case VALUE_STRING -> parser.getText();
            case VALUE_TRUE, VALUE_FALSE -> parser.getBooleanValue();
            case VALUE_NUMBER_INT, VALUE_NUMBER_FLOAT -> parser.getDecimalValue();
            case START_ARRAY, START_OBJECT -> nested(parser);
            default -> throw invalid(parser);
        };
    }

    private NestedJson nested(JsonParser parser) throws IOException {
        StringWriter text = new StringWriter();
        try (JsonGenerator writer = factory.createGenerator(text)) {
            int depth = 0;
            do {
                JsonToken token = parser.currentToken();
                if (token.isStructStart()) {
                    depth++;
                } else if (token.isStructEnd()) {
                    depth--;
                }

                if (token.isNumeric()) {
                    writer.writeNumber(parser.getText());
                } else {
                    writer.copyCurrentEvent(parser);
                }

                checkLength(parser);
            } while (depth > 0 && parser.nextToken() != null);

            if (depth != 0) {
                throw invalid(parser);
            }
        }
        return new NestedJson(text.toString());
    }

    private void checkLength(JsonParser parser) throws DataImportException {
        if (parser.currentLocation().getCharOffset() - start > result.getMaxRecord()) {
            throw invalid(parser);
        }
    }

    private DataImportException invalid(JsonParser parser) {
        return new DataImportException(ImportErrorCode.JSON, record, parser.currentLocation().getColumnNr());
    }

    private void readObject(JsonParser parser) throws IOException {
        record++;
        start = parser.currentTokenLocation().getCharOffset();
        if (parser.currentToken() != JsonToken.START_OBJECT) {
            throw invalid(parser);
        }

        Map<String, Object> values = new LinkedHashMap<>();
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            String key = parser.currentName();
            ImportReader.validateName(key, record, values.size() + 1);
            values.put(key, value(parser));
            checkLength(parser);
        }

        if (parser.currentToken() != JsonToken.END_OBJECT) {
            throw invalid(parser);
        }

        result.json(record, values);
    }
}
