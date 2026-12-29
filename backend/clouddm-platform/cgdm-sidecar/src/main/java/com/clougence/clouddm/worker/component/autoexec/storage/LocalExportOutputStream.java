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
import java.security.DigestOutputStream;
import java.security.MessageDigest;

import lombok.Getter;

final class LocalExportOutputStream extends DigestOutputStream {
    private final LocalExportStorage storage;
    private final long               capacity;
    @Getter
    private long                     reserved;
    @Getter
    private boolean                  failed;

    LocalExportOutputStream(OutputStream output, MessageDigest digest, LocalExportStorage storage, long capacity){
        super(output, digest);
        this.storage = storage;
        this.capacity = capacity;
    }

    @Override
    public void write(int value) throws IOException {
        write(new byte[] { (byte) value }, 0, 1);
    }

    @Override
    public void write(byte[] bytes, int offset, int length) throws IOException {
        if (failed) {
            throw new IOException("Export write already failed");
        }

        try {
            storage.reserve(capacity, length);
            reserved += length;
            try {
                super.write(bytes, offset, length);
            } finally {
                storage.finishWrite(length);
            }
        } catch (IOException e) {
            failed = true;
            throw e;
        }
    }
}
