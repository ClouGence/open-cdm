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

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;

import org.springframework.messaging.rsocket.MetadataExtractor;
import org.springframework.messaging.rsocket.RSocketStrategies;
import org.springframework.messaging.rsocket.annotation.support.RSocketMessageHandler;
import org.springframework.util.MimeTypeUtils;

import com.clougence.clouddm.comm.component.RSocketLifeManager;
import com.clougence.clouddm.comm.component.RSocketRequestDispatcher;
import com.clougence.clouddm.comm.component.RSocketRequestManager;
import com.clougence.clouddm.comm.component.RSocketStopListener;
import com.clougence.clouddm.comm.constants.rsocket.RSocketConnConstants;
import com.clougence.clouddm.comm.constants.rsocket.ServerRouteNames;

import io.netty.channel.ChannelOption;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import io.rsocket.SocketAcceptor;
import io.rsocket.exceptions.RejectedSetupException;
import io.rsocket.plugins.SocketAcceptorInterceptor;
import io.rsocket.transport.netty.server.CloseableChannel;
import io.rsocket.transport.netty.server.TcpServerTransport;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;
import reactor.netty.tcp.TcpServer;

/**
 * @author wanshao create time is 2021/1/7
 **/
@Slf4j
public class ConsoleRSocketServer implements RSocketLifeManager {

    private final int                        SERVER_PORT;

    private RSocketStrategies                rSocketStrategies;

    private RSocketRequestDispatcher         rSocketRequestDispatcher;

    private ConnSetupProcessor               connSetupProcessor;

    private final BulkRSocketSessionRegistry bulkSessions;

    private RSocketRequestManager            rSocketRequestManager;

    private RSocketStopListener              rSocketStopListener;

    private SocketAcceptorInterceptor        socketAcceptorInterceptor;

    private CloseableChannel                 channel;

    public ConsoleRSocketServer(RSocketStrategies rSocketStrategies, RSocketRequestDispatcher rSocketRequestDispatcher, ConnSetupProcessor connSetupProcessor,
                                BulkRSocketSessionRegistry bulkSessions, RSocketRequestManager rSocketRequestManager, RSocketStopListener rSocketStopListener,
                                SocketAcceptorInterceptor socketAcceptorInterceptor, int serverPort){
        this.rSocketStrategies = rSocketStrategies;
        this.rSocketRequestDispatcher = rSocketRequestDispatcher;
        this.connSetupProcessor = connSetupProcessor;
        this.bulkSessions = bulkSessions;
        this.rSocketRequestManager = rSocketRequestManager;
        this.rSocketStopListener = rSocketStopListener;
        this.socketAcceptorInterceptor = socketAcceptorInterceptor;
        this.SERVER_PORT = serverPort;
    }

    @Override
    public void start() {
        log.info("Console rsocket server begin to start on port " + SERVER_PORT + "......");
        startSslServer();
    }

    @Override
    public void stop() {
        log.info("Console rsocket server begin to stop on port " + SERVER_PORT + "......");
        bulkSessions.shutdown();
        if (channel != null) {
            channel.dispose();
        }

        rSocketStopListener.doAfterStop();
    }

    private SocketAcceptor createAcceptor() {
        SocketAcceptor control = RSocketMessageHandler.responder(rSocketStrategies, connSetupProcessor, rSocketRequestDispatcher, rSocketRequestManager);
        SocketAcceptor bulk = RSocketMessageHandler.responder(rSocketStrategies, bulkSessions);
        // Choose once at SETUP so a Bulk connection can never dispatch Control requests or responses.
        return (setup, socket) -> {
            Object route = rSocketStrategies.metadataExtractor().extract(setup, MimeTypeUtils.parseMimeType(setup.metadataMimeType())).get(MetadataExtractor.ROUTE_KEY);
            if (ServerRouteNames.BULK_SETUP.equals(route)) {
                return bulk.accept(setup, socket);
            }

            if (ServerRouteNames.CONN_SETUP.equals(route)) {
                return control.accept(setup, socket);
            }
            return Mono.error(new RejectedSetupException("unsupported worker setup route"));
        };
    }

    protected void startSslServer() {
        SslContext sslContext = genSslContext();
        log.info("begin to start RSocket server...");
        channel = io.rsocket.core.RSocketServer.create()
            .interceptors(registry -> registry.forSocketAcceptor(socketAcceptorInterceptor))
            .acceptor(createAcceptor())
            .fragment(RSocketConnConstants.MTU_BYTE_SIZE)
            .bind(TcpServerTransport.create(TcpServer.create()
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .childOption(ChannelOption.TCP_NODELAY, true)
                .secure(ssl -> ssl.sslContext(sslContext))
                .port(SERVER_PORT)
                .doOnConnection(t -> log.info("NEW WORKER CONNECTED...."))))
            .block(Duration.ofSeconds(15));
        log.info("RSocket server is LISTENING at port " + SERVER_PORT);
    }

    protected SslContext genSslContext() {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        try (InputStream cert = classLoader.getResourceAsStream("ssl/server.crt"); InputStream key = classLoader.getResourceAsStream("ssl/server.pem")) {
            return SslContextBuilder.forServer(cert, key).build();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to initialize Console RSocket TLS", e);
        }
    }
}
