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
package com.clougence.clouddm.worker.component.session.storage;

import java.io.File;
import java.io.IOException;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.component.resultfile.FileResultSetOutputStream;
import com.clougence.clouddm.component.resultfile.ResultSetOutputStream;
import com.clougence.clouddm.sdk.execute.session.result.ReaderOptions;
import com.clougence.clouddm.sdk.service.file.FileService;
import com.clougence.utils.io.IOUtils;

import lombok.extern.slf4j.Slf4j;

/**
 * Manages the local cache for one result set. Online queries can skip caching and return display values only.
 * Ticket exports always cache an intermediate result for conversion. ExportStorage manages the downloadable file.
 */
@Slf4j
public class ResultStorage {
    public static final String TICKET_DIRECTORY = "temporary/ticket-results";

    // Only run at worker startup. A completed file may still be in use until the session advances.
    public static void cleanAbandonedTicketResults() {
        Path directory = Path.of(GlobalConfUtils.getAppDataHome(), TICKET_DIRECTORY);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }

        try (var files = Files.newDirectoryStream(directory, "*.{dat,tmp}")) {
            for (Path file : files) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }

                try {
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    log.error("Failed to delete abandoned ticket result {}", file, e);
                }
            }
        } catch (IOException e) {
            log.error("Failed to scan abandoned ticket results {}", directory, e);
        }
    }

    private final String          resultId;
    private final long            resultBytesLimit;
    private final long            columnBytesLimit;
    private final int             displayChars;

    private boolean               usingCache;
    // Cached online queries and ticket exports both use this stream to write the query, column metadata and rows.
    private ResultSetOutputStream outputStream;
    // Creates and deletes the cache file. Closing the stream leaves the file readable until free() deletes it.
    private FileService           fileService;
    private String                cacheName;
    private File                  cacheFile;

    public ResultStorage(String resultId, long resultBytesLimit, long columnBytesLimit, int displayChars){
        this.resultId = resultId;
        this.resultBytesLimit = resultBytesLimit;
        this.columnBytesLimit = columnBytesLimit;
        this.displayChars = displayChars;
    }

    public void init() {
        this.usingCache = false;
    }

    public void init(FileService fileService, String cacheName, File cacheFile) {
        this.fileService = fileService;
        this.cacheName = cacheName;
        this.cacheFile = cacheFile;
        this.usingCache = true;
    }

    public File resultFile(String expectedResultId) {
        if (!resultId.equals(expectedResultId)) {
            throw new IllegalStateException("Unexpected query result file");
        }

        return cacheFile;
    }

    private ResultSetOutputStream getResultOutStream() throws IOException {
        if (this.usingCache && this.outputStream == null) {
            if (!this.cacheFile.exists()) {
                this.fileService.touchFile(this.cacheFile);
            }

            this.outputStream = new FileResultSetOutputStream(//
                this.cacheFile.getAbsoluteFile(),
                false,
                ByteOrder.BIG_ENDIAN,
                this.resultBytesLimit,
                this.columnBytesLimit);
        }

        return this.outputStream;
    }

    // In fileOnly mode, append rows to the metadata stream without building display values in RowStorage.
    public ResultSetOutputStream beginFileRows(ReaderOptions options) throws IOException {
        ResultSetOutputStream stream = getResultOutStream();
        stream.setFileOptions(options);
        return stream;
    }

    // Propagate close failures so the export task never converts an incomplete result.
    public void finishFileRows() throws IOException {
        if (outputStream == null) {
            return;
        }

        try {
            outputStream.close();
        } finally {
            outputStream = null;
        }
    }

    public RowStorage nextRsRow() throws IOException {
        ResultSetOutputStream stream = this.getResultOutStream();
        RowStorage storage = new RowStorage(stream, this.displayChars);
        storage.initRow();
        return storage;
    }

    public void flush() {
        if (this.outputStream != null) {
            try {
                this.outputStream.flush();
            } catch (Exception e) {
                log.error("Finish result storage output stream failed, resultId=" + this.resultId, e);
            }
        }
    }

    public void finish() {
        if (this.outputStream != null) {
            try {
                this.outputStream.flush();
            } catch (Exception e) {
                log.error("Finish result storage output stream failed, resultId=" + this.resultId, e);
            } finally {
                IOUtils.closeQuietly(this.outputStream);
            }
        }
    }

    public void free() {
        if (this.outputStream != null) {
            IOUtils.closeQuietly(this.outputStream);
            this.outputStream = null;
        }

        if (fileService != null) {
            if (this.fileService.deleteFile(this.cacheFile)) {
                this.fileService = null;
            } else {
                log.warn("Failed to remove result file {}", cacheName);
            }
        }
    }
}
