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
package com.clougence.clouddm.console.web.service.approval;

import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.async.WebAsyncTask;

import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.api.common.boot.UnifiedPostConstruct;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.common.rpc.ResWebDataUtils;
import com.clougence.clouddm.api.console.autoexec.ExportFormat;
import com.clougence.clouddm.comm.BulkFileReader;
import com.clougence.clouddm.comm.model.BulkFileReadRequest;
import com.clougence.clouddm.console.web.component.approval.model.AuthorizedExportFile;
import com.clougence.clouddm.console.web.component.cluster.ConsoleBulkFileRouter;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.service.auth.RdpUserService;
import com.clougence.clouddm.console.web.util.NamedThreadFactory;
import com.clougence.clouddm.platform.dal.model.ResourceType;
import com.clougence.clouddm.platform.dal.model.monitor.AuditType;
import com.clougence.clouddm.platform.dal.model.monitor.SecurityLevel;
import com.clougence.rdp.service.RdpOpAuditService;
import com.clougence.utils.JsonUtils;
import com.clougence.utils.StringUtils;

import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import reactor.core.Exceptions;
import reactor.core.publisher.Flux;

@Slf4j
@Service
public class TicketExportDownloadService implements UnifiedPostConstruct {

    private static final int       MAX_CONCURRENT_DOWNLOADS = 16;
    private static final String    CACHE_CONTROL_NO_STORE   = "private, no-store, no-cache, must-revalidate";
    private static final String    RESULT_WRITTEN           = "SERVER_WRITE_COMPLETED";
    private static final String    RESULT_DISCONNECTED      = "CLIENT_DISCONNECTED";
    private static final String    RESULT_FAILED            = "FAILED";
    private static final String    RESULT_DENIED            = "DENIED";
    private static final String    RESULT_BUSY              = "REJECTED_BUSY";

    @Resource
    private ApprovalControlService approvalControlService;
    @Resource
    private ConsoleBulkFileRouter  bulkFileRouter;
    @Resource
    private RdpOpAuditService      opAuditService;

    private ThreadPoolTaskExecutor downloadExecutor;
    private Semaphore              downloadPermits          = new Semaphore(MAX_CONCURRENT_DOWNLOADS);

    @Override
    public void init() {
        this.downloadPermits = new Semaphore(MAX_CONCURRENT_DOWNLOADS);
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadFactory(new NamedThreadFactory("ticket-export-download", true));
        executor.setCorePoolSize(MAX_CONCURRENT_DOWNLOADS);
        executor.setMaxPoolSize(MAX_CONCURRENT_DOWNLOADS);
        executor.setAllowCoreThreadTimeOut(true);
        executor.setKeepAliveSeconds(60);
        executor.setQueueCapacity(MAX_CONCURRENT_DOWNLOADS);
        executor.initialize();
        this.downloadExecutor = executor;
    }

    public WebAsyncTask<Void> download(Long ticketId, long fileId, HttpServletRequest request, HttpServletResponse response) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        String requestUri = request.getRequestURI();
        String remoteAddr = request.getRemoteAddr();
        String protocol = request.getProtocol();
        Locale locale = DmI18nUtils.getLocale();

        AuthorizedExportFile file;
        try {
            file = this.approvalControlService.authorizeExportFileDownload(puid, uid, ticketId, fileId);
        } catch (ErrorMessageException e) {
            int status = mapAuthErrorStatus(e.getErrorCode());
            if (I18nDmMsgKeys.TICKET_EXPORT_DOWNLOAD_NO_PERMISSION.name().equals(e.getErrorCode())) {
                recordDeniedAudit(puid, uid, requestUri, remoteAddr, ticketId, fileId, e.getErrorCode());
            }
            writeJsonError(response, status, e.getErrorCode(), e.getErrorMessage());
            return null;
        }

        if (!this.downloadPermits.tryAcquire()) {
            String message = DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_EXPORT_DOWNLOAD_BUSY.name(), locale);
            recordTransferAudit(puid, uid, requestUri, remoteAddr, file, 0L, 0L, RESULT_BUSY, I18nDmMsgKeys.TICKET_EXPORT_DOWNLOAD_BUSY.name());
            writeJsonError(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, I18nDmMsgKeys.TICKET_EXPORT_DOWNLOAD_BUSY.name(), message);
            return null;
        }

        AtomicBoolean released = new AtomicBoolean(false);
        Runnable releasePermit = () -> {
            if (released.compareAndSet(false, true)) {
                this.downloadPermits.release();
            }
        };

        WebAsyncTask<Void> task = new WebAsyncTask<>(0L, this.downloadExecutor, () -> {
            try {
                streamExportFile(puid, uid, requestUri, remoteAddr, protocol, locale, file, response);
                return null;
            } finally {
                releasePermit.run();
            }
        });
        task.onCompletion(releasePermit);
        return task;
    }

    private void streamExportFile(String puid, String uid, String requestUri, String remoteAddr, String protocol, Locale locale, AuthorizedExportFile file,
                                  HttpServletResponse response) {
        long startedAt = DmTime.millis();
        long expectedBytes = file.fileSize();
        long writtenBytes = 0L;
        boolean headersCommitted = false;
        AtomicBoolean clientWriteFailed = new AtomicBoolean(false);
        String result = RESULT_FAILED;
        String auditError = null;

        try {
            Flux<byte[]> chunks = this.bulkFileRouter.read(file.workerSeqNumber(), new BulkFileReadRequest(file.fileKey(), 0L, expectedBytes));
            byte[] pending = null;
            ServletOutputStream output = null;

            try (Stream<byte[]> stream = chunks.toStream(1)) {
                Iterator<byte[]> iterator = stream.iterator();
                while (iterator.hasNext()) {
                    byte[] next = iterator.next();
                    if (next == null || next.length == 0 || next.length > BulkFileReader.CHUNK_BYTES) {
                        throw new IOException("Invalid export chunk length");
                    }

                    if (pending == null) {
                        if (next.length > expectedBytes) {
                            throw new IOException("Export stream exceeded expected file size");
                        }
                        pending = next;
                        continue;
                    }

                    if (writtenBytes + pending.length + next.length > expectedBytes) {
                        throw new IOException("Export stream exceeded expected file size");
                    }

                    if (!headersCommitted) {
                        writeDownloadHeaders(response, protocol, file);
                        headersCommitted = true;
                        output = response.getOutputStream();
                    }

                    writeClientChunk(output, pending, clientWriteFailed);
                    writtenBytes += pending.length;
                    pending = next;
                }

                // Only flush the final chunk after upstream completion confirms the exact expected size.
                long finalTotal = writtenBytes;
                if (pending != null) {
                    finalTotal += pending.length;
                }

                if (finalTotal != expectedBytes) {
                    throw new EOFException("Export file stream ended early: actual=" + finalTotal + ", expected=" + expectedBytes);
                }

                if (!headersCommitted) {
                    writeDownloadHeaders(response, protocol, file);
                    headersCommitted = true;
                    output = response.getOutputStream();
                }

                if (pending != null) {
                    writeClientChunk(output, pending, clientWriteFailed);
                    writtenBytes += pending.length;
                } else {
                    flushZeroByteResponse(response, clientWriteFailed);
                }

                result = RESULT_WRITTEN;
            }
        } catch (Throwable e) {
            Throwable cause = Exceptions.unwrap(e);
            if (clientWriteFailed.get()) {
                result = RESULT_DISCONNECTED;
                auditError = cause.getClass().getSimpleName();
                log.info("Ticket export download cancelled by client disconnect: ticketId={}, fileId={}, writtenBytes={}, expectedBytes={}", file.ticketId(), file
                    .fileId(), writtenBytes, expectedBytes);
            } else if (!headersCommitted && !response.isCommitted()) {
                I18nDmMsgKeys errorKey = classifyStartupError(file, cause);
                int status = mapStartupErrorStatus(errorKey);
                result = RESULT_FAILED;
                auditError = errorKey.name();
                log.error("Ticket export download failed before response commit: ticketId={}, fileId={}, wsn={}", file.ticketId(), file.fileId(), file.workerSeqNumber(), cause);
                writeJsonError(response, status, errorKey.name(), DmI18nUtils.getMessage(errorKey.name(), locale));
            } else {
                // Headers and partial file bytes were already committed; abort without appending JSON error text.
                result = RESULT_FAILED;
                auditError = cause.getClass().getSimpleName();
                log.error("Ticket export download interrupted mid-stream: ticketId={}, fileId={}, wsn={}, writtenBytes={}, expectedBytes={}", file.ticketId(), file.fileId(), file
                    .workerSeqNumber(), writtenBytes, expectedBytes, cause);
            }
        } finally {
            long durationMs = Math.max(0L, DmTime.millis() - startedAt);
            recordTransferAudit(puid, uid, requestUri, remoteAddr, file, writtenBytes, durationMs, result, auditError);
        }
    }

    private void writeClientChunk(ServletOutputStream output, byte[] chunk, AtomicBoolean clientWriteFailed) throws IOException {
        try {
            output.write(chunk);
            output.flush();
        } catch (IOException e) {
            clientWriteFailed.set(true);
            throw e;
        }
    }

    private void flushZeroByteResponse(HttpServletResponse response, AtomicBoolean clientWriteFailed) throws IOException {
        try {
            response.flushBuffer();
        } catch (IOException e) {
            clientWriteFailed.set(true);
            throw e;
        }
    }

    private void writeDownloadHeaders(HttpServletResponse response, String protocol, AuthorizedExportFile file) {
        String contentType = resolveContentType(file.fileFormat());
        String disposition = ContentDisposition.attachment().filename(safeFileName(file), StandardCharsets.UTF_8).build().toString();

        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType(contentType);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, disposition);
        response.setContentLengthLong(file.fileSize());
        response.setHeader(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL_NO_STORE);
        response.setHeader(HttpHeaders.PRAGMA, "no-cache");
        response.setHeader("X-Content-Type-Options", "nosniff");
        if (protocol != null && protocol.startsWith("HTTP/1.")) {
            // Ensure HTTP/1.x closes the connection on mid-stream truncation instead of hanging keep-alive clients.
            response.setHeader(HttpHeaders.CONNECTION, "close");
        }
    }

    private String resolveContentType(ExportFormat format) {
        if (format == ExportFormat.XLSX) {
            return format.getMimeType();
        }

        return format.getMimeType() + "; charset=UTF-8";
    }

    private String safeFileName(AuthorizedExportFile file) {
        String name = file.fileName();
        if (StringUtils.isNotBlank(name)) {
            name = name.replaceAll("[\\r\\n/\\\\\"]", "").trim();
        }

        if (StringUtils.isBlank(name)) {
            return "result-" + file.executeOrder() + "." + file.fileFormat().name().toLowerCase(Locale.ROOT);
        }

        return name;
    }

    private int mapAuthErrorStatus(String errorCode) {
        if (I18nDmMsgKeys.TICKET_EXPORT_DOWNLOAD_NO_PERMISSION.name().equals(errorCode)) {
            return HttpServletResponse.SC_FORBIDDEN;
        }

        if (I18nDmMsgKeys.TICKET_EXPORT_FILE_EXPIRED.name().equals(errorCode) || I18nDmMsgKeys.TICKET_EXPORT_FILE_DELETED.name().equals(errorCode)) {
            return HttpServletResponse.SC_GONE;
        }

        return HttpServletResponse.SC_NOT_FOUND;
    }

    private I18nDmMsgKeys classifyStartupError(AuthorizedExportFile file, Throwable cause) {
        if (file.expireTimeMs() <= DmTime.millis()) {
            return I18nDmMsgKeys.TICKET_EXPORT_FILE_EXPIRED;
        }

        if (hasCause(cause, NoSuchFileException.class)) {
            return I18nDmMsgKeys.TICKET_EXPORT_FILE_NOT_FOUND;
        }

        if (hasCause(cause, RejectedExecutionException.class) || hasMessageContaining(cause, "concurrency limit reached")
            || hasMessageContaining(cause, "Too many bulk file transfers")) {
            return I18nDmMsgKeys.TICKET_EXPORT_DOWNLOAD_BUSY;
        }

        return I18nDmMsgKeys.TICKET_EXPORT_DOWNLOAD_UNAVAILABLE;
    }

    private int mapStartupErrorStatus(I18nDmMsgKeys errorKey) {
        if (errorKey == I18nDmMsgKeys.TICKET_EXPORT_FILE_EXPIRED) {
            return HttpServletResponse.SC_GONE;
        }

        if (errorKey == I18nDmMsgKeys.TICKET_EXPORT_FILE_NOT_FOUND) {
            return HttpServletResponse.SC_NOT_FOUND;
        }

        if (errorKey == I18nDmMsgKeys.TICKET_EXPORT_DOWNLOAD_BUSY) {
            return HttpServletResponse.SC_SERVICE_UNAVAILABLE;
        }

        return HttpServletResponse.SC_BAD_GATEWAY;
    }

    private boolean hasCause(Throwable error, Class<? extends Throwable> expected) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (expected.isInstance(current)) {
                return true;
            }
        }

        return false;
    }

    private boolean hasMessageContaining(Throwable error, String snippet) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            String message = current.getMessage();
            if (message != null && message.contains(snippet)) {
                return true;
            }
        }

        return false;
    }

    private void writeJsonError(HttpServletResponse response, int status, String code, String message) {
        if (response.isCommitted()) {
            return;
        }

        try {
            response.resetBuffer();
            response.setStatus(status);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType("application/json; charset=UTF-8");
            response.setHeader(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL_NO_STORE);
            response.setHeader(HttpHeaders.PRAGMA, "no-cache");
            byte[] body = JsonUtils.toJson(ResWebDataUtils.buildError(code, message)).getBytes(StandardCharsets.UTF_8);
            response.setContentLength(body.length);
            ServletOutputStream output = response.getOutputStream();
            output.write(body);
            output.flush();
        } catch (IOException e) {
            log.error("Failed to write ticket export download error response: status={}, code={}", status, code, e);
        }
    }

    private void recordTransferAudit(String puid, String uid, String requestUri, String remoteAddr, AuthorizedExportFile file, long writtenBytes, long durationMs, String result,
                                     String error) {
        Map<String, Object> auditInfo = new LinkedHashMap<>();
        auditInfo.put("source", "TICKET_EXPORT");
        auditInfo.put("ticketId", file.ticketId());
        auditInfo.put("ticketBizId", file.ticketBizId());
        auditInfo.put("jobId", file.jobId());
        auditInfo.put("taskId", file.taskId());
        auditInfo.put("executeOrder", file.executeOrder());
        auditInfo.put("fileId", file.fileId());
        auditInfo.put("fileName", file.fileName());
        auditInfo.put("fileFormat", file.fileFormat().name());
        auditInfo.put("expectedBytes", file.fileSize());
        auditInfo.put("writtenBytes", writtenBytes);
        auditInfo.put("rowCount", file.rowCount());
        auditInfo.put("durationMs", durationMs);
        auditInfo.put("result", result);
        if (StringUtils.isNotBlank(error)) {
            auditInfo.put("error", error);
        }

        this.opAuditService.logAndAddOperationAudit(puid, uid, requestUri, remoteAddr, String
            .valueOf(file.fileId()), auditInfo, SecurityLevel.HIGH, AuditType.DOWNLOAD_QUERY_RESULT, ResourceType.DATA_EXPORT, file.fileName());
    }

    private void recordDeniedAudit(String puid, String uid, String requestUri, String remoteAddr, Long ticketId, long fileId, String errorCode) {
        Map<String, Object> auditInfo = new LinkedHashMap<>();
        auditInfo.put("source", "TICKET_EXPORT");
        if (ticketId != null) {
            auditInfo.put("ticketId", ticketId);
        }

        auditInfo.put("fileId", fileId);
        auditInfo.put("result", RESULT_DENIED);
        auditInfo.put("error", errorCode);
        this.opAuditService.logAndAddOperationAudit(puid, uid, requestUri, remoteAddr, String
            .valueOf(fileId), auditInfo, SecurityLevel.HIGH, AuditType.DOWNLOAD_QUERY_RESULT, ResourceType.DATA_EXPORT, String.valueOf(fileId));
    }

    @PreDestroy
    @Override
    public void stop() {
        if (this.downloadExecutor != null) {
            // Interrupt active writers immediately so upstream Bulk streams are cancelled on shutdown.
            this.downloadExecutor.getThreadPoolExecutor().shutdownNow();
            this.downloadExecutor.shutdown();
        }
    }
}
