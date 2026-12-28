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
package com.clougence.clouddm.ds.snowflake.execute;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.ds.snowflake.i18n.SfConfigI18nKeys;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultPhaseType;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.ResultBuilder;
import com.clougence.clouddm.sdk.execute.session.SessionCallback;
import com.clougence.clouddm.sdk.execute.session.rdb.DefaultRdbSession;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;
import com.clougence.drivers.DsObject;
import com.clougence.utils.StringUtils;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public class SfSession extends DefaultRdbSession {

    // DDL statements implicitly commit any active transaction in Snowflake.
    private static final Set<SplitQueryType> IMPLICIT_COMMIT_DDL_TYPES = EnumSet.of(//
            SplitQueryType.CREATE_CATALOG, SplitQueryType.ALTER_CATALOG, SplitQueryType.DROP_CATALOG, SplitQueryType.RENAME_CATALOG, SplitQueryType.COMMENT_CATALOG,//
            SplitQueryType.CREATE_SCHEMA, SplitQueryType.ALTER_SCHEMA, SplitQueryType.DROP_SCHEMA, SplitQueryType.RENAME_SCHEMA, SplitQueryType.COMMENT_SCHEMA,//
            SplitQueryType.CREATE_TABLE, SplitQueryType.ALTER_TABLE, SplitQueryType.DROP_TABLE, SplitQueryType.RENAME_TABLE, SplitQueryType.COMMENT_TABLE, SplitQueryType.TRUNCATE_TABLE,//
            SplitQueryType.ADD_COLUMN, SplitQueryType.ALTER_COLUMN, SplitQueryType.DROP_COLUMN, SplitQueryType.RENAME_COLUMN, SplitQueryType.COMMENT_COLUMN,//
            SplitQueryType.ADD_CONSTRAINT, SplitQueryType.ALTER_CONSTRAINT, SplitQueryType.DROP_CONSTRAINT, SplitQueryType.RENAME_CONSTRAINT, SplitQueryType.COMMENT_CONSTRAINT,//
            SplitQueryType.CREATE_VIEW, SplitQueryType.ALTER_VIEW, SplitQueryType.DROP_VIEW, SplitQueryType.RENAME_VIEW, SplitQueryType.COMMENT_VIEW, SplitQueryType.COMMENT_MATERIALIZED_VIEW,//
            SplitQueryType.CREATE_SEQUENCE, SplitQueryType.ALTER_SEQUENCE, SplitQueryType.DROP_SEQUENCE, SplitQueryType.RENAME_SEQUENCE, SplitQueryType.COMMENT_SEQUENCE,//
            SplitQueryType.CREATE_PROG_OBJ, SplitQueryType.ALTER_PROG_OBJ, SplitQueryType.DROP_PROG_OBJ, SplitQueryType.RENAME_PROG_OBJ, SplitQueryType.COMMENT_PROG_OBJ,//
            SplitQueryType.COMMENT_FUNCTION, SplitQueryType.COMMENT_PROCEDURE,//
            SplitQueryType.CREATE_POLICY, SplitQueryType.ALTER_POLICY, SplitQueryType.DROP_POLICY,//
            SplitQueryType.GRANT, SplitQueryType.REVOKE, SplitQueryType.TRANSFER_PRIVILEGE);

    // DDL types that alter object-tree structure or details shown in the browser.
    private static final Set<SplitQueryType> METADATA_CHANGE_DDL_TYPES = EnumSet.of(//
            SplitQueryType.CREATE_CATALOG, SplitQueryType.ALTER_CATALOG, SplitQueryType.DROP_CATALOG, SplitQueryType.RENAME_CATALOG, SplitQueryType.COMMENT_CATALOG,//
            SplitQueryType.CREATE_SCHEMA, SplitQueryType.ALTER_SCHEMA, SplitQueryType.DROP_SCHEMA, SplitQueryType.RENAME_SCHEMA, SplitQueryType.COMMENT_SCHEMA,//
            SplitQueryType.CREATE_TABLE, SplitQueryType.ALTER_TABLE, SplitQueryType.DROP_TABLE, SplitQueryType.RENAME_TABLE, SplitQueryType.COMMENT_TABLE,//
            SplitQueryType.ADD_COLUMN, SplitQueryType.ALTER_COLUMN, SplitQueryType.DROP_COLUMN, SplitQueryType.RENAME_COLUMN, SplitQueryType.COMMENT_COLUMN,//
            SplitQueryType.ADD_CONSTRAINT, SplitQueryType.ALTER_CONSTRAINT, SplitQueryType.DROP_CONSTRAINT, SplitQueryType.RENAME_CONSTRAINT, SplitQueryType.COMMENT_CONSTRAINT,//
            SplitQueryType.CREATE_VIEW, SplitQueryType.ALTER_VIEW, SplitQueryType.DROP_VIEW, SplitQueryType.RENAME_VIEW, SplitQueryType.COMMENT_VIEW, SplitQueryType.COMMENT_MATERIALIZED_VIEW,//
            SplitQueryType.CREATE_SEQUENCE, SplitQueryType.ALTER_SEQUENCE, SplitQueryType.DROP_SEQUENCE, SplitQueryType.RENAME_SEQUENCE, SplitQueryType.COMMENT_SEQUENCE,//
            SplitQueryType.CREATE_PROG_OBJ, SplitQueryType.ALTER_PROG_OBJ, SplitQueryType.DROP_PROG_OBJ, SplitQueryType.RENAME_PROG_OBJ, SplitQueryType.COMMENT_PROG_OBJ,//
            SplitQueryType.COMMENT_FUNCTION, SplitQueryType.COMMENT_PROCEDURE);

    private final SfHooks                    sfHooks;
    private final Object                     executionLock             = new Object();
    private Object                           activeExecution;
    private boolean                          cancelInProgress;

    public SfSession(String newSessionId, DataSourceConfig dsConfig, DsObject<Connection> dsObject){
        this(newSessionId, dsConfig, dsObject, new SfHooks());
    }

    private SfSession(String newSessionId, DataSourceConfig dsConfig, DsObject<Connection> dsObject, SfHooks hooks){
        super(newSessionId, dsConfig, dsObject, hooks);
        this.sfHooks = hooks;
    }

    @Override
    protected void execQuery(long beginTime, QueryRequest query, ResultBuilder builder, AtomicBoolean receiveSignal) throws Exception {
        try {
            super.execQuery(beginTime, query, builder, receiveSignal);
        } finally {
            synchronized (this.executionLock) {
                this.activeExecution = null;
            }
        }
    }

    @Override
    public <V> V executeQuery(SessionCallback<V> callback) throws Exception {
        return super.executeQuery(connection -> {
            this.beginExecution();
            try {
                return callback.doCallback(connection);
            } catch (Exception e) {
                this.handleExecutionFailure(e);
                throw e;
            } finally {
                synchronized (this.executionLock) {
                    this.activeExecution = null;
                    this.rdbCancelSignal.set(false);
                }
            }
        });
    }

    private void beginExecution() throws SQLException {
        synchronized (this.executionLock) {
            if (this.cancelInProgress) {
                throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_CANCEL_IN_PROGRESS);
            }
            this.activeExecution = new Object();
            this.rdbCancelSignal.set(false);
        }
    }

    @Override
    public void cancel() {
        try {
            this.killCurrentQuery();
        } catch (Exception e) {
            log.error("Cancel Snowflake session {} failed", this.getSessionId(), e);
            throw ThirdPartyApiException.as().with(e);
        }
    }

    @Override
    public void killCurrentQuery() throws Exception {
        Object execution;
        synchronized (this.executionLock) {
            execution = this.activeExecution;
            if (execution == null || this.cancelInProgress) {
                return;
            }
            this.cancelInProgress = true;
            this.rdbCancelSignal.set(true);
        }

        try (DsObject<Connection> cancelConnection = this.dsObject.unsafeSimilar()) {
            synchronized (this.executionLock) {
                if (this.activeExecution != execution || this.dsObject.isClose()) {
                    return;
                }
            }
            this.rdbHook().killProcess(cancelConnection.getTarget(), this.getCurrentQueryId());
        } catch (Exception e) {
            this.rdbCancelSignal.set(false);
            throw e;
        } finally {
            synchronized (this.executionLock) {
                this.cancelInProgress = false;
            }
        }
    }

    @Override
    protected Statement createStatement(Connection conn, QueryRequest query) throws SQLException {
        this.beginExecution();
        return super.createStatement(conn, query);
    }

    @Override
    protected boolean executeStatement(Statement ps, QueryRequest query, ResultBuilder builder) throws SQLException {
        if (this.rdbCancelSignal.get()) {
            throw new SQLException("Snowflake query cancelled before execution", "57014");
        }
        return super.executeStatement(ps, query, builder);
    }

    @Override
    protected void afterQueryRequest(long beginTime, QueryRequest query, ResultBuilder builder) throws SQLException {
        if (!query.isUseExplain()) {
            if (isImplicitCommitDdl(query)) {
                this.rdbHasUnCommitted = false;
                if (query.getRequester() != null && query.getRequester().isOnline() && isMetadataChangingDdl(query)) {
                    var phase = builder.newPhase(query);
                    phase.onPhase(ResultPhaseType.MetadataChanged);
                    phase.finishRecord(true);
                }
                return;
            }

            if (isContextSwitch(query)) {
                this.sfHooks.syncCurrentCatalog(this.currentResource());
            }
        }
        super.afterQueryRequest(beginTime, query, builder);
    }

    @Override
    protected void throwQueryRequest(long beginTime, QueryRequest query, ResultBuilder builder, Exception e) {
        this.handleExecutionFailure(e);
        super.throwQueryRequest(beginTime, query, builder, e);
    }

    private void handleExecutionFailure(Exception e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sqlError) {
                String state = sqlError.getSQLState();
                if (state != null && state.startsWith("08")) {
                    this.doClose();
                    return;
                }
            }
        }
    }

    private static boolean isImplicitCommitDdl(QueryRequest query) {
        Set<SplitQueryType> types = query.getQueryTypes();
        if (types != null && !types.isEmpty() && !types.contains(SplitQueryType.UNKNOWN)) {
            return types.stream().anyMatch(IMPLICIT_COMMIT_DDL_TYPES::contains);
        }

        String keyword = leadingKeyword(query.getQueryBody());
        return "CREATE".equals(keyword) || "ALTER".equals(keyword) || "DROP".equals(keyword) || "UNDROP".equals(keyword) || "TRUNCATE".equals(keyword) || "COMMENT".equals(keyword)
               || "GRANT".equals(keyword) || "REVOKE".equals(keyword);
    }

    private static boolean isMetadataChangingDdl(QueryRequest query) {
        Set<SplitQueryType> types = query.getQueryTypes();
        if (types != null && !types.isEmpty() && !types.contains(SplitQueryType.UNKNOWN)) {
            return types.stream().anyMatch(METADATA_CHANGE_DDL_TYPES::contains);
        }

        String keyword = leadingKeyword(query.getQueryBody());
        return "CREATE".equals(keyword) || "ALTER".equals(keyword) || "DROP".equals(keyword) || "UNDROP".equals(keyword) || "COMMENT".equals(keyword);
    }

    private static boolean isContextSwitch(QueryRequest query) {
        Set<SplitQueryType> types = query.getQueryTypes();
        if (types != null && (types.contains(SplitQueryType.SWITCH_CATALOG) || types.contains(SplitQueryType.SWITCH_SCHEMA))) {
            return true;
        }

        return "USE".equals(leadingKeyword(query.getQueryBody()));
    }

    private static String leadingKeyword(String sql) {
        if (StringUtils.isBlank(sql)) {
            return "";
        }

        int len = sql.length();
        int i = 0;
        while (i < len) {
            char c = sql.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if ((c == '-' && i + 1 < len && sql.charAt(i + 1) == '-') || (c == '/' && i + 1 < len && sql.charAt(i + 1) == '/')) {
                i += 2;
                while (i < len && sql.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < len && sql.charAt(i + 1) == '*') {
                i += 2;
                int depth = 1;
                while (i + 1 < len && depth > 0) {
                    if (sql.charAt(i) == '/' && sql.charAt(i + 1) == '*') {
                        depth++;
                        i += 2;
                    } else if (sql.charAt(i) == '*' && sql.charAt(i + 1) == '/') {
                        depth--;
                        i += 2;
                    } else {
                        i++;
                    }
                }
                continue;
            }
            break;
        }

        int start = i;
        while (i < len && Character.isLetter(sql.charAt(i))) {
            i++;
        }
        return sql.substring(start, i).toUpperCase(Locale.ROOT);
    }
}
