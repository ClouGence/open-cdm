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
package com.clougence.clouddm.console.web.component.cluster;

import java.io.*;
import java.util.Iterator;
import java.util.stream.Stream;

import com.clougence.clouddm.comm.BulkFileReader;

import reactor.core.publisher.Flux;

/** Peer-only framing. A zero length confirms success even when HTTP headers were committed before a Worker error. */
public final class BulkFileStream {
    public static final String CONTENT_TYPE = "application/vnd.clouddm.bulk-stream";

    private BulkFileStream(){
    }

    public static void write(Flux<byte[]> chunks, OutputStream output) throws IOException {
        DataOutputStream data = new DataOutputStream(output);
        try (Stream<byte[]> stream = chunks.toStream(1)) {
            Iterator<byte[]> iterator = stream.iterator();
            while (iterator.hasNext()) {
                byte[] chunk = iterator.next();
                if (chunk.length == 0 || chunk.length > BulkFileReader.CHUNK_BYTES) {
                    throw new IOException("Invalid bulk chunk length " + chunk.length);
                }
                data.writeInt(chunk.length);
                data.write(chunk);
                data.flush();
            }
        }
        data.writeInt(0);
        data.flush();
    }

    static Flux<byte[]> read(InputStream input) {
        DataInputStream data = new DataInputStream(input);
        return Flux.generate(sink -> {
            try {
                int length = data.readInt();
                if (length == 0) {
                    sink.complete();
                    return;
                }
                if (length < 0 || length > BulkFileReader.CHUNK_BYTES) {
                    throw new IOException("Invalid bulk frame length " + length);
                }
                byte[] chunk = new byte[length];
                data.readFully(chunk);
                sink.next(chunk);
            } catch (IOException e) {
                sink.error(e);
            }
        });
    }
}
