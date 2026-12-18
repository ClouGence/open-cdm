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
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

final class LocalExportWriteSession implements ExportWriteSession {
    private final LocalExportStorage storage;
    private final Path               staging;
    private final DigestOutputStream output;
    private ExportFileInfo           published;
    private boolean                  aborted;

    LocalExportWriteSession(LocalExportStorage storage, Path directory) throws IOException{
        this.storage = storage;
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }

        staging = Files.createTempFile(directory, ".writing-", ".part");
        try {
            output = new DigestOutputStream(Files.newOutputStream(staging, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS), digest);
        } catch (IOException e) {
            storage.discard(staging);
            throw e;
        }
    }

    @Override
    public OutputStream outputStream() {
        return output;
    }

    @Override
    public synchronized ExportFileInfo publish() throws IOException {
        if (published != null) {
            return published;
        }

        if (aborted) {
            throw new IllegalStateException("Export write already aborted");
        }

        try {
            output.close();
            String sha256 = HexFormat.of().formatHex(output.getMessageDigest().digest());
            published = storage.publish(staging, sha256);
            return published;
        } catch (IOException e) {
            try {
                abort();
            } catch (IOException cleanup) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
    }

    @Override
    public synchronized void abort() throws IOException {
        if (published != null || aborted) {
            return;
        }

        aborted = true;
        try {
            output.close();
        } finally {
            storage.discard(staging);
        }
    }
}
