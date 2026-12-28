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
package com.clougence.clouddm.worker.component.autoexec.storage;

import java.io.IOException;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.api.console.autoexec.ExportSettings;
import com.clougence.clouddm.api.console.autoexec.ExportStorageType;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public class LocalExportStorage implements ExportStorage {
    private static final Pattern           OBJECT_NAME  = Pattern.compile("[0-9a-f]{32}-[0-9]{13}");
    private static final Pattern           STAGING_NAME = Pattern.compile("\\.writing-[0-9]+\\.part");

    private final Path                     directory;
    private final Supplier<ExportSettings> settings;
    private final Set<Path>                writers      = new HashSet<>();
    private final Map<Path, Integer>       readers      = new HashMap<>();
    private int                            downloadCount;
    private FileStore                      fileStore;
    private long                           storedBytes  = -1;
    private long                           reservedBytes;
    private long                           pendingBytes;

    public LocalExportStorage(Path directory, Supplier<ExportSettings> settings){
        this.directory = directory;
        this.settings = settings;
    }

    @Override
    public ExportStorageType storageType() {
        return ExportStorageType.LOCAL;
    }

    @Override
    public ExportWriteSession create() throws IOException {
        ExportSettings limits = settings.get();
        synchronized (this) {
            if (writers.size() >= limits.concurrency()) {
                throw new IOException("Export concurrency limit reached");
            }

            Files.createDirectories(directory);
            checkDirectory();
            fileStore = Files.getFileStore(directory);
            checkCapacity(limits.capacityBytes(), 1);
            Path staging = Files.createTempFile(directory, ".writing-", ".part");
            writers.add(staging);

            try {
                return new LocalExportWriteSession(this, staging, limits);
            } catch (IOException | RuntimeException e) {
                discard(staging, 0);
                throw e;
            }
        }
    }

    private long measureStorage() throws IOException {
        long total = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory)) {
            for (Path path : files) {
                if (!writers.contains(path) && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    total += regularFileAttributes(path).size();
                }
            }
        }
        return total;
    }

    private void checkCapacity(long capacity, int bytes) throws IOException {
        if (storedBytes < 0) {
            storedBytes = measureStorage();
        }

        if (bytes > capacity - storedBytes - reservedBytes) {
            throw new IOException("Export storage capacity exceeded");
        }

        if (fileStore.getUsableSpace() - pendingBytes < bytes) {
            throw new IOException("Insufficient disk space for export");
        }
    }

    synchronized void reserve(long capacity, int bytes) throws IOException {
        checkCapacity(capacity, bytes);
        // Writes run outside this lock. Reserve both the directory quota and the disk space in flight.
        reservedBytes += bytes;
        pendingBytes += bytes;
    }

    synchronized void finishWrite(int bytes) {
        pendingBytes -= bytes;
    }

    synchronized ExportFileInfo publish(Path staging, String sha256, int retentionDays, long reserved) throws IOException {
        checkDirectory();
        long size = regularFileAttributes(staging).size();
        if (size != reserved) {
            throw new IOException("Incomplete export file");
        }

        // Persist the deadline in the opaque key so even a crash before reporting cannot orphan the file.
        long expires = DmTime.millis() + TimeUnit.DAYS.toMillis(retentionDays);
        String name = UUID.randomUUID().toString().replace("-", "") + "-" + expires;
        Files.move(staging, directory.resolve(name), StandardCopyOption.ATOMIC_MOVE);
        writers.remove(staging);
        reservedBytes -= reserved;
        if (storedBytes >= 0) {
            storedBytes += size;
        }

        return new ExportFileInfo(storageType(), FILE_KEY_PREFIX + name, size, sha256, expires);
    }

    synchronized void discard(Path staging, long reserved) throws IOException {
        writers.remove(staging);
        reservedBytes -= reserved;

        try {
            checkDirectory();
            Files.deleteIfExists(staging);
        } catch (IOException e) {
            storedBytes = -1;
            throw e;
        }
    }

    @Override
    public SeekableByteChannel open(String fileKey) throws IOException {
        Path file = resolve(fileKey);
        int limit = settings.get().downloadConcurrency();
        synchronized (this) {
            if (expiresAt(file) <= DmTime.millis()) {
                throw new NoSuchFileException(fileKey);
            }

            if (downloadCount >= limit) {
                throw new IOException("Export download concurrency limit reached");
            }

            checkDirectory();
            regularFileAttributes(file);
            SeekableByteChannel channel = Files.newByteChannel(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
            readers.merge(file, 1, Integer::sum);
            downloadCount++;
            return new LocalExportReadChannel(channel, () -> release(file));
        }
    }

    private synchronized void release(Path file) {
        downloadCount--;
        if (readers.merge(file, -1, Integer::sum) == 0) {
            readers.remove(file);
        }
    }

    @Override
    public ExportFileInfo stat(String fileKey) throws IOException {
        Path file = resolve(fileKey);
        long size = regularFileAttributes(file).size();
        return new ExportFileInfo(storageType(), fileKey, size, null, expiresAt(file));
    }

    @Override
    public synchronized boolean delete(String fileKey) throws IOException {
        Path file = resolve(fileKey);
        if (readers.containsKey(file)) {
            throw new FileSystemException(fileKey, null, "Export download in progress");
        }

        return removeFile(file);
    }

    private boolean removeFile(Path file) throws IOException {
        try {
            long size = regularFileAttributes(file).size();
            Files.delete(file);
            if (storedBytes >= 0) {
                storedBytes -= size;
            }

            return true;
        } catch (NoSuchFileException e) {
            // The file might have been removed outside this process. Recount before reserving more space.
            storedBytes = -1;
            return false;
        }
    }

    synchronized boolean deleteIfIdle(String fileKey) throws IOException {
        Path file = resolve(fileKey);
        if (readers.containsKey(file)) {
            return false;
        }
        // A previous sweep may have removed the file before its acknowledgement reached Console.
        removeFile(file);
        return true;
    }

    void cleanLocalFiles(long nowMs) throws IOException {
        checkDirectory();
        if (Files.notExists(directory)) {
            return;
        }

        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                if (!STAGING_NAME.matcher(name).matches() && !(OBJECT_NAME.matcher(name).matches() && expiresAt(file) <= nowMs)) {
                    continue;
                }

                try {
                    synchronized (this) {
                        checkDirectory();
                        if (!writers.contains(file) && !readers.containsKey(file) && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                            removeFile(file);
                        }
                    }
                } catch (IOException e) {
                    log.error("Failed to clean local export file {}", name, e);
                }
            }
        }
    }

    private long expiresAt(Path file) {
        String name = file.getFileName().toString();
        return Long.parseLong(name.substring(name.lastIndexOf('-') + 1));
    }

    private Path resolve(String fileKey) throws IOException {
        if (fileKey == null || !fileKey.startsWith(FILE_KEY_PREFIX)) {
            throw new IllegalArgumentException("Invalid export file key");
        }

        String name = fileKey.substring(FILE_KEY_PREFIX.length());
        if (!OBJECT_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid export file key");
        }

        checkDirectory();
        return directory.resolve(name);
    }

    private void checkDirectory() throws IOException {
        if (Files.isSymbolicLink(directory)) {
            throw new IOException("Export directory must not be a symbolic link");
        }
    }

    private BasicFileAttributes regularFileAttributes(Path file) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile()) {
            throw new IOException("Expected a regular export file");
        }
        return attributes;
    }
}
