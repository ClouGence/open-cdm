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

import static com.clougence.clouddm.comm.constants.rsocket.RSocketConnConstants.MTU_BYTE_SIZE;

import java.io.IOException;
import java.time.Duration;

import org.springframework.messaging.rsocket.RSocketRequester;
import org.springframework.messaging.rsocket.RSocketStrategies;
import org.springframework.messaging.rsocket.annotation.support.RSocketMessageHandler;
import org.springframework.util.MimeTypeUtils;

import com.clougence.clouddm.comm.component.RSocketLifeManager;
import com.clougence.clouddm.comm.constants.rsocket.ServerRouteNames;
import com.clougence.clouddm.comm.model.auth.ConnAuthDTO;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.util.retry.Retry;

@Slf4j
@RequiredArgsConstructor
public class BulkRSocketClient implements RSocketLifeManager {
    private static final Duration        HEARTBEAT_INTERVAL = Duration.ofSeconds(15);
    private static final Duration        HEARTBEAT_TIMEOUT  = Duration.ofSeconds(10);

    private final RSocketStrategies      strategies;
    private final WorkerRSocketTransport transport;
    private final BulkFileReader         fileReader;
    private Disposable                   subscription;

    @Override
    public synchronized void start() {
        if (subscription != null && !subscription.isDisposed()) {
            return;
        }

        subscription = Mono.fromCallable(transport::getAuthInfo)
            .flatMapMany(auth -> Flux.using(() -> createRequester(auth), requester -> heartbeat(requester, auth.getWsn()), RSocketRequester::dispose))
            .subscribeOn(Schedulers.boundedElastic())
            .retryWhen(Retry.backoff(Long.MAX_VALUE, Duration.ofSeconds(1))
                .maxBackoff(Duration.ofSeconds(30))
                .transientErrors(true)
                .doBeforeRetry(retry -> log.warn("Retrying Bulk RSocket connection after {}", retry.failure().toString())))
            .subscribe(null, error -> log.error("Bulk RSocket client stopped unexpectedly", error));
    }

    private RSocketRequester createRequester(ConnAuthDTO auth) throws IOException {
        return RSocketRequester.builder()
            .rsocketStrategies(strategies)
            .setupRoute(ServerRouteNames.BULK_SETUP)
            .setupData(auth)
            .dataMimeType(MimeTypeUtils.APPLICATION_JSON)
            .rsocketConnector(connector -> connector.acceptor(RSocketMessageHandler.responder(strategies, fileReader))
                .fragment(MTU_BYTE_SIZE)
                .keepAlive(Duration.ofSeconds(5), Duration.ofSeconds(30)))
            .transport(transport.getTcpTransport(auth));
    }

    private Flux<Boolean> heartbeat(RSocketRequester requester, String wsn) {
        Mono<Boolean> probe = Mono.defer(() -> requester.route(ServerRouteNames.BULK_HEARTBEAT).data(wsn).retrieveMono(Boolean.class))
            .timeout(HEARTBEAT_TIMEOUT)
            .filter(Boolean.TRUE::equals)
            .switchIfEmpty(Mono.error(new IllegalStateException("Bulk heartbeat rejected")));

        // Bind the heartbeat loop to this socket so a close during the delay also triggers backoff.
        return requester.rsocketClient()
            .source()
            .timeout(HEARTBEAT_TIMEOUT)
            .flatMapMany(socket -> probe.repeatWhen(repeats -> repeats.delayElements(HEARTBEAT_INTERVAL)).takeUntilOther(socket.onClose()))
            .concatWith(Mono.error(new IllegalStateException("Bulk connection closed")));
    }

    @Override
    public synchronized void stop() {
        if (subscription != null) {
            Disposable active = subscription;
            subscription = null;
            try {
                active.dispose();
            } catch (RuntimeException e) {
                log.warn("Failed to stop Bulk RSocket client", e);
            }
        }
    }
}
