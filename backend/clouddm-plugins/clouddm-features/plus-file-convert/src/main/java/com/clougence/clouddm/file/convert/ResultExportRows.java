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
package com.clougence.clouddm.file.convert;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.*;

import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.base.metadata.ds.ColMetaData;
import com.clougence.clouddm.file.convert.config.ExportOption;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultSetValue;
import com.clougence.clouddm.sdk.execute.resultset.file.FileFormatConvertReport;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultReader;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultType;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.QueryResultConf;
import com.clougence.clouddm.sdk.execute.session.result.ValueProcessService;
import com.clougence.clouddm.sdk.service.execute.SessionService;

import lombok.Getter;

/** Reads one complete stored row at a time, applying masking before column selection or formatting. */
public final class ResultExportRows implements AutoCloseable {

    private final ResultReader             reader;
    private final ColMetaData[]            metadata;
    private final QueryResultConf          readConf;
    private final ExportOption             option;
    private final String                   exportId;
    private final FileFormatConvertReport  report;
    private final long                     offset;
    private long                           lastReport;
    private final ValueProcessService      processor;
    private final Map<String, ColMetaData> maskColumns = new LinkedHashMap<>();
    private final Map<String, Object>      flash       = new HashMap<>();

    @Getter
    private final QueryRequest             query;
    @Getter
    private final long                     total;
    @Getter
    private long                           count;
    @Getter
    private final byte[]                   types;
    @Getter
    private final BitSet                   cropped     = new BitSet();
    @Getter
    private final BitSet                   masked      = new BitSet();
    @Getter
    private List<String>                   values;

    ResultExportRows(SessionService service, ResultReader reader, ExportOption option, String exportId, FileFormatConvertReport report) throws IOException{
        this.reader = reader;
        this.metadata = reader.getMetadataInfo();
        this.query = reader.getQueryInfo();
        this.readConf = query.getResultConf().clone();
        this.readConf.setDisplayChars(Integer.MAX_VALUE);
        this.types = new byte[metadata.length];
        this.option = option;
        this.exportId = exportId;
        this.report = report;

        this.offset = Math.min(reader.getRowCount(), Math.max(0, option.getOffset()));
        long remaining = reader.getRowCount() - offset;
        this.total = option.getLimit() < 0 ? remaining : Math.min(remaining, Math.max(1, option.getLimit()));
        for (long i = 0; i < offset; i++) {
            advance();
        }

        if (query.isUsingValueProcess()) {
            processor = service.getProcessSpi();
            if (processor == null) {
                throw new IOException("Missing value processing plugin plus-sec-rules");
            }

            for (ColMetaData column : metadata) {
                if (maskColumns.put(column.getColumn(), column) != null) {
                    throw new IOException("Ambiguous column for masking: " + column.getColumn());
                }
            }

            processor.begin(query, maskColumns, flash);
        } else {
            processor = null;
        }
    }

    private void advance() throws IOException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException("Result export cancelled");
        }
        if (!reader.nextRow() || reader.getDataCount() != metadata.length) {
            throw new IOException("Missing or malformed result row");
        }
    }

    void verifyComplete() throws IOException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException("Result export cancelled");
        }

        if (count != total || (offset + count == reader.getRowCount() && reader.nextRow())) {
            throw new IOException("Result row count does not match the expected range");
        }
    }

    public String columnType(int index) {
        return metadata[index].getColumnType();
    }

    public String sourceTable() {
        if (metadata.length == 0 || metadata[0].getTable() == null || metadata[0].getTable().isBlank()) {
            return null;
        }

        ColMetaData first = metadata[0];
        for (ColMetaData column : metadata) {
            boolean sameTable = first.getTable().equals(column.getTable()) && Objects.equals(first.getCatalog(), column.getCatalog())
                                && Objects.equals(first.getSchema(), column.getSchema());

            if (!sameTable) {
                return null;
            }
        }
        return first.getTable();
    }

    public boolean next() throws IOException {
        if (count >= total) {
            return false;
        }
        advance();
        cropped.clear();
        masked.clear();
        values = new ArrayList<>(metadata.length);
        for (int i = 0; i < metadata.length; i++) {
            if (processor == null && !option.getColumns().get(i).isExport()) {
                if (!reader.nextData()) {
                    throw new IOException("Missing result column " + metadata[i].getColumn());
                }
                values.add(null);
                continue;
            }

            byte type = reader.nextDataType();
            ResultSetValue value = reader.readAsString(metadata[i], readConf);
            // The file-only receiver only marks bounded LOB prefixes as cropped.
            boolean storedPrefix = readConf.isFileOnly() && (type == ResultType.String || type == ResultType.Bytes);
            if (value.isError() || value.getMoreSize() > 0 || (!value.isComplete() && !storedPrefix)) {
                throw new IOException("Unreadable export value at row " + (offset + count + 1) + ", column " + metadata[i].getColumn());
            }

            cropped.set(i, !value.isComplete());
            masked.set(i, value.isMask());
            types[i] = type;
            values.add(value.getValue());
        }

        if (processor != null) {
            maskRow();
        }

        for (int i = masked.nextSetBit(0); i >= 0; i = masked.nextSetBit(i + 1)) {
            // The masking SPI restores the document structure after processing its leaves.
            if (types[i] != ResultType.JsonDoc) {
                types[i] = ResultType.String;
            }
        }

        count++;
        long now = DmTime.millis();
        if (count < total && now - lastReport >= 1000) {
            lastReport = now;
            report.reportProcess("Processing[" + exportId + "] " + count + " rows", 0, total, count);
        }

        return true;
    }

    private void maskRow() throws IOException {
        // Preserve the originals for comparison even if the SPI mutates its input.
        List<String> processed = processor.processRow(query, maskColumns, new ArrayList<>(values), flash);
        if (processed == null || processed.size() != metadata.length) {
            throw new IOException("Masked column count does not match result metadata");
        }

        for (int i = 0; i < metadata.length; i++) {
            if (!Objects.equals(values.get(i), processed.get(i))) {
                masked.set(i);
            }
        }

        values = processed;
    }

    @Override
    public void close() {
        if (processor != null) {
            processor.finish(query, flash);
        }
    }
}
