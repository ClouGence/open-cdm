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
package com.clougence.clouddm.console.web.service.openapi;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.clougence.clouddm.api.common.crypt.CryptService;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.console.web.component.config.OpenApiPluginConfigService;
import com.clougence.clouddm.console.web.global.session.SessionTokens;
import com.clougence.clouddm.console.web.model.vo.openapi.McpCredentialVO;
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.access.NamingDao;
import com.clougence.clouddm.platform.dal.mapper.auth.DmAuthRoleMapper;
import com.clougence.clouddm.platform.dal.mapper.auth.DmAuthUserMapper;
import com.clougence.clouddm.platform.dal.mapper.auth.DmMcpCredentialMapper;
import com.clougence.clouddm.platform.dal.model.auth.AccountType;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.auth.DmMcpCredentialDO;

public class McpCredentialServiceTest {

    @Test
    public void issuesDecryptedExistingAndResetsMcpToken() {
        AuthDal authDal = mock(AuthDal.class);
        DmAuthUserMapper userMapper = mock(DmAuthUserMapper.class);
        DmAuthRoleMapper roleMapper = mock(DmAuthRoleMapper.class);
        DmMcpCredentialMapper mcpMapper = mock(DmMcpCredentialMapper.class);
        OpenApiPluginConfigService configService = mock(OpenApiPluginConfigService.class);

        when(authDal.userMapper()).thenReturn(userMapper);
        when(authDal.roleMapper()).thenReturn(roleMapper);
        when(authDal.mcpCredentialMapper()).thenReturn(mcpMapper);

        DmAuthUserDO primary = new DmAuthUserDO();
        primary.setId(1L);
        primary.setUid("pri-1");
        primary.setAccountType(AccountType.PRIMARY_ACCOUNT);

        DmAuthUserDO sub = new DmAuthUserDO();
        sub.setId(2L);
        sub.setUid("sub-1");
        sub.setParentId(1L);
        sub.setAccountType(AccountType.SUB_ACCOUNT);

        when(userMapper.queryByUid("pri-1")).thenReturn(primary);
        when(userMapper.lockByUid("sub-1")).thenReturn(sub);
        when(mcpMapper.queryByUserUid("sub-1")).thenReturn(null);

        McpCredentialService service = new McpCredentialService();
        ReflectionTestUtils.setField(service, "authDal", authDal);
        ReflectionTestUtils.setField(service, "openApiPluginConfigService", configService);

        McpCredentialVO issued = service.writeCredential("pri-1", "pri-1", "sub-1", false);
        assertTrue(issued.getToken().startsWith("cdm_mcp_"));
        assertEquals("/api/mcp/v1", issued.getEndpointPath());

        ArgumentCaptor<DmMcpCredentialDO> savedCaptor = ArgumentCaptor.forClass(DmMcpCredentialDO.class);
        verify(mcpMapper).upsertCredential(savedCaptor.capture());
        DmMcpCredentialDO saved = savedCaptor.getValue();
        assertEquals("sub-1", saved.getUserUid());
        assertEquals(SessionTokens.sha256Hex(issued.getToken()), saved.getTokenHash());
        assertEquals(issued.getToken(), CryptService.INSTANCE.decryptUseDefaultKeyAndSalt(saved.getTokenCiphertext()));

        when(mcpMapper.queryByUserUid("sub-1")).thenReturn(saved);
        McpCredentialVO reread = service.writeCredential("pri-1", "pri-1", "sub-1", false);
        assertEquals(issued.getToken(), reread.getToken());
        verify(mcpMapper, times(1)).upsertCredential(any());

        McpCredentialVO reset = service.writeCredential("pri-1", "pri-1", "sub-1", true);
        assertTrue(reset.getToken().startsWith("cdm_mcp_"));
        assertNotEquals(issued.getToken(), reset.getToken());
        verify(mcpMapper, times(2)).upsertCredential(any());
    }

    @Test
    public void blocksCredentialWriteWhenAccessDisabled() {
        OpenApiPluginConfigService configService = mock(OpenApiPluginConfigService.class);
        doThrow(new ErrorMessageException("disabled")).when(configService).requireMcpEnabled("pri-1");
        doThrow(new ErrorMessageException("disabled")).when(configService).requireOpenApiEnabled("pri-1");

        McpCredentialService mcpService = new McpCredentialService();
        ReflectionTestUtils.setField(mcpService, "authDal", mock(AuthDal.class));
        ReflectionTestUtils.setField(mcpService, "openApiPluginConfigService", configService);
        try {
            mcpService.writeCredential("pri-1", "pri-1", "sub-1", false);
            fail("Expected ErrorMessageException when MCP access is disabled.");
        } catch (ErrorMessageException ignored) {
            // expected
        }

        OpenApiCredentialService openApiService = new OpenApiCredentialService();
        ReflectionTestUtils.setField(openApiService, "authDal", mock(AuthDal.class));
        ReflectionTestUtils.setField(openApiService, "namingDao", mock(NamingDao.class));
        ReflectionTestUtils.setField(openApiService, "openApiPluginConfigService", configService);
        try {
            openApiService.writeCredential("pri-1", "pri-1", "sub-1", false);
            fail("Expected ErrorMessageException when OpenAPI access is disabled.");
        } catch (ErrorMessageException ignored) {
            // expected
        }
    }
}
