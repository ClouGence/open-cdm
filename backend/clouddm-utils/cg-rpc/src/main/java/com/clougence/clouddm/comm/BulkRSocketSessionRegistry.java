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

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.rsocket.RSocketRequester;
import org.springframework.messaging.rsocket.annotation.ConnectMapping;

import com.clougence.clouddm.comm.constants.rsocket.ServerRouteNames;
import com.clougence.clouddm.comm.model.auth.ConnAuthDTO;

import io.rsocket.exceptions.ConnectionErrorException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

@Slf4j
@RequiredArgsConstructor
public class BulkRSocketSessionRegistry {
    private final BooleanSupplier               acceptingWork;
    private final Map<String, RSocketRequester> sessions = new ConcurrentHashMap<>();
    private boolean                             closed;

    @ConnectMapping(ServerRouteNames.BULK_SETUP)
    public synchronized void register(RSocketRequester requester, @Payload ConnAuthDTO auth) {
        if (closed || !acceptingWork.getAsBoolean() || requester.rsocket().isDisposed()) {
            throw new ConnectionErrorException("console is not accepting bulk connections");
        }

        String wsn = auth.getWsn();
        RSocketRequester previous = sessions.put(wsn, requester);
        requester.rsocket()
            .onClose()
            .doFinally(signal -> sessions.remove(wsn, requester))
            .subscribe(null, error -> log.info("Bulk RSocket connection closed: wsn={}, cause={}", wsn, error.toString()));
        if (previous != null && previous != requester) {
            close(wsn, previous);
        }
        log.info("Bulk RSocket registered: wsn={}", wsn);
    }

    @MessageMapping(ServerRouteNames.BULK_HEARTBEAT)
    public Mono<Boolean> heartbeat(RSocketRequester requester, @Payload String wsn) {
        RSocketRequester current = getRequester(wsn);
        return Mono.just(current != null && current.rsocket() == requester.rsocket());
    }

    public RSocketRequester getRequester(String wsn) {
        RSocketRequester current = sessions.get(wsn);
        if (current == null || current.rsocket().isDisposed() || !acceptingWork.getAsBoolean()) {
            return null;
        }
        return current;
    }

    public synchronized void shutdown() {
        closed = true;
        sessions.forEach(this::close);
        sessions.clear();
    }

    private void close(String wsn, RSocketRequester requester) {
        try {
            requester.dispose();
        } catch (RuntimeException e) {
            log.warn("Failed to close Bulk RSocket connection: wsn={}", wsn, e);
        }
    }
}
