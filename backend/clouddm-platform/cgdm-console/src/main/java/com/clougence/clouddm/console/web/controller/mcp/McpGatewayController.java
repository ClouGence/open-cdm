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

import static com.clougence.clouddm.console.web.constants.DmControllerUrlPrefix.MCP_V1_PREFIX;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.clougence.clouddm.console.web.component.config.OpenApiPluginConfigService;
import com.clougence.clouddm.console.web.service.mcp.McpRequestAuthenticator;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.mcp.McpRequest;
import com.clougence.clouddm.sdk.mcp.McpResponse;
import com.clougence.clouddm.sdk.mcp.McpSpi;
import com.clougence.clouddm.sdk.openapi.OpenApiCaller;
import com.clougence.utils.StringUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@RestController
public class McpGatewayController {

    private static final int           MAX_BODY_BYTES              = 1024 * 1024;
    private static final String        MCP_PROTOCOL_VERSION_HEADER = "MCP-Protocol-Version";
    private static final String        WWW_AUTHENTICATE_VALUE      = "Bearer realm=\"clouddm-mcp\"";
    private static final String        LOCALE_ZH_CN                = "zh_CN";
    private static final String        LOCALE_EN_US                = "en_US";
    private static final int           JSON_RPC_PARSE_ERROR        = -32700;
    private static final int           JSON_RPC_INVALID_REQUEST    = -32600;
    private static final int           JSON_RPC_INTERNAL_ERROR     = -32603;
    private static final int           JSON_RPC_SERVER_ERROR       = -32000;
    private static final JsonMapper    JSON                        = JsonMapper.builder().build();

    @Resource
    private McpRequestAuthenticator    authenticator;

    @Resource
    private OpenApiPluginConfigService openApiPluginConfigService;

    @RequestMapping(MCP_V1_PREFIX)
    public CompletionStage<ResponseEntity<String>> dispatch(HttpServletRequest request) {
        String requestId = UUID.randomUUID().toString();
        String method = request.getMethod();
        McpSpi spi = PluginManager.findSpi(McpSpi.class, McpSpi.NAME);
        if (!PluginManager.isReady() || spi == null) {
            return rejected(requestId, method, HttpStatus.NOT_FOUND, NullNode.getInstance(), JSON_RPC_SERVER_ERROR, "MCP is unavailable.");
        }

        OpenApiCaller caller = this.authenticator.authenticate(request);
        if (caller == null) {
            return rejected(requestId, method, HttpStatus.UNAUTHORIZED, NullNode.getInstance(), JSON_RPC_SERVER_ERROR, "MCP authentication failed.");
        }

        if (!this.openApiPluginConfigService.isMcpEnabled(caller.puid())) {
            JsonNode jsonRpcId = extractJsonRpcId(request, method);
            return rejected(requestId, method, HttpStatus.FORBIDDEN, jsonRpcId, JSON_RPC_SERVER_ERROR, "MCP access is disabled.");
        }

        if (!"POST".equals(method)) {
            return rejected(requestId, method, HttpStatus.METHOD_NOT_ALLOWED, NullNode.getInstance(), JSON_RPC_INVALID_REQUEST, "MCP requests must use POST.");
        }

        if (!isJson(request.getContentType())) {
            return rejected(requestId, method, HttpStatus.UNSUPPORTED_MEDIA_TYPE, NullNode.getInstance(), JSON_RPC_INVALID_REQUEST, "MCP requests require application/json.");
        }

        JsonNode jsonRpcId = NullNode.getInstance();
        try {
            byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
            if (body.length == 0 || body.length > MAX_BODY_BYTES) {
                return rejected(requestId, method, HttpStatus.BAD_REQUEST, NullNode.getInstance(), JSON_RPC_INVALID_REQUEST, "Expected a JSON body of at most 1 MiB.");
            }

            jsonRpcId = extractJsonRpcId(body);
            String jsonBody = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body)).toString();
            String protocolVersionHeader = request.getHeader(MCP_PROTOCOL_VERSION_HEADER);
            String defaultLanguage = this.openApiPluginConfigService.resolveDefaultLanguage(caller.puid());
            String locale = resolveRequestLocale(request, defaultLanguage);
            McpRequest mcpRequest = new McpRequest(requestId, jsonBody, protocolVersionHeader, locale);

            JsonNode finalJsonRpcId = jsonRpcId;
            return spi.handle(mcpRequest, caller).thenApply(McpGatewayController::toResponseEntity).exceptionally(error -> internalError(requestId, finalJsonRpcId, error));
        } catch (IOException e) {
            return rejected(requestId, method, HttpStatus.BAD_REQUEST, NullNode.getInstance(), JSON_RPC_PARSE_ERROR, "Could not read the UTF-8 request body.");
        } catch (RuntimeException e) {
            return CompletableFuture.completedFuture(internalError(requestId, jsonRpcId, e));
        }
    }

    static String resolveRequestLocale(HttpServletRequest request, String defaultLanguage) {
        String overridden = parseAcceptLanguage(request.getHeader(HttpHeaders.ACCEPT_LANGUAGE));
        if (overridden != null) {
            return overridden;
        }
        return normalizeLocale(defaultLanguage);
    }

    private static String parseAcceptLanguage(String headerValue) {
        if (StringUtils.isBlank(headerValue)) {
            return null;
        }

        String normalizedHeader = headerValue.replace('_', '-');
        List<Locale.LanguageRange> ranges;
        try {
            ranges = Locale.LanguageRange.parse(normalizedHeader);
        } catch (IllegalArgumentException e) {
            return null;
        }

        for (Locale.LanguageRange range : ranges) {
            if (range.getWeight() <= 0.0d) {
                continue;
            }

            String tag = range.getRange().toLowerCase(Locale.ROOT);
            if ("*".equals(tag)) {
                return null;
            }

            if ("zh".equals(tag) || tag.startsWith("zh-")) {
                return LOCALE_ZH_CN;
            }

            if ("en".equals(tag) || tag.startsWith("en-")) {
                return LOCALE_EN_US;
            }
        }

        return null;
    }

    private static String normalizeLocale(String locale) {
        if (StringUtils.isBlank(locale)) {
            return LOCALE_ZH_CN;
        }

        String lower = locale.trim().replace('-', '_').toLowerCase(Locale.ROOT);
        if (lower.startsWith("en")) {
            return LOCALE_EN_US;
        }

        return LOCALE_ZH_CN;
    }

    private static boolean isJson(String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            return MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(contentType));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static ResponseEntity<String> toResponseEntity(McpResponse result) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(result.getStatusCode()).cacheControl(CacheControl.noStore());
        if (StringUtils.isNotBlank(result.getProtocolVersion())) {
            builder.header(MCP_PROTOCOL_VERSION_HEADER, result.getProtocolVersion());
        }
        if (result.getBody() == null) {
            return builder.build();
        }
        return builder.contentType(MediaType.APPLICATION_JSON).body(result.getBody());
    }

    private static JsonNode extractJsonRpcId(HttpServletRequest request, String method) {
        if (!"POST".equals(method) || !isJson(request.getContentType())) {
            return NullNode.getInstance();
        }

        try {
            byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
            return extractJsonRpcId(body);
        } catch (IOException ignored) {
            return NullNode.getInstance();
        }
    }

    private static JsonNode extractJsonRpcId(byte[] body) {
        if (body == null || body.length == 0 || body.length > MAX_BODY_BYTES) {
            return NullNode.getInstance();
        }

        try {
            JsonNode root = JSON.readTree(body);
            if (root != null && root.isObject() && root.has("id")) {
                JsonNode idNode = root.get("id");
                if (idNode != null && (idNode.isTextual() || idNode.isIntegralNumber())) {
                    return idNode;
                }
            }
        } catch (IOException ignored) {
            // Fall back to null id when body is not valid JSON.
        }

        return NullNode.getInstance();
    }

    private CompletionStage<ResponseEntity<String>> rejected(String requestId, String method, HttpStatus status, JsonNode idNode, int jsonRpcCode, String message) {
        String idLabel = idNode == null || idNode.isNull() ? "null" : StringUtils.left(idNode.asText(), 64);
        log.warn("MCP request {} rejected: method={}, status={}, id={}, reason={}", requestId, method, status.value(), idLabel, message);
        return completedError(status, idNode, jsonRpcCode, message);
    }

    private static CompletionStage<ResponseEntity<String>> completedError(HttpStatus status, JsonNode idNode, int jsonRpcCode, String message) {
        return CompletableFuture.completedFuture(error(status, idNode, jsonRpcCode, message));
    }

    private static ResponseEntity<String> error(HttpStatus status, JsonNode idNode, int jsonRpcCode, String message) {
        ObjectNode errorNode = JsonNodeFactory.instance.objectNode();
        errorNode.put("code", jsonRpcCode);
        errorNode.put("message", message);

        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("jsonrpc", "2.0");
        body.set("id", idNode != null ? idNode : NullNode.getInstance());
        body.set("error", errorNode);

        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status.value()).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore());
        if (status == HttpStatus.METHOD_NOT_ALLOWED) {
            builder.allow(HttpMethod.POST);
        }
        if (status == HttpStatus.UNAUTHORIZED) {
            builder.header(HttpHeaders.WWW_AUTHENTICATE, WWW_AUTHENTICATE_VALUE);
        }
        return builder.body(body.toString());
    }

    private ResponseEntity<String> internalError(String requestId, JsonNode idNode, Throwable error) {
        Throwable cause = error;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }

        if (cause instanceof DataAccessException) {
            log.error("MCP request {} failed with database error {}.", requestId, cause.getClass().getSimpleName());
        } else {
            log.error("MCP request {} failed.", requestId, cause);
        }

        return error(HttpStatus.INTERNAL_SERVER_ERROR, idNode, JSON_RPC_INTERNAL_ERROR, "MCP request failed.");
    }
}
