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
import reactor.core.scheduler.Schedulers;

@Slf4j
@RequiredArgsConstructor
public class BulkRSocketSessionRegistry {
    private final BooleanSupplier                 acceptingWork;
    private final BulkConnectionOwnership         ownership;
    private final Map<String, BulkRSocketSession> sessions = new ConcurrentHashMap<>();
    private volatile boolean                      closed;

    public BulkRSocketSessionRegistry(BooleanSupplier acceptingWork){
        this(acceptingWork, null);
    }

    @ConnectMapping(ServerRouteNames.BULK_SETUP)
    public void register(RSocketRequester requester, @Payload ConnAuthDTO auth) {
        if (!isUsable(requester)) {
            throw new ConnectionErrorException("console is not accepting bulk connections");
        }

        String wsn = auth.getWsn();
        // Generation zero is reserved for a standalone Console without shared ownership.
        long generation = 0;
        if (ownership != null) {
            generation = ownership.claim(wsn);
        }
        BulkRSocketSession session = new BulkRSocketSession(generation, requester);
        BulkRSocketSession previous;
        synchronized (this) {
            previous = sessions.get(wsn);
            if (!isUsable(requester) || (previous != null && previous.generation() > generation)) {
                release(wsn, session);
                throw new ConnectionErrorException("bulk connection retired during setup");
            }
            sessions.put(wsn, session);
        }
        requester.rsocket().onClose().doFinally(signal -> {
            if (sessions.remove(wsn, session)) {
                release(wsn, session);
            }
        }).subscribe(null, error -> log.info("Bulk RSocket connection closed: wsn={}, cause={}", wsn, error.toString()));
        if (previous != null && previous.requester() != requester) {
            close(wsn, previous.requester());
        }
        log.info("Bulk RSocket registered: wsn={}, generation={}", wsn, generation);
    }

    @MessageMapping(ServerRouteNames.BULK_HEARTBEAT)
    public Mono<Boolean> heartbeat(RSocketRequester requester, @Payload String wsn) {
        BulkRSocketSession current = sessions.get(wsn);
        if (current == null || current.requester().rsocket() != requester.rsocket() || !isUsable(requester)) {
            return Mono.just(false);
        }

        if (ownership == null) {
            return Mono.just(true);
        }

        return Mono.fromCallable(() -> ownership.isCurrent(wsn, current.generation())).subscribeOn(Schedulers.boundedElastic());
    }

    public RSocketRequester getRequester(String wsn) {
        return getRequester(wsn, null);
    }

    RSocketRequester getRequester(String wsn, Long generation) {
        BulkRSocketSession current = sessions.get(wsn);
        if (current == null || !isUsable(current.requester()) || (generation != null && current.generation() != generation)) {
            return null;
        }

        return current.requester();
    }

    private boolean isUsable(RSocketRequester requester) {
        return !closed && acceptingWork.getAsBoolean() && !requester.rsocket().isDisposed();
    }

    public synchronized void shutdown() {
        closed = true;
        sessions.forEach((wsn, session) -> {
            if (sessions.remove(wsn, session)) {
                close(wsn, session.requester());
                release(wsn, session);
            }
        });
    }

    private void release(String wsn, BulkRSocketSession session) {
        if (ownership != null) {
            Mono.fromRunnable(() -> ownership.release(wsn, session.generation()))
                .subscribeOn(Schedulers.boundedElastic())
                .subscribe(null, error -> log.warn("Failed to release Bulk connection: wsn={}, generation={}", wsn, session.generation(), error));
        }
    }

    private void close(String wsn, RSocketRequester requester) {
        try {
            requester.dispose();
        } catch (RuntimeException e) {
            log.warn("Failed to close Bulk RSocket connection: wsn={}", wsn, e);
        }
    }
}
