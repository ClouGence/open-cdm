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

import java.time.Duration;

import org.springframework.messaging.rsocket.RSocketRequester;

import com.clougence.clouddm.comm.constants.rsocket.RSocketRouteNames;
import com.clougence.clouddm.comm.model.BulkFileReadRequest;

import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Reads from a Worker connected to this Console. */
@RequiredArgsConstructor
public class BulkFileReceiver {
    private static final Duration            FIRST_CHUNK_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration            IDLE_TIMEOUT        = Duration.ofSeconds(60);
    private static final int                 REQUEST_WINDOW      = 4;

    private final BulkRSocketSessionRegistry sessions;

    public Flux<byte[]> read(String wsn, BulkFileReadRequest request) {
        return read(wsn, 0, request);
    }

    public Flux<byte[]> read(String wsn, long generation, BulkFileReadRequest request) {
        return Flux.defer(() -> {
            RSocketRequester requester = sessions.getRequester(wsn, generation);
            if (requester == null) {
                return Flux.error(new IllegalStateException("Bulk connection unavailable for worker " + wsn));
            }

            // Bound RSocket REQUEST_N even if the download subscriber requests an unlimited stream.
            return requester.route(RSocketRouteNames.BULK_FILE_READ)
                .data(request)
                .retrieveFlux(byte[].class)
                .limitRate(REQUEST_WINDOW, 0)
                .timeout(Mono.delay(FIRST_CHUNK_TIMEOUT), chunk -> Mono.delay(IDLE_TIMEOUT));
        });
    }
}
