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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.LongConsumer;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.component.resultfile.ResultSetOutputStream;
import com.clougence.clouddm.sdk.execute.resultset.echo.ReceiveMode;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultSetMeta;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultType;
import com.clougence.clouddm.sdk.execute.resultset.file.DmFileType;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.ResultBuilder.ResultSetMetaBuild;
import com.clougence.clouddm.sdk.execute.session.ResultBuilder.ResultSetRowsBuild;
import com.clougence.clouddm.sdk.execute.session.ResultColMeta;
import com.clougence.clouddm.sdk.execute.session.result.ReaderOptions;
import com.clougence.clouddm.sdk.execute.session.result.fetcher.ValueFetcherContext;
import com.clougence.clouddm.worker.component.session.SessionSupport;
import com.clougence.clouddm.worker.component.session.storage.ResultStorage;
import com.clougence.clouddm.worker.component.session.storage.RowStorage;
import com.clougence.utils.HashUtils;
import com.clougence.utils.JsonUtils;

import lombok.extern.slf4j.Slf4j;

@Slf4j
class ImplResultSetMetaBuild extends AbstractResultBuild<ResultSetMeta> implements ResultSetMetaBuild {

    private final QueryRequest         query;
    private final ReaderOptions        options;
    private final SessionSupport       ss;
    private final LongConsumer         rowCountCollector;
    private final DefaultResultBuilder owner;
    private final long                 resultBytesLimit;
    private final String               cacheName;
    private final String               columnIdPrefix;
    private ResultSetRowsBuild         resultBuild;

    public ImplResultSetMetaBuild(String resultId, String sessionID, QueryRequest query, ResultListenerContainer listeners, //
                                  SessionSupport ss, LongConsumer rowCountCollector, DefaultResultBuilder owner){
        super(resultId, sessionID, query, listeners);
        this.query = query;
        this.ss = ss;
        this.rowCountCollector = rowCountCollector;
        this.owner = owner;

        this.options = new ReaderOptions();
        this.options.setColumnBytesLimit(query.getResultConf().getFetchColumnBytesLimit());
        this.options.setElementBytesLimit(query.getResultConf().getFetchElementBytesLimit());
        long resultLimit = query.getResultConf().getFetchResultSetBytesLimit();
        if (query.getResultConf().isFileOnly()) {
            this.columnIdPrefix = UUID.randomUUID().toString();
            this.cacheName = ResultStorage.TICKET_DIRECTORY + "/" + columnIdPrefix + ".dat";
            this.options.setTempPath(new File(GlobalConfUtils.getAppDataHome(), ResultStorage.TICKET_DIRECTORY).getPath());
            this.options.setCancellation(owner::isCanceled);
            // A LOB or an array can spill to disk before it reaches the result writer.
            if (resultLimit < 0) {
                resultLimit = Long.MAX_VALUE;
            }

            if (options.getColumnBytesLimit() < 0 || options.getColumnBytesLimit() > resultLimit) {
                options.setColumnBytesLimit(resultLimit);
            }

            if (options.getElementBytesLimit() < 0 || options.getElementBytesLimit() > options.getColumnBytesLimit()) {
                options.setElementBytesLimit(options.getColumnBytesLimit());
            }
        } else {
            this.columnIdPrefix = resultId;
            this.cacheName = ("results" + File.separator + resultId + ".dat").toLowerCase();
            this.options.setTempPath(GlobalConfUtils.getTempDataHome());
        }
        this.resultBytesLimit = resultLimit;
        this.options.setDataFormat(query.getResultConf().getDataFormat());
        this.options.setTimeFormat(query.getResultConf().getTimeFormat());
        this.options.setDataTimeFormat(query.getResultConf().getDataTimeFormat());
        this.options.setTimeWithZoneFormat(query.getResultConf().getTimeWithZoneFormat());
        this.options.setDataTimeWithZoneFormat(query.getResultConf().getDataTimeWithZoneFormat());
    }

    private void resetCurrent() {
        this.resultBuild = null;
    }

    @Override
    protected ResultSetMeta createResult() {
        ResultSetMeta r = new ResultSetMeta();
        r.setResultType(ResultType.ResultSetMeta);
        r.setColumnList(new LinkedList<>());
        r.setColumnType(new LinkedList<>());
        r.setValueTypes(new LinkedList<>());
        return r;
    }

    @Override
    protected void initResult(ResultSetMeta result) {
        ReceiveMode receiveMode = this.query.getResultConf().getReceiveMode();
        boolean useResultCache = this.query.getResultConf().isCacheResult();

        if (useResultCache) {
            String localWsn = this.ss.getLocalWsn();
            String cacheFileUri = "wsn://" + localWsn + "/" + cacheName;
            result.setCacheFilePath(cacheName);
            result.setCacheFileUri(cacheFileUri);
        }

        result.setCacheFileFormat(DmFileType.ResultSet);
        result.setReceiveMode(receiveMode);
    }

    @Override
    public void setRefreshOnProgress(boolean refreshOnProgress) {
        this.get().setRefreshOnProgress(refreshOnProgress && !query.getResultConf().isFileOnly());
    }

    @Override
    public ResultSetRowsBuild receiveMeta(Map<String, ResultColMeta> rowMeta) throws IOException {
        if (this.resultBuild == null) {
            List<ValueFetcherContext> metaCtx = new ArrayList<>();

            // metadata and fetcher 
            for (String colName : rowMeta.keySet()) {
                ResultColMeta m = rowMeta.get(colName);
                String vfcId = columnIdPrefix + "_" + HashUtils.fnvHash(colName);
                metaCtx.add(new ValueFetcherContext(vfcId, m, this.options));

                this.get().getColumnList().add(m.getMeta().getColumn());
                this.get().getColumnType().add(m.getMeta().getColumnType());
                this.get().getValueTypes().add(m.getFetcher() == null ? null : m.getFetcher().getType());
            }

            // init storage
            boolean useResultCache = this.query.getResultConf().isCacheResult();
            long columnBytesLimit = this.query.getResultConf().getFetchColumnBytesLimit();
            int displayChars = this.query.getResultConf().getDisplayChars();
            ResultStorage storage = new ResultStorage(this.get().getResultId(), resultBytesLimit, columnBytesLimit, displayChars);

            if (useResultCache) {
                String cacheFilePath = this.get().getCacheFilePath();
                File cacheFile = this.ss.getFileService().createFileObject(cacheFilePath, false);
                storage.init(this.ss.getFileService(), cacheFilePath, cacheFile);
                try {
                    writeMetaData(storage, metaCtx);
                } catch (IOException | RuntimeException e) {
                    storage.free();
                    throw e;
                }
            } else {
                storage.init();
            }

            String resultId = this.get().getResultId();
            String sessionId = this.get().getSessionId();
            if (query.getResultConf().isFileOnly()) {
                owner.trackQueryFile(storage);
                this.resultBuild = new FileOnlyResultSetRowsBuild(resultId, sessionId, query, listeners, storage, metaCtx, options, rowCountCollector);
            } else {
                ImplResultSetRowsBuild rows = new ImplResultSetRowsBuild(resultId, sessionId, this.query, this.listeners, this.ss, storage, metaCtx, this.rowCountCollector);
                rows.initBuild();
                this.resultBuild = rows;
            }
        }

        return this.resultBuild;
    }

    private void writeMetaData(ResultStorage storage, List<ValueFetcherContext> metaCtx) throws IOException {
        // write meta
        try (RowStorage row = storage.nextRsRow()) {
            // -- write query
            ResultSetOutputStream out = row.getOutput();
            out.writeString((byte) 0, JsonUtils.toJson(this.query), StandardCharsets.UTF_8);
        }
        try (RowStorage row = storage.nextRsRow()) {
            // -- write colMeta
            ResultSetOutputStream out = row.getOutput();
            for (ValueFetcherContext ctx : metaCtx) {
                out.writeString((byte) 0, JsonUtils.toJson(ctx.getMeta().getMeta()), StandardCharsets.UTF_8);
            }
        }
    }

    @Override
    public void finishRecord(boolean success) {
        this.resetCurrent();
        super.finishRecord(success);
    }

    @Override
    public void finishRecord(boolean success, String message, Throwable e) {
        this.resetCurrent();
        super.finishRecord(success, message, e);
    }
}
