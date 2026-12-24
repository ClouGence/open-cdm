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
package com.clougence.clouddm.comm;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;

import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;

import com.clougence.clouddm.comm.constants.rsocket.RSocketRouteNames;
import com.clougence.clouddm.comm.model.BulkFileReadRequest;
import com.clougence.utils.StringUtils;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.publisher.SynchronousSink;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

public class BulkFileReader implements AutoCloseable {
    public static final int         CHUNK_BYTES             = 64 * 1024;
    private static final int        READ_THREADS            = 4;
    private static final int        QUEUED_TASKS_PER_THREAD = 32;

    private final BulkFileSource    source;
    private final Scheduler         scheduler               = Schedulers.newBoundedElastic(READ_THREADS, QUEUED_TASKS_PER_THREAD, "bulk-file-read", 60, true);
    private final Semaphore         transfers               = new Semaphore(READ_THREADS * QUEUED_TASKS_PER_THREAD);
    private final Sinks.Empty<Void> shutdown                = Sinks.empty();
    private volatile boolean        closed;

    public BulkFileReader(BulkFileSource source){
        this.source = source;
    }

    @MessageMapping(RSocketRouteNames.BULK_FILE_READ)
    public Flux<byte[]> read(@Payload BulkFileReadRequest request) {
        if (request == null || StringUtils.isBlank(request.fileKey())) {
            return Flux.error(new IllegalArgumentException("Bulk file key is required"));
        }
        if (request.offset() < 0 || (request.length() != null && request.length() < 0)) {
            return Flux.error(new IllegalArgumentException("Invalid bulk file range"));
        }

        return Flux.defer(() -> {
            if (closed) {
                return Flux.error(new IllegalStateException("Bulk file reader stopped"));
            }
            // A paused stream still owns a file descriptor even when it has no queued reads.
            if (!transfers.tryAcquire()) {
                return Flux.error(new RejectedExecutionException("Too many bulk file transfers"));
            }

            return Flux.using(() -> source.open(request.fileKey()), channel -> readRange(channel, request))
                .subscribeOn(scheduler)
                .takeUntilOther(shutdown.asMono())
                .concatWith(Mono.defer(() -> {
                    if (closed) {
                        return Mono.error(new IllegalStateException("Bulk file reader stopped"));
                    }
                    return Mono.empty();
                }))
                .doFinally(signal -> transfers.release());
        });
    }

    private Flux<byte[]> readRange(SeekableByteChannel channel, BulkFileReadRequest request) {
        return Flux.generate(() -> {
            long remaining = channel.size() - request.offset();
            if (remaining < 0 || (request.length() != null && request.length() > remaining)) {
                throw new IllegalArgumentException("Requested range exceeds bulk file size");
            }

            channel.position(request.offset());
            if (request.length() != null) {
                return request.length();
            }
            return remaining;
        }, (remaining, sink) -> readChunk(channel, remaining, sink));
    }

    private long readChunk(SeekableByteChannel channel, long remaining, SynchronousSink<byte[]> sink) {
        if (remaining == 0) {
            sink.complete();
            return 0;
        }

        ByteBuffer buffer = ByteBuffer.allocate((int) Math.min(remaining, CHUNK_BYTES));
        try {
            while (buffer.hasRemaining()) {
                int read = channel.read(buffer);
                if (read < 0) {
                    throw new EOFException("Bulk file truncated during transfer");
                }
                if (read == 0) {
                    throw new IOException("Bulk file read made no progress");
                }
            }
        } catch (IOException e) {
            sink.error(e);
            return 0;
        }

        sink.next(buffer.array());
        remaining -= buffer.capacity();
        if (remaining == 0) {
            sink.complete();
        }
        return remaining;
    }

    @Override
    public void close() {
        // Completing the companion cancels the file subscription, including readers waiting for demand.
        closed = true;
        shutdown.tryEmitEmpty();
        scheduler.dispose();
    }
}
