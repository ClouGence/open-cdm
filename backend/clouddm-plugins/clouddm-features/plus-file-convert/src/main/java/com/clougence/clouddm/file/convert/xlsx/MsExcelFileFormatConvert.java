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
package com.clougence.clouddm.file.convert.xlsx;

import java.io.IOException;
import java.io.OutputStream;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.zip.Deflater;

import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;

import com.clougence.clouddm.file.convert.AbstractResultFileFormatConvert;
import com.clougence.clouddm.file.convert.ResultExportRows;
import com.clougence.clouddm.file.convert.config.ExportColumn;
import com.clougence.clouddm.file.convert.config.ExportOption;
import com.clougence.clouddm.file.convert.i18n.ConvertI18nKeys;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultType;
import com.clougence.clouddm.sdk.service.execute.SessionService;
import com.clougence.utils.i18n.I18nUtils;

public class MsExcelFileFormatConvert extends AbstractResultFileFormatConvert {

    private static final int       MAX_CELL_CHARS     = 32767;
    // Reserve "0x" and keep complete hex byte pairs.
    private static final int       MAX_HEX_CHARS      = (MAX_CELL_CHARS - 2) / 2 * 2;
    private static final int       MAX_COMMENTS       = 1000;
    private static final int       DATA_ROWS          = Worksheet.MAX_ROWS - 1;
    private static final int       MAX_BUFFERED_CHARS = 2 * 1024 * 1024;
    private static final int       MAX_BUFFERED_CELLS = 65536;
    private static final I18nUtils I18N               = I18nUtils.initI18n(ConvertI18nKeys.class);
    private static final Pattern   EXCEL_ESCAPES      = Pattern.compile("_(?=x[0-9A-Fa-f]{4}_)|[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\uFFFE\\uFFFF]");

    public MsExcelFileFormatConvert(SessionService service){
        super(service);
    }

    @Override
    public String name() {
        return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    }

    @Override
    public String extension() {
        return "xlsx";
    }

    @Override
    public String descriptionI18n() {
        return ConvertI18nKeys.FORMAT_RESULT_SET_TO_XLSX_DESC;
    }

    @Override
    public String iconName() {
        return "icon-v2-FileExcel";
    }

    @Override
    protected void writeRows(OutputStream output, ResultExportRows rows, ExportOption option) throws IOException {
        List<ExportColumn> columns = option.getColumns();
        int[] selected = IntStream.range(0, columns.size()).filter(i -> columns.get(i).isExport()).toArray();
        if (selected.length > Worksheet.MAX_COLS) {
            throw new IOException("Excel supports at most " + Worksheet.MAX_COLS + " columns");
        }

        try (Workbook workbook = new Workbook(output, "CloudDM", null)) {
            workbook.setCompressionLevel(Deflater.BEST_SPEED);
            int sheetNumber = 1;
            int commentsLeft = MAX_COMMENTS;

            do {
                String name = "ResultSet";
                if (rows.getTotal() > DATA_ROWS) {
                    name += "_" + sheetNumber++;
                }

                try (Worksheet sheet = workbook.newWorksheet(name)) {
                    int dataRows = (int) Math.min(DATA_ROWS, rows.getTotal() - rows.getCount());
                    sheet.setDimension(0, 0, dataRows, selected.length - 1);
                    for (int c = selected.length - 1; c >= 0; c--) {
                        String header = columns.get(selected[c]).getColumnName();
                        sheet.width(c, Math.max(16, Math.min(40, header.length() + 2)));
                        sheet.inlineString(0, c, cellText(header));
                    }
                    commentsLeft = writeSheet(sheet, rows, selected, commentsLeft);
                }
            } while (rows.getCount() < rows.getTotal());
        }
    }

    private int writeSheet(Worksheet sheet, ResultExportRows rows, int[] selected, int commentsLeft) throws IOException {
        int batchRows = Math.min(500, MAX_BUFFERED_CELLS / selected.length);
        long bufferedChars = 0;
        boolean summarized = false;
        for (int row = 1; row <= DATA_ROWS && rows.next(); row++) {
            // Start at the last column so FastExcel allocates the row at its final width.
            for (int c = selected.length - 1; c >= 0; c--) {
                int index = selected[c];
                String value = rows.getValues().get(index);
                boolean cropped = rows.getCropped().get(index);
                if (value != null) {
                    if (rows.getTypes()[index] == ResultType.Bytes) {
                        cropped |= value.length() > MAX_HEX_CHARS;
                        value = "0x" + value.substring(0, Math.min(value.length(), MAX_HEX_CHARS));
                    } else {
                        cropped |= value.length() > MAX_CELL_CHARS;
                        value = cellText(value);
                    }
                    bufferedChars += value.length();
                }

                sheet.inlineString(row, c, value);
                boolean masked = rows.getMasked().get(index);
                if (cropped || masked) {
                    // Comments stay in memory after flush. Summarize overflow on the header.
                    if (commentsLeft > 0) {
                        sheet.comment(row, c, comment(cropped, masked));
                        commentsLeft--;
                    } else if (!summarized) {
                        sheet.comment(0, 0, I18N.getMessage(ConvertI18nKeys.XLSX_COMMENT_LIMIT));
                        summarized = true;
                    }
                }
            }

            if (row % batchRows == 0 || bufferedChars >= MAX_BUFFERED_CHARS) {
                sheet.flush();
                bufferedChars = 0;
            }
        }

        return commentsLeft;
    }

    private String cellText(String value) {
        if (value.length() > MAX_CELL_CHARS) {
            int end = MAX_CELL_CHARS;
            if (Character.isHighSurrogate(value.charAt(end - 1))) {
                end--;
            }
            value = value.substring(0, end);
        }

        // Encode XML control characters and protect literal Excel escape sequences.
        return EXCEL_ESCAPES.matcher(value).replaceAll(match -> "_x" + HexFormat.of().withUpperCase().toHexDigits(match.group().charAt(0)) + "_");
    }

    private String comment(boolean cropped, boolean masked) {
        if (cropped && masked) {
            return I18N.getMessage(ConvertI18nKeys.XLSX_CROPPED_MASKED);
        }

        return I18N.getMessage(cropped ? ConvertI18nKeys.XLSX_CROPPED : ConvertI18nKeys.XLSX_MASKED);
    }
}
