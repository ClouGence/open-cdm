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
package com.clougence.clouddm.console.web.service.mcp;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import com.clougence.clouddm.api.common.crypt.CryptService;
import com.clougence.clouddm.console.web.global.session.SessionTokens;
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.model.auth.DmMcpActiveCredentialDO;
import com.clougence.clouddm.sdk.openapi.OpenApiCaller;
import com.clougence.clouddm.sdk.service.secrules.Requester;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;

@Order(100)
@Component
public class McpTokenAuthProvider implements McpAuthProvider {

    public static final String  API_KEY_HEADER   = "X-API-Key";
    private static final String BEARER_PREFIX    = "Bearer ";
    private static final String TOKEN_PREFIX     = "cdm_mcp_";
    private static final int    MAX_TOKEN_LENGTH = 256;

    @Resource
    private AuthDal             authDal;

    @Override
    public Optional<OpenApiCaller> authenticate(HttpServletRequest request) {
        String rawToken = resolveToken(request);
        if (!isValidCandidateToken(rawToken)) {
            return Optional.empty();
        }

        String tokenHash = SessionTokens.sha256Hex(rawToken);
        DmMcpActiveCredentialDO credential = this.authDal.mcpCredentialMapper().queryActiveByTokenHash(tokenHash);
        if (credential == null || StringUtils.isBlank(credential.getTokenCiphertext())) {
            return Optional.empty();
        }

        String storedToken = CryptService.INSTANCE.decryptUseDefaultKeyAndSalt(credential.getTokenCiphertext());
        if (storedToken == null) {
            return Optional.empty();
        }

        byte[] expectedBytes = storedToken.getBytes(StandardCharsets.UTF_8);
        byte[] providedBytes = rawToken.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expectedBytes, providedBytes)) {
            return Optional.empty();
        }

        return Optional.of(new OpenApiCaller(credential.getUid(), credential.getPrimaryUid(), Requester.MCP));
    }

    private static String resolveToken(HttpServletRequest request) {
        String apiKey = StringUtils.trimToNull(request.getHeader(API_KEY_HEADER));
        String bearer = extractBearerToken(request.getHeader(HttpHeaders.AUTHORIZATION));

        if (apiKey != null && bearer != null) {
            if (apiKey.equals(bearer)) {
                return apiKey;
            }
            // When a gateway (e.g. Kong with downstream OAuth2) forwards an external Authorization JWT
            // while injecting CloudDM's token via X-API-Key, accept X-API-Key unless Authorization also carries
            // a conflicting CloudDM MCP token.
            if (apiKey.startsWith(TOKEN_PREFIX) && !bearer.startsWith(TOKEN_PREFIX)) {
                return apiKey;
            }
            return null;
        }

        if (apiKey != null) {
            return apiKey;
        }
        return bearer;
    }

    private static String extractBearerToken(String authorizationHeader) {
        if (StringUtils.isBlank(authorizationHeader)) {
            return null;
        }

        String trimmed = authorizationHeader.trim();
        if (trimmed.length() <= BEARER_PREFIX.length() || !trimmed.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            return null;
        }

        String token = trimmed.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            return null;
        }
        return token;
    }

    private static boolean isValidCandidateToken(String token) {
        if (StringUtils.isBlank(token) || token.length() > MAX_TOKEN_LENGTH || !token.startsWith(TOKEN_PREFIX)) {
            return false;
        }

        for (int i = 0; i < token.length(); i++) {
            char ch = token.charAt(i);
            if (ch <= 0x20 || ch >= 0x7F) {
                return false;
            }
        }

        return true;
    }
}
