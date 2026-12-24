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
package com.clougence.clouddm.worker.component.session.result;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.sql.JDBCType;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;

import com.clougence.clouddm.base.metadata.ds.ColMetaData;
import com.clougence.clouddm.component.resultfile.ResultDataTag;
import com.clougence.clouddm.component.resultfile.ResultSetOutputStream;
import com.clougence.clouddm.component.resultfile.ResultSetOverflowException;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultSet;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultType;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.ResultBuilder.ResultSetRowCountUpdateBuild;
import com.clougence.clouddm.sdk.execute.session.ResultBuilder.ResultSetRowsBuild;
import com.clougence.clouddm.sdk.execute.session.result.ReaderOptions;
import com.clougence.clouddm.sdk.execute.session.result.fetcher.ValueFetcher;
import com.clougence.clouddm.sdk.execute.session.result.fetcher.ValueFetcherContext;
import com.clougence.clouddm.sdk.execute.session.result.fetcher.ValueFetcherContextBytesStreamInfo;
import com.clougence.clouddm.sdk.execute.session.result.fetcher.ValueFetcherContextCharStreamInfo;
import com.clougence.clouddm.worker.component.session.storage.ResultStorage;
import com.clougence.utils.convert.ConverterUtils;

/** Write typed cells directly. Only metadata and row counts cross the result queue. */
final class FileOnlyResultSetRowsBuild extends AbstractResultBuild<ResultSet> implements ResultSetRowsBuild {
    private final QueryRequest              query;
    private final ResultStorage             storage;
    private final ResultSetOutputStream     output;
    private final List<ValueFetcherContext> columns;
    private final ReaderOptions             options;
    private final LongConsumer              rowCountCollector;
    private final long                      dataStart;
    private int                             rowCount;
    private long                            lastReport = System.nanoTime();

    FileOnlyResultSetRowsBuild(String resultId, String sessionId, QueryRequest query, ResultListenerContainer listeners, ResultStorage storage, List<ValueFetcherContext> columns,
                               ReaderOptions options, LongConsumer rowCountCollector) throws IOException{
        super(resultId, sessionId, query, listeners);
        this.query = query;
        this.storage = storage;
        this.columns = columns;
        this.options = options;
        long elementLimit = options.getElementBytesLimit();
        options.setElementValidator(value -> value.getBytes(StandardCharsets.UTF_8).length <= elementLimit);
        this.rowCountCollector = rowCountCollector;
        this.output = storage.beginFileRows(options);
        this.dataStart = output.position();
        initBuild();
    }

    @Override
    protected ResultSet createResult() {
        return new ResultSet();
    }

    @Override
    protected void initResult(ResultSet result) {
        result.setResultType(ResultType.ResultSet);
        result.setRowSet(List.of());
    }

    @Override
    public void receiveRow(boolean silent, java.sql.ResultSet rs) throws SQLException, IOException {
        writeRow(rs, null);
    }

    @Override
    public void receiveRow(boolean silent, Map<String, Object> row) throws SQLException, IOException {
        writeRow(null, row);
    }

    private void writeRow(java.sql.ResultSet rs, Map<String, Object> row) throws SQLException, IOException {
        options.checkCanceled();
        long limit = query.getResultConf().getFetchRecordCountLimit();
        if (limit >= 0 && rowCount >= limit) {
            throw new ResultSetOverflowException("Query result exceeds " + limit + " rows", 1);
        }

        output.newRow();
        try {
            for (ValueFetcherContext ctx : columns) {
                ColMetaData meta = ctx.getMeta().getMeta();
                ValueFetcher fetcher = ctx.getMeta().getFetcher();
                if (fetcher == null) {
                    throw new SQLException("Unsupported result column: " + meta.getColumn());
                }
                try {
                    if (rs != null) {
                        writeJdbcValue(rs, meta, fetcher, ctx);
                    } else {
                        writeMapValue(row.get(meta.getColumn()), meta, fetcher);
                    }
                } finally {
                    ctx.free();
                }
            }
            output.closeRow();
            rowCount = Math.incrementExact(rowCount);
            long now = System.nanoTime();
            if (now - lastReport >= 1_000_000_000L) {
                lastReport = now;
                ResultSetRowCountUpdateBuild progress = newRowCountUpdate();
                progress.collectMetric(rowCount);
                progress.finishRecord(true);
            }
        } catch (IOException | SQLException | RuntimeException e) {
            output.discardRow();
            throw e;
        }
    }

    private long lobLimit(ColMetaData meta) {
        long limit = query.getResultConf().getFetchColumnBytesLimit();
        // A tighter result-set limit must still fail the query, even for a LOB.
        if (limit < 0 || limit > options.getColumnBytesLimit()) {
            return -1;
        }
        JDBCType type = meta.getJdbcType();
        if (type == JDBCType.CLOB || type == JDBCType.NCLOB || type == JDBCType.BLOB) {
            return limit;
        }
        // MySQL reports its TEXT and BLOB families as ordinary or long JDBC string/binary types.
        String name = meta.getColumnType();
        if (name != null) {
            switch (name.toLowerCase(java.util.Locale.ROOT)) {
                case "tinytext", "text", "mediumtext", "longtext", "ntext", "tinyblob", "blob", "mediumblob", "longblob", "image":
                    return limit;
            }
        }
        return -1;
    }

    private byte columnTag(ValueFetcherContext ctx, String column, long lobLimit, long size) throws SQLException {
        if (ctx.isErrStatus() || ctx.getErrObject() != null) {
            throw new SQLException("Failed to read column " + column, ctx.getErrObject());
        }

        // Some scalar fetchers report complete=false even when both lengths are known and equal.
        if (ctx.getContext() instanceof ValueFetcherContextCharStreamInfo text && !text.isComplete()) {
            if (lobLimit >= 0 && size >= lobLimit && text.fullSize() > text.readSize()) {
                return ResultDataTag.DATA_CROPPED_TAG;
            }
            if (text.fullSize() < 0 || text.readSize() != text.fullSize()) {
                throw new SQLException("Incomplete text in column " + column);
            }
        }

        if (ctx.getContext() instanceof ValueFetcherContextBytesStreamInfo bytes && !bytes.isComplete()) {
            if (lobLimit >= 0 && bytes.readSize() >= lobLimit && bytes.fullSize() > bytes.readSize()) {
                return ResultDataTag.DATA_CROPPED_TAG;
            }
            if (bytes.fullSize() < 0 || bytes.readSize() != bytes.fullSize()) {
                throw new SQLException("Incomplete binary data in column " + column);
            }
        }
        return 0;
    }

    private void writeJdbcValue(java.sql.ResultSet rs, ColMetaData meta, ValueFetcher fetcher, ValueFetcherContext ctx) throws SQLException, IOException {
        String name = meta.getColumn();
        byte tag = 0;
        switch (fetcher.getType()) {
            case Boolean -> output.writeBoolean(tag, fetcher.getBoolean(name, rs, ctx));
            case Byte -> output.writeByte(tag, fetcher.getByte(name, rs, ctx));
            case Short -> output.writeShort(tag, fetcher.getShort(name, rs, ctx));
            case Integer -> output.writeInteger(tag, fetcher.getInteger(name, rs, ctx));
            case Long -> output.writeLong(tag, fetcher.getLong(name, rs, ctx));
            case BigInteger -> output.writeBigInteger(tag, fetcher.getBigInteger(name, rs, ctx));
            case BigDecimal -> output.writeBigDecimal(tag, fetcher.getBigDecimal(name, rs, ctx));
            case Float -> output.writeFloat(tag, fetcher.getFloat(name, rs, ctx));
            case Double -> output.writeDouble(tag, fetcher.getDouble(name, rs, ctx));
            case Date -> output.writeLocalDate(tag, fetcher.getDate(name, rs, ctx));
            case Time -> output.writeLocalTime(tag, fetcher.getTime(name, rs, ctx));
            case TimeZ -> output.writeOffsetTime(tag, fetcher.getTimeZ(name, rs, ctx));
            case DateTime -> output.writeLocalDateTime(tag, fetcher.getDateTime(name, rs, ctx));
            case DateTimeZ -> output.writeOffsetDateTime(tag, fetcher.getDateTimeZ(name, rs, ctx));
            case String -> {
                boolean direct = fetcher.supportsDirectStream();
                long size = direct ? -1 : fetcher.getSize(name, rs, ctx);
                long limit = lobLimit(meta);
                if (size >= 0 && size <= 1048576 && (limit < 0 || size < limit)) {
                    String text = fetcher.getString(name, rs, ctx);
                    columnTag(ctx, name, limit, size);
                    writeText(meta, text);
                } else {
                    try (Reader reader = direct ? rs.getCharacterStream(name) : fetcher.getReader(name, rs, ctx)) {
                        tag = columnTag(ctx, name, limit, size);
                        if (limit >= 0) {
                            output.writeClob(tag, reader, limit);
                        } else if (ColMetaData.JSON_DOCUMENT.equals(meta.getColumnType())) {
                            output.writeJsonDocument(tag, reader, StandardCharsets.UTF_8);
                        } else {
                            output.writeString(tag, reader, StandardCharsets.UTF_8);
                        }
                    }
                }
                return;
            }
            case Bytes -> {
                boolean direct = fetcher.supportsDirectStream();
                try (InputStream stream = direct ? rs.getBinaryStream(name) : fetcher.getInputStream(name, rs, ctx)) {
                    long limit = lobLimit(meta);
                    tag = columnTag(ctx, name, limit, -1);
                    output.writeBlob(tag, stream, limit);
                }
                return;
            }
            default -> throw new SQLException("Unsupported result column: " + name);
        }
        columnTag(ctx, name, -1, -1);
    }

    private void writeText(ColMetaData meta, String text) throws IOException {
        if (ColMetaData.JSON_DOCUMENT.equals(meta.getColumnType())) {
            output.writeJsonDocument((byte) 0, text, StandardCharsets.UTF_8);
        } else {
            output.writeString((byte) 0, text, StandardCharsets.UTF_8);
        }
    }

    private void writeMapValue(Object value, ColMetaData meta, ValueFetcher fetcher) throws IOException, SQLException {
        byte tag = 0;
        switch (fetcher.getType()) {
            case Boolean -> output.writeBoolean(tag, convert(Boolean.class, value));
            case Byte -> output.writeByte(tag, convert(Byte.class, value));
            case Short -> output.writeShort(tag, convert(Short.class, value));
            case Integer -> output.writeInteger(tag, convert(Integer.class, value));
            case Long -> output.writeLong(tag, convert(Long.class, value));
            case BigInteger -> output.writeBigInteger(tag, convert(BigInteger.class, value));
            case BigDecimal -> output.writeBigDecimal(tag, convert(BigDecimal.class, value));
            case Float -> output.writeFloat(tag, convert(Float.class, value));
            case Double -> output.writeDouble(tag, convert(Double.class, value));
            case String -> writeText(meta, java.util.Objects.toString(value, null));
            case Bytes -> output.writeBytes(tag, (byte[]) value);
            default -> throw new SQLException("Unsupported result column: " + meta.getColumn());
        }
    }

    private <T> T convert(Class<T> type, Object value) {
        if (value == null) {
            return null;
        }
        return type.cast(ConverterUtils.convert(type, value));
    }

    @Override
    public long dataSize() {
        return output.position() - dataStart;
    }

    @Override
    public void collectMetric(int fetchCount) {
        // Count only rows committed to the file.
    }

    @Override
    public void finishAndContinue() {
        // No intermediate pages are returned.
    }

    @Override
    public void flushData() {
        // The cache becomes readable only after a successful close.
    }

    @Override
    public ResultSetRowCountUpdateBuild newRowCountUpdate() {
        ImplResultSetRowCountUpdateBuild update = new ImplResultSetRowCountUpdateBuild(get().getResultId(), get().getSessionId(), query, listeners);
        update.initBuild();
        return update;
    }

    @Override
    public void finishAndSilent(boolean success) {
        finishRecord(success);
    }

    @Override
    public void finishRecord(boolean success) {
        finishRecord(success, null, null);
    }

    @Override
    public void finishRecord(boolean success, String message, Throwable error) {
        if (success) {
            try {
                options.checkCanceled();
                storage.finishFileRows();
            } catch (IOException e) {
                storage.free();
                throw new UncheckedIOException(e);
            }
        } else {
            storage.free();
        }
        get().setFetchCount(rowCount);
        super.finishRecord(success, message, error);
    }

    @Override
    protected void publishFinishedResult() {
        rowCountCollector.accept(rowCount);
        super.publishFinishedResult();
    }
}
