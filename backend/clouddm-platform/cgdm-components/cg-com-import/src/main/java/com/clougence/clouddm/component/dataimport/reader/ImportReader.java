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
package com.clougence.clouddm.component.dataimport.reader;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import com.clougence.clouddm.component.dataimport.exception.DataImportException;
import com.clougence.clouddm.component.dataimport.exception.ImportErrorCode;
import com.clougence.clouddm.component.dataimport.model.ImportOptionsMO;
import com.clougence.clouddm.component.dataimport.model.ImportReportMO;
import com.clougence.clouddm.component.dataimport.reader.csv.CsvImportReader;
import com.clougence.clouddm.component.dataimport.reader.json.JsonImportReader;
import com.clougence.clouddm.component.dataimport.reader.xlsx.XlsxImportReader;

import lombok.Getter;

public class ImportReader {
    @Getter
    private final int               maxRecord;

    private ImportRowConsumer       consumer;

    private final Set<String>       columns      = new LinkedHashSet<>();

    private final Map<String, Long> sheetRows    = new LinkedHashMap<>();

    private final List<String>      hiddenSheets = new ArrayList<>();

    private long                    rows;

    private long                    hiddenRows;

    public ImportReader(int maxRecord){
        this.maxRecord = maxRecord;
    }

    private void reset(ImportRowConsumer consumer) {
        this.consumer = consumer;
        columns.clear();
        sheetRows.clear();
        hiddenSheets.clear();
        rows = 0;
        hiddenRows = 0;
    }

    public ImportReportMO listSheets(Path path) throws IOException {
        reset(null);
        new XlsxImportReader(this, Map.of()).read(path, true);
        if (sheetRows.isEmpty()) {
            throw new DataImportException(ImportErrorCode.SHEETS, 0, 0);
        }
        return new ImportReportMO(List.of(), 0, Collections.unmodifiableMap(new LinkedHashMap<>(sheetRows)), List.copyOf(hiddenSheets), 0);
    }

    // Consumers must not commit any side effects until the complete file has passed validation.
    public ImportReportMO scan(Path path, ImportOptionsMO options, ImportRowConsumer consumer) throws IOException {
        if (options == null || options.getFormat() == null) {
            throw new DataImportException(ImportErrorCode.OPTIONS, 0, 0);
        }

        boolean unexpectedHeaders = options.getFormat() != ImportFormat.XLSX && !options.getSheetHeaders().isEmpty();
        if (unexpectedHeaders) {
            throw new DataImportException(ImportErrorCode.OPTIONS, 0, 0);
        }

        reset(consumer);
        if (options.getFormat() == ImportFormat.XLSX) {
            new XlsxImportReader(this, options.getSheetHeaders()).read(path, false);
        } else {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(Files.newInputStream(path), StandardCharsets.UTF_8.newDecoder()))) {
                in.mark(1);
                if (in.read() != 0xfeff) {
                    in.reset();
                }

                switch (options.getFormat()) {
                    case CSV -> new CsvImportReader(this).read(in);
                    case JSON -> new JsonImportReader(this).read(in);
                    default -> throw new DataImportException(ImportErrorCode.FORMAT, 0, 0);
                }
            }
        }

        if (rows == 0 || columns.isEmpty()) {
            throw new DataImportException(ImportErrorCode.EMPTY, 0, 0);
        }

        Map<String, Long> counts = Collections.unmodifiableMap(new LinkedHashMap<>(sheetRows));
        return new ImportReportMO(List.copyOf(columns), rows, counts, List.copyOf(hiddenSheets), hiddenRows);
    }

    public void header(List<String> names, long position) throws DataImportException {
        validateColumns(names, position);
        if (!columns.isEmpty() && !List.copyOf(columns).equals(names)) {
            throw new DataImportException(ImportErrorCode.HEADER, position, 0);
        }

        columns.addAll(names);
    }

    private void validateColumns(List<String> names, long position) throws DataImportException {
        Set<String> unique = new LinkedHashSet<>();
        for (String name : names) {
            validateName(name, position, unique.size() + 1);
            if (!unique.add(name)) {
                throw new DataImportException(ImportErrorCode.DUPLICATE_COLUMN, position, unique.size() + 1);
            }
        }

        if (names.isEmpty()) {
            throw new DataImportException(ImportErrorCode.HEADER, position, 0);
        }
    }

    public static void validateName(String name, long position, int column) throws DataImportException {
        if (name == null || name.isBlank()) {
            throw new DataImportException(ImportErrorCode.NAME, position, column);
        }

        if (name.chars().anyMatch(Character::isISOControl)) {
            throw new DataImportException(ImportErrorCode.NAME, position, column);
        }
    }

    public void sheet(String name, boolean hidden) throws DataImportException {
        validateName(name, 0, 0);
        if (sheetRows.putIfAbsent(name, 0L) != null) {
            throw new DataImportException(ImportErrorCode.SHEETS, 0, 0);
        }

        if (hidden) {
            hiddenSheets.add(name);
        }
    }

    public void row(String sheet, long position, boolean hidden, List<String> names, List<Object> values) throws IOException {
        if (names.size() != values.size()) {
            throw new DataImportException(ImportErrorCode.WIDTH, position, values.size());
        }

        if (sheet != null) {
            sheetRows.merge(sheet, 1L, Long::sum);
            if (hidden) {
                hiddenRows++;
            }
        }

        countRow(position);
        if (consumer != null) {
            Map<String, Object> row = new LinkedHashMap<>();
            for (int i = 0; i < names.size(); i++) {
                row.put(names.get(i), values.get(i));
            }

            consumer.accept(rows, position, Collections.unmodifiableMap(row));
        }
    }

    public void json(long position, Map<String, Object> values) throws IOException {
        columns.addAll(values.keySet());
        if (values.isEmpty()) {
            throw new DataImportException(ImportErrorCode.WIDTH, position, 0);
        }

        countRow(position);
        if (consumer != null) {
            consumer.accept(rows, position, Collections.unmodifiableMap(values));
        }
    }

    private void countRow(long position) throws DataImportException {
        rows++;

        if (Thread.currentThread().isInterrupted()) {
            throw new DataImportException(ImportErrorCode.STOPPED, position, 0);
        }
    }
}
