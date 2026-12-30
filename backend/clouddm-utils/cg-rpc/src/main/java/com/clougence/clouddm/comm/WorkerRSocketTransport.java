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

import javax.net.ssl.SSLParameters;

import com.clougence.clouddm.comm.component.client.RSocketClientAuthManager;
import com.clougence.clouddm.comm.model.auth.ConnAuthDTO;
import com.clougence.utils.StringUtils;

import io.netty.channel.ChannelOption;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import io.rsocket.transport.netty.client.TcpClientTransport;
import lombok.RequiredArgsConstructor;
import reactor.netty.tcp.SslProvider;
import reactor.netty.tcp.TcpClient;

@RequiredArgsConstructor
public final class WorkerRSocketTransport {
    private static final int               TCP_CONN_TIMEOUT = 5000;

    private final RSocketClientAuthManager authManager;
    private TcpClientTransport             transport;

    ConnAuthDTO getAuthInfo() throws IOException { return authManager.acquireClientAuthInfo(); }

    // Only distributed workers need TLS. Each connect on this transport opens a new socket.
    synchronized TcpClientTransport getTcpTransport(ConnAuthDTO auth) throws IOException {
        if (transport == null) {
            transport = create(authManager.acquireServerDomain(), auth.getConsolePort());
        }
        return transport;
    }

    private static TcpClientTransport create(String consoleHost, String consolePort) throws IOException {
        int port = parseConsolePort(consolePort);
        SslContext sslContext;
        try (InputStream cert = Thread.currentThread().getContextClassLoader().getResourceAsStream("ssl/server.crt")) {
            if (cert == null) {
                throw new IllegalArgumentException("server.crt file can not be empty.");
            }
            sslContext = SslContextBuilder.forClient().endpointIdentificationAlgorithm(null).trustManager(cert).build();
        }

        SslProvider sslProvider = SslProvider.builder().sslContext(sslContext).handlerConfigurator(handler -> {
            SSLParameters sslParameters = handler.engine().getSSLParameters();
            sslParameters.setEndpointIdentificationAlgorithm(null);
            handler.engine().setSSLParameters(sslParameters);
        }).build();
        return TcpClientTransport.create(TcpClient.newConnection()
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, TCP_CONN_TIMEOUT)
            .option(ChannelOption.TCP_NODELAY, true)
            .option(ChannelOption.SO_KEEPALIVE, true)
            .host(consoleHost)
            .port(port)
            .secure(sslProvider));
    }

    private static int parseConsolePort(String consolePort) {
        if (StringUtils.isBlank(consolePort)) {
            throw new IllegalArgumentException("sidecar global config is invalid, missing required key: clouddm.console.port.");
        }
        try {
            int port = Integer.parseInt(consolePort);
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("sidecar global config is invalid, clouddm.console.port must be between 1 and 65535: " + consolePort);
            }
            return port;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("sidecar global config is invalid, clouddm.console.port must be a number: " + consolePort, e);
        }
    }
}
