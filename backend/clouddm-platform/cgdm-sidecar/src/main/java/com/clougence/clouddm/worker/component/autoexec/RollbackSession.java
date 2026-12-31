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

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.clougence.clouddm.api.console.rollback.DataRollbackRService;
import com.clougence.clouddm.api.console.rollback.RollbackCheckpoint;
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecJobDTO;
import com.clougence.clouddm.api.sidecar.autoexec.RollbackSqlValidator;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.rollback.DataRollbackSpi;
import com.clougence.clouddm.sdk.rollback.RollbackPolicyConfig;
import com.clougence.clouddm.sdk.rollback.RollbackRequest;
import com.clougence.clouddm.worker.component.session.SessionAgent;
import com.clougence.utils.JsonUtils;

/** Holds per-execution rollback capture and replay state for one AutoExecJob run. */
public class RollbackSession {

    private static final Logger        log = LoggerFactory.getLogger("sql-audit");

    private final DataRollbackRService dataRollbackRService;

    private final long                 jobId;

    private final long                 attachmentId;

    private final boolean              backupEnabled;

    private final boolean              replay;

    private final DataRollbackSpi      plugin;

    private final DataSourceConfig     captureConfig;

    private final RollbackPolicyConfig policy;

    private final RollbackTransfer     transfer;

    private int                        statements;

    private long                       affectedRows;

    private RollbackCheckpoint         checkpoint;

    private RollbackSession(DataRollbackRService dataRollbackRService, long jobId, long attachmentId, boolean backupEnabled, boolean replay, DataRollbackSpi plugin,
                            DataSourceConfig captureConfig, RollbackPolicyConfig policy, RollbackTransfer transfer){
        this.dataRollbackRService = dataRollbackRService;
        this.jobId = jobId;
        this.attachmentId = attachmentId;
        this.backupEnabled = backupEnabled;
        this.replay = replay;
        this.plugin = plugin;
        this.captureConfig = captureConfig;
        this.policy = policy;
        this.transfer = transfer;
    }

    public static RollbackSession open(AutoExecJobDTO job, DataSourceConfig dsConfig, DataRollbackRService dataRollbackRService, Path execDir) {
        boolean backupEnabled = Boolean.TRUE.equals(job.getEnableRollbackBackup());
        boolean replay = Boolean.TRUE.equals(job.getRollbackReplay());
        long jobId = job.getJobId();
        long attachmentId = job.getTaskPackage().getAttachmentId();
        if (!backupEnabled) {
            return new RollbackSession(dataRollbackRService, jobId, attachmentId, false, replay, null, null, null, null);
        }

        DataRollbackSpi spi = requirePlugin(job, dsConfig);
        RollbackTransfer transfer = new RollbackTransfer(dataRollbackRService, jobId, attachmentId, 0, execDir);
        return new RollbackSession(dataRollbackRService, jobId, attachmentId, true, replay, spi, dsConfig, job.getRollbackPolicy(), transfer);
    }

    private static DataRollbackSpi requirePlugin(AutoExecJobDTO job, DataSourceConfig config) {
        if (job.getRollbackPolicy() == null) {
            throw new IllegalStateException("Missing rollback backup policy.");
        }

        DataRollbackSpi spi = PluginManager.findSpi(DataRollbackSpi.class, DataRollbackSpi.NAME);
        if (spi == null || !spi.supports(config.getDataSourceType())) {
            throw new IllegalStateException("CloudDM Data Rollback is unavailable on this Sidecar.");
        }
        return spi;
    }

    public void precheck(Connection connection) throws Exception {
        if (backupEnabled) {
            plugin.precheck(captureConfig, connection);
        }
    }

    public QueryRequest prepareQuery(QueryRequest request) {
        if (request.isUseCallable() || request.isUseExplain() || request.isUseCompile()) {
            throw new IllegalStateException("Expected a single rollback DML for query " + request.getQueryId());
        }

        RollbackSqlValidator.requireDml(request.getQueryTypes(), replay);
        if (!backupEnabled) {
            return request;
        }

        QueryRequest marked = request.clone();
        marked.setQueryBody(RollbackRequest.mark(jobId, attachmentId, statements + 1, request.getQueryBody()));
        return marked;
    }

    public void recordStatement(QueryRequest request, AutoExecStatementResult statement) {
        long affected = statement.getAffectedRows();
        RollbackSqlValidator.requireResult(request, statement.getUpdateResults(), affected, replay);
        statements = Math.incrementExact(statements);
        affectedRows = Math.addExact(affectedRows, affected);
    }

    public void authorizeCommit(WorkerIdentity identity, SessionAgent sessionAgent, Connection transactionConnection) throws Exception {
        if (statements == 0) {
            throw new IllegalStateException("Empty rollback execution.");
        }

        if (sessionAgent.isAutoCommit() || transactionConnection == null || transactionConnection != sessionAgent.executeQuery(connection -> connection)) {
            throw new SQLException("Execution transaction is no longer active on its original connection.");
        }

        String checkpointJson = null;
        if (backupEnabled) {
            checkpoint = new RollbackCheckpoint();
            checkpoint.setStatements(statements);
            checkpoint.setAffectedRows(affectedRows);
            checkpoint.setStart(readPosition(sessionAgent));
            checkpointJson = JsonUtils.toJson(checkpoint);
        }

        if (!dataRollbackRService.prepareCommit(identity, jobId, attachmentId, checkpointJson)) {
            throw new IllegalStateException("Rollback commit was not authorized for this task package.");
        }
    }

    // A failed capture or upload must never cause a committed business transaction to run again.
    public void publishAfterCommit(WorkerIdentity identity, SessionAgent sessionAgent) {
        if (!backupEnabled) {
            return;
        }

        try {
            checkpoint.setEnd(readPosition(sessionAgent));
            String checkpointJson = JsonUtils.toJson(checkpoint);
            if (!transfer.reportOutcome(identity, "COMMITTED_PENDING", null, checkpointJson)) {
                throw new IllegalStateException("Could not confirm rollback checkpoint with Console.");
            }

            transfer.generate(identity, plugin, captureConfig, checkpointJson, policy, sessionAgent::executeQuery);
        } catch (Throwable failure) {
            log.error("Rollback capture failed after commit for job {}", jobId, failure);
            transfer.reportOutcome(identity, "CAPTURE_FAILED", failure.getMessage());
        }
    }

    public void reportOutcome(WorkerIdentity identity, String status, String errorMessage) {
        if (backupEnabled) {
            transfer.reportOutcome(identity, status, errorMessage);
        }
    }

    private Object readPosition(SessionAgent sessionAgent) throws Exception {
        String position = sessionAgent.executeQuery(plugin::getCheckpoint);
        Object value = JsonUtils.toObj(position, Object.class);
        if (value == null) {
            throw new IllegalStateException("Missing rollback source position.");
        }
        return value;
    }
}
