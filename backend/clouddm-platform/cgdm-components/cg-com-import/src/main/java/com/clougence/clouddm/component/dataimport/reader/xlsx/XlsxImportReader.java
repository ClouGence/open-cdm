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
package com.clougence.clouddm.component.dataimport.reader.xlsx;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import org.dhatim.fastexcel.reader.*;

import com.clougence.clouddm.component.dataimport.exception.DataImportException;
import com.clougence.clouddm.component.dataimport.exception.ImportErrorCode;
import com.clougence.clouddm.component.dataimport.reader.ImportReader;

public class XlsxImportReader {
    private static final Pattern       ESCAPE = Pattern.compile("_x([0-9a-fA-F]{4})_");

    private final ImportReader         result;

    private final Map<String, Integer> selected;

    public XlsxImportReader(ImportReader result, Map<String, Integer> selected){
        this.result = result;
        this.selected = selected;
    }

    public void read(Path file, boolean listOnly) throws IOException {
        Set<String> missing = new HashSet<>(selected.keySet());
        ReadingOptions options = new ReadingOptions(!listOnly && hasStyles(file), false);
        try (ReadableWorkbook book = new ReadableWorkbook(file.toFile(), options)) {
            Iterator<Sheet> sheets = book.getSheets().iterator();
            while (sheets.hasNext()) {
                Sheet sheet = sheets.next();
                String name = sheet.getName();
                boolean hidden = sheet.getVisibility() != SheetVisibility.VISIBLE;
                result.sheet(name, hidden);
                boolean include = selected.isEmpty() ? !hidden : missing.remove(name);
                if (!listOnly && include) {
                    readSheet(sheet, selected.getOrDefault(name, 1));
                }
            }
        } catch (ExcelReaderException e) {
            throw new DataImportException(ImportErrorCode.XLSX, 0, 0);
        }

        if (!missing.isEmpty()) {
            throw new DataImportException(ImportErrorCode.SHEETS, 0, 0);
        }
    }

    // FastExcel requires a styles part when format reading is enabled. Plain workbooks can omit it.
    private boolean hasStyles(Path file) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            return zip.stream().anyMatch(entry -> entry.getName().toLowerCase(Locale.ROOT).endsWith("/styles.xml"));
        }
    }

    private void readSheet(Sheet sheet, int header) throws IOException {
        if (header < 1 || header > 1048576) {
            throw new DataImportException(ImportErrorCode.HEADER, header, 0);
        }

        List<String> names = List.of();
        int previous = 0;
        try (Stream<Row> stream = sheet.openStream()) {
            Iterator<Row> rows = stream.iterator();
            Row row;
            while ((row = nextRow(rows, previous)) != null) {
                int number = row.getRowNum();
                if (number <= previous || number > 1048576) {
                    throw new DataImportException(ImportErrorCode.XLSX, number, 0);
                }

                previous = number;
                List<Object> values = values(row, names.size());
                if (number == header) {
                    names = headerNames(values, number);
                    result.header(names, number);
                } else if (number > header && !values.isEmpty()) {
                    result.row(sheet.getName(), number, row.isHidden(), names, values);
                }
            }
        }

        if (names.isEmpty() || !sheet.getMergedCells().isEmpty()) {
            throw new DataImportException(ImportErrorCode.XLSX, header, 0);
        }
    }

    private Row nextRow(Iterator<Row> rows, int previous) throws DataImportException {
        try {
            return rows.hasNext() ? rows.next() : null;
        } catch (RuntimeException e) {
            // Reader exceptions can contain raw values. Keep consumer failures outside this catch.
            throw new DataImportException(ImportErrorCode.XLSX, previous + 1, 0);
        }
    }

    private List<String> headerNames(List<Object> values, int row) throws DataImportException {
        List<String> names = new ArrayList<>(values.size());
        for (Object value : values) {
            if (!(value instanceof String name)) {
                throw new DataImportException(ImportErrorCode.HEADER, row, names.size() + 1);
            }

            names.add(name);
        }
        return names;
    }

    private List<Object> values(Row row, int width) throws DataImportException {
        int number = row.getRowNum();
        List<Object> values = new ArrayList<>(Math.max(row.getCellCount(), width));
        int cells = 0;
        int size = 0;
        for (Cell cell : row) {
            if (cell == null) {
                values.add(null);
                continue;
            }

            cells++;
            int column = cell.getColumnIndex() + 1;
            Object value = cellValue(cell, number, column);
            size += value == null ? 0 : value.toString().length();
            if (size > result.getMaxRecord()) {
                throw new DataImportException(ImportErrorCode.XLSX, number, column);
            }

            values.add(value);
        }

        // Duplicate coordinates overwrite earlier cells in FastExcel's row buffer.
        if (cells != row.getPhysicalCellCount()) {
            throw new DataImportException(ImportErrorCode.XLSX, number, 0);
        }

        if (width > 0 && Collections.frequency(values, null) == values.size()) {
            return List.of();
        }

        while (values.size() < width) {
            values.add(null);
        }
        return values;
    }

    private Object cellValue(Cell cell, int row, int column) throws DataImportException {
        // SheetJS writes plain text as t="str". Only a real formula has a formula expression.
        if (cell.getAddress().getRow() != row - 1 || cell.getFormula() != null || cell.getType() == CellType.ERROR) {
            throw new DataImportException(ImportErrorCode.XLSX, row, column);
        }

        Object value = cell.getType() == CellType.FORMULA ? cell.getRawValue() : cell.getValue();
        if (value instanceof String text) {
            return decode(text, row, column);
        }

        if (value instanceof BigDecimal decimal) {
            try {
                return formattedNumber(cell, decimal);
            } catch (RuntimeException invalid) {
                throw new DataImportException(ImportErrorCode.XLSX, row, column);
            }
        }
        return value;
    }

    private Object formattedNumber(Cell cell, BigDecimal decimal) {
        Integer id = cell.getDataFormatId();
        if (id == null || id == 0) {
            return decimal;
        }

        // Percentages and other display-only formats retain their exact stored number.
        boolean date = switch (id) {
            case 14, 15, 16, 17, 22, 27, 28, 29, 30, 31, 34, 35, 36, 50, 51, 52, 53, 54, 55, 56, 57, 58 -> true;
            default -> false;
        };

        boolean time = switch (id) {
            case 18, 19, 20, 21, 22, 32, 33, 45, 46, 47 -> true;
            default -> false;
        };

        if (cell.getDataFormatString() != null) {
            String pattern = cell.getDataFormatString().toLowerCase(Locale.ROOT).replaceAll("\"[^\"]*\"|\\\\.|\\[[^\\]]*\\]", "");
            time = pattern.contains("h") || pattern.contains("s");
            boolean monthOnly = !time && pattern.contains("m");
            date = pattern.contains("y") || pattern.contains("d") || monthOnly;
        }

        if (!date && !time) {
            return decimal;
        }

        LocalDateTime value = cell.asDate();
        if (!date && decimal.signum() >= 0 && decimal.compareTo(BigDecimal.ONE) < 0) {
            return value.toLocalTime();
        }

        if (!time && value.toLocalTime().equals(LocalTime.MIDNIGHT)) {
            return value.toLocalDate();
        }
        return value;
    }

    private String decode(String text, int row, int column) throws DataImportException {
        // Decode once so a protected literal such as _x005F_x0041_ remains _x0041_.
        if (text.contains("_x")) {
            text = ESCAPE.matcher(text).replaceAll(match -> {
                char decoded = (char) Integer.parseInt(match.group(1), 16);
                return Matcher.quoteReplacement(String.valueOf(decoded));
            });

            if (!StandardCharsets.UTF_8.newEncoder().canEncode(text)) {
                throw new DataImportException(ImportErrorCode.XLSX, row, column);
            }
        }

        if (text.length() > 32767) {
            throw new DataImportException(ImportErrorCode.XLSX, row, column);
        }
        return text;
    }
}
