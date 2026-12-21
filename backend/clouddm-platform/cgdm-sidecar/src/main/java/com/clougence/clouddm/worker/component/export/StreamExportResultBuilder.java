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

import java.io.File;
import java.io.IOException;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;

import com.clougence.clouddm.sdk.execute.resultset.echo.ResultPhaseType;
import com.clougence.clouddm.sdk.execute.resultset.file.DmFileType;
import com.clougence.clouddm.sdk.execute.resultset.file.FileFormatConvert;
import com.clougence.clouddm.sdk.execute.resultset.file.FileFormatConvertReport;
import com.clougence.clouddm.sdk.execute.session.MessageLevel;
import com.clougence.clouddm.sdk.execute.session.QueryFailure;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.ResultBuilder;
import com.clougence.clouddm.sdk.execute.session.ResultColMeta;

public class StreamExportResultBuilder implements ResultBuilder {

    private static final int         QUEUE_CAPACITY = 32;

    private final QueryRequest       query;
    private final String             exportId;
    private final FileFormatConvert  convert;
    private final String             option;
    private final File               dstFile;
    private final Logger             logger;
    private final FileFormatConvertReport report;
    private final BlockingQueue<Object> queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private final AtomicBoolean      inputFinished = new AtomicBoolean(false);
    private final AtomicLong         rowCount = new AtomicLong(0);
    private volatile boolean         aborted;
    private volatile boolean         consumerStopped;
    private volatile Throwable       convertError;
    private volatile Long            convertTotal;
    private volatile String          failureMessage;
    private Thread                   convertThread;
    private StreamResultReader       streamReader;

    public StreamExportResultBuilder(QueryRequest query, String exportId, FileFormatConvert convert, String option, File dstFile, Logger logger,
                                     FileFormatConvertReport report){
        this.query = query;
        this.exportId = exportId;
        this.convert = convert;
        this.option = option;
        this.dstFile = dstFile;
        this.logger = logger;
        this.report = report;
    }

    @Override
    public String newResultId(QueryRequest query) {
        return "export_" + query.getQueryId() + "_1";
    }

    @Override
    public ResultBuilder.PhaseBuild newPhase(QueryRequest query) {
        return new StreamExportSimpleBuild(this);
    }

    @Override
    public ResultBuilder.PhaseBuild newPhase(QueryRequest query, String resultId) {
        return new StreamExportSimpleBuild(this);
    }

    @Override
    public ResultBuilder.ResultSetMetaBuild newResultMeta(QueryRequest query, String resultId) {
        return new StreamExportMetaBuild(this);
    }

    @Override
    public ResultBuilder.ResultCountBuild newResultCount(QueryRequest query) {
        recordFailure("Export query did not return a result set.");
        return new StreamExportSimpleBuild(this);
    }

    @Override
    public ResultBuilder.ResultOutputBuild newOutput(QueryRequest query) {
        return new StreamExportSimpleBuild(this);
    }

    @Override
    public ResultBuilder.ResultMessageBuild newMessage(QueryRequest query) {
        return new StreamExportSimpleBuild(this);
    }

    @Override
    public void reportQueryFailure(QueryRequest query, QueryFailure failure) {
        recordFailure(failure == null ? "Export query failed." : failure.name());
    }

    @Override
    public void finished() {

    }

    public ResultBuilder.ResultSetRowsBuild startResult(Map<String, ResultColMeta> rowMeta) throws SQLException {
        if (this.convertThread != null) {
            throw new SQLException("Multiple result sets are not supported by streaming export.");
        }
        StreamRowValueReader valueReader = new StreamRowValueReader(this.exportId, this.query, rowMeta);
        this.streamReader = new StreamResultReader(this.query, valueReader.getMetadata(), this.queue);
        long bytesLimit = this.query.getResultConf() == null ? 0 : this.query.getResultConf().getFetchResultSetBytesLimit();
        this.convertThread = new Thread(() -> runConvert(valueReader), "export-convert-" + this.exportId);
        this.convertThread.setDaemon(true);
        this.convertThread.start();
        return new StreamExportRowsBuild(this, valueReader, bytesLimit);
    }

    private void runConvert(StreamRowValueReader valueReader) {
        try {
            this.convertTotal = this.convert
                .convertStream(this.exportId, DmFileType.ResultSet, this.query, valueReader.getMetadata(), this.streamReader, this.dstFile, this.logger, this.report, this.option);
            if (!this.inputFinished.get()) {
                this.consumerStopped = true;
                this.aborted = true;
                this.queue.clear();
            }
        } catch (Throwable e) {
            this.convertError = e;
            this.aborted = true;
            this.queue.clear();
        }
    }

    public void putRow(StreamRowData row) throws IOException {
        while (!this.aborted) {
            try {
                if (this.queue.offer(row, 100, TimeUnit.MILLISECONDS)) {
                    return;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Export interrupted", e);
            }
        }
        Throwable cause = this.convertError;
        if (this.consumerStopped) {
            throw new IOException("Export rows limit reached.");
        }
        String message = cause == null ? "Export cancelled." : cause.getMessage();
        throw new IOException(message, cause);
    }

    public long finish() throws IOException {
        if (this.convertThread == null) {
            if (this.failureMessage != null) {
                throw new IOException(this.failureMessage);
            }
            throw new IOException("Export query did not return a result set.");
        }

        if (!this.consumerStopped) {
            signalInputEnd();
        }
        joinConvertThread();
        if (this.convertError != null) {
            throw new IOException(this.convertError.getMessage(), this.convertError);
        }
        if (this.consumerStopped) {
            if (this.convertTotal == null) {
                throw new IOException("Export convert did not finish.");
            }
            return this.convertTotal;
        }
        if (this.failureMessage != null) {
            throw new IOException(this.failureMessage);
        }
        if (this.convertTotal == null) {
            throw new IOException("Export convert did not finish.");
        }
        return this.convertTotal;
    }

    private void signalInputEnd() throws IOException {
        if (!this.inputFinished.compareAndSet(false, true)) {
            return;
        }
        while (!this.aborted) {
            try {
                if (this.queue.offer(StreamResultReader.END, 100, TimeUnit.MILLISECONDS)) {
                    return;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Export interrupted", e);
            }
        }
    }

    private void joinConvertThread() throws IOException {
        try {
            this.convertThread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Export interrupted", e);
        }
    }

    public void abort() {
        this.aborted = true;
        this.queue.clear();
        if (this.convertThread != null) {
            this.queue.offer(StreamResultReader.END);
            try {
                this.convertThread.join(10_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (this.convertThread.isAlive()) {
                this.convertThread.interrupt();
            }
        }
    }

    public void recordFailure(String message) {
        if (this.consumerStopped) {
            return;
        }
        if (this.failureMessage == null) {
            this.failureMessage = message;
        }
    }

    public void incrementRowCount() {
        this.rowCount.incrementAndGet();
    }

    public long getRowCount() {
        return this.rowCount.get();
    }

    public ResultBuilder.ResultSetRowCountUpdateBuild newRowCountUpdate() {
        return new StreamExportSimpleBuild(this);
    }

    public void receivePhase(ResultPhaseType type) {
        if (type == ResultPhaseType.Cancel) {
            recordFailure("Export query was cancelled.");
        }
    }

    public void receiveMessage(MessageLevel level, String message) {
        if (level == MessageLevel.Error && !this.consumerStopped) {
            recordFailure(message);
        }
    }
}
