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
import java.util.concurrent.BlockingQueue;

import com.clougence.clouddm.base.metadata.ds.ColMetaData;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultSetValue;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultReader;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultType;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.QueryResultConf;

public class StreamResultReader implements ResultReader {

    public static final Object        END = new Object();

    private final QueryRequest        queryInfo;
    private final ColMetaData[]       metadata;
    private final BlockingQueue<Object> queue;
    private StreamRowData             currentRow;
    private int                       dataIndex;
    private boolean                   eof;

    public StreamResultReader(QueryRequest queryInfo, ColMetaData[] metadata, BlockingQueue<Object> queue){
        this.queryInfo = queryInfo;
        this.metadata = metadata;
        this.queue = queue;
    }

    @Override
    public long getFileSize() { return -1; }

    @Override
    public long getRowCount() { return -1; }

    @Override
    public boolean isFileEof() { return this.eof; }

    @Override
    public QueryRequest getQueryInfo() { return this.queryInfo; }

    @Override
    public ColMetaData[] getMetadataInfo() { return this.metadata; }

    @Override
    public byte getRowTag() { return 0; }

    @Override
    public long getRowSize() { return this.currentRow == null ? -1 : this.currentRow.getValues().length; }

    @Override
    public long getDataCount() { return this.metadata.length; }

    @Override
    public boolean nextRow() throws IOException {
        try {
            Object item = this.queue.take();
            if (item == END) {
                this.currentRow = null;
                this.dataIndex = 0;
                this.eof = true;
                return false;
            }
            this.currentRow = (StreamRowData) item;
            this.dataIndex = 0;
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Export interrupted", e);
        }
    }

    @Override
    public long nextRow(long skipNumber) throws IOException {
        long actualSkip = 0;
        for (long i = 0; i < skipNumber; i++) {
            if (!nextRow()) {
                break;
            }
            actualSkip++;
        }
        return actualSkip;
    }

    @Override
    public boolean hasNextRow() { return !this.eof; }

    @Override
    public boolean isLastRow() { return this.eof; }

    @Override
    public byte nextDataTag() { return 0; }

    @Override
    public byte nextDataType() {
        if (this.currentRow == null) {
            return 0;
        }
        byte[] dataTypes = this.currentRow.getDataTypes();
        if (this.dataIndex >= dataTypes.length) {
            return 0;
        }
        return dataTypes[this.dataIndex];
    }

    @Override
    public long nextDataSize() {
        ResultSetValue value = peekValue();
        return value == null || value.getValue() == null ? 0 : value.getValue().length();
    }

    @Override
    public boolean nextData() {
        if (this.currentRow == null || this.dataIndex >= this.currentRow.getValues().length) {
            return false;
        }
        this.dataIndex++;
        return true;
    }

    @Override
    public long nextData(long skipData) {
        long actualSkip = 0;
        while (actualSkip < skipData && this.currentRow != null && this.dataIndex < this.currentRow.getValues().length) {
            this.dataIndex++;
            actualSkip++;
        }
        return actualSkip;
    }

    @Override
    public boolean hasNextData() {
        return this.currentRow != null && this.dataIndex < this.currentRow.getValues().length;
    }

    @Override
    public boolean isLastData() { return !hasNextData(); }

    @Override
    public ResultSetValue readAsString(ColMetaData dataMeta, QueryResultConf resultConf) throws IOException {
        if (this.currentRow == null || this.dataIndex >= this.currentRow.getValues().length) {
            this.dataIndex++;
            return ResultSetValue.ofError(true, false, "Missing streaming data");
        }
        return this.currentRow.getValues()[this.dataIndex++];
    }

    @Override
    public ResultSetValue readAsString(ColMetaData dataMeta, QueryResultConf resultConf, long offset, long length) throws IOException {
        byte dataType = nextDataType();
        ResultSetValue value = readAsString(dataMeta, resultConf);
        if (value.isError() || value.getValue() == null || length <= 0) {
            return value;
        }

        String content = value.getValue();
        long charOffset = offset;
        long charLength = length;
        if (dataType == ResultType.Bytes) {
            charOffset = offset * 2;
            charLength = length * 2;
        }
        if (charOffset >= content.length()) {
            return ResultSetValue.of(value.isComplete(), value.isMask(), "", 0, value.getTotalSize());
        }

        long end = Math.min(content.length(), charOffset + charLength);
        String sub = content.substring((int) charOffset, (int) end);
        long moreSize = Math.max(0, value.getTotalSize() - end);
        return ResultSetValue.of(value.isComplete(), value.isMask(), sub, moreSize, value.getTotalSize());
    }

    private ResultSetValue peekValue() {
        if (this.currentRow == null || this.dataIndex >= this.currentRow.getValues().length) {
            return null;
        }
        return this.currentRow.getValues()[this.dataIndex];
    }

    @Override
    public void close() {

    }
}
