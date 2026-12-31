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
package com.clougence.clouddm.sdk.execute.session.rdb;

import java.io.IOException;
import java.sql.*;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.base.metadata.ds.ColMetaData;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.sdk.execute.meta.DsMetaService;
import com.clougence.clouddm.sdk.execute.resource.DsResourceManager;
import com.clougence.clouddm.sdk.execute.resultset.echo.ReceiveMode;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultPhaseType;
import com.clougence.clouddm.sdk.execute.session.*;
import com.clougence.clouddm.sdk.execute.session.ResultBuilder.*;
import com.clougence.clouddm.sdk.execute.session.result.ColReader;
import com.clougence.clouddm.sdk.execute.session.result.fetcher.ValueFetcher;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;
import com.clougence.drivers.DsObject;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.StringUtils;
import com.clougence.utils.io.IOUtils;

import lombok.extern.slf4j.Slf4j;

/**
 * @author bucketli 2022/2/17 17:02:59
 */
@Slf4j
public class DefaultRdbSession extends AbstractDsSession implements Session, KillCurrentQueryAble {

    protected final DsObject<Connection> dsObject;
    protected final AtomicBoolean        rdbCancelSignal;
    protected boolean                    rdbAutoCommit;
    protected boolean                    rdbReadOnly;
    protected RdbIsolation               rdbIsolation;
    protected boolean                    rdbHasUnCommitted;
    private ColReader                    colReader;
    // status
    private String                       rdbConnectionId;
    private long                         rdbLastTestTime;

    public DefaultRdbSession(String newSessionId, DataSourceConfig dsConfig, DsObject<Connection> dsObject, SessionHook sessionHook){
        super(newSessionId, dsConfig, sessionHook);
        this.dsObject = dsObject;
        this.dsObject.addCloseListener(this::triggerCloseListener);
        this.rdbCancelSignal = new AtomicBoolean(false);
    }

    @Override
    public void initSession(DsResourceManager rm, SessionContextDTO initContextDTO) throws Exception {
        super.initSession(rm, initContextDTO);

        Connection conn = this.dsObject.getTarget();

        this.colReader = rdbHook().createColReader();
        this.rdbConnectionId = getCurrentQueryId();
        this.rdbCancelSignal.set(false);
        this.rdbAutoCommit = this.rdbHook().isAutoCommit(conn);
        this.rdbReadOnly = this.rdbHook().isReadOnly(conn);
        this.rdbIsolation = this.rdbHook().getIsolation(conn);
        this.rdbHasUnCommitted = false;
        this.rdbLastTestTime = DmTime.millis();
    }

    public DsMetaService getMetaService() { return super.getMetaService(); }

    public boolean isClose() { return this.dsObject.isClose(); }

    @Override
    protected Connection currentResource() {
        return this.dsObject.getTarget();
    }

    protected SessionHook rdbHook() {
        return this.sessionHook;
    }

    @Override
    public void commit() {
        try {
            rdbHook().commit(this.dsObject.getTarget());
            this.rdbHasUnCommitted = false;
        } catch (Exception e) {
            log.error("Commit failed.msg:{}", ExceptionUtils.getRootCauseMessage(e), e);
            throw ThirdPartyApiException.as().with(e);
        }
    }

    @Override
    public void rollback() {
        try {
            rdbHook().rollback(this.dsObject.getTarget());
            this.rdbHasUnCommitted = false;
        } catch (Exception e) {
            log.error("Rollback failed.msg:{}", ExceptionUtils.getRootCauseMessage(e), e);
            throw ThirdPartyApiException.as().with(e);
        }
    }

    @Override
    public void setCurrentCatalog(String catalog) {
        try {
            rdbHook().setCurrentCatalog(this.dsObject.getTarget(), catalog);
        } catch (Exception e) {
            log.error("SetCurrentSchema: {}", e.getMessage(), e);
            throw ExceptionUtils.toRuntime(e);
        }
    }

    @Override
    public void setCurrentSchema(String schemaName) {
        try {
            rdbHook().setCurrentSchema(this.dsObject.getTarget(), schemaName);
        } catch (Exception e) {
            log.error("SetCurrentSchema: {}", e.getMessage(), e);
            throw ExceptionUtils.toRuntime(e);
        }
    }

    @Override
    public boolean isAutoCommit() { return this.rdbAutoCommit; }

    @Override
    public void setAutoCommit(boolean autoCommit) {
        try {
            rdbHook().setAutoCommit(this.dsObject.getTarget(), autoCommit);
            this.rdbAutoCommit = rdbHook().isAutoCommit(this.dsObject.getTarget());
            if (this.rdbAutoCommit) {
                this.rdbHasUnCommitted = false;
            }
        } catch (Exception e) {
            log.error("SetAutoCommit: {}", e.getMessage(), e);
            throw ExceptionUtils.toRuntime(e);
        }
    }

    @Override
    public RdbIsolation getIsolation() { return this.rdbIsolation; }

    @Override
    public void setIsolation(RdbIsolation isolation) {
        try {
            rdbHook().setIsolation(this.dsObject.getTarget(), isolation);
            this.rdbIsolation = rdbHook().getIsolation(this.dsObject.getTarget());
        } catch (Exception e) {
            log.error("SetIsolation: {}", e.getMessage(), e);
            throw ExceptionUtils.toRuntime(e);
        }
    }

    @Override
    public boolean isReadOnly() { return this.rdbReadOnly; }

    @Override
    public void setReadOnly(boolean readOnly) {
        try {
            rdbHook().setReadOnly(this.dsObject.getTarget(), readOnly);
            this.rdbReadOnly = rdbHook().isReadOnly(this.dsObject.getTarget());
        } catch (Exception e) {
            log.error("SetReadOnly: {}", e.getMessage(), e);
            throw ExceptionUtils.toRuntime(e);
        }
    }

    @Override
    public boolean hasUnCommitted() {
        return !this.rdbAutoCommit && this.rdbHasUnCommitted;
    }

    @Override
    public String getCurrentQueryId() {
        if (StringUtils.isNotBlank(this.rdbConnectionId)) {
            return this.rdbConnectionId;
        }

        try {
            SessionHook rdbSessionHook = rdbHook();
            this.rdbConnectionId = rdbSessionHook.getQueryID(this.dsObject.getTarget());
            return this.rdbConnectionId;
        } catch (Exception e) {
            log.error("GetCurrentQueryId: {}", e.getMessage(), e);
            throw ExceptionUtils.toRuntime(e);
        }
    }

    @Override
    public void cancel() {
        if (!isExecuting()) {
            return;
        }

        if (this.rdbCancelSignal.compareAndSet(false, true)) {
            // kill.
            try {
                killCurrentQuery();
            } catch (Exception e) {
                log.error("Cancel: {}", e.getMessage(), e);
                throw ExceptionUtils.toRuntime(e);
            } finally {
                this.rdbCancelSignal.set(false);
            }
        } else {
            throw new IllegalStateException("The last cancel operation is in progress.");
        }
    }

    @Override
    public void killCurrentQuery() throws Exception {
        try (DsObject<Connection> newConnection = this.dsObject.unsafeSimilar()) {
            rdbHook().killProcess(newConnection.getTarget(), getCurrentQueryId());
        }
    }

    @Override
    public void close() {
        try {
            if (isExecuting()) {
                this.cancel();
            }
        } catch (Exception e) {
            log.error("Cancel session {} before close failed", this.getSessionId(), e);
        } finally {
            doClose();
        }
    }

    protected void doClose() {
        if (!this.dsObject.isClose()) {
            this.dsObject.close();
        }
    }

    @Override
    protected void beforeQueryRequest(long beginTime, QueryRequest query, ResultBuilder builder) throws SQLException {

    }

    @Override
    protected void execQuery(long beginTime, QueryRequest query, ResultBuilder builder, AtomicBoolean receiveSignal) throws Exception {
        Connection conn = this.currentResource();
        if (!query.getResultConf().isFileOnly() || !rdbHook().requiresTransactionForCursor() || !conn.getAutoCommit()) {
            executeAndReceive(conn, query, builder, receiveSignal);
            return;
        }

        // PostgreSQL cursors require a transaction. Never finish a transaction owned by the caller.
        conn.setAutoCommit(false);
        try {
            executeAndReceive(conn, query, builder, receiveSignal);
        } finally {
            if (!conn.isClosed()) {
                try {
                    conn.rollback();
                    conn.setAutoCommit(true);
                    this.rdbAutoCommit = true;
                } catch (SQLException e) {
                    doClose();
                    throw e;
                }
            }
        }
    }

    private void executeAndReceive(Connection conn, QueryRequest query, ResultBuilder builder, AtomicBoolean receiveSignal) throws Exception {
        long exeStartTime = DmTime.millis();
        Statement ps = null;
        boolean retVal;
        Exception ex = null;
        try {
            ps = this.createStatement(conn, query);

            int queryTimeoutSec = query.getResultConf().getQueryTimeoutSec();
            if (queryTimeoutSec > 0) {
                ps.setQueryTimeout(queryTimeoutSec);
            }

            this.applyArgs(query, ps);
            if (builder.isCanceled()) {
                builder.reportQueryFailure(query, QueryFailure.CANCELED);
                throw new SQLException("The query has been cancelled.");
            }
            retVal = this.executeStatement(ps, query, builder);
        } catch (Exception e) {
            ex = e;
            retVal = false;
        } finally {
            receiveSignal.set(true);
        }

        try {
            if (ex == null) {
                long fetchTimeMs = DmTime.millis();
                try {
                    PhaseBuild rb = builder.newPhase(query);
                    rb.onPhase(ResultPhaseType.BeginReceive);
                    rb.collectCost(DmTime.millis() - exeStartTime);
                    rb.finishRecord(true);

                    handleRs(query, retVal, ps, builder, this);
                } finally {
                    PhaseBuild rb = builder.newPhase(query);
                    rb.onPhase(ResultPhaseType.FinishReceive);
                    rb.collectCost(DmTime.millis() - fetchTimeMs);
                    rb.finishRecord(true);
                }
            } else {
                ResultMessageBuild rb = builder.newMessage(query);
                rb.collectCost(DmTime.millis() - exeStartTime);
                rb.receiveMessage(MessageLevel.Error, ex.getMessage());
                rb.finishRecord(true);
                throw ex;
            }

            if (this.reportCancellation(query, builder)) {
                ResultMessageBuild rb = builder.newMessage(query);
                rb.collectCost(DmTime.millis() - exeStartTime);
                rb.receiveMessage(MessageLevel.Error, "The query has been cancelled.");
                rb.finishRecord(true);
            }
        } catch (Exception e) {
            ex = e;
            throw e;
        } finally {
            IOUtils.closeQuietly(ps);
            try {
                if (!conn.isClosed() && query.getResultConf().isRefreshStatus()) {
                    this.refreshStatus(conn);
                }
            } catch (SQLException refreshError) {
                if (ex == null) {
                    throw refreshError;
                }
                ex.addSuppressed(refreshError);
            } finally {
                this.rdbCancelSignal.set(false);
            }
        }
    }

    protected Statement createStatement(Connection conn, QueryRequest query) throws SQLException {
        if (query.isUseExplain()) {
            query.setUsingValueProcess(false);
            return rdbHook().explainStatement(conn, query);
        } else {
            return rdbHook().executeStatement(conn, query);
        }
    }

    protected void refreshStatus(Connection conn) throws SQLException {
        if (!conn.isClosed()) {
            this.rdbReadOnly = this.rdbHook().isReadOnly(conn);
            this.rdbAutoCommit = this.rdbHook().isAutoCommit(conn);

            RdbIsolation isolation = this.rdbHook().getIsolation(conn);
            if (isolation != null) {
                this.rdbIsolation = isolation;
            }
        }
    }

    protected boolean executeStatement(Statement ps, QueryRequest query, ResultBuilder builder) throws SQLException {
        return ((PreparedStatement) ps).execute();
    }

    @Override
    protected void afterQueryRequest(long beginTime, QueryRequest query, ResultBuilder builder) throws SQLException {
        if (query.hasQueryType(SplitQueryType.TRANSACTION)) {
            String statement = query.getQueryBody().stripLeading();
            if (StringUtils.startsWithIgnoreCase(statement, "COMMIT") || StringUtils.startsWithIgnoreCase(statement, "END")
                || (StringUtils.startsWithIgnoreCase(statement, "ROLLBACK") && !StringUtils.startsWithIgnoreCase(statement, "ROLLBACK TO"))) {
                this.rdbHasUnCommitted = false;
                return;
            }
        }
        this.rdbHasUnCommitted = !this.rdbAutoCommit;
    }

    @Override
    protected void throwQueryRequest(long beginTime, QueryRequest query, ResultBuilder builder, Exception e) {

    }

    protected void applyArgs(QueryRequest query, Statement statement) throws SQLException {
        List<QueryArg> queryArgs = query.getQueryArgs();
        if (queryArgs == null) {
            return;
        }
        if (!query.isUseCallable() && statement instanceof PreparedStatement) {
            PreparedStatement ps = (PreparedStatement) statement;
            for (int i = 1; i <= queryArgs.size(); i++) {
                QueryArg argDTO = queryArgs.get(i - 1);
                ps.setObject(i, argDTO.getValue(), argDTO.getJdbcType());
            }
        }
    }

    private boolean reportCancellation(QueryRequest query, ResultBuilder builder) {
        if (!this.rdbCancelSignal.get() && !builder.isCanceled()) {
            return false;
        }

        builder.reportQueryFailure(query, QueryFailure.CANCELED);
        return true;
    }

    protected void handleRs(QueryRequest query, boolean retVal, //
                            Statement ps, ResultBuilder builder, KillCurrentQueryAble killAble) throws SQLException, IOException {
        long fetchTimeMs = DmTime.millis();
        QueryResultConf resultConf = query.getResultConf();

        if (retVal) {
            try (ResultSet rs = ps.getResultSet()) {
                String resultId = builder.newResultId(query);
                receiveResultRows(query, resultId, rs, builder);
            } catch (Throwable e) {
                ResultMessageBuild rb = builder.newMessage(query);
                rb.receiveMessage(MessageLevel.Error, e.getMessage());
                rb.collectCost(DmTime.millis() - fetchTimeMs);
                rb.finishRecord(false, e.getMessage(), e);
                throw e;
            }
        } else {
            ResultCountBuild rb = builder.newResultCount(query);
            try {
                rb.receiveUpdateCount(getUpdateCount(ps));

                if (resultConf.isReturnAutoIncrKey()) {
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        receiveGeneratedKeys(keys, rb, query);
                    }
                }

                rb.collectCost(DmTime.millis() - fetchTimeMs);
                rb.finishRecord(true);
            } catch (Exception e) {
                rb.collectCost(DmTime.millis() - fetchTimeMs);
                rb.finishRecord(false, e.getMessage(), e);
                throw e;
            }

            // for callable
            ResultOutputBuild rbOut = null;
            try {
                if (query.isUseCallable()) {
                    rbOut = builder.newOutput(query);
                    receiveOutParams((CallableStatement) ps, rbOut, query);

                    rbOut.collectCost(DmTime.millis() - fetchTimeMs);
                    rbOut.finishRecord(true);
                }
            } catch (Exception e) {
                if (rbOut == null) {
                    ResultMessageBuild rbMsg = builder.newMessage(query);
                    rbMsg.collectCost(0);
                    rbMsg.receiveMessage(MessageLevel.Error, e.getMessage());
                    rbMsg.finishRecord(true);
                } else {
                    rbOut.collectCost(DmTime.millis() - fetchTimeMs);
                    rbOut.finishRecord(false, e.getMessage(), e);
                }
                throw e;
            }
        }

        // if skip more result then return
        if (!resultConf.isFetchMoreResult()) {
            return;
        }

        // mores
        while (!this.reportCancellation(query, builder)) {
            boolean moreResults = ps.getMoreResults();
            if (moreResults) {
                try (ResultSet rs = ps.getResultSet()) {
                    String resultId = builder.newResultId(query);
                    receiveResultRows(query, resultId, rs, builder);
                } catch (Throwable e) {
                    ResultMessageBuild rb = builder.newMessage(query);
                    rb.receiveMessage(MessageLevel.Error, e.getMessage());
                    rb.collectCost(DmTime.millis() - fetchTimeMs);
                    rb.finishRecord(false, e.getMessage(), e);
                    throw e;
                }
                continue;
            }

            long updateCount = getUpdateCount(ps);
            if (updateCount == -1) {
                break; // equal to: ((ps.getMoreResults() == false) && (ps.getUpdateCount() == -1))
            } else {
                ResultCountBuild rb = builder.newResultCount(query);
                rb.receiveUpdateCount(updateCount);

                rb.collectCost(DmTime.millis() - fetchTimeMs);
                rb.finishRecord(true);
                continue;
            }
        }
    }

    protected void receiveGeneratedKeys(ResultSet keys, ResultCountBuild rb, QueryRequest query) throws SQLException {
        // process data
        int fetchCount = 0;
        long maxFetchCount = query.getResultConf().getFetchRecordCountLimit();

        while (keys.next()) {
            HashMap<String, String> map = new LinkedHashMap<>();
            ResultSetMetaData metaData = keys.getMetaData();
            String columnName = metaData.getColumnName(1);
            map.put(columnName, keys.getString(1));
            rb.receiveGeneratedKey(map);
            fetchCount++;

            // fetch exit
            if (maxFetchCount > 0 && fetchCount >= maxFetchCount) {
                break;
            }
        }
    }

    protected void receiveOutParams(CallableStatement ps, ResultOutputBuild rb, QueryRequest queryRequest) throws SQLException {
        if (CollectionUtils.isNotEmpty(queryRequest.getQueryArgs())) {
            for (QueryArg paramDef : queryRequest.getQueryArgs()) {
                if (paramDef.isOutParam()) {
                    String value = ps.getString(paramDef.getIndex());
                    rb.receiveOutParam(paramDef, value);
                }
            }
        }
    }

    protected void receiveResultRows(QueryRequest query, String resultId, ResultSet rs, ResultBuilder b) throws SQLException, IOException {
        int fetchCount = 0;
        long beginFetchTimeMs = DmTime.millis();
        long lastFetchTimeMs = DmTime.millis();
        long maxFetchCountLimit = query.getResultConf().getFetchRecordCountLimit();
        long maxPageSize = query.getResultConf().getFetchPageSize();
        ReceiveMode receiveMode = query.getResultConf().getReceiveMode();

        // process metaData
        ResultSetMetaBuild meta = b.newResultMeta(query, resultId);
        ResultSetMetaData metaData = rs.getMetaData();
        ResultSetRowsBuild rb = meta.receiveMeta(extractMetaData(query, metaData));
        try {
            meta.finishRecord(true);

            if (query.getResultConf().isFileOnly()) {
                this.receiveFileRows(query, rs, b, rb, beginFetchTimeMs);
                return;
            }

            // process rows
            boolean silentReceive = false;
            long lastPageFetchCount = 0;
            while (!this.reportCancellation(query, b) && rs.next()) {
                rb.receiveRow(silentReceive, rs);
                fetchCount++;
                lastPageFetchCount++;

                // receiveMode
                switch (receiveMode) {
                    case STREAM: {
                        rb.collectMetric(fetchCount);
                        rb.collectCost(DmTime.millis() - beginFetchTimeMs);
                        rb.flushData();
                        rb.finishAndContinue();
                        lastPageFetchCount = 0;
                        break;
                    }
                    case PAGINATED:
                    case PAGE_FULL: {
                        if (!silentReceive && maxPageSize > 0 && lastPageFetchCount >= maxPageSize) {
                            rb.collectCost(DmTime.millis() - beginFetchTimeMs);
                            rb.collectMetric(fetchCount);
                            rb.flushData();
                            rb.finishAndContinue();
                            lastPageFetchCount = 0;
                            silentReceive = receiveMode == ReceiveMode.PAGINATED;
                        }

                        if (silentReceive) {
                            lastFetchTimeMs = this.updateSilentProgress(rb, fetchCount, beginFetchTimeMs, lastFetchTimeMs);
                        }

                        break;
                    }
                    default: {
                        this.reportResultMessage(query, b, MessageLevel.Error, "the receive mode " + receiveMode + " not support.");
                        throw new SQLException("The receive mode " + receiveMode + " not support.");
                    }
                }

                // fetch exit
                if (maxFetchCountLimit > 0 && fetchCount >= maxFetchCountLimit) {
                    this.reportResultMessage(query, b, MessageLevel.Warn, "maximum number of receive rows limit " + maxFetchCountLimit + ", other rows will be skipped.");
                    break;
                }
            }

            this.finishResultRows(query, b, rb, fetchCount, beginFetchTimeMs, silentReceive);
            if (this.rdbCancelSignal.get()) {
                log.warn("QueryId {}, resultId {}, cancel the query and block receive data.", query.getQueryId(), resultId);
            }
        } catch (Exception e) {
            rb.collectCost(DmTime.millis() - beginFetchTimeMs);
            rb.finishRecord(false, e.getMessage(), e);
            throw e;
        }
    }

    private void receiveFileRows(QueryRequest query, ResultSet rs, ResultBuilder builder, ResultSetRowsBuild rows, long beginFetchTimeMs) throws SQLException, IOException {
        // Read to EOF. The receiver enforces row and byte limits without emitting pages.
        while (!this.reportCancellation(query, builder)) {
            if (!rs.next()) {
                rows.collectCost(DmTime.millis() - beginFetchTimeMs);
                rows.finishRecord(true);
                return;
            }

            rows.receiveRow(true, rs);
        }

        throw new SQLException("The query has been cancelled.");
    }

    private long updateSilentProgress(ResultSetRowsBuild rows, int fetchCount, long beginFetchTimeMs, long lastFetchTimeMs) {
        if (lastFetchTimeMs + 1500 >= DmTime.millis()) {
            return lastFetchTimeMs;
        }

        long updateTimeMs = DmTime.millis();
        ResultSetRowCountUpdateBuild update = rows.newRowCountUpdate();
        update.collectCost(DmTime.millis() - beginFetchTimeMs);
        update.collectMetric(fetchCount);
        update.finishRecord(true);
        rows.flushData();
        return updateTimeMs;
    }

    private void reportResultMessage(QueryRequest query, ResultBuilder builder, MessageLevel level, String message) {
        ResultMessageBuild result = builder.newMessage(query);
        result.receiveMessage(level, message);
        result.finishRecord(true);
    }

    private void finishResultRows(QueryRequest query, ResultBuilder builder, ResultSetRowsBuild rows, int fetchCount, long beginFetchTimeMs, boolean silentReceive) {
        if (silentReceive) {
            ResultSetRowCountUpdateBuild cb = rows.newRowCountUpdate();
            cb.collectMetric(fetchCount);
            cb.collectCost(DmTime.millis() - beginFetchTimeMs);
            cb.finishRecord(true);
            rows.flushData();
            rows.finishAndSilent(true);
            this.reportResultMessage(query, builder, MessageLevel.Info, fetchCount + " row retrieved finish.");
        } else {
            rows.collectMetric(fetchCount);
            rows.collectCost(DmTime.millis() - beginFetchTimeMs);
            rows.flushData();
            rows.finishRecord(true);
        }
    }

    private Map<String, ResultColMeta> extractMetaData(QueryRequest query, ResultSetMetaData metadata) throws SQLException {
        Map<String, ResultColMeta> columnMetaDataMapping = new LinkedHashMap<>();
        int columnCount = metadata.getColumnCount();
        for (int i = 1; i <= columnCount; i++) {
            ColMetaData cm = this.rdbHook().getColumnMetaData(query, metadata, i);
            if (query.getResultConf().isFileOnly() && columnMetaDataMapping.containsKey(cm.getColumn())) {
                throw new SQLDataException("Duplicate result column, use distinct aliases: " + cm.getColumn());
            }
            ValueFetcher cf = this.colReader.readColumn(cm.getColumn(), cm);
            columnMetaDataMapping.put(cm.getColumn(), new ResultColMeta(cm, cf));
        }
        return columnMetaDataMapping;
    }

    public long getUpdateCount(Statement ps) throws SQLException {
        return ps.getLargeUpdateCount();
    }
}
