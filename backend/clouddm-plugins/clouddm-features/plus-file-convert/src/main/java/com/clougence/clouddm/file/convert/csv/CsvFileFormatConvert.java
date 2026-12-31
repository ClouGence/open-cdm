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
package com.clougence.clouddm.file.convert.csv;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.clougence.clouddm.file.convert.AbstractResultFileFormatConvert;
import com.clougence.clouddm.file.convert.ResultExportRows;
import com.clougence.clouddm.file.convert.config.ExportColumn;
import com.clougence.clouddm.file.convert.config.ExportOption;
import com.clougence.clouddm.file.convert.i18n.ConvertI18nKeys;
import com.clougence.clouddm.sdk.service.execute.SessionService;
import com.clougence.utils.StringUtils;

public class CsvFileFormatConvert extends AbstractResultFileFormatConvert {

    private static final char[] QUOTE_CHARS = { ',', '"', '\r', '\n', '\0' };

    public CsvFileFormatConvert(SessionService service){
        super(service);
    }

    @Override
    public String name() {
        return "text/csv";
    }

    @Override
    public String extension() {
        return "csv";
    }

    @Override
    public String descriptionI18n() {
        return ConvertI18nKeys.FORMAT_RESULT_SET_TO_CSV_DESC;
    }

    @Override
    public String iconName() {
        return "icon-v2-FileCSV";
    }

    @Override
    protected void writeRows(OutputStream output, ResultExportRows rows, ExportOption option) throws IOException {
        Writer writer = new BufferedWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
        List<ExportColumn> columns = option.getColumns();
        writeRecord(writer, columns, columns.stream().map(ExportColumn::getColumnName).toList());
        while (rows.next()) {
            writeRecord(writer, columns, rows.getValues());
        }
        writer.flush();
    }

    private void writeRecord(Writer writer, List<ExportColumn> columns, List<String> values) throws IOException {
        boolean first = true;
        for (int i = 0; i < columns.size(); i++) {
            if (!columns.get(i).isExport()) {
                continue;
            }

            if (!first) {
                writer.write(',');
            }

            first = false;

            // NULL is an unquoted empty field. Keep empty strings distinguishable.
            String value = values.get(i);
            if (value == null) {
                continue;
            }

            if (value.isEmpty() || StringUtils.containsAny(value, QUOTE_CHARS)) {
                writer.write('"');
                writer.write(value.replace("\"", "\"\""));
                writer.write('"');
            } else {
                writer.write(value);
            }
        }

        writer.write("\r\n");
    }
}
