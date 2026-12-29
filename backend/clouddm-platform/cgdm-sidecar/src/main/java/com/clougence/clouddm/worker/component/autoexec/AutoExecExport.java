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
package com.clougence.clouddm.worker.component.autoexec;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import com.clougence.clouddm.api.console.autoexec.ExportFormat;
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecExportFile;
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecPhase;
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecProgress;
import com.clougence.clouddm.api.sidecar.session.execute.AsyncWaitResult;
import com.clougence.clouddm.api.sidecar.session.execute.ResultPhaseOfBatch;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.execute.resultset.echo.*;
import com.clougence.clouddm.sdk.execute.resultset.file.DmFileType;
import com.clougence.clouddm.sdk.execute.resultset.file.FileFormatConvert;
import com.clougence.clouddm.sdk.execute.session.MessageLevel;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.service.secrules.Requester;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;
import com.clougence.clouddm.worker.component.autoexec.storage.ExportFileInfo;
import com.clougence.clouddm.worker.component.autoexec.storage.ExportStorage;
import com.clougence.clouddm.worker.component.autoexec.storage.ExportWriteSession;
import com.clougence.clouddm.worker.component.session.SessionAgent;
import com.clougence.utils.ThreadUtils;

/** One statement attempt. The session owns its typed result until conversion finishes. */
final class AutoExecExport {
    private final SessionAgent               session;
    private final BooleanSupplier            paused;
    private final String                     batchId;
    private final String                     queryId;
    private final long                       started = System.nanoTime();
    private final int                        timeoutSec;
    private final long                       timeout;
    private final Consumer<AutoExecProgress> reportProgress;
    private AutoExecPhase                    phase   = AutoExecPhase.QUERYING;
    private long                             processedRows;
    private ResultSetMeta                    metadata;
    private ResultSet                        rows;
    private boolean                          completed;

    AutoExecExport(SessionAgent session, BooleanSupplier paused, String batchId, QueryRequest request, Consumer<AutoExecProgress> reportProgress){
        this.session = session;
        this.paused = paused;
        this.batchId = batchId;
        this.queryId = request.getQueryId();
        this.timeoutSec = request.getResultConf().getQueryTimeoutSec();
        this.timeout = TimeUnit.SECONDS.toNanos(this.timeoutSec);
        this.reportProgress = reportProgress;
    }

    long getRowCount() { return rows.getFetchCount(); }

    AutoExecExportFile execute(QueryRequest request, ExportFormat format, ExportStorage storage) throws IOException {
        if (request.getRequester() != Requester.TICKET || !Set.of(SplitQueryType.SELECT).equals(request.getQueryTypes()) || !request.getResultConf().isFileOnly()) {
            throw new IOException("Expected a file-only ticket SELECT");
        }

        FileFormatConvert converter = PluginManager.findSpi(FileFormatConvert.class, format.getMimeType());
        if (converter == null) {
            throw new IOException("Missing ticket export converter: " + format);
        }

        // Reserve an export slot before the query starts producing temporary data.
        try (ExportWriteSession writer = storage.create()) {
            checkActive();
            query(request);
            File source = session.completedQueryFile(rows.getResultId());
            long expected = rows.getFetchCount();
            phase = AutoExecPhase.CONVERTING;
            processedRows = 0;
            reportProgress.accept(AutoExecProgress.rows(queryId, batchId, AutoExecPhase.CONVERTING, 0, expected));
            long converted = converter.convertToStream(batchId, DmFileType.ResultSet, source, writer.outputStream(), (message, from, to, current) -> {
                processedRows = current;
                checkActive();
                reportProgress.accept(AutoExecProgress.rows(queryId, batchId, AutoExecPhase.CONVERTING, current, expected));
            }, null);

            if (converted != expected) {
                throw new IOException("Export row count mismatch: expected " + expected + ", converted " + converted);
            }
            phase = AutoExecPhase.PUBLISHING;
            processedRows = converted;
            checkActive();
            reportProgress.accept(AutoExecProgress.rows(queryId, batchId, AutoExecPhase.PUBLISHING, converted, expected));
            ExportFileInfo file = writer.publish();
            return new AutoExecExportFile(batchId, file.storageType(), file.fileKey(), file.fileSize(), file.fileSha256(), file.expireTimeMs());
        } finally {
            session.releaseQueryFiles();
        }
    }

    private void query(QueryRequest request) throws IOException {
        AsyncWaitResult submitted = session.submitQueries(batchId, List.of(request));
        if (!submitted.isSuccess()) {
            throw new IOException(submitted.getMessage());
        }

        try {
            do {
                checkActive();
                for (Result result : session.popList()) {
                    accept(result);
                }

                if (session.isExecuting()) {
                    ThreadUtils.safeSleep(20);
                }
            } while (session.isExecuting() || session.hasMore());
        } catch (IOException e) {
            // Drain a cancelled batch before a retry. Never reuse a session with a stuck driver.
            if (session.isExecuting()) {
                try {
                    session.cancel();
                } catch (RuntimeException cancelFailure) {
                    e.addSuppressed(cancelFailure);
                }
            }

            long cancelTime = System.nanoTime();
            while (session.isExecuting() && System.nanoTime() - cancelTime < TimeUnit.SECONDS.toNanos(5)) {
                ThreadUtils.safeSleep(20);
            }

            session.popList();
            throw e;
        }

        checkActive();
        if (!completed || metadata == null || rows == null || !metadata.getResultId().equals(rows.getResultId()) || metadata.getCacheFileFormat() != DmFileType.ResultSet
            || metadata.getColumnList().isEmpty()) {
            throw new IOException("Missing or incomplete ticket query result");
        }
    }

    private void accept(Result result) throws IOException {
        if (!batchId.equals(result.getBatchId())) {
            throw new IOException("Unexpected query batch");
        }

        if (result instanceof ResultPhaseOfBatch phase) {
            if (phase.getFailure() != null) {
                throw new IOException(phase.getFailure().name());
            }

            completed = phase.getPhaseType() == ResultPhaseType.After && phase.isSuccess();
            return;
        }

        if (!queryId.equals(result.getQueryId())) {
            throw new IOException("Unexpected query result");
        }

        if (!result.isSuccess() || result instanceof ResultMessage message && message.getLevel() == MessageLevel.Error) {
            throw new IOException(result.getMessage() == null ? "Ticket export query failed" : result.getMessage());
        }

        if (result instanceof ResultSetMeta meta && metadata == null) {
            metadata = meta;
        } else if (result instanceof ResultSetCount count) {
            processedRows = count.getFetchCount();
            reportProgress.accept(AutoExecProgress.rows(queryId, batchId, AutoExecPhase.QUERYING, count.getFetchCount(), null));
        } else if (result instanceof ResultSet data && rows == null) {
            rows = data;
            processedRows = data.getFetchCount();
        } else if (result instanceof ResultCount || result instanceof ResultSetMeta || result instanceof ResultSet) {
            throw new IOException("Ticket export requires exactly one result set");
        }
    }

    private void checkActive() throws InterruptedIOException {
        if (paused.getAsBoolean() || Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException("Ticket export cancelled");
        }

        if (timeout > 0 && System.nanoTime() - started >= timeout) {
            long elapsedSec = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started);
            throw new InterruptedIOException(formatTimeoutMessage(elapsedSec));
        }
    }

    private String formatTimeoutMessage(long elapsedSec) {
        return "Ticket export timed out (phase=" + phase.name() + ", elapsed=" + elapsedSec + "s, timeout=" + timeoutSec + "s, processedRows=" + processedRows
               + "). You can adjust the datasource advanced option \"Task timeout\" (查询超时(任务)) and click \"Retry\".";
    }
}
