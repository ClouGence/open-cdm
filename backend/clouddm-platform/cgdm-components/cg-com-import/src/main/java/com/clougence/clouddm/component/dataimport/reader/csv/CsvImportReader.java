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
package com.clougence.clouddm.component.dataimport.reader.csv;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

import com.clougence.clouddm.component.dataimport.exception.DataImportException;
import com.clougence.clouddm.component.dataimport.exception.ImportErrorCode;
import com.clougence.clouddm.component.dataimport.reader.ImportReader;

public class CsvImportReader {
    private final ImportReader  result;

    private final List<String>  names  = new ArrayList<>();

    private final List<Object>  values = new ArrayList<>();

    private final StringBuilder field  = new StringBuilder();

    private long                record = 1;

    private boolean             quoted;

    private boolean             closed;

    public CsvImportReader(ImportReader result){
        this.result = result;
    }

    public void read(Reader in) throws IOException {
        int length = 0;
        int c = in.read();
        while (c != -1) {
            if (++length > result.getMaxRecord() || (c == 0 && !quoted)) {
                throw invalid();
            }

            if (quoted && !closed) {
                readQuoted(c);
            } else if (c == '\r' || c == '\n') {
                finishField();
                finishRecord();
                length = 0;
                c = afterLineBreak(in, c);
                continue;
            } else if (c == ',') {
                finishField();
            } else if (c == '"' && closed) {
                closed = false;
                field.append('"');
            } else if (c == '"' && field.isEmpty()) {
                quoted = true;
            } else if (c == '"' || closed) {
                throw invalid();
            } else {
                field.append((char) c);
            }

            c = in.read();
        }

        if (length != 0) {
            finishField();
            finishRecord();
        }
    }

    private int afterLineBreak(Reader in, int separator) throws IOException {
        int next = in.read();
        boolean crlf = separator == '\r' && next == '\n';
        return crlf ? in.read() : next;
    }

    private void finishField() throws DataImportException {
        if (quoted && !closed) {
            throw invalid();
        }

        boolean nullField = !quoted && field.isEmpty();
        values.add(nullField ? null : field.toString());
        quoted = false;
        closed = false;
        field.setLength(0);
    }

    private void finishRecord() throws IOException {
        if (record == 1) {
            for (Object value : values) {
                names.add((String) value);
            }

            result.header(names, record);
        } else {
            result.row(null, record, false, names, values);
        }

        values.clear();
        record++;
    }

    private DataImportException invalid() {
        return new DataImportException(ImportErrorCode.CSV, record, values.size() + 1);
    }

    private void readQuoted(int c) {
        closed = c == '"';
        if (!closed) {
            field.append((char) c);
        }
    }
}
