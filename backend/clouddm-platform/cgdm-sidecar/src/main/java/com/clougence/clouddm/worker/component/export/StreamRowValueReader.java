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
package com.clougence.clouddm.worker.component.export;

import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.base.metadata.ds.ColMetaData;
import com.clougence.clouddm.component.resultfile.RowDataHelper;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultSetValue;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultType;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.QueryResultConf;
import com.clougence.clouddm.sdk.execute.session.ResultColMeta;
import com.clougence.clouddm.sdk.execute.session.result.ReaderOptions;
import com.clougence.clouddm.sdk.execute.session.result.fetcher.ValueFetcher;
import com.clougence.clouddm.sdk.execute.session.result.fetcher.ValueFetcherContext;
import com.clougence.clouddm.sdk.execute.session.result.fetcher.ValueFetcherContextBytesStreamInfo;
import com.clougence.clouddm.sdk.execute.session.result.fetcher.ValueFetcherContextCharStreamInfo;
import com.clougence.clouddm.sdk.execute.session.result.fetcher.ValueType;
import com.clougence.utils.HexadecimalUtils;

public class StreamRowValueReader {

    private final String[]               names;
    private final ResultColMeta[]        columns;
    private final ColMetaData[]          metadata;
    private final ValueFetcherContext[]  contexts;
    private final byte[]                 dataTypes;
    private final ReaderOptions          options;

    public StreamRowValueReader(String exportId, QueryRequest query, Map<String, ResultColMeta> rowMeta){
        int size = rowMeta.size();
        this.names = new String[size];
        this.columns = new ResultColMeta[size];
        this.metadata = new ColMetaData[size];
        this.contexts = new ValueFetcherContext[size];
        this.dataTypes = new byte[size];
        this.options = buildOptions(query);

        int index = 0;
        for (Map.Entry<String, ResultColMeta> entry : rowMeta.entrySet()) {
            ResultColMeta colMeta = entry.getValue();
            this.names[index] = entry.getKey();
            this.columns[index] = colMeta;
            this.metadata[index] = colMeta.getMeta();
            this.contexts[index] = new ValueFetcherContext(exportId + "_" + index, colMeta, this.options);
            this.dataTypes[index] = resultType(colMeta);
            index++;
        }
    }

    private ReaderOptions buildOptions(QueryRequest query) {
        QueryResultConf conf = query.getResultConf();
        ReaderOptions opts = new ReaderOptions();
        opts.setColumnBytesLimit(conf.getFetchColumnBytesLimit());
        opts.setElementBytesLimit(conf.getFetchElementBytesLimit());
        opts.setTempPath(GlobalConfUtils.getTempDataHome());
        opts.setDataFormat(conf.getDataFormat());
        opts.setTimeFormat(conf.getTimeFormat());
        opts.setDataTimeFormat(conf.getDataTimeFormat());
        opts.setTimeWithZoneFormat(conf.getTimeWithZoneFormat());
        opts.setDataTimeWithZoneFormat(conf.getDataTimeWithZoneFormat());
        return opts;
    }

    public ColMetaData[] getMetadata() { return this.metadata; }

    public byte[] getDataTypes() { return this.dataTypes; }

    public ResultSetValue[] readRow(ResultSet rs) throws SQLException, IOException {
        ResultSetValue[] values = new ResultSetValue[this.columns.length];
        for (int i = 0; i < this.columns.length; i++) {
            ValueFetcherContext ctx = this.contexts[i];
            try {
                values[i] = readColumn(rs, i, ctx);
            } finally {
                ctx.free();
            }
        }
        return values;
    }

    private byte resultType(ResultColMeta colMeta) {
        ValueFetcher fetcher = colMeta.getFetcher();
        if (fetcher == null) {
            return ResultType.Code;
        }
        if (fetcher.getType() == ValueType.String && ColMetaData.JSON_DOCUMENT.equals(colMeta.getMeta().getColumnType())) {
            return ResultType.JsonDoc;
        }
        switch (fetcher.getType()) {
            case Boolean:
                return ResultType.Boolean;
            case Byte:
                return ResultType.Byte;
            case Short:
                return ResultType.Short;
            case Integer:
                return ResultType.Integer;
            case Long:
                return ResultType.Long;
            case BigInteger:
                return ResultType.BigInteger;
            case BigDecimal:
                return ResultType.BigDecimal;
            case Float:
                return ResultType.Float;
            case Double:
                return ResultType.Double;
            case String:
                return ResultType.String;
            case Bytes:
                return ResultType.Bytes;
            case Date:
                return ResultType.Date;
            case Time:
                return ResultType.Time;
            case TimeZ:
                return ResultType.TimeZ;
            case DateTime:
                return ResultType.DateTime;
            case DateTimeZ:
                return ResultType.DateTimeZ;
            default:
                return ResultType.Code;
        }
    }

    private ResultSetValue readColumn(ResultSet rs, int index, ValueFetcherContext ctx) throws SQLException, IOException {
        ValueFetcher fetcher = this.columns[index].getFetcher();
        if (fetcher == null) {
            return unsupported(index);
        }

        String name = this.names[index];
        switch (fetcher.getType()) {
            case Boolean:
                return simple(RowDataHelper.displayBoolean(Integer.MAX_VALUE, fetcher.getBoolean(name, rs, ctx)));
            case Byte:
                return simple(RowDataHelper.displayByte(Integer.MAX_VALUE, fetcher.getByte(name, rs, ctx)));
            case Short:
                return simple(RowDataHelper.displayShort(Integer.MAX_VALUE, fetcher.getShort(name, rs, ctx)));
            case Integer:
                return simple(RowDataHelper.displayInteger(Integer.MAX_VALUE, fetcher.getInteger(name, rs, ctx)));
            case Long:
                return simple(RowDataHelper.displayLong(Integer.MAX_VALUE, fetcher.getLong(name, rs, ctx)));
            case BigInteger:
                return simple(RowDataHelper.displayBigInteger(Integer.MAX_VALUE, fetcher.getBigInteger(name, rs, ctx)));
            case BigDecimal:
                return simple(RowDataHelper.displayBigDecimal(Integer.MAX_VALUE, fetcher.getBigDecimal(name, rs, ctx)));
            case Float:
                return simple(RowDataHelper.displayFloat(Integer.MAX_VALUE, fetcher.getFloat(name, rs, ctx)));
            case Double:
                return simple(RowDataHelper.displayDouble(Integer.MAX_VALUE, fetcher.getDouble(name, rs, ctx)));
            case String:
                return readString(fetcher, name, rs, ctx);
            case Bytes:
                return readBytes(fetcher, name, rs, ctx);
            case Date:
                return simple(RowDataHelper.displayLocalDate(Integer.MAX_VALUE, this.options, fetcher.getDate(name, rs, ctx)));
            case Time:
                return simple(RowDataHelper.displayLocalTime(Integer.MAX_VALUE, this.options, fetcher.getTime(name, rs, ctx)));
            case TimeZ:
                return simple(RowDataHelper.displayOffsetTime(Integer.MAX_VALUE, this.options, fetcher.getTimeZ(name, rs, ctx)));
            case DateTime:
                return simple(RowDataHelper.displayLocalDateTime(Integer.MAX_VALUE, this.options, fetcher.getDateTime(name, rs, ctx)));
            case DateTimeZ:
                return simple(RowDataHelper.displayOffsetDateTime(Integer.MAX_VALUE, this.options, fetcher.getDateTimeZ(name, rs, ctx)));
            default:
                return unsupported(index);
        }
    }

    private ResultSetValue readString(ValueFetcher fetcher, String name, ResultSet rs, ValueFetcherContext ctx) throws SQLException {
        String value = fetcher.getString(name, rs, ctx);
        Object state = ctx.getContext();
        if (state instanceof ValueFetcherContextCharStreamInfo info) {
            long totalSize = info.fullSize();
            long readSize = info.readSize();
            boolean complete = info.isComplete();
            long moreSize = complete ? 0 : Math.max(0, totalSize - readSize);
            return ResultSetValue.of(complete, false, value, moreSize, totalSize);
        }
        long size = value == null ? 0 : value.length();
        return ResultSetValue.of(true, false, value, 0, size);
    }

    private ResultSetValue readBytes(ValueFetcher fetcher, String name, ResultSet rs, ValueFetcherContext ctx) throws SQLException {
        byte[] bytes = fetcher.getBytes(name, rs, ctx);
        Object state = ctx.getContext();
        boolean complete = true;
        long totalSize = bytes == null ? 0 : bytes.length;
        long readSize = totalSize;
        if (state instanceof ValueFetcherContextBytesStreamInfo info) {
            totalSize = info.fullSize();
            readSize = info.readSize();
            complete = readSize >= totalSize;
        }
        String value = HexadecimalUtils.bytes2hex(bytes);
        long moreSize = complete ? 0 : Math.max(0, totalSize - readSize);
        return ResultSetValue.of(complete, false, value, moreSize, totalSize);
    }

    private ResultSetValue simple(String value) {
        long size = value == null ? 0 : value.length();
        return ResultSetValue.of(true, false, value, 0, size);
    }

    private ResultSetValue unsupported(int index) {
        String value = RowDataHelper.displayUnsupported(Integer.MAX_VALUE, this.metadata[index].getColumnType());
        return ResultSetValue.ofError(true, false, value);
    }
}
