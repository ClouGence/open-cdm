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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.messaging.rsocket.RSocketRequester;
import org.springframework.messaging.rsocket.RSocketStrategies;
import org.springframework.messaging.rsocket.annotation.support.RSocketMessageHandler;
import org.springframework.util.MimeTypeUtils;

import com.clougence.clouddm.comm.component.RSocketRequestDispatcher;
import com.clougence.clouddm.comm.component.RSocketRequestManager;
import com.clougence.clouddm.comm.component.RSocketStopListener;
import com.clougence.clouddm.comm.constants.rsocket.ServerRouteNames;
import com.clougence.clouddm.comm.model.auth.ConnAuthDTO;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.StringUtils;

import io.rsocket.SocketAcceptor;
import io.rsocket.exceptions.RejectedSetupException;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

/**
 * <pre>
 *     resume code example can reference rsocket-java source code ResumeIntegrationTest.newClientRSocket
 * </pre>
 *
 * @author wanshao create time is 2020/6/15
 **/
@Slf4j
public class WorkerRSocketClient {

    // ------- constants -----------
    private final int                    RSOCKET_RETRY_INTERVAL_SECONDS = 5;
    private final int                    MONO_BLOCKING_SECONDS          = 4;
    private final AtomicInteger          failedTime                     = new AtomicInteger(0);
    private final int                    KEEP_ALIVE_INTERVAL_SEC        = 5;
    private final int                    KEEP_ALIVE_MAX_TIME_SEC        = 30;
    public final int                     MAX_RECREATE_REQUESTER_TIME    = 5;
    private final AtomicBoolean          inited                         = new AtomicBoolean(false);
    private Mono<RSocketRequester>       requesterMono;
    private RSocketStopListener          rSocketStopListener;
    private RSocketStrategies            rSocketStrategies;
    private RSocketRequestManager        rSocketRequestManager;
    private RSocketRequestDispatcher     rSocketRequestDispatcher;
    private final WorkerRSocketTransport transport;
    private RSocketRequester.Builder     rsocketRequesterBuilder;
    private AtomicBoolean                duringRetry                    = new AtomicBoolean(false);

    public WorkerRSocketClient(RSocketStopListener rSocketStopListener, RSocketStrategies rSocketStrategies, RSocketRequestManager rSocketRequestManager,
                               RSocketRequestDispatcher rSocketRequestDispatcher, WorkerRSocketTransport transport, RSocketRequester.Builder rsocketRequesterBuilder){
        this.rSocketStopListener = rSocketStopListener;
        this.rSocketStrategies = rSocketStrategies;
        this.rSocketRequestManager = rSocketRequestManager;
        this.rSocketRequestDispatcher = rSocketRequestDispatcher;
        this.transport = transport;
        this.rsocketRequesterBuilder = rsocketRequesterBuilder;
    }

    private ConnAuthDTO connAuthDTO;

    public RSocketRequester getWorkingRequester() {
        if (duringRetry.get()) {
            throw new RuntimeException("Client is retry to connect to server, all rsocket request will be rejected to avoid concurrency issue....");
        }
        RSocketRequester requester;
        try {
            requester = requesterMono.block(Duration.ofSeconds(MONO_BLOCKING_SECONDS));
        } catch (Exception e) {
            throw new RuntimeException("connect to console rsocket timeout after " + MONO_BLOCKING_SECONDS + " seconds. target:" + describeConsoleEndpoint()
                                       + ", please check console rsocket port, network, ssl certificate, and console startup status.",
                e);
        }
        if (requester == null || requester.rsocket().isDisposed()) {
            throw new RuntimeException("try to get rsocket requester, but it is abnormal. target:" + describeConsoleEndpoint());
        }
        return requester;
    }

    private String describeConsoleEndpoint() {
        if (connAuthDTO == null) {
            return "unknown";
        }
        return StringUtils.trimToEmpty(connAuthDTO.getConsoleHost()) + ":" + StringUtils.trimToEmpty(connAuthDTO.getConsolePort());
    }

    public void start() {
        if (inited.compareAndSet(false, true)) {
            try {
                log.info("start to init rsocket client...");
                connAuthDTO = transport.getAuthInfo();
                initialConnect(connAuthDTO);
                log.info("rsocket sidecar client is started at port " + connAuthDTO.getConsolePort() + "....");
            } catch (Exception e) {
                String msg = "failed to init rsocket client.msg:" + ExceptionUtils.getRootCauseMessage(e);
                log.error(msg, e);
                throw new RuntimeException(msg, e);
            }
        }
    }

    protected void initialConnect(ConnAuthDTO connAuthDTO) throws IOException {
        SocketAcceptor responder = RSocketMessageHandler.responder(rSocketStrategies, rSocketRequestDispatcher, rSocketRequestManager);
        prepareRequestMono(responder, connAuthDTO);
        RSocketRequester requester = this.getWorkingRequester();
        requester.rsocket().onClose().doOnError(error -> {
            String errMsg = "[RSOCKET] connect ERROR.msg: " + ExceptionUtils.getRootCauseMessage(error);
            log.error(errMsg, error);
            failedTime.incrementAndGet();
            exitOrNot(failedTime.get(), error);
        }).doFinally(consumer -> log.info("[RSOCKET] worker client DISCONNECTED to console")).subscribe();
    }

    private void prepareRequestMono(SocketAcceptor responder, ConnAuthDTO connAuthDTO) throws IOException {
        requesterMono = rsocketRequesterBuilder.setupRoute(ServerRouteNames.CONN_SETUP)
            .setupData(connAuthDTO)
            .dataMimeType(MimeTypeUtils.APPLICATION_JSON)
            .rsocketConnector(connector -> connector.acceptor(responder)
                .fragment(MTU_BYTE_SIZE)
                .keepAlive(Duration.ofSeconds(KEEP_ALIVE_INTERVAL_SEC), Duration.ofSeconds(KEEP_ALIVE_MAX_TIME_SEC))
                .reconnect(Retry.fixedDelay(Integer.MAX_VALUE, Duration.ofSeconds(RSOCKET_RETRY_INTERVAL_SECONDS)).doBeforeRetry(retrySignal -> {
                    log.warn("[BEGIN] RSocket client is reconnecting to get the newest connection....");
                    duringRetry.set(true);
                }).doAfterRetry(retrySignal -> {
                    log.warn("[END] RSocket client is reconnecting to get the newest connection....");
                    duringRetry.set(false);
                })))
            .connect(transport.getTcpTransport(connAuthDTO));
    }

    protected void exitOrNot(int currentFailed, Throwable e) {
        if (e instanceof RejectedSetupException) {
            log.error("connect fail with RejectedSetupException,try to exist.");
            Thread t = new Thread(() -> {
                rSocketStopListener.doAfterStop();
            });
            t.start();
        } else {
            log.error("connect fail " + currentFailed + " times, current exception:" + e.getClass().getSimpleName() + ", continue to retry.");
        }
    }

    public void stop() {
        if (inited.compareAndSet(true, false)) {
            try {
                log.warn("begin to stop sidecar's rsocket....");
                if (this.requesterMono != null) {
                    RSocketRequester requester = requesterMono.block(Duration.ofSeconds(1));
                    if (requester != null && !requester.rsocket().isDisposed()) {
                        requester.rsocket().dispose();
                    }
                }
            } catch (Exception e) {
                String msg = "stop sidecar rsocket fail,but ignore.msg:" + ExceptionUtils.getRootCauseMessage(e);
                log.error(msg, e);
            }
        }
    }

    public String getAccessKey() { return connAuthDTO.getAk(); }

    public String getWorkerSequenceNumber() { return connAuthDTO.getWsn(); }
}
