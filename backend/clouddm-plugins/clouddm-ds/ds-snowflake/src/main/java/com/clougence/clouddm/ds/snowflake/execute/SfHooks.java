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

import java.sql.*;
import java.util.Locale;

import com.clougence.clouddm.base.metadata.ds.ColMetaData;
import com.clougence.clouddm.ds.snowflake.dialect.SfDialect;
import com.clougence.clouddm.ds.snowflake.i18n.SfConfigI18nKeys;
import com.clougence.clouddm.sdk.execute.meta.DsMetaService;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.Session;
import com.clougence.clouddm.sdk.execute.session.SessionContextDTO;
import com.clougence.clouddm.sdk.execute.session.SessionHook;
import com.clougence.clouddm.sdk.execute.session.rdb.RdbIsolation;
import com.clougence.clouddm.sdk.execute.session.result.ColReader;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.utils.StringUtils;

public class SfHooks implements SessionHook {

    private String currentCatalog;

    @Override
    public ColReader createColReader() {
        return new SfColReader();
    }

    @Override
    public DsMetaService createMetaService(Session session) {
        return new SfMetaService(session);
    }

    @Override
    public void configSession(Connection resource, SessionContextDTO initContextDTO) throws SQLException {
        this.setIsolation(resource, initContextDTO.getRdbTxIsolation());
        this.setAutoCommit(resource, initContextDTO.isRdbAutoCommit());
        this.setReadOnly(resource, initContextDTO.isRdbReadOnly());

        String requestedCatalog = StringUtils.trimToNull(initContextDTO.getRdbCatalog());
        if (requestedCatalog != null) {
            this.setCurrentCatalog(resource, requestedCatalog);
        }

        String requestedSchema = StringUtils.trimToNull(initContextDTO.getRdbSchema());
        if (requestedSchema != null) {
            this.setCurrentSchema(resource, requestedSchema);
        }

        String[] context = readCurrentContext(resource);
        this.currentCatalog = context[0];

        initContextDTO.setRdbCatalog(context[0]);
        initContextDTO.setRdbSchema(context[1]);
        initContextDTO.setRdbTxIsolation(this.getIsolation(resource));
        initContextDTO.setRdbAutoCommit(this.isAutoCommit(resource));
        initContextDTO.setRdbReadOnly(false);
    }

    @Override
    public void setCurrentCatalog(Connection conn, String catalogName) throws SQLException {
        String trimmed = StringUtils.trimToNull(catalogName);
        if (trimmed == null) {
            return;
        }
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("USE DATABASE " + SfDialect.INSTANCE.fmtName(true, trimmed));
        }
        this.currentCatalog = trimmed;
    }

    @Override
    public void setCurrentSchema(Connection conn, String schemaName) throws SQLException {
        String trimmed = StringUtils.trimToNull(schemaName);
        if (trimmed == null) {
            return;
        }
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("USE SCHEMA " + SfDialect.INSTANCE.fmtName(true, trimmed));
        }
    }

    @Override
    public void setIsolation(Connection conn, RdbIsolation isolation) throws SQLException {
        if (isolation == null || isolation == RdbIsolation.DEFAULT || isolation == RdbIsolation.READ_COMMITTED) {
            conn.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            return;
        }
        throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_ISOLATION_UNSUPPORTED);
    }

    @Override
    public RdbIsolation getIsolation(Connection conn) throws SQLException {
        int level = conn.getTransactionIsolation();
        // Snowflake JDBC reports TRANSACTION_NONE before setTransactionIsolation is called,
        // while Snowflake server transactions always run at READ COMMITTED.
        if (level == Connection.TRANSACTION_NONE) {
            return RdbIsolation.READ_COMMITTED;
        }
        return RdbIsolation.valueOfCode(level);
    }

    @Override
    public void setReadOnly(Connection conn, boolean readOnly) {
        if (readOnly) {
            throw ThirdPartyApiException.as().with(SfConfigI18nKeys.CONFIG_SF_READONLY_UNSUPPORTED);
        }
    }

    @Override
    public boolean isReadOnly(Connection conn) {
        return false;
    }

    @Override
    public void setAutoCommit(Connection conn, boolean autoCommit) throws SQLException {
        conn.setAutoCommit(autoCommit);
    }

    @Override
    public boolean isAutoCommit(Connection conn) throws SQLException {
        return conn.getAutoCommit();
    }

    @Override
    public void commit(Connection conn) throws SQLException {
        conn.commit();
    }

    @Override
    public void rollback(Connection conn) throws SQLException {
        conn.rollback();
    }

    @Override
    public String getQueryID(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery("SELECT CURRENT_SESSION()")) {
            if (!rs.next()) {
                throw new SQLException("Failed to fetch Snowflake CURRENT_SESSION()");
            }
            return rs.getString(1);
        }
    }

    @Override
    public void killProcess(Connection con, String queryID) throws SQLException {
        long sessionId = Long.parseLong(queryID.trim());
        String sql = "SELECT SYSTEM$CANCEL_ALL_QUERIES(" + sessionId + ")";
        try (Statement stmt = con.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
        }
    }

    @Override
    public Statement executeStatement(Connection conn, QueryRequest query) throws SQLException {
        PreparedStatement stmt = conn.prepareStatement(query.getQueryBody(), ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
        try {
            stmt.setFetchSize(200);
            stmt.setFetchDirection(ResultSet.FETCH_FORWARD);
            return stmt;
        } catch (SQLException e) {
            try {
                stmt.close();
            } catch (SQLException closeError) {
                e.addSuppressed(closeError);
            }
            throw e;
        }
    }

    @Override
    public Statement explainStatement(Connection conn, QueryRequest query) throws SQLException {
        if (!StringUtils.startsWithIgnoreCaseIgnoringLeadingWhitespace(query.getQueryBody(), "EXPLAIN ")) {
            throw new SQLException("Explain request does not contain an EXPLAIN statement");
        }
        return conn.prepareStatement(query.getQueryBody(), ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
    }

    @Override
    public ColMetaData getColumnMetaData(QueryRequest query, ResultSetMetaData metaData, int columnIndex) throws SQLException {
        String catalogName = StringUtils.trimToNull(metaData.getCatalogName(columnIndex));
        if (catalogName == null) {
            catalogName = this.currentCatalog;
        }

        String schemaName = metaData.getSchemaName(columnIndex);
        String tableName = metaData.getTableName(columnIndex);
        String columnName = metaData.getColumnLabel(columnIndex);
        if (StringUtils.isEmpty(columnName)) {
            columnName = metaData.getColumnName(columnIndex);
        }

        int jdbcTypeCode = metaData.getColumnType(columnIndex);
        String columnTypeName = StringUtils.defaultString(metaData.getColumnTypeName(columnIndex), "");

        ColMetaData colMetaData = new ColMetaData();
        colMetaData.setCatalog(catalogName);
        colMetaData.setSchema(schemaName);
        colMetaData.setTable(tableName);
        colMetaData.setColumn(columnName);
        colMetaData.setColumnType(columnTypeName.toLowerCase(Locale.ROOT));
        colMetaData.setJdbcType(resolveJdbcType(jdbcTypeCode));
        colMetaData.setIndex(columnIndex);
        return colMetaData;
    }

    static String[] readCurrentContext(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery("SELECT CURRENT_DATABASE(), CURRENT_SCHEMA()")) {
            if (!rs.next()) {
                return new String[] { null, null };
            }
            return new String[] { rs.getString(1), rs.getString(2) };
        }
    }

    void syncCurrentCatalog(Connection conn) throws SQLException {
        String[] context = readCurrentContext(conn);
        this.currentCatalog = context[0];
    }

    private static JDBCType resolveJdbcType(int jdbcTypeCode) {
        try {
            return JDBCType.valueOf(jdbcTypeCode);
        } catch (IllegalArgumentException ignored) {
            // Snowflake reports vendor-specific codes (e.g. 50003 for VECTOR) outside java.sql.Types.
            return JDBCType.OTHER;
        }
    }
}
