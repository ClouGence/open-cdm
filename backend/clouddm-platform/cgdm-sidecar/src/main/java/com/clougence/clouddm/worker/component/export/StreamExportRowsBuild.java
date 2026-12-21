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

import com.clougence.clouddm.sdk.execute.resultset.echo.ResultSetValue;
import com.clougence.clouddm.sdk.execute.session.ResultBuilder;

public class StreamExportRowsBuild implements ResultBuilder.ResultSetRowsBuild {

    private final StreamExportResultBuilder owner;
    private final StreamRowValueReader      valueReader;
    private final long                      bytesLimit;
    private long                            totalBytes;

    public StreamExportRowsBuild(StreamExportResultBuilder owner, StreamRowValueReader valueReader, long bytesLimit){
        this.owner = owner;
        this.valueReader = valueReader;
        this.bytesLimit = bytesLimit;
    }

    @Override
    public void receiveRow(boolean silent, ResultSet rs) throws SQLException, IOException {
        ResultSetValue[] values = this.valueReader.readRow(rs);
        long rowBytes = 0;
        for (ResultSetValue value : values) {
            if (value != null) {
                rowBytes += value.getTotalSize();
            }
        }
        this.totalBytes += rowBytes;
        if (this.bytesLimit > 0 && this.totalBytes > this.bytesLimit) {
            throw new IOException("Export result size limit " + this.bytesLimit + " bytes exceeded.");
        }

        this.owner.putRow(new StreamRowData(this.valueReader.getDataTypes(), values));
        this.owner.incrementRowCount();
    }

    @Override
    public void receiveRow(boolean silent, Map<String, Object> rs) throws IOException {
        throw new IOException("Map result rows are not supported by streaming export.");
    }

    @Override
    public void collectMetric(int fetchCount) {

    }

    @Override
    public long dataSize() {
        return this.totalBytes;
    }

    @Override
    public void finishAndContinue() {

    }

    @Override
    public void finishAndSilent(boolean success) {
        if (!success) {
            this.owner.recordFailure("Export query failed.");
        }
    }

    @Override
    public ResultBuilder.ResultSetRowCountUpdateBuild newRowCountUpdate() {
        return this.owner.newRowCountUpdate();
    }

    @Override
    public void flushData() {

    }

    @Override
    public void collectCost(long costTimeMs) {

    }

    @Override
    public void finishRecord(boolean success) {
        if (!success) {
            this.owner.recordFailure("Export query failed.");
        }
    }

    @Override
    public void finishRecord(boolean success, String message, Throwable e) {
        if (!success) {
            String failure = message;
            if (failure == null && e != null) {
                failure = e.getMessage();
            }
            this.owner.recordFailure(failure == null ? "Export query failed." : failure);
        }
    }
}
