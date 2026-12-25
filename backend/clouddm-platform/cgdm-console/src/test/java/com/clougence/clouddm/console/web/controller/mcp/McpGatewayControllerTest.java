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
package com.clougence.clouddm.console.web.controller.mcp;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import com.clougence.clouddm.console.web.component.config.OpenApiPluginConfigService;
import com.clougence.clouddm.console.web.controller.openapi.OpenApiGatewayController;
import com.clougence.clouddm.console.web.service.mcp.McpRequestAuthenticator;
import com.clougence.clouddm.console.web.service.openapi.OpenApiIdempotencyService;
import com.clougence.clouddm.console.web.service.openapi.OpenApiRequestAuthenticator;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.mcp.McpRequest;
import com.clougence.clouddm.sdk.mcp.McpResponse;
import com.clougence.clouddm.sdk.mcp.McpSpi;
import com.clougence.clouddm.sdk.openapi.OpenApiCaller;
import com.clougence.clouddm.sdk.openapi.OpenApiSpi;

public class McpGatewayControllerTest {

    @Test
    public void returns404WhenMcpPluginUnavailable() {
        McpGatewayController controller = newController(mock(McpRequestAuthenticator.class), mock(OpenApiPluginConfigService.class));
        MockHttpServletRequest request = jsonPost("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            plugins.when(PluginManager::isReady).thenReturn(true);
            plugins.when(() -> PluginManager.findSpi(McpSpi.class, McpSpi.NAME)).thenReturn(null);

            ResponseEntity<String> response = controller.dispatch(request).toCompletableFuture().join();
            assertEquals(404, response.getStatusCode().value());
        }
    }

    @Test
    public void returns405ForNonPostRequestsWhenMcpEnabled() {
        McpRequestAuthenticator authenticator = mock(McpRequestAuthenticator.class);
        OpenApiPluginConfigService configService = mock(OpenApiPluginConfigService.class);
        when(authenticator.authenticate(any())).thenReturn(new OpenApiCaller("sub-1", "pri-1"));
        when(configService.isMcpEnabled("pri-1")).thenReturn(true);

        McpGatewayController controller = newController(authenticator, configService);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/mcp/v1");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            stubMcpReady(plugins, mock(McpSpi.class));

            ResponseEntity<String> response = controller.dispatch(request).toCompletableFuture().join();
            assertEquals(405, response.getStatusCode().value());
            assertTrue(response.getHeaders().getAllow().contains(org.springframework.http.HttpMethod.POST));
        }
    }

    @Test
    public void returns401ForUnauthenticatedNonPostRequests() {
        McpRequestAuthenticator authenticator = mock(McpRequestAuthenticator.class);
        when(authenticator.authenticate(any())).thenReturn(null);
        McpGatewayController controller = newController(authenticator, mock(OpenApiPluginConfigService.class));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/mcp/v1");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            stubMcpReady(plugins, mock(McpSpi.class));

            ResponseEntity<String> response = controller.dispatch(request).toCompletableFuture().join();
            assertEquals(401, response.getStatusCode().value());
            assertEquals("Bearer realm=\"clouddm-mcp\"", response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE));
        }
    }

    @Test
    public void returns403ForNonPostWhenMcpSwitchIsDisabled() {
        McpRequestAuthenticator authenticator = mock(McpRequestAuthenticator.class);
        OpenApiPluginConfigService configService = mock(OpenApiPluginConfigService.class);
        when(authenticator.authenticate(any())).thenReturn(new OpenApiCaller("sub-1", "pri-1"));
        when(configService.isMcpEnabled("pri-1")).thenReturn(false);

        McpSpi spi = mock(McpSpi.class);
        McpGatewayController controller = newController(authenticator, configService);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/mcp/v1");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            stubMcpReady(plugins, spi);

            ResponseEntity<String> response = controller.dispatch(request).toCompletableFuture().join();
            assertEquals(403, response.getStatusCode().value());
            assertTrue(response.getBody().contains("\"id\":null"));
            verify(spi, never()).handle(any(), any());
        }
    }

    @Test
    public void returns401WithWwwAuthenticateWhenUnauthenticated() {
        McpRequestAuthenticator authenticator = mock(McpRequestAuthenticator.class);
        when(authenticator.authenticate(any())).thenReturn(null);
        McpGatewayController controller = newController(authenticator, mock(OpenApiPluginConfigService.class));
        MockHttpServletRequest request = jsonPost("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            stubMcpReady(plugins, mock(McpSpi.class));

            ResponseEntity<String> response = controller.dispatch(request).toCompletableFuture().join();
            assertEquals(401, response.getStatusCode().value());
            assertEquals("Bearer realm=\"clouddm-mcp\"", response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE));
            assertEquals("no-store", response.getHeaders().getCacheControl());
        }
    }

    @Test
    public void returns403WhenMcpSwitchIsDisabled() {
        McpRequestAuthenticator authenticator = mock(McpRequestAuthenticator.class);
        OpenApiPluginConfigService configService = mock(OpenApiPluginConfigService.class);
        when(authenticator.authenticate(any())).thenReturn(new OpenApiCaller("sub-1", "pri-1"));
        when(configService.isMcpEnabled("pri-1")).thenReturn(false);

        McpSpi spi = mock(McpSpi.class);
        McpGatewayController controller = newController(authenticator, configService);
        MockHttpServletRequest request = jsonPost("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            stubMcpReady(plugins, spi);

            ResponseEntity<String> response = controller.dispatch(request).toCompletableFuture().join();
            assertEquals(403, response.getStatusCode().value());
            assertTrue(response.getBody().contains("\"id\":1"));
            verify(spi, never()).handle(any(), any());
        }
    }

    @Test
    public void returns403EchoingStringRequestIdWhenMcpSwitchIsDisabled() {
        McpRequestAuthenticator authenticator = mock(McpRequestAuthenticator.class);
        OpenApiPluginConfigService configService = mock(OpenApiPluginConfigService.class);
        when(authenticator.authenticate(any())).thenReturn(new OpenApiCaller("sub-1", "pri-1"));
        when(configService.isMcpEnabled("pri-1")).thenReturn(false);

        McpSpi spi = mock(McpSpi.class);
        McpGatewayController controller = newController(authenticator, configService);
        MockHttpServletRequest request = jsonPost("{\"jsonrpc\":\"2.0\",\"id\":\"call-42\",\"method\":\"tools/call\"}");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            stubMcpReady(plugins, spi);

            ResponseEntity<String> response = controller.dispatch(request).toCompletableFuture().join();
            assertEquals(403, response.getStatusCode().value());
            assertTrue(response.getBody().contains("\"id\":\"call-42\""));
            verify(spi, never()).handle(any(), any());
        }
    }

    @Test
    public void returns415ForNonJsonContentType() {
        McpRequestAuthenticator authenticator = mock(McpRequestAuthenticator.class);
        OpenApiPluginConfigService configService = mock(OpenApiPluginConfigService.class);
        when(authenticator.authenticate(any())).thenReturn(new OpenApiCaller("sub-1", "pri-1"));
        when(configService.isMcpEnabled("pri-1")).thenReturn(true);

        McpGatewayController controller = newController(authenticator, configService);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/mcp/v1");
        request.setContentType(MediaType.TEXT_PLAIN_VALUE);
        request.setContent("hello".getBytes(StandardCharsets.UTF_8));

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            stubMcpReady(plugins, mock(McpSpi.class));

            ResponseEntity<String> response = controller.dispatch(request).toCompletableFuture().join();
            assertEquals(415, response.getStatusCode().value());
        }
    }

    @Test
    public void forwardsRequestAndPropagatesProtocolVersionAnd202EmptyBody() {
        McpRequestAuthenticator authenticator = mock(McpRequestAuthenticator.class);
        OpenApiPluginConfigService configService = mock(OpenApiPluginConfigService.class);
        OpenApiCaller caller = new OpenApiCaller("sub-1", "pri-1");
        when(authenticator.authenticate(any())).thenReturn(caller);
        when(configService.isMcpEnabled("pri-1")).thenReturn(true);
        when(configService.resolveDefaultLanguage("pri-1")).thenReturn("en_US");

        McpSpi spi = mock(McpSpi.class);
        when(spi.handle(any(), eq(caller))).thenReturn(CompletableFuture.completedFuture(new McpResponse(200, "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}", "2026-07-28")))
            .thenReturn(CompletableFuture.completedFuture(new McpResponse(202, null, "2025-11-25")));

        McpGatewayController controller = newController(authenticator, configService);

        MockHttpServletRequest callRequest = jsonPost("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}");
        callRequest.addHeader("MCP-Protocol-Version", "2026-07-28");

        MockHttpServletRequest notifyRequest = jsonPost("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
        notifyRequest.addHeader("MCP-Protocol-Version", "2025-11-25");
        notifyRequest.addHeader(HttpHeaders.ACCEPT_LANGUAGE, "zh-CN,zh;q=0.9,en;q=0.8");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            stubMcpReady(plugins, spi);

            ResponseEntity<String> callResponse = controller.dispatch(callRequest).toCompletableFuture().join();
            assertEquals(200, callResponse.getStatusCode().value());
            assertEquals("2026-07-28", callResponse.getHeaders().getFirst("MCP-Protocol-Version"));
            assertEquals("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}", callResponse.getBody());

            ResponseEntity<String> notifyResponse = controller.dispatch(notifyRequest).toCompletableFuture().join();
            assertEquals(202, notifyResponse.getStatusCode().value());
            assertEquals("2025-11-25", notifyResponse.getHeaders().getFirst("MCP-Protocol-Version"));
            assertNull(notifyResponse.getBody());

            ArgumentCaptor<McpRequest> captor = ArgumentCaptor.forClass(McpRequest.class);
            verify(spi, times(2)).handle(captor.capture(), eq(caller));
            assertEquals("2026-07-28", captor.getAllValues().get(0).getProtocolVersionHeader());
            assertEquals("en_US", captor.getAllValues().get(0).getLocale());
            assertEquals("zh_CN", captor.getAllValues().get(1).getLocale());
        }
    }

    @Test
    public void resolvesLocaleWithAcceptLanguageOverrideAndDefaultLanguageFallback() {
        MockHttpServletRequest noHeader = new MockHttpServletRequest("POST", "/api/mcp/v1");
        assertEquals("en_US", McpGatewayController.resolveRequestLocale(noHeader, "en_US"));
        assertEquals("zh_CN", McpGatewayController.resolveRequestLocale(noHeader, "zh_CN"));

        MockHttpServletRequest englishOverride = new MockHttpServletRequest("POST", "/api/mcp/v1");
        englishOverride.addHeader(HttpHeaders.ACCEPT_LANGUAGE, "en-US,en;q=0.9,zh-CN;q=0.8");
        assertEquals("en_US", McpGatewayController.resolveRequestLocale(englishOverride, "zh_CN"));

        MockHttpServletRequest underscoreOverride = new MockHttpServletRequest("POST", "/api/mcp/v1");
        underscoreOverride.addHeader(HttpHeaders.ACCEPT_LANGUAGE, "zh_CN");
        assertEquals("zh_CN", McpGatewayController.resolveRequestLocale(underscoreOverride, "en_US"));

        MockHttpServletRequest unsupportedFallsBack = new MockHttpServletRequest("POST", "/api/mcp/v1");
        unsupportedFallsBack.addHeader(HttpHeaders.ACCEPT_LANGUAGE, "fr-FR,de-DE;q=0.8");
        assertEquals("en_US", McpGatewayController.resolveRequestLocale(unsupportedFallsBack, "en_US"));

        MockHttpServletRequest wildcardFallsBack = new MockHttpServletRequest("POST", "/api/mcp/v1");
        wildcardFallsBack.addHeader(HttpHeaders.ACCEPT_LANGUAGE, "*");
        assertEquals("en_US", McpGatewayController.resolveRequestLocale(wildcardFallsBack, "en_US"));

        MockHttpServletRequest invalidHeaderFallsBack = new MockHttpServletRequest("POST", "/api/mcp/v1");
        invalidHeaderFallsBack.addHeader(HttpHeaders.ACCEPT_LANGUAGE, ";;;bad");
        assertEquals("zh_CN", McpGatewayController.resolveRequestLocale(invalidHeaderFallsBack, "zh_CN"));
    }

    @Test
    public void mapsAsyncFailureToInternalJsonRpcError() {
        McpRequestAuthenticator authenticator = mock(McpRequestAuthenticator.class);
        OpenApiPluginConfigService configService = mock(OpenApiPluginConfigService.class);
        OpenApiCaller caller = new OpenApiCaller("sub-1", "pri-1");
        when(authenticator.authenticate(any())).thenReturn(caller);
        when(configService.isMcpEnabled("pri-1")).thenReturn(true);

        McpSpi spi = mock(McpSpi.class);
        when(spi.handle(any(), eq(caller))).thenReturn(CompletableFuture.failedFuture(new QueryTimeoutException("db timeout")));

        McpGatewayController controller = newController(authenticator, configService);
        MockHttpServletRequest request = jsonPost("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}");

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            stubMcpReady(plugins, spi);

            ResponseEntity<String> response = controller.dispatch(request).toCompletableFuture().join();
            assertEquals(500, response.getStatusCode().value());
            assertTrue(response.getBody().contains("\"id\":1"));
            assertTrue(response.getBody().contains("-32603"));
            assertFalse(response.getBody().contains("db timeout"));
        }
    }

    @Test
    public void openApiGatewayRejectsWhenOpenApiSwitchDisabled() {
        OpenApiGatewayController controller = new OpenApiGatewayController();
        OpenApiRequestAuthenticator authenticator = mock(OpenApiRequestAuthenticator.class);
        OpenApiIdempotencyService idempotencyService = mock(OpenApiIdempotencyService.class);
        OpenApiPluginConfigService configService = mock(OpenApiPluginConfigService.class);
        ReflectionTestUtils.setField(controller, "authenticator", authenticator);
        ReflectionTestUtils.setField(controller, "idempotencyService", idempotencyService);
        ReflectionTestUtils.setField(controller, "openApiPluginConfigService", configService);

        when(authenticator.authenticate(any(), any(), any(), any())).thenReturn(new OpenApiCaller("sub-1", "pri-1"));
        when(configService.isOpenApiEnabled("pri-1")).thenReturn(false);

        OpenApiSpi spi = mock(OpenApiSpi.class);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/open/v1/datasource/listDataSources");
        request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        request.setContent("{\"pageNumber\":1,\"pageSize\":10}".getBytes(StandardCharsets.UTF_8));

        try (MockedStatic<PluginManager> plugins = mockStatic(PluginManager.class)) {
            plugins.when(PluginManager::isReady).thenReturn(true);
            plugins.when(() -> PluginManager.findSpi(OpenApiSpi.class, OpenApiSpi.NAME)).thenReturn(spi);

            ResponseEntity<String> response = controller.dispatch(request).toCompletableFuture().join();
            assertEquals(403, response.getStatusCode().value());
            assertTrue(response.getBody().contains("FORBIDDEN"));
            verify(spi, never()).handle(any(), any());
        }
    }

    private static McpGatewayController newController(McpRequestAuthenticator authenticator, OpenApiPluginConfigService configService) {
        McpGatewayController controller = new McpGatewayController();
        ReflectionTestUtils.setField(controller, "authenticator", authenticator);
        ReflectionTestUtils.setField(controller, "openApiPluginConfigService", configService);
        return controller;
    }

    private static MockHttpServletRequest jsonPost(String json) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/mcp/v1");
        request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        request.setContent(json.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    private static void stubMcpReady(MockedStatic<PluginManager> plugins, McpSpi spi) {
        plugins.when(PluginManager::isReady).thenReturn(true);
        plugins.when(() -> PluginManager.findSpi(McpSpi.class, McpSpi.NAME)).thenReturn(spi);
    }
}
