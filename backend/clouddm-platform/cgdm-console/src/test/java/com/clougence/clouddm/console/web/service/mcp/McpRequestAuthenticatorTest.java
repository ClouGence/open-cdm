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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;

import org.junit.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import com.clougence.clouddm.api.common.crypt.CryptService;
import com.clougence.clouddm.console.web.global.session.SessionTokens;
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.mapper.auth.DmMcpCredentialMapper;
import com.clougence.clouddm.platform.dal.model.auth.DmMcpActiveCredentialDO;
import com.clougence.clouddm.sdk.openapi.OpenApiCaller;
import com.clougence.clouddm.sdk.service.secrules.Requester;

public class McpRequestAuthenticatorTest {

    @Test
    public void authenticatesBearerTokenCaseInsensitively() {
        String rawToken = "cdm_mcp_" + SessionTokens.newToken();
        McpRequestAuthenticator authenticator = authenticatorWithActiveToken(rawToken, "sub-1", "pri-1");

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/mcp/v1");
        request.addHeader(HttpHeaders.AUTHORIZATION, "bearer " + rawToken);

        OpenApiCaller caller = authenticator.authenticate(request);
        assertEquals(new OpenApiCaller("sub-1", "pri-1", Requester.MCP), caller);
    }

    @Test
    public void authenticatesApiKeyHeader() {
        String rawToken = "cdm_mcp_" + SessionTokens.newToken();
        McpRequestAuthenticator authenticator = authenticatorWithActiveToken(rawToken, "sub-2", "pri-1");

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/mcp/v1");
        request.addHeader(McpTokenAuthProvider.API_KEY_HEADER, rawToken);

        OpenApiCaller caller = authenticator.authenticate(request);
        assertEquals(new OpenApiCaller("sub-2", "pri-1", Requester.MCP), caller);
    }

    @Test
    public void authenticatesWhenKongForwardsExternalJwtAndInjectsApiKey() {
        String rawToken = "cdm_mcp_" + SessionTokens.newToken();
        McpRequestAuthenticator authenticator = authenticatorWithActiveToken(rawToken, "sub-3", "pri-1");

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/mcp/v1");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer eyJhbGciOiJSUzI1NiJ9.external.jwt");
        request.addHeader(McpTokenAuthProvider.API_KEY_HEADER, rawToken);

        OpenApiCaller caller = authenticator.authenticate(request);
        assertEquals(new OpenApiCaller("sub-3", "pri-1", Requester.MCP), caller);
    }

    @Test
    public void rejectsConflictingCloudDmTokensAcrossHeaders() {
        String tokenA = "cdm_mcp_" + SessionTokens.newToken();
        String tokenB = "cdm_mcp_" + SessionTokens.newToken();
        McpRequestAuthenticator authenticator = authenticatorWithActiveToken(tokenA, "sub-1", "pri-1");

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/mcp/v1");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA);
        request.addHeader(McpTokenAuthProvider.API_KEY_HEADER, tokenB);

        assertNull(authenticator.authenticate(request));
    }

    @Test
    public void rejectsQueryParameterAndNonBearerAuthorization() {
        String rawToken = "cdm_mcp_" + SessionTokens.newToken();
        McpRequestAuthenticator authenticator = authenticatorWithActiveToken(rawToken, "sub-1", "pri-1");

        MockHttpServletRequest queryRequest = new MockHttpServletRequest("POST", "/api/mcp/v1");
        queryRequest.setParameter("token", rawToken);
        assertNull(authenticator.authenticate(queryRequest));

        MockHttpServletRequest basicRequest = new MockHttpServletRequest("POST", "/api/mcp/v1");
        basicRequest.addHeader(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz");
        assertNull(authenticator.authenticate(basicRequest));
    }

    @Test
    public void rejectsWhenStoredCiphertextDoesNotMatchRawToken() {
        String rawToken = "cdm_mcp_" + SessionTokens.newToken();
        String otherToken = "cdm_mcp_" + SessionTokens.newToken();
        AuthDal authDal = mock(AuthDal.class);
        DmMcpCredentialMapper mapper = mock(DmMcpCredentialMapper.class);
        when(authDal.mcpCredentialMapper()).thenReturn(mapper);

        DmMcpActiveCredentialDO mismatched = new DmMcpActiveCredentialDO();
        mismatched.setUid("sub-1");
        mismatched.setPrimaryUid("pri-1");
        mismatched.setTokenCiphertext(CryptService.INSTANCE.encryptUseDefaultKeyAndSalt(otherToken));
        when(mapper.queryActiveByTokenHash(SessionTokens.sha256Hex(rawToken))).thenReturn(mismatched);

        McpTokenAuthProvider provider = new McpTokenAuthProvider();
        ReflectionTestUtils.setField(provider, "authDal", authDal);
        McpRequestAuthenticator authenticator = new McpRequestAuthenticator(List.of(provider));

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/mcp/v1");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + rawToken);

        assertNull(authenticator.authenticate(request));
    }

    @Test
    public void fallsBackToNextAuthProviderInChain() {
        McpTokenAuthProvider tokenProvider = new McpTokenAuthProvider();
        AuthDal authDal = mock(AuthDal.class);
        ReflectionTestUtils.setField(tokenProvider, "authDal", authDal);

        McpAuthProvider oauthProvider = mock(McpAuthProvider.class);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/mcp/v1");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer eyJhbGciOiJSUzI1NiJ9.external.jwt");
        when(oauthProvider.authenticate(request)).thenReturn(Optional.of(new OpenApiCaller("sub-oauth", "pri-1")));

        McpRequestAuthenticator authenticator = new McpRequestAuthenticator(List.of(tokenProvider, oauthProvider));
        OpenApiCaller caller = authenticator.authenticate(request);

        assertEquals(new OpenApiCaller("sub-oauth", "pri-1", Requester.MCP), caller);
        verify(authDal, never()).mcpCredentialMapper();
    }

    private static McpRequestAuthenticator authenticatorWithActiveToken(String rawToken, String uid, String puid) {
        AuthDal authDal = mock(AuthDal.class);
        DmMcpCredentialMapper mapper = mock(DmMcpCredentialMapper.class);
        when(authDal.mcpCredentialMapper()).thenReturn(mapper);

        DmMcpActiveCredentialDO active = new DmMcpActiveCredentialDO();
        active.setUid(uid);
        active.setPrimaryUid(puid);
        active.setTokenCiphertext(CryptService.INSTANCE.encryptUseDefaultKeyAndSalt(rawToken));
        when(mapper.queryActiveByTokenHash(SessionTokens.sha256Hex(rawToken))).thenReturn(active);

        McpTokenAuthProvider provider = new McpTokenAuthProvider();
        ReflectionTestUtils.setField(provider, "authDal", authDal);
        return new McpRequestAuthenticator(List.of(provider));
    }
}
