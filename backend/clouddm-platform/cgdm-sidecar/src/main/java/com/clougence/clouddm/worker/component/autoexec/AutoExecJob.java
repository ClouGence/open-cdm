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
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.console.autoexec.AutoExecTaskPackageInfo;
import com.clougence.clouddm.api.console.autoexec.DdlExecType;
import com.clougence.clouddm.api.console.autoexec.ErrorStrategy;
import com.clougence.clouddm.api.console.autoexec.ExecJobRService;
import com.clougence.clouddm.api.console.configs.ConfigRService;
import com.clougence.clouddm.api.console.rollback.DataRollbackRService;
import com.clougence.clouddm.api.sidecar.autoexec.*;
import com.clougence.clouddm.api.sidecar.session.execute.AsyncWaitResult;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.execute.dsconf.DsConfigField;
import com.clougence.clouddm.sdk.execute.resultset.echo.Result;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultCount;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultSetCount;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.SessionContextDTO;
import com.clougence.clouddm.sdk.service.ddl.DdlExecCheckResult;
import com.clougence.clouddm.sdk.service.ddl.DdlExecContext;
import com.clougence.clouddm.sdk.service.ddl.DdlExecHandle;
import com.clougence.clouddm.sdk.service.ddl.DdlExecSpi;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;
import com.clougence.clouddm.worker.component.autoexec.storage.ExportStorage;
import com.clougence.clouddm.worker.component.report.ReportUtils;
import com.clougence.clouddm.worker.component.resource.TaskDsResourceManager;
import com.clougence.clouddm.worker.component.session.SessionAgent;
import com.clougence.clouddm.worker.component.session.SessionManager;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.JsonUtils;
import com.clougence.utils.StringUtils;
import com.clougence.utils.ThreadUtils;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.databind.ObjectReader;

import jakarta.annotation.Resource;
import lombok.AccessLevel;
import lombok.Getter;

@Service
@Scope("prototype")
public class AutoExecJob implements Runnable {
    private static final int          PACKAGE_READ_BLOCK_SIZE = 1024 * 1024;

    private static final Logger       log                     = LoggerFactory.getLogger("sql-audit");

    @Resource
    private TaskDsResourceManager     backgroundRM;

    @Resource
    private SessionManager            sessionManager;

    @Resource
    private ConfigRService            configRService;

    @Resource
    private ExecJobRService           execJobRService;

    @Resource
    private DataRollbackRService      dataRollbackRService;

    @Resource
    private ExportStorage             exportStorage;

    private AutoExecJobDTO            job;

    private volatile SessionAgent     sessionAgent;

    @Getter(AccessLevel.PACKAGE)
    private volatile AutoExecProgress progress;

    private List<AutoExecMessageDTO>  messageList             = new LinkedList<>();

    private String                    runningQueryId;

    private String                    preparationError;

    private WorkerIdentity            workerIdentity;

    private RollbackSession           rollbackSession;

    private final AtomicBoolean       pauseRequested          = new AtomicBoolean(false);

    private DataSourceConfig          dsConfig;
    private volatile DdlExecHandle    runningDdlHandle;
    private final Set<String>         ddlTargets              = new HashSet<>();

    public void init(AutoExecJobDTO job) {
        this.job = job;
    }

    public void run() {
        Path taskPackageFile = null;
        boolean completed = false;
        try {
            if (this.pauseRequested.get()) {
                sendMessage(AutoExecMessageDTO.jobPauseMessage(this.job.getJobId()), true);
                log.info("Job paused");
                return;
            }

            // pull package
            try {
                AutoExecTaskPackageInfo taskPackage = this.job.getTaskPackage();
                if (taskPackage == null) {
                    throw new IllegalStateException("Auto execution task package metadata is missing.");
                }

                Path execDirectory = Paths.get(GlobalConfUtils.getTempDataHome(), "exec");
                Files.createDirectories(execDirectory);
                taskPackageFile = execDirectory.resolve(this.job.getJobId() + ".tasks.zip");
                prepareTaskPackage(taskPackageFile, taskPackage);
            } catch (Throwable e) {
                if (this.pauseRequested.get()) {
                    sendMessage(AutoExecMessageDTO.jobPauseMessage(job.getJobId()), true);
                    log.info("Job paused while pulling tasks");
                } else {
                    sendMessage(AutoExecMessageDTO.jobPrepareFailed(job.getJobId(), e.getMessage()), true);
                    log.error("Prepare auto execution task file failed, jobId: {}.msg:{}", job.getJobId(), ExceptionUtils.getRootCauseMessage(e), e);
                }
                return;
            }

            if (this.pauseRequested.get()) {
                sendMessage(AutoExecMessageDTO.jobPauseMessage(job.getJobId()), true);
                log.info("Job paused after pulling tasks");
                return;
            }

            // create session
            try {
                createSession(taskPackageFile);
            } catch (Throwable e) {
                sendMessage(AutoExecMessageDTO.createSessionFailed(this.job.getJobId(), e.getMessage()), true);
                log.error("Failed to create a session for job {}", this.job.getJobId(), e);
                return;
            }

            // exec job
            try {
                log.info("Job start");
                JobResult result = jobWrap(taskPackageFile);
                reportJobResult(result);
                completed = result == JobResult.SUCCESS;
            } catch (Exception e) {
                log.error(e.getMessage(), e);
            }
        } finally {
            if (this.sessionAgent != null) {
                try {
                    this.sessionAgent.close();
                } catch (Exception e) {
                    log.error(e.getMessage(), e);
                }
            }

            if (completed) {
                this.deleteTaskFile(taskPackageFile);
            }
        }
    }

    private void reportJobResult(JobResult result) {
        switch (result) {
            case SUCCESS -> {
                log.info("Job success");
                sendMessage(AutoExecMessageDTO.jobFinishMessage(this.job.getJobId(), this.job.getTaskPackage().getAttachmentId()), true);
            }
            case FAILED -> {
                log.error("Job failed");
                // Rollback setup may fail before any query starts. Console requires a task ID for JOB_FAILED.
                if (runningQueryId == null) {
                    sendMessage(AutoExecMessageDTO.jobPrepareFailed(job.getJobId(), preparationError), true);
                } else {
                    sendMessage(AutoExecMessageDTO.jobFailedMessage(job.getJobId(), runningQueryId), true);
                }
            }
            case PAUSED -> {
                log.warn("Job paused");
                sendMessage(AutoExecMessageDTO.jobPauseMessage(this.job.getJobId()), true);
            }
        }
    }

    //
    // pull package
    //

    private void prepareTaskPackage(Path packageFile, AutoExecTaskPackageInfo expected) throws Exception {
        if (Files.isRegularFile(packageFile)) {
            try {
                if (Files.size(packageFile) == expected.getFileSize() && expected.getMd5().equals(fileMd5(packageFile))) {
                    log.info("Reuse local auto execution task package, jobId: {}, md5: {}", this.job.getJobId(), expected.getMd5());
                    return;
                }
            } catch (Exception e) {
                log.warn("Check local auto execution task package failed, download again, jobId: {}", this.job.getJobId(), e);
            }

            Files.deleteIfExists(packageFile);
        }

        Path downloading = packageFile.resolveSibling(packageFile.getFileName() + ".downloading");
        Files.deleteIfExists(downloading);

        Exception lastError = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                long offset = 0;
                try (OutputStream output = Files.newOutputStream(downloading, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                    while (offset < expected.getFileSize()) {
                        if (this.pauseRequested.get()) {
                            throw new IllegalStateException("Auto execution job stopped while downloading task package.");
                        }

                        int length = (int) Math.min(PACKAGE_READ_BLOCK_SIZE, expected.getFileSize() - offset);
                        byte[] block = this.execJobRService.readPackage(identity(), this.job.getJobId(), expected.getAttachmentId(), offset, length);
                        if (block.length == 0 || block.length > length) {
                            throw new IllegalStateException("Invalid auto execution task package block at offset: " + offset);
                        }

                        output.write(block);
                        offset += block.length;
                    }
                }

                if (Files.size(downloading) == expected.getFileSize() && expected.getMd5().equals(fileMd5(downloading))) {
                    Files.move(downloading, packageFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    return;
                }

                log.warn("Auto execution task package MD5 mismatch, jobId: {}, attempt: {}", this.job.getJobId(), attempt);
            } catch (Exception e) {
                lastError = e;
                if (this.pauseRequested.get()) {
                    throw e;
                }

                log.warn("Download auto execution task package failed, jobId: {}, attempt: {}", this.job.getJobId(), attempt, e);
            } finally {
                Files.deleteIfExists(downloading);
            }
        }

        throw new IllegalStateException("Download auto execution task package failed after retries, jobId: " + this.job.getJobId(), lastError);
    }

    public static String fileMd5(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("MD5");
        byte[] buffer = new byte[64 * 1024];
        try (InputStream input = Files.newInputStream(file)) {
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read > 0) {
                    digest.update(buffer, 0, read);
                }
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    //
    // run job
    //

    private boolean isRollbackBackupEnabled() { return Boolean.TRUE.equals(job.getEnableRollbackBackup()); }

    private boolean isRollbackReplay() { return Boolean.TRUE.equals(job.getRollbackReplay()); }

    private boolean requiresCompleteExecution() {
        return isRollbackBackupEnabled() || isRollbackReplay();
    }

    private boolean requiresTransaction() {
        return job.isEnableTransactional() || requiresCompleteExecution();
    }

    private JobResult jobWrap(Path taskPackageFile) {
        // run() closes this session after terminal reporting; restoring auto-commit here is unnecessary.
        boolean transaction = requiresTransaction();
        boolean commitAttempted = false;
        boolean committed = false;
        try {
            if (transaction) {
                log.info("Transaction start");
                sessionAgent.setAutoCommit(false);
            }

            Connection transactionConnection = null;
            if (requiresCompleteExecution()) {
                if (sessionAgent.isAutoCommit()) {
                    throw new SQLException("Execution requires a transaction.");
                }

                transactionConnection = sessionAgent.executeQuery(connection -> {
                    rollbackSession.precheck(connection);
                    return connection;
                });
            }

            // A pause racing with the final successful cut-over cannot undo it.
            boolean completed = executeTaskPackage(taskPackageFile);
            if (!completed || (!useDdlExec() && pauseRequested.get())) {
                return rollbackBeforeCommit(transaction, null, "Job paused.");
            }

            if (transaction) {
                if (requiresCompleteExecution()) {
                    rollbackSession.authorizeCommit(identity(), sessionAgent, transactionConnection);
                }

                commitAttempted = true;
                sessionAgent.commit();
                committed = true;
                if (isRollbackBackupEnabled()) {
                    publishRollbackSql();
                }

                sendMessage(AutoExecMessageDTO.transactionFinishMessage(job.getJobId()), false);
            }
            return JobResult.SUCCESS;
        } catch (Throwable e) {
            if (runningQueryId == null) {
                preparationError = e.getMessage();
            }

            if (committed) {
                log.error("Post-commit notification failed for job {}", job.getJobId(), e);
                return JobResult.SUCCESS;
            }

            if (commitAttempted) {
                log.error("Auto execution commit outcome unknown, jobId: {}.msg:{}", job.getJobId(), ExceptionUtils.getRootCauseMessage(e), e);
                if (isRollbackBackupEnabled()) {
                    reportRollbackOutcome("UNKNOWN", e.getMessage());
                }
                return JobResult.FAILED;
            }
            return rollbackBeforeCommit(transaction, e, e.getMessage());
        }
    }

    private void publishRollbackSql() {
        try {
            rollbackSession.publishAfterCommit(identity(), sessionAgent);
        } catch (Throwable failure) {
            log.error("Rollback capture failed after commit for job {}", job.getJobId(), failure);
            reportRollbackOutcome("CAPTURE_FAILED", failure.getMessage());
        }
    }

    private JobResult rollbackBeforeCommit(boolean transaction, Throwable error, String reason) {
        if (transaction) {
            try {
                sessionAgent.rollback();
                log.warn("Transaction rollback");
                sendMessage(AutoExecMessageDTO.transactionRollbackMessage(job.getJobId()), false);
            } catch (Exception rollbackError) {
                if (error != null) {
                    error.addSuppressed(rollbackError);
                }

                log.error("Auto execution rollback failed, jobId: {}", job.getJobId(), error == null ? rollbackError : error);
                if (isRollbackBackupEnabled()) {
                    reportRollbackOutcome("UNKNOWN", rollbackError.getMessage());
                }
                return JobResult.FAILED;
            }

            if (isRollbackBackupEnabled()) {
                reportRollbackOutcome("DISCARDED", reason);
            }
        }

        if (error == null || pauseRequested.get()) {
            return JobResult.PAUSED;
        }

        log.error("Auto execution job failed, jobId: {}.msg:{}", job.getJobId(), ExceptionUtils.getRootCauseMessage(error), error);
        return JobResult.FAILED;
    }

    private void createSession(Path taskPackageFile) throws Exception {
        // The catalog/schema chosen for the ticket only lives in SessionContextDTO. Databases such as
        // PostgreSQL cannot switch database on an open connection, so the connection has to be opened
        // against the target database. Mirrors sessionConfigOverrides on the console side.
        Map<String, String> configOverrides = sessionConfigOverrides(this.job.getContextDTO());
        DataSourceConfig dsConfig;
        if (configOverrides.isEmpty()) {
            dsConfig = this.configRService.fetchDsConfig(this.job.getDsId());
        } else {
            dsConfig = this.configRService.fetchDsConfigWithOverrides(this.job.getDsId(), configOverrides);
        }

        if (useDdlExec()) {
            // Each DDL statement opens its own session and releases its locks on close.
            this.dsConfig = dsConfig;
            return;
        }

        if (requiresCompleteExecution()) {
            rollbackSession = RollbackSession.open(job, dsConfig, dataRollbackRService, taskPackageFile.getParent());
        }

        this.sessionAgent = this.sessionManager.createSession(backgroundRM, dsConfig, job.getContextDTO());
        String currentQueryId = this.sessionAgent.getCurrentQueryId();
        sendMessage(AutoExecMessageDTO.createQueryIdMessage(this.job.getJobId(), currentQueryId), true);
        log.info("Created session, query id: {}", currentQueryId);
    }

    private boolean executeTaskPackage(Path taskPackageFile) throws Exception {
        String runId = UUID.randomUUID().toString();
        // Each JSON parser owns one entry. The ZIP stream belongs to the entire package.
        ObjectReader reader = JsonUtils.defaultObjectMapper().readerFor(QueryRequest.class).without(JsonParser.Feature.AUTO_CLOSE_SOURCE);
        try (ZipInputStream zipInput = new ZipInputStream(Files.newInputStream(taskPackageFile), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zipInput.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }

                if (!executeEntry(zipInput, reader, runId)) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean executeEntry(ZipInputStream input, ObjectReader reader, String runId) throws Exception {
        try (JsonParser parser = reader.createParser(input); MappingIterator<QueryRequest> requests = reader.readValues(parser)) {
            while (requests.hasNextValue()) {
                if (pauseRequested.get() || !executeRequest(runId, requests.nextValue())) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean executeRequest(String runId, QueryRequest request) {
        String queryId = request.getQueryId();
        int retryCount = 0;
        while (true) {
            if (pauseRequested.get()) {
                return false;
            }

            this.runningQueryId = queryId;
            String batchId = "autoexec-" + runId + "-" + queryId + "-" + retryCount;
            log.info("Sql start exec, query id: {}, batch id: {}", queryId, batchId);
            try {
                if (useDdlExec()) {
                    return ddlExec(request, retryCount);
                }

                sendMessage(AutoExecMessageDTO.taskStartMessage(queryId), true);
                executeAttempt(request, batchId, retryCount + 1);
                return true;
            } catch (Throwable e) {
                if (pauseRequested.get()) {
                    return false;
                }

                boolean canContinue = job.getExportFormat() == null || (!sessionAgent.isExecuting() && !sessionAgent.hasMore());
                boolean stopOnError = useDdlExec() || requiresCompleteExecution() || !canContinue;
                ErrorStrategy strategy = stopOnError ? ErrorStrategy.NONE : job.getErrorStrategy();
                if (strategy == ErrorStrategy.RETRY && retryCount < job.getRetryCount()) {
                    log.warn("SQL exec failed, retry count: {}, error: {}", retryCount + 1, e.getMessage());
                    sendMessage(AutoExecMessageDTO.taskRetryMessage(queryId), true);
                    long remaining = job.getRetryWaitTime() * 1000;
                    while (remaining > 0 && !pauseRequested.get()) {
                        long delay = Math.min(remaining, 200);
                        ThreadUtils.safeSleep(delay);
                        remaining -= delay;
                    }
                    retryCount++;
                    continue;
                }

                if (strategy == ErrorStrategy.SKIP) {
                    log.info("SQL skipped, query id: {}", queryId);
                    sendMessage(AutoExecMessageDTO.taskSkipMessage(job.getJobId(), this.runningQueryId), false);
                    return true;
                }

                log.error("SQL exec failed, query id: {}, error msg:{}", queryId, e.getMessage(), e);
                sendMessage(AutoExecMessageDTO.taskFailMessage(queryId, e.getMessage(), retryCount + 1), false);
                throw new RuntimeException(e);
            }
        }
    }

    private void executeAttempt(QueryRequest request, String batchId, int attempt) throws Exception {
        String queryId = request.getQueryId();
        AutoExecPhase phase = AutoExecPhase.EXECUTING;
        if (request.hasQueryType(SplitQueryType.SELECT)) {
            phase = AutoExecPhase.QUERYING;
        }
        progress = AutoExecProgress.rows(queryId, batchId, phase, 0, null);
        try {
            if (job.getExportFormat() != null) {
                AutoExecExport export = new AutoExecExport(sessionAgent, pauseRequested::get, batchId, request, snapshot -> progress = snapshot);
                AutoExecExportFile file = export.execute(request, job.getExportFormat(), exportStorage);
                // Publication commits this statement, even if a pause arrives during reporting.
                AutoExecMessageDTO finish = AutoExecMessageDTO.taskFinishMessage(queryId, export.getRowCount(), attempt);
                finish.setJobId(job.getJobId());
                finish.setExportFile(file);
                sendMessage(finish, true);
                return;
            }

            executeStatement(request, batchId, attempt);
        } finally {
            // Do not expose the previous attempt during a retry delay or after termination.
            progress = null;
        }
    }

    private void executeStatement(QueryRequest request, String batchId, int attempt) throws Exception {
        String queryId = request.getQueryId();
        boolean complete = requiresCompleteExecution();
        QueryRequest submittedRequest = complete ? rollbackSession.prepareQuery(request) : request;
        if (pauseRequested.get()) {
            return;
        }

        AsyncWaitResult submitted = sessionAgent.submitQueries(batchId, Collections.singletonList(submittedRequest));
        if (!submitted.isSuccess()) {
            throw new IllegalStateException(submitted.getMessage());
        }

        AutoExecStatementResult statement = new AutoExecStatementResult();
        do {
            for (Result result : sessionAgent.popList()) {
                statement.accept(result, complete, request.getResultConf() != null && request.getResultConf().isFileOnly());
                updateStatementProgress(queryId, batchId, statement, result);
            }

            if (pauseRequested.get() && sessionAgent.isExecuting()) {
                sessionAgent.cancel();
            }

            if (sessionAgent.isExecuting()) {
                ThreadUtils.safeSleep(20);
            }
        } while (sessionAgent.isExecuting() || sessionAgent.hasMore());

        if (pauseRequested.get()) {
            return;
        }

        if (statement.getErrorMessage() != null) {
            throw new IllegalStateException(statement.getErrorMessage());
        }

        if (complete) {
            rollbackSession.recordStatement(request, statement);
        }

        long affectLine = statement.getAffectedRows();
        log.info("SQL exec success,affect line: {}", affectLine);
        if (requiresTransaction()) {
            sendMessage(AutoExecMessageDTO.taskWaitConfirmMessage(queryId, affectLine, attempt), false);
        } else {
            sendMessage(AutoExecMessageDTO.taskFinishMessage(queryId, affectLine, attempt), false);
        }
    }

    private void updateStatementProgress(String queryId, String batchId, AutoExecStatementResult statement, Result result) {
        if (result instanceof ResultCount) {
            progress = AutoExecProgress.rows(queryId, batchId, AutoExecPhase.EXECUTING, statement.getAffectedRows(), null);
        } else if (result instanceof ResultSetCount count) {
            progress = AutoExecProgress.rows(queryId, batchId, AutoExecPhase.QUERYING, count.getFetchCount(), null);
        }
    }

    //
    // life and utils
    //

    private void reportRollbackOutcome(String status, String errorMessage) {
        try {
            this.rollbackSession.reportOutcome(identity(), status, errorMessage);
        } catch (Exception e) {
            log.error("Resolve worker identity failed while reporting rollback outcome, jobId: {}, status: {}", this.job.getJobId(), status, e);
        }
    }

    //
    // DDL execution plugin
    //

    private boolean useDdlExec() {
        DdlExecType ddlExecType = this.job.getDdlExecType();
        return ddlExecType != null && ddlExecType != DdlExecType.DIRECT;
    }

    /**
     * Runs one statement through the DDL execution plugin chosen for the job. The plugin checks the current table, runs
     * the engine and cleans up after it, so nothing of the engine is left in the work directory when this returns.
     */
    private boolean ddlExec(QueryRequest request, int retryCount) {
        String queryId = request.getQueryId();
        log.info("DDL execution started, query id: {}", queryId);

        DdlExecType ddlExecType = this.job.getDdlExecType();
        DdlExecSpi spi = PluginManager.findSpi(DdlExecSpi.class, ddlExecType.name());
        if (spi == null) {
            throw new IllegalStateException("The plugin that runs " + ddlExecType + " is not loaded on this worker.");
        }

        Path workDir = Paths.get(GlobalConfUtils.getTempDataHome(), "ddl-exec", queryId);
        try {
            Files.createDirectories(workDir);
        } catch (IOException e) {
            throw new UncheckedIOException("Create work dir of DDL execution failed: " + workDir, e);
        }

        SessionContextDTO contextDTO = this.job.getContextDTO();
        try (WorkerDdlExecSqlRunner runner = new WorkerDdlExecSqlRunner(this.sessionManager, this.backgroundRM, this.dsConfig, contextDTO, this.job.getDsId())) {
            DdlExecContext context = new DdlExecContext();
            context.setDsConfig(this.dsConfig);
            context.setDatabase(contextDTO.getRdbCatalog());
            context.setSchema(contextDTO.getRdbSchema());
            context.setExecSql(request.getQueryBody());
            context.setLanguageTag(this.job.getLanguageTag());
            context.setWorkDir(workDir.toString());
            context.setOptions(this.job.getDdlExecOptions());
            context.setSqlRunner(runner);
            context.setRepeatedTarget(!this.ddlTargets.add(spi.targetKey(context)));

            // Check each statement against the schema left by the previous statement.
            List<String> warnings = new ArrayList<>();
            List<String> failures = new ArrayList<>();
            for (DdlExecCheckResult check : spi.check(context)) {
                if (check.isWarning()) {
                    warnings.add(check.getMessage());
                }

                if (!check.isPassed()) {
                    failures.add(check.getMessage());
                }
            }

            if (!failures.isEmpty()) {
                failures.addAll(warnings);
                throw new IllegalStateException(String.join(" ", failures));
            }

            if (this.pauseRequested.get()) {
                return false;
            }

            AutoExecMessageDTO start = AutoExecMessageDTO.taskStartMessage(queryId);
            if (!warnings.isEmpty()) {
                start.setMessage(String.join("\n", warnings));
            }
            sendMessage(start, true);

            DdlExecReportListener listener = new DdlExecReportListener(queryId);
            DdlExecHandle handle = spi.start(context, listener);
            this.runningDdlHandle = handle;

            // A worker that shuts down has to stop the engine, or the engine outlives the platform and keeps changing the table.
            Thread stopOnExit = new Thread(() -> this.stopDdl(handle), "ddl-exec-stop-" + queryId);
            Runtime.getRuntime().addShutdownHook(stopOnExit);
            try {
                if (this.pauseRequested.get()) {
                    handle.stop();
                }

                handle.await();
            } catch (Exception e) {
                if (!this.pauseRequested.get()) {
                    throw new IllegalStateException(e.getMessage(), e);
                }

                log.warn("DDL execution stopped, query id: {}, reason: {}", queryId, e.getMessage());
                return false;
            } finally {
                this.runningDdlHandle = null;
                this.removeShutdownHook(stopOnExit);
                handle.close();
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e.getMessage(), e);
        } finally {
            this.deleteWorkDir(workDir);
        }

        // await() returned successfully, even if stop raced with the final rename.
        log.info("DDL execution succeeded, query id: {}", queryId);
        sendMessage(AutoExecMessageDTO.taskFinishMessage(queryId, 0L, retryCount + 1), false);
        return true;
    }

    private void stopDdl(DdlExecHandle handle) {
        try {
            handle.stop();
        } catch (Exception e) {
            log.error("Failed to stop DDL execution.msg:{}", ExceptionUtils.getRootCauseMessage(e), e);
        }
    }

    private void removeShutdownHook(Thread hook) {
        try {
            Runtime.getRuntime().removeShutdownHook(hook);
        } catch (IllegalStateException e) {
            // The JVM is already shutting down, so the hook is about to run anyway.
        }
    }

    private void deleteWorkDir(Path workDir) {
        try (Stream<Path> paths = Files.walk(workDir)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (IOException e) {
            log.warn("Failed to delete DDL working directory: {}", workDir, e);
        }
    }

    private void deleteTaskFile(Path taskFile) {
        if (taskFile == null) {
            return;
        }

        try {
            Files.deleteIfExists(taskFile);
        } catch (IOException e) {
            log.warn("Delete auto execution task file failed: {}", taskFile, e);
        }
    }

    public void pause() throws Exception {
        if (!this.pauseRequested.compareAndSet(false, true)) {
            return;
        }
        log.warn("job start pause");
        // The export polling loop owns driver cancellation, including concurrent timeout and pause.
        if (job.getExportFormat() == null && this.sessionAgent != null && this.sessionAgent.isExecuting()) {
            sessionAgent.cancel();
        }

        DdlExecHandle ddlHandle = this.runningDdlHandle;
        if (ddlHandle != null) {
            ddlHandle.stop();
        }
    }

    private WorkerIdentity identity() throws Exception {
        if (this.workerIdentity == null) {
            this.workerIdentity = ReportUtils.getIdentity();
        }
        return this.workerIdentity;
    }

    /**
     * Turns the ticket's target catalog/schema into datasource config overrides so the session is opened
     * against the database the ticket actually selected. Returns an empty map when no context is available,
     * in which case the caller keeps the datasource defaults.
     */
    private Map<String, String> sessionConfigOverrides(SessionContextDTO context) {
        Map<String, String> configOverrides = new HashMap<>();
        if (context == null) {
            return configOverrides;
        }

        if (StringUtils.isNotBlank(context.getRdbCatalog())) {
            configOverrides.put(DsConfigField.DEFAULT_DATABASE.getConfigName(), context.getRdbCatalog());
        }

        if (StringUtils.isNotBlank(context.getRdbSchema())) {
            configOverrides.put(DsConfigField.DEFAULT_SCHEMA.getConfigName(), context.getRdbSchema());
        }
        return configOverrides;
    }

    private void sendMessage(AutoExecMessageDTO message, boolean immediately) {
        if (job.getTaskPackage() != null && requiresCompleteExecution()) {
            message.setAttachmentId(job.getTaskPackage().getAttachmentId());
        }

        this.messageList.add(message);
        if (immediately) {
            while (true) {
                try {
                    this.execJobRService.reportMessage(identity(), this.messageList);
                    this.messageList = new LinkedList<>();
                    return;
                } catch (Exception e) {
                    log.error("Failed to report execution messages for job {}", this.job.getJobId(), e);
                    // wait next
                    ThreadUtils.sleep(5000);
                }
            }
        }
    }
}
