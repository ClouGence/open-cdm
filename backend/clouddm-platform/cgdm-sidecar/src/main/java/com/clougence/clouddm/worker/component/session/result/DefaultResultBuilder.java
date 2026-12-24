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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

import com.clougence.clouddm.sdk.execute.session.QueryFailure;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.ResultBuilder;
import com.clougence.clouddm.worker.component.session.SessionSupport;
import com.clougence.clouddm.worker.component.session.storage.ResultStorage;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public class DefaultResultBuilder implements ResultBuilder {

    private final AtomicBoolean                          finished   = new AtomicBoolean(false);
    private final AtomicInteger                          resultIdx  = new AtomicInteger();
    private final String                                 sessionId;
    private final ResultListenerContainer                listeners;
    private final SessionSupport                         ss;
    private final BiConsumer<QueryRequest, QueryFailure> failureListener;
    private volatile AtomicLong                          queryCount = new AtomicLong();
    private final List<ResultStorage>                    queryFiles = new ArrayList<>();
    private BooleanSupplier                              canceled;

    public DefaultResultBuilder(String sessionId, SessionSupport ss, ResultListenerContainer listeners, BiConsumer<QueryRequest, QueryFailure> failureListener){
        this.sessionId = sessionId;
        this.listeners = listeners;
        this.ss = ss;
        this.failureListener = failureListener;
    }

    public boolean isPending() { return !this.finished.get(); }

    public ResultListenerContainer getListenerContainer() { return listeners; }

    // A file-only consumer must finish reading before submitting the next statement on this session.
    public synchronized void beginQuery(BooleanSupplier canceled) {
        releaseQueryFiles();
        this.canceled = canceled;
        this.queryCount = new AtomicLong();
    }

    @Override
    public boolean isCanceled() {
        return canceled != null && (finished.get() || canceled.getAsBoolean());
    }

    void trackQueryFile(ResultStorage storage) {
        queryFiles.add(storage);
    }

    public synchronized void endQuery(boolean success) {
        canceled = null;
        if (!success || finished.get()) {
            releaseQueryFiles();
        }
    }

    public synchronized File completedQueryFile(String resultId) {
        if (canceled != null || queryFiles.size() != 1) {
            throw new IllegalStateException("Expected one completed query result file");
        }

        return queryFiles.get(0).resultFile(resultId);
    }

    public synchronized void releaseQueryFiles() {
        if (canceled != null) {
            // An active file writer owns cleanup until endQuery.
            return;
        }

        queryFiles.forEach(ResultStorage::free);
        queryFiles.clear();
    }

    public long getQueryCount() { return this.queryCount.get(); }

    private void checkStatus() {
        if (this.finished.get()) {
            throw new IllegalStateException("the query has finish.");
        }
    }

    @Override
    public synchronized void finished() {
        this.finished.set(true);
        if (canceled == null) {
            releaseQueryFiles();
        }
    }

    @Override
    public String newResultId(QueryRequest query) {
        return "r_" + this.sessionId + "_" + query.getQueryId() + "_" + this.resultIdx.incrementAndGet();
    }

    @Override
    public PhaseBuild newPhase(QueryRequest query) {
        this.checkStatus();
        ImplPhaseBuild build = new ImplPhaseBuild(null, this.sessionId, query, this.listeners);
        build.initBuild();
        return build;
    }

    @Override
    public PhaseBuild newPhase(QueryRequest query, String resultId) {
        this.checkStatus();
        ImplPhaseBuild build = new ImplPhaseBuild(resultId, this.sessionId, query, this.listeners);
        build.initBuild();
        return build;
    }

    @Override
    public ResultSetMetaBuild newResultMeta(QueryRequest query, String resultId) {
        this.checkStatus();

        AtomicLong executionQueryCount = this.queryCount;
        ImplResultSetMetaBuild build = new ImplResultSetMetaBuild(resultId, this.sessionId, query, this.listeners, this.ss, executionQueryCount::addAndGet, this);
        build.initBuild();
        return build;
    }

    @Override
    public ResultCountBuild newResultCount(QueryRequest query) {
        this.checkStatus();
        ImplResultCountBuild build = new ImplResultCountBuild(null, this.sessionId, query, this.listeners);
        build.initBuild();
        return build;
    }

    @Override
    public ResultOutputBuild newOutput(QueryRequest query) {
        this.checkStatus();
        ImplResultOutputBuild build = new ImplResultOutputBuild(null, this.sessionId, query, this.listeners);
        build.initBuild();
        return build;
    }

    @Override
    public ResultMessageBuild newMessage(QueryRequest query) {
        this.checkStatus();
        ImplResultMessageBuild build = new ImplResultMessageBuild(null, this.sessionId, query, this.listeners);
        build.initBuild();
        return build;
    }

    @Override
    public void reportQueryFailure(QueryRequest query, QueryFailure failure) {
        this.failureListener.accept(query, failure);
    }

    public BatchBuild newBatch(String batchId) {
        this.checkStatus();
        ImplBatchBuild build = new ImplBatchBuild(null, this.sessionId, batchId, this.listeners);
        build.initBuild();
        return build;
    }
}
