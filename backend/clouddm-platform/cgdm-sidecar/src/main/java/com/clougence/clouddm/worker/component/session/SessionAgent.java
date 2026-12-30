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
package com.clougence.clouddm.worker.component.session;

import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

import com.clougence.clouddm.api.console.sqlaudit.SqlStatus;
import com.clougence.clouddm.api.sidecar.session.execute.AsyncWaitResult;
import com.clougence.clouddm.api.sidecar.session.execute.StatusDTO;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.sdk.execute.meta.DsMetaService;
import com.clougence.clouddm.sdk.execute.resource.DsResourceManager;
import com.clougence.clouddm.sdk.execute.resultset.echo.Result;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultPhaseType;
import com.clougence.clouddm.sdk.execute.session.*;
import com.clougence.clouddm.sdk.execute.session.ResultBuilder.PhaseBuild;
import com.clougence.clouddm.sdk.execute.session.rdb.RdbIsolation;
import com.clougence.clouddm.worker.component.notify.SidecarSqlNotifyService;
import com.clougence.clouddm.worker.component.session.result.BatchBuild;
import com.clougence.clouddm.worker.component.session.result.DefaultResultBuilder;
import com.clougence.clouddm.worker.component.session.result.ResultListenerContainer;
import com.clougence.clouddm.worker.component.session.result.ResultListenerKey;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.StringUtils;
import com.clougence.utils.ThreadUtils;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public class SessionAgent implements Session {

    // service and config
    private final SidecarSqlNotifyService notifyService;
    private final Executor                queryExecutor;
    private final int                     maxIdleTimeSec;
    // status
    private final StatusDTO               statusMap;
    private volatile boolean              recycling;
    private final AtomicBoolean           running;
    // self
    private final Session                 session;
    private final Queue<Result>           resultCache;
    private final DefaultResultBuilder    resultBuilder;
    private final Queue<QueryBatch>       activeQueue = new ConcurrentLinkedQueue<>();
    private volatile QueryBatch           current     = null;
    private volatile QueryAudit           activeQueryAudit;

    public SessionAgent(Session session, SessionSupport ss, DsResourceManager rm, int maxIdleTimeSec){
        this.session = Objects.requireNonNull(session, "session is null.");
        this.resultCache = new ConcurrentLinkedQueue<>();
        this.notifyService = ss.getNotifyService();
        this.queryExecutor = rm.getExecutor(session.getDsConfig());
        this.maxIdleTimeSec = maxIdleTimeSec;
        this.statusMap = new StatusDTO();
        this.statusMap.setCreateTime(System.currentTimeMillis());
        this.statusMap.setMaxIdleTimeSec(maxIdleTimeSec);
        this.recycling = false;
        this.running = new AtomicBoolean(false);

        ResultListenerContainer container = new ResultListenerContainer();
        container.addListener(ResultListenerKey.RESULT_LISTENER, this::watchResult);
        container.addListener(ResultListenerKey.AUDIT_LISTENER, this::watchAudit);
        this.resultBuilder = new DefaultResultBuilder(this.session.getSessionId(), ss, container, this::recordQueryFailure);

        this.updateStatus();
    }

    private void watchResult(QueryRequest query, Result res) {
        this.resultCache.add(res);
        this.statusMap.setEventGoods(this.statusMap.getEventGoods() + 1);
    }

    private void recordQueryFailure(QueryRequest query, QueryFailure failure) {
        QueryAudit audit = this.activeQueryAudit;
        if (audit != null && audit.matches(query)) {
            audit.recordFailure(failure, null);
        }
    }

    private void watchAudit(QueryRequest query, Result res) {
        QueryAudit audit = this.activeQueryAudit;
        if (audit != null && audit.matches(query)) {
            audit.recordResult(res);
        }
    }

    // ---------------------------------------

    private void updateStatus() {
        try {
            this.statusMap.setCurCatalog(this.session.getMetaService().getCurrentCatalog());
            this.statusMap.setCurSchema(this.session.getMetaService().getCurrentSchema());
            this.statusMap.setAutoCommit(this.session.isAutoCommit());
            this.statusMap.setReadOnly(this.session.isReadOnly());
            this.statusMap.setIsolation(this.session.getIsolation());
            this.statusMap.setHasUnCommitted(this.session.hasUnCommitted());
            this.statusMap.setSqlParameters(this.session.getMetaService().getSqlParserParameters());
        } catch (Exception e) {
            log.error("Session update status failed.msg:{}", ExceptionUtils.getRootCauseMessage(e), e);
        }
    }

    public StatusDTO getSessionStatus() { return this.statusMap; }

    public boolean tryIdle() {
        synchronized (this.activeQueue) {
            long lastTime = Math.max(this.statusMap.getCreateTime(), this.statusMap.getLastRequestTime());
            long timeout = lastTime + (this.maxIdleTimeSec * 1000L);
            if (timeout > System.currentTimeMillis() || this.statusMap.isExecuting()) {
                return false;
            }

            this.recycling = true;
            return true;
        }
    }

    // ----------- begin for Query -----------

    private void batchPhase(String batchId, ResultPhaseType phase, long cost, QueryFailure failure) {
        if (!this.resultBuilder.isPending()) {
            return;
        }

        BatchBuild build = this.resultBuilder.newBatch(batchId);
        switch (phase) {
            case Before:
                build.onBegin();
                break;
            case After:
                build.onEnd(failure);
                break;
            case Cancel:
                build.onCancel();
                break;
            default:
                break;
        }

        build.collectCost(cost);
        build.finishRecord(true);
    }

    private void queryPhase(QueryRequest request, ResultPhaseType phase, long cost) {
        if (!this.resultBuilder.isPending()) {
            return;
        }

        PhaseBuild build = this.resultBuilder.newPhase(request);
        build.onPhase(phase);
        build.collectCost(cost);

        if (phase == ResultPhaseType.Before) {
            List<QueryArg> args = request.getQueryArgs();
            if (CollectionUtils.isEmpty(args)) {
                build.finishRecord(true, request.getQueryBody(), null);
            } else {
                build.finishRecord(true, request.getQueryBody() + " using args [" + StringUtils.join(args.toArray(), ", ") + "]", null);
            }
        } else if (phase == ResultPhaseType.After) {
            build.finishRecord(true);
        } else if (phase == ResultPhaseType.Cancel) {
            build.finishRecord(true);
        }
    }

    public File completedQueryFile(String resultId) {
        this.checkExecuting();
        return this.resultBuilder.completedQueryFile(resultId);
    }

    public void releaseQueryFiles() {
        this.resultBuilder.releaseQueryFiles();
    }

    public synchronized AsyncWaitResult submitQueries(String batchId, List<QueryRequest> queryRequest) {
        Objects.requireNonNull(batchId, "batchId is null.");
        AsyncWaitResult result = new AsyncWaitResult();
        result.setSessionId(this.session.getSessionId());

        if (this.recycling) {
            result.setSuccess(false);
            result.setMessage("The session has ended and been deleted.");
            return result;
        }

        if (queryRequest.isEmpty()) {
            this.batchPhase(batchId, ResultPhaseType.Before, 0, null);
            this.batchPhase(batchId, ResultPhaseType.After, 0, null);
            result.setSuccess(true);
            return result;
        } else {
            synchronized (this.activeQueue) {
                this.statusMap.setExecuting(true);
                for (QueryRequest request : queryRequest) {
                    request.setBatchId(batchId);
                }

                this.activeQueue.add(new QueryBatch(batchId, new LinkedList<>(queryRequest)));
                this.statusMap.setWaitBatchSize(this.activeQueue.size());
                this.statusMap.setWaitQuerySize(queryRequest.size());
            }

            try {
                if (this.running.compareAndSet(false, true)) {
                    this.asyncExecQuery();
                }

                result.setSuccess(true);
                return result;
            } catch (Exception e) {
                log.error("Failed to submit queries.msg:{}", ExceptionUtils.getRootCauseMessage(e), e);
                result.setSuccess(false);
                result.setMessage(e.getMessage());
                return result;
            }
        }
    }

    @Override
    public void cancel() {
        synchronized (this.activeQueue) {
            if (this.current != null) {
                this.current.setCanceled(true);
            }

            for (QueryBatch queryBatch : this.activeQueue) {
                queryBatch.setCanceled(true);
            }
        }

        if (this.session.isExecuting()) {
            ThreadUtils.safeSleep(200); // wait for auto exit
            if (this.session.isExecuting()) {
                this.session.cancel();
            }
        }
    }

    private QueryBatch getOrNextBatch() {
        synchronized (this.activeQueue) {
            if (this.current == null) {
                QueryBatch nextBatch = this.activeQueue.poll();
                if (nextBatch == null) {
                    // A submitter observing an idle session must also be able to start its executor.
                    this.running.set(false);
                    this.statusMap.setExecuting(false);
                    this.statusMap.setWaitBatchSize(0);
                    return null;
                }

                this.statusMap.setWaitBatchSize(this.activeQueue.size());
                this.statusMap.setWaitQuerySize(nextBatch.getRequests().size());
                this.current = nextBatch;
                nextBatch.setBeginTime(System.currentTimeMillis());
                this.batchPhase(this.current.getBatchId(), ResultPhaseType.Before, 0, null);
            } else if (this.current.getRequests().isEmpty()) {
                this.current = null;
                this.statusMap.setWaitQuerySize(0);
                return this.getOrNextBatch();
            }
        }
        return this.current;
    }

    private void asyncExecQuery() {
        this.queryExecutor.execute(this::doQuery);
    }

    private void doQuery() {
        QueryBatch batch = getOrNextBatch();
        if (batch == null) {
            return;
        }

        QueryRequest request = batch.pollRequest();
        QueryAudit audit = new QueryAudit(request);
        boolean fileOnly = request.getResultConf() != null && request.getResultConf().isFileOnly();
        this.resultBuilder.beginQuery(fileOnly ? batch::isCanceled : null);
        if (batch.isCanceled()) {
            this.resultBuilder.endQuery(false);
            audit.recordFailure(QueryFailure.CANCELED, null);
            this.finishAndContinue(batch, request, batch.getBeginTime(), ResultPhaseType.Cancel, audit);
            return;
        }

        long time = System.currentTimeMillis();
        this.activeQueryAudit = audit;
        try {
            this.queryPhase(request, ResultPhaseType.Before, 0);
            this.notifyService.beginForQuery(request, this.session.getSessionId());

            this.statusMap.setCurBatchId(request.getBatchId());
            this.statusMap.setCurQueryId(request.getQueryId());
            this.statusMap.setLastRequestTime(System.currentTimeMillis());
            this.session.executeQuery(request, this.resultBuilder);
        } catch (Throwable e) {
            audit.recordFailure(QueryFailure.fromException(e), ExceptionUtils.getRootCauseMessage(e));
        } finally {
            this.activeQueryAudit = null;
            if (this.resultBuilder.isCanceled()) {
                audit.recordFailure(QueryFailure.CANCELED, null);
            }
            this.resultBuilder.endQuery(audit.getFailure() == null);
            this.resultBuilder.getListenerContainer().enableAll();
            this.updateStatus();
        }

        this.finishAndContinue(batch, request, time, ResultPhaseType.After, audit);
    }

    private void finishAndContinue(QueryBatch batch, QueryRequest request, long time, ResultPhaseType phase, QueryAudit audit) {
        long endTime = System.currentTimeMillis();
        this.statusMap.setCurBatchId(null);
        this.statusMap.setCurQueryId(null);
        this.statusMap.setWaitQuerySize(this.statusMap.getWaitQuerySize() - 1);

        QueryFailure failure = audit.getFailure();
        if (failure != null && batch.getFailure() == null) {
            batch.setFailure(failure);
        }

        try {
            SqlStatus status = SqlStatus.FAILURE;
            if (failure == null) {
                status = this.session.isAutoCommit() ? SqlStatus.SUCCESS : SqlStatus.WAIT_CONFIRM;
            }

            String message = audit.getMessage();
            if (failure == QueryFailure.CANCELED && StringUtils.isBlank(message)) {
                message = "The query has been cancelled.";
            }

            this.notifyService.finishForQuery(request, this.session.getSessionId(), status, audit.getAffectLine(), this.resultBuilder.getQueryCount(), message);
        } catch (RuntimeException e) {
            log.error("Failed to cache SQL execution end, queryId=" + request.getQueryId(), e);
        }

        try {
            this.queryPhase(request, phase, endTime - time);
            if (batch.getRequests().isEmpty()) {
                this.batchPhase(batch.getBatchId(), ResultPhaseType.After, endTime - batch.getBeginTime(), batch.getFailure());
            }
        } finally {
            this.asyncExecQuery();
        }
    }

    //
    //
    //

    @Override
    public void close() throws Exception {
        try (Session closingSession = this.session) {
            try {
                this.cancel();
                if (closingSession.hasUnCommitted()) {
                    this.notifyService.rollbackSession(closingSession.getSessionId());
                }
            } finally {
                synchronized (this.activeQueue) {
                    this.resultBuilder.finished();
                }
            }
        }
    }

    // ----------- end for Query -----------
    //
    // ----------- begin for Session -----------

    public DsMetaService getMetaService() { return this.session.getMetaService(); }

    @Override
    public DataSourceConfig getDsConfig() { return this.session.getDsConfig(); }

    private void checkExecuting() {
        if (this.statusMap.isExecuting()) {
            throw new IllegalStateException("session '" + this.getSessionId() + "' is executing.");
        }
    }

    @Override
    public <V> V executeQuery(SessionCallback<V> callback) throws Exception {
        try {
            this.checkExecuting();
            return this.session.executeQuery(callback);
        } finally {
            this.updateStatus();
        }
    }

    public void commit() {
        try {
            this.checkExecuting();
            this.session.commit();
            this.notifyService.confirmSession(this.session.getSessionId());
        } finally {
            this.updateStatus();
        }
    }

    public void rollback() {
        try {
            this.checkExecuting();
            this.session.rollback();
            this.notifyService.rollbackSession(this.session.getSessionId());
        } finally {
            this.updateStatus();
        }
    }

    public void setAutoCommit(boolean autoCommit) {
        try {
            this.checkExecuting();
            boolean originalAutoCommit = this.session.isAutoCommit();
            boolean hasUnCommitted = this.session.hasUnCommitted();
            this.session.setAutoCommit(autoCommit);
            if (originalAutoCommit && !autoCommit) {
                this.notifyService.startTransaction(this.session.getSessionId());
            } else if (!originalAutoCommit && autoCommit && hasUnCommitted) {
                this.notifyService.confirmSession(this.session.getSessionId());
            }
        } finally {
            this.updateStatus();
        }
    }

    public void setIsolation(RdbIsolation isolation) {
        try {
            this.checkExecuting();
            this.session.setIsolation(isolation);
        } finally {
            this.updateStatus();
        }
    }

    public void setReadOnly(boolean readOnly) {
        try {
            this.checkExecuting();
            this.session.setReadOnly(readOnly);
        } finally {
            this.updateStatus();
        }
    }

    public void setCurrentCatalog(String catalog) {
        try {
            this.checkExecuting();
            this.session.setCurrentCatalog(catalog);
        } finally {
            this.updateStatus();
        }
    }

    public void setCurrentSchema(String schema) {
        try {
            this.checkExecuting();
            this.session.setCurrentSchema(schema);
        } finally {
            this.updateStatus();
        }
    }

    public String getSessionId() { return this.session.getSessionId(); }

    public String getCurrentQueryId() { return this.statusMap.getCurQueryId(); }

    public long getLastQueryTime() { return this.statusMap.getLastRequestTime(); }

    public boolean isExecuting() { return this.statusMap.isExecuting(); }

    public boolean isAutoCommit() { return this.statusMap.isAutoCommit(); }

    public boolean isReadOnly() { return this.statusMap.isReadOnly(); }

    public RdbIsolation getIsolation() { return this.statusMap.getIsolation(); }

    public boolean hasUnCommitted() {
        return this.statusMap.isHasUnCommitted();
    }

    // ----------- end for Session -----------
    //
    // ----------- begin for Result -----------

    public List<Result> popList() {
        if (this.resultCache.isEmpty()) {
            return Collections.emptyList();
        }

        List<Result> result = new ArrayList<>();
        while (!this.resultCache.isEmpty()) {
            result.add(this.resultCache.poll());
        }

        this.statusMap.setEventGoods(this.resultCache.size());
        return result;
    }

    public boolean hasMore() {
        return !this.resultCache.isEmpty();
    }

    // ----------- end for Result -----------

    @Override
    public void executeQuery(QueryRequest query, ResultBuilder rb) {
        throw new UnsupportedOperationException("SessionAgent not support");
    }

    @Override
    public void addCloseListener(SessionCloseListener closeListener) {
        throw new UnsupportedOperationException("SessionAgent not support");
    }
}
