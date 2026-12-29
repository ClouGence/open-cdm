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
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecExportFile;
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecJobDTO;
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecMessageDTO;
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecPhase;
import com.clougence.clouddm.api.sidecar.autoexec.AutoExecProgress;
import com.clougence.clouddm.api.sidecar.session.execute.AsyncWaitResult;
import com.clougence.clouddm.api.sidecar.session.execute.ResultPhaseOfBatch;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.execute.dsconf.DsConfigField;
import com.clougence.clouddm.sdk.execute.resultset.echo.Result;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultCount;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultMessage;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultSetCount;
import com.clougence.clouddm.sdk.execute.session.MessageLevel;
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
    private ExportStorage             exportStorage;

    private AutoExecJobDTO            job;
    private volatile SessionAgent     sessionAgent;
    @Getter(AccessLevel.PACKAGE)
    private volatile AutoExecProgress progress;
    private List<AutoExecMessageDTO>  messageList             = new LinkedList<>();
    private String                    runningQueryId;
    private WorkerIdentity            workerIdentity;
    private final AtomicBoolean       pauseRequested          = new AtomicBoolean(false);
    private DataSourceConfig          dsConfig;
    private volatile DdlExecHandle    runningDdlHandle;
    private final Set<String>         ddlTargets              = new HashSet<>();

    public void init(AutoExecJobDTO job) {
        this.job = job;
    }

    @Override
    public void run() {
        Path taskPackageFile = null;
        boolean completed = false;
        try {
            // dog
            if (this.pauseRequested.get()) {
                sendMessage(AutoExecMessageDTO.jobPauseMessage(this.job.getJobId()), true);
                log.info("job paused");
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
                    log.info("job paused while pulling tasks");
                } else {
                    sendMessage(AutoExecMessageDTO.jobPrepareFailed(job.getJobId(), e.getMessage()), true);
                    log.error("prepare auto execution task file failed, jobId: " + job.getJobId(), e);
                }
                return;
            }
            if (this.pauseRequested.get()) {
                sendMessage(AutoExecMessageDTO.jobPauseMessage(job.getJobId()), true);
                log.info("job paused after pulling tasks");
                return;
            }

            // create session
            try {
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

                if (this.useDdlExec()) {
                    // Open a dedicated session per statement so its lock is released before the next statement.
                    this.dsConfig = dsConfig;
                } else {
                    this.sessionAgent = this.sessionManager.createSession(backgroundRM, dsConfig, this.job.getContextDTO());
                    String currentQueryId = this.sessionAgent.getCurrentQueryId();
                    sendMessage(AutoExecMessageDTO.createQueryIdMessage(this.job.getJobId(), currentQueryId), true);
                    log.info("Session created, query id: " + currentQueryId);
                }
            } catch (Throwable e) {
                sendMessage(AutoExecMessageDTO.createSessionFailed(this.job.getJobId(), e.getMessage()), true);
                log.error("create session failed", e);
                return;
            }

            // exec job
            try {
                log.info("job start");
                JobResult result = jobWrap(taskPackageFile);
                switch (result) {
                    case SUCCESS:
                        log.info("job success");
                        sendMessage(AutoExecMessageDTO.jobFinishMessage(this.job.getJobId(), this.job.getTaskPackage().getAttachmentId()), true);
                        completed = true;
                        break;
                    case FAILED:
                        log.error("job failed");
                        sendMessage(AutoExecMessageDTO.jobFailedMessage(this.job.getJobId(), this.runningQueryId), true);
                        break;
                    case PAUSED:
                        log.warn("job paused");
                        sendMessage(AutoExecMessageDTO.jobPauseMessage(this.job.getJobId()), true);
                        break;
                }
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

    //
    // pull package
    //

    private void prepareTaskPackage(Path packageFile, AutoExecTaskPackageInfo expected) throws Exception {
        if (Files.isRegularFile(packageFile)) {
            try {
                if (Files.size(packageFile) == expected.getFileSize() && expected.getMd5().equals(fileMd5(packageFile))) {
                    log.info("reuse local auto execution task package, jobId: {}, md5: {}", this.job.getJobId(), expected.getMd5());
                    return;
                }
            } catch (Exception e) {
                log.warn("check local auto execution task package failed, download again, jobId: {}", this.job.getJobId(), e);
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
                log.warn("auto execution task package MD5 mismatch, jobId: {}, attempt: {}", this.job.getJobId(), attempt);
            } catch (Exception e) {
                lastError = e;
                if (this.pauseRequested.get()) {
                    throw e;
                }
                log.warn("download auto execution task package failed, jobId: {}, attempt: {}", this.job.getJobId(), attempt, e);
            } finally {
                Files.deleteIfExists(downloading);
            }
        }

        throw new IllegalStateException("Download auto execution task package failed after retries, jobId: " + this.job.getJobId(), lastError);
    }

    private String fileMd5(Path file) throws Exception {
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

    private JobResult jobWrap(Path taskPackageFile) {
        // run() closes this session after terminal reporting; restoring auto-commit here is unnecessary.
        boolean transaction = job.isEnableTransactional();
        try {
            if (transaction) {
                log.info("transaction start");
                sessionAgent.setAutoCommit(false);
            }

            boolean completed = jobRun(taskPackageFile);
            if (!completed) {
                if (transaction) {
                    sessionAgent.rollback();
                    log.warn("transaction rollback");
                    sendMessage(AutoExecMessageDTO.transactionRollbackMessage(job.getJobId()), false);
                }
                return JobResult.PAUSED;
            }

            // A completed cut-over is final. Pending statements already honor pause in jobRunItem.
            if (!this.useDdlExec() && pauseRequested.get()) {
                if (transaction) {
                    sessionAgent.rollback();
                    log.warn("transaction rollback");
                    sendMessage(AutoExecMessageDTO.transactionRollbackMessage(job.getJobId()), false);
                }
                return JobResult.PAUSED;
            }

            if (transaction) {
                sessionAgent.commit();
                log.info("transaction group commit");
                sendMessage(AutoExecMessageDTO.transactionFinishMessage(job.getJobId()), false);
            }
            return JobResult.SUCCESS;
        } catch (Throwable e) {
            if (transaction) {
                try {
                    sessionAgent.rollback();
                    log.warn("transaction rollback");
                    sendMessage(AutoExecMessageDTO.transactionRollbackMessage(job.getJobId()), false);
                } catch (Exception rollbackError) {
                    e.addSuppressed(rollbackError);
                    log.error("auto execution job failed, jobId: " + job.getJobId(), e);
                    return JobResult.FAILED;
                }
            }
            if (pauseRequested.get()) {
                return JobResult.PAUSED;
            }
            log.error("auto execution job failed, jobId: " + job.getJobId(), e);
            return JobResult.FAILED;
        }
    }

    private boolean jobRun(Path taskPackageFile) throws IOException {
        // A new job run reuses task query IDs and restarts their retry counters.
        String runId = UUID.randomUUID().toString();
        ObjectReader requestReader = JsonUtils.defaultObjectMapper().readerFor(QueryRequest.class);
        try (ZipInputStream zipInput = new ZipInputStream(Files.newInputStream(taskPackageFile), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zipInput.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    try (JsonParser parser = JsonUtils.defaultObjectMapper().getFactory().createParser(zipInput)) {
                        parser.disable(JsonParser.Feature.AUTO_CLOSE_SOURCE);
                        try (MappingIterator<QueryRequest> requests = requestReader.readValues(parser)) {
                            while (requests.hasNextValue()) {
                                if (!jobRunItem(runId, requests.nextValue())) {
                                    return false;
                                }
                            }
                        }
                    }
                }
                zipInput.closeEntry();
            }
        }
        return true;
    }

    private boolean jobRunItem(String runId, QueryRequest request) throws IOException {
        String queryId = request.getQueryId();
        int retryCount = 0;
        while (true) {
            if (pauseRequested.get()) {
                return false;
            }

            this.runningQueryId = queryId;
            String batchId = "autoexec-" + runId + "-" + queryId + "-" + retryCount;
            log.info("Sql start exec, query id: {}, batch id: {}", queryId, batchId);
            sendMessage(AutoExecMessageDTO.taskStartMessage(queryId), true);
            try {
                if (this.useDdlExec()) {
                    return this.ddlExec(request, retryCount);
                }

                return executeAttempt(request, batchId, retryCount + 1);
            } catch (Throwable e) {
                if (pauseRequested.get()) {
                    return false;
                }
                boolean canContinue = !this.useDdlExec() && (job.getExportFormat() == null || (!sessionAgent.isExecuting() && !sessionAgent.hasMore()));
                if (canContinue && job.getErrorStrategy() == ErrorStrategy.RETRY && retryCount < job.getRetryCount()) {
                    log.warn("sql exec failed,wait next retry,retry count :{},error msg:{}", retryCount + 1, e.getMessage());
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
                if (canContinue && job.getErrorStrategy() == ErrorStrategy.SKIP) {
                    log.info("sql skipped, query id: {}", queryId);
                    sendMessage(AutoExecMessageDTO.taskSkipMessage(job.getJobId(), this.runningQueryId), false);
                    return true;
                }

                log.error("sql exec failed, query id: {}, error msg:{}", queryId, e.getMessage());
                sendMessage(AutoExecMessageDTO.taskFailMessage(queryId, e.getMessage(), retryCount + 1), false);
                throw e;
            }
        }
    }

    private boolean executeAttempt(QueryRequest request, String batchId, int attempt) throws IOException {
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
                return true;
            }

            return executeStatement(request, batchId, attempt);
        } finally {
            // Do not expose the previous attempt during a retry delay or after termination.
            progress = null;
        }
    }

    private boolean executeStatement(QueryRequest request, String batchId, int attempt) {
        String queryId = request.getQueryId();
        AsyncWaitResult submitted = sessionAgent.submitQueries(batchId, Collections.singletonList(request));
        if (!submitted.isSuccess()) {
            throw new IllegalStateException(submitted.getMessage());
        }

        long affectLine = 0;
        String errorMessage = null;
        do {
            for (Result result : sessionAgent.popList()) {
                if (result instanceof ResultCount count) {
                    affectLine += Math.max(0, count.getUpdateCount());
                    progress = AutoExecProgress.rows(queryId, batchId, AutoExecPhase.EXECUTING, affectLine, null);
                } else if (result instanceof ResultSetCount count) {
                    progress = AutoExecProgress.rows(queryId, batchId, AutoExecPhase.QUERYING, count.getFetchCount(), null);
                } else if (result instanceof ResultMessage && ((ResultMessage) result).getLevel() == MessageLevel.Error) {
                    errorMessage = result.getMessage();
                } else if (result instanceof ResultPhaseOfBatch phase && phase.getFailure() != null && errorMessage == null && request.getResultConf().isFileOnly()) {
                    errorMessage = phase.getFailure().name();
                }
            }
            if (pauseRequested.get() && sessionAgent.isExecuting()) {
                sessionAgent.cancel();
            }
            if (sessionAgent.isExecuting()) {
                ThreadUtils.safeSleep(20);
            }
        } while (sessionAgent.isExecuting() || sessionAgent.hasMore());

        if (pauseRequested.get()) {
            return false;
        }
        if (errorMessage != null) {
            throw new IllegalStateException(errorMessage);
        }
        log.info("sql exec success,affect line: {}", affectLine);
        if (job.isEnableTransactional()) {
            sendMessage(AutoExecMessageDTO.taskWaitConfirmMessage(queryId, affectLine, attempt), false);
        } else {
            sendMessage(AutoExecMessageDTO.taskFinishMessage(queryId, affectLine, attempt), false);
        }
        return true;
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
            List<String> failures = new ArrayList<>();
            for (DdlExecCheckResult check : spi.check(context)) {
                if (check.isWarning()) {
                    this.queueDdlMessages(List.of(AutoExecMessageDTO.taskLogMessage(queryId, check.getMessage())));
                }

                if (!check.isPassed()) {
                    failures.add(check.getMessage());
                }
            }

            if (!failures.isEmpty()) {
                throw new IllegalStateException(String.join(" ", failures));
            }

            if (this.pauseRequested.get()) {
                return false;
            }

            DdlExecReportListener listener = new DdlExecReportListener(this, queryId);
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
                this.queueDdlMessages(listener.drainLogs());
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

    //
    // life and utils
    //

    private void deleteTaskFile(Path taskFile) {
        if (taskFile == null) {
            return;
        }
        try {
            Files.deleteIfExists(taskFile);
        } catch (IOException e) {
            log.warn("delete auto execution task file failed: {}", taskFile, e);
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

        // The statement that is running when the pause arrives is stopped afterwards, when the plugin has started it.
        DdlExecHandle ddlHandle = this.runningDdlHandle;
        if (ddlHandle != null) {
            ddlHandle.stop();
        }
    }

    /** Sends messages of a DDL execution plugin right away; called from the engine's own threads. */
    public void sendDdlMessages(List<AutoExecMessageDTO> messages) {
        this.queueDdlMessages(messages);
        this.flushMessages();
    }

    /** Queues log lines of a DDL execution plugin; they leave with the next message that is sent right away. */
    private synchronized void queueDdlMessages(List<AutoExecMessageDTO> messages) {
        this.messageList.addAll(messages);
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

    private synchronized void sendMessage(AutoExecMessageDTO message, boolean immediately) {
        this.messageList.add(message);
        if (immediately) {
            this.flushMessages();
        }
    }

    private synchronized void flushMessages() {
        while (true) {
            try {
                this.execJobRService.reportMessage(identity(), this.messageList);
                this.messageList = new LinkedList<>();
                return;
            } catch (Exception e) {
                log.error("Failed to report execution message.msg:{}", ExceptionUtils.getRootCauseMessage(e), e);
                // wait next
                ThreadUtils.sleep(5000);
            }
        }
    }
}
