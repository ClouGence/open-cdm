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
import java.util.UUID;
import java.util.regex.Pattern;

import com.clougence.clouddm.api.console.autoexec.ExportStorageType;

public class LocalExportStorage implements ExportStorage {
    private static final Pattern OBJECT_NAME = Pattern.compile("[0-9a-f]{32}");

    private final Path           directory;

    public LocalExportStorage(Path directory){
        this.directory = directory;
    }

    @Override
    public ExportStorageType storageType() {
        return ExportStorageType.LOCAL;
    }

    @Override
    public ExportWriteSession create() throws IOException {
        Files.createDirectories(directory);
        checkDirectory();
        return new LocalExportWriteSession(this, directory);
    }

    ExportFileInfo publish(Path staging, String sha256) throws IOException {
        checkDirectory();
        String name = UUID.randomUUID().toString().replace("-", "");
        long size = regularFileAttributes(staging).size();
        // Staging and published files share a filesystem. Never fall back to a visible partial copy.
        Files.move(staging, directory.resolve(name), StandardCopyOption.ATOMIC_MOVE);
        return new ExportFileInfo(storageType(), FILE_KEY_PREFIX + name, size, sha256);
    }

    void discard(Path staging) throws IOException {
        checkDirectory();
        Files.deleteIfExists(staging);
    }

    @Override
    public SeekableByteChannel open(String fileKey) throws IOException {
        Path file = resolve(fileKey);
        regularFileAttributes(file);
        return Files.newByteChannel(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
    }

    @Override
    public ExportFileInfo stat(String fileKey) throws IOException {
        long size = regularFileAttributes(resolve(fileKey)).size();
        return new ExportFileInfo(storageType(), fileKey, size, null);
    }

    @Override
    public boolean delete(String fileKey) throws IOException {
        Path file = resolve(fileKey);
        try {
            regularFileAttributes(file);
            return Files.deleteIfExists(file);
        } catch (NoSuchFileException e) {
            return false;
        }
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
