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

import java.io.IOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.regex.Pattern;

import com.clougence.clouddm.api.console.autoexec.StreamLoadTarget;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.fasterxml.jackson.databind.JsonNode;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public class StreamLoadTransaction {
    private static final Pattern   DUPLICATE_KEY = Pattern.compile("(?im)^\\)\\s*ENGINE\\s*=\\s*OLAP\\s+DUPLICATE\\s+KEY\\s*\\(");

    private final StreamLoadClient client;

    private final boolean          starRocks;

    private final String           database;

    private final String           table;

    private final String           label;

    private final String           loadPath;

    private final String           columns;

    private long                   txnId;

    private boolean                prepared;

    private boolean                started;

    public StreamLoadTransaction(DataSourceConfig config, StreamLoadTarget target, List<String> columnNames, String label) throws IOException{
        if (!target.equals(StreamLoadTarget.resolve(config, List.of(target.catalog(), target.database()), target.table()))) {
            throw new IOException("Stream Load destination changed");
        }
        if (label == null || !label.matches("[a-zA-Z0-9_-]{1,128}") || columnNames == null || columnNames.isEmpty()) {
            throw new IOException("Invalid Stream Load label or column list");
        }
        this.client = new StreamLoadClient(target.origin(), config);
        this.starRocks = config.getDataSourceType() == DataSourceType.StarRocks;
        this.database = target.database();
        this.table = target.table();
        this.label = label;
        this.loadPath = "/api/" + database + "/" + table + "/_stream_load";
        StringJoiner names = new StringJoiner(",");
        if (starRocks) {
            for (String column : columnNames) {
                if (!StreamLoadTarget.supportsIdentifier(column)) {
                    throw new IOException("Unsupported Stream Load column name");
                }
                names.add("`" + column + "`");
            }
        }
        columns = names.toString();
    }

    public boolean isPrepared() { return prepared; }

    /** Upload a JSON array once and verify all rows before allowing commit. Roll back on any preparation failure. */
    public void prepare(Connection connection, Path payload, long expected) throws IOException, SQLException {
        if (started || payload == null || expected < 1) {
            throw new IOException("Invalid or repeated Stream Load request");
        }
        started = true;
        try (Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(30);
            try (ResultSet result = statement.executeQuery("SHOW CREATE TABLE " + quotedDatabase() + ".`" + table + "`")) {
                if (!result.next() || !DUPLICATE_KEY.matcher(result.getString(2)).find()) {
                    throw new IOException("Stream Load requires an internal DUPLICATE KEY table");
                }
            }
        }

        JsonNode result;
        if (starRocks) {
            starRequest(connection, "begin", null);
            starRequest(connection, "load", payload);
            result = starRequest(connection, "prepare", null);
        } else {
            result = client.request(connection, "PUT", loadPath, Map.of("label", label, "two_phase_commit", "true"), payload);
            if (!"Success".equalsIgnoreCase(result.path("Status").asText()) || !result.path("TwoPhaseCommit").asBoolean()) {
                throw new IOException("Stream Load pre-commit failed");
            }
            identify(result);
        }
        if (result.path("NumberTotalRows").asLong(-1) != expected || result.path("NumberLoadedRows").asLong(-1) != expected || result.path("NumberFilteredRows").asLong(-1) != 0
            || result.path("NumberUnselectedRows").asLong(-1) != 0) {
            throw new IOException("Incomplete Stream Load transaction");
        }
        prepared = true;
        log.info("Prepared Stream Load label={}, txnId={}, rows={}", label, txnId, expected);
    }

    private String quotedDatabase() {
        return "`" + database + "`";
    }

    private void identify(JsonNode result) throws IOException {
        long id = result.path("TxnId").asLong();
        if (id <= 0 || txnId != 0 && txnId != id || !label.equals(result.path("Label").asText())) {
            throw new IOException("Unexpected Stream Load transaction");
        }
        txnId = id;
    }

    private JsonNode starRequest(Connection connection, String operation, Path payload) throws IOException {
        Map<String, String> headers = new HashMap<>();
        headers.put("db", database);
        headers.put("table", table);
        headers.put("label", label);
        if (payload != null) {
            // Otherwise StarRocks writes NULL into omitted columns instead of using their defaults.
            headers.put("columns", columns);
        }
        JsonNode result = client.request(connection, payload == null ? "POST" : "PUT", "/api/transaction/" + operation, headers, payload);
        if (!"OK".equalsIgnoreCase(result.path("Status").asText())) {
            throw new IOException("StarRocks Stream Load " + operation + " failed");
        }
        identify(result);
        return result;
    }

    public void commit(Connection connection) throws IOException {
        if (!prepared) {
            throw new IOException("Stream Load is not prepared");
        }
        finish(connection, true);
    }

    public void rollback(Connection connection) throws IOException {
        if (txnId != 0) {
            finish(connection, false);
        }
    }

    private void finish(Connection connection, boolean commit) throws IOException {
        prepared = false;
        long id = txnId;
        try {
            if (starRocks) {
                starRequest(connection, commit ? "commit" : "rollback", null);
            } else {
                Map<String, String> headers = Map.of("txn_id", Long.toString(id), "txn_operation", commit ? "commit" : "abort");
                JsonNode result = client.request(connection, "PUT", loadPath + "_2pc", headers, null);
                if (!"Success".equalsIgnoreCase(result.path("status").asText())) {
                    throw new IOException("Stream Load finalization failed");
                }
            }
        } catch (IOException e) {
            // Never replay a write or issue an abort after an ambiguous commit.
            if (!confirmed(connection, commit)) {
                throw new IOException("Unconfirmed Stream Load " + (commit ? "commit" : "rollback") + ", label=" + label + ", txnId=" + id, e);
            }
        } finally {
            txnId = 0;
        }
    }

    private boolean confirmed(Connection connection, boolean commit) {
        try (Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(15);
            try (ResultSet result = statement.executeQuery("SHOW TRANSACTION FROM " + quotedDatabase() + " WHERE ID = " + txnId)) {
                if (result.next() && label.equals(result.getString(2))) {
                    String state = result.getString(4);
                    return commit ? "VISIBLE".equals(state) || "COMMITTED".equals(state) : "ABORTED".equals(state);
                }
            }
        } catch (SQLException e) {
            log.warn("Cannot query Stream Load state, label={}, txnId={}, SQL error={}", label, txnId, e.getErrorCode());
        }
        return false;
    }
}
