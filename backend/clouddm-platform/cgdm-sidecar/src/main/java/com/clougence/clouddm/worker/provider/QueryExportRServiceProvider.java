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
package com.clougence.clouddm.worker.provider;

import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.common.boot.UnifiedPostConstruct;
import com.clougence.clouddm.api.console.notify.NotifyRService;
import com.clougence.clouddm.api.console.sqlaudit.SqlStatus;
import com.clougence.clouddm.api.sidecar.session.execute.QueryExportRService;
import com.clougence.clouddm.api.sidecar.session.execute.QueryExportTaskDTO;
import com.clougence.clouddm.comm.RSocketApiClass;
import com.clougence.clouddm.comm.model.RSocketSendDTO;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.execute.resultset.file.FileFormatConvert;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.worker.component.export.StreamExportResultBuilder;
import com.clougence.clouddm.worker.component.notify.SidecarSqlNotifyService;
import com.clougence.clouddm.worker.component.resource.TaskDsResourceManager;
import com.clougence.clouddm.worker.component.session.SessionAgent;
import com.clougence.clouddm.worker.component.session.SessionManager;
import com.clougence.clouddm.worker.services.SidecarFileServiceImpl;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RSocketApiClass
public class QueryExportRServiceProvider implements QueryExportRService, UnifiedPostConstruct {

    @Resource
    private TaskDsResourceManager    taskRM;
    @Resource
    private SessionManager           sessionManager;
    @Resource
    private NotifyRService           notifyRService;
    @Resource
    private SidecarFileServiceImpl   fileService;
    @Resource
    private SidecarSqlNotifyService  sqlNotifyService;
    private String                   localWsn;

    @Override
    public void init() throws Exception {
        this.localWsn = GlobalConfUtils.loadGlobalConf().getWsn();
    }

    @Override
    public void stop() {

    }

    @Override
    public String exportQuery(RSocketSendDTO sendDTO, QueryExportTaskDTO task) {
        Executor executor = this.taskRM.getExecutor(task.getDsConfig());
        try {
            executor.execute(() -> runTask(task));
        } catch (RejectedExecutionException e) {
            String message = "Export task is rejected, please try again later, " + e.getMessage();
            log.error("Query export task is rejected, exportId={}, {}", task.getExportId(), message, e);
            finishFailed(task, message);
            return null;
        }
        return "wsn://" + this.localWsn + "/" + URLEncoder.encode(task.getDstFile(), StandardCharsets.UTF_8);
    }

    private void runTask(QueryExportTaskDTO task) {
        QueryRequest query = task.getQueryRequest();
        String sessionId = task.getContextDTO().getSessionId();
        SessionAgent sessionAgent = null;
        StreamExportResultBuilder builder = null;
        boolean success = false;
        long total = 0;
        String failureMessage = null;
        try {
            FileFormatConvert convert = PluginManager.findSpi(FileFormatConvert.class, task.getFormatName());
            if (convert == null) {
                throw new IOException("Export failed, unsupported format: " + task.getFormatName());
            }
            if (!convert.supportsStreaming()) {
                throw new IOException("Export failed, format does not support streaming: " + task.getFormatName());
            }

            File dstFile = this.fileService.createFileObject(task.getDstFile(), false);
            if (this.fileService.existsFile(dstFile)) {
                throw new IOException("Export failed, target file already exists: " + task.getDstFile());
            }
            if (!this.fileService.touchFile(dstFile)) {
                throw new IOException("Export failed, cannot create target file: " + task.getDstFile());
            }

            log.info("Query export task started, exportId={}, dstFile={}", task.getExportId(), task.getDstFile());
            task.getContextDTO().setMaxIdleTimeSec(0);
            sessionAgent = this.sessionManager.createSession(this.taskRM, task.getDsConfig(), task.getContextDTO());

            builder = new StreamExportResultBuilder(query, task.getExportId(), convert, task.getOption(), dstFile.getAbsoluteFile(), log,
                (message, from, to, current) -> this.notifyRService
                    .notifyConvertProgress(task.getPuid(), task.getUserId(), task.getSrcFileId(), task.getExportId(), message, from, to, current));

            this.sqlNotifyService.beginForQuery(query, sessionId);
            this.notifyRService.notifyConvertProgress(task.getPuid(), task.getUserId(), task.getSrcFileId(), task.getExportId(), "convert task started, file is " + task.getDstFile(), 0,
                100, 0);

            sessionAgent.executeTaskQuery(query, builder);
            total = builder.finish();
            success = true;
        } catch (Throwable e) {
            failureMessage = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.error("Query export task failed, exportId={}, {}", task.getExportId(), failureMessage, e);
        } finally {
            if (builder != null && !success) {
                builder.abort();
            }
            if (sessionAgent != null) {
                this.sessionManager.closeSessionById(sessionId);
            }
            if (success) {
                log.info("Query export task finished, exportId={}, rows={}", task.getExportId(), total);
                finishSuccess(task, total);
            } else {
                deletePartialFile(task.getDstFile());
                finishFailed(task, failureMessage);
            }
        }
    }

    private void finishSuccess(QueryExportTaskDTO task, long total) {
        try {
            this.sqlNotifyService.finishForQuery(task.getQueryRequest(), task.getContextDTO().getSessionId(), SqlStatus.SUCCESS, 0, total, null);
        } catch (Exception e) {
            log.error("Report export query audit finish failed, exportId=" + task.getExportId(), e);
        }
        try {
            this.notifyRService.notifyConvertFinish(task.getPuid(), task.getUserId(), task.getSrcFileId(), task.getExportId(), "convert task finished, file is " + task.getDstFile(),
                total);
        } catch (Exception e) {
            log.error("Notify export finish failed, exportId=" + task.getExportId(), e);
        }
    }

    private void finishFailed(QueryExportTaskDTO task, String message) {
        String finalMessage = message == null ? "Export failed." : message;
        try {
            this.sqlNotifyService.finishForQuery(task.getQueryRequest(), task.getContextDTO().getSessionId(), SqlStatus.FAILURE, 0, 0, finalMessage);
        } catch (Exception e) {
            log.error("Report export query audit failure failed, exportId=" + task.getExportId(), e);
        }
        try {
            this.notifyRService.notifyConvertFailed(task.getPuid(), task.getUserId(), task.getSrcFileId(), task.getExportId(), "convert task failed, " + finalMessage);
        } catch (Exception e) {
            log.error("Notify export failure failed, exportId=" + task.getExportId(), e);
        }
    }

    private void deletePartialFile(String dstFile) {
        try {
            File file = this.fileService.createFileObject(dstFile, false);
            if (this.fileService.existsFile(file)) {
                this.fileService.deleteFile(file);
            }
        } catch (Exception e) {
            log.warn("Delete incomplete export file failed, dstFile=" + dstFile, e);
        }
    }
}
