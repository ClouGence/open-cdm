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
package com.clougence.clouddm.console.web.service.sdk;

import static com.clougence.clouddm.sdk.openapi.OpenApiErrorCode.SQL_EXECUTION_FAILED;
import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.DM_QUERY_CONSOLE;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;

import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.console.web.component.auth.DmAuthServiceForBiz;
import com.clougence.clouddm.console.web.component.auth.DmResAuthService;
import com.clougence.clouddm.console.web.component.config.OpenApiPluginConfigService;
import com.clougence.clouddm.console.web.component.dsconfig.DmDsConfigService;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsCategories;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsConfig;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsLevels;
import com.clougence.clouddm.console.web.component.execute.QueryService;
import com.clougence.clouddm.console.web.model.fo.editor.query.WsQueryFO;
import com.clougence.clouddm.console.web.service.editor.query.ConsoleQueryService;
import com.clougence.clouddm.console.web.service.editor.query.QueryCtx;
import com.clougence.clouddm.console.web.service.security.AuditService;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecSessionDO;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.QueryResultConf;
import com.clougence.clouddm.sdk.execute.session.SessionContextDTO;
import com.clougence.clouddm.sdk.openapi.OpenApiCaller;
import com.clougence.clouddm.sdk.openapi.OpenApiException;
import com.clougence.clouddm.sdk.security.auth.AuthKind;
import com.clougence.clouddm.sdk.service.secrules.Requester;
import com.clougence.clouddm.sdk.sql.SqlParserParameters;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.utils.JsonUtils;

public class ConsoleOpenApiDataServiceTest {

    @Test
    public void submitFailureDelegatesAuditCompletionToQueryService() {
        ConsoleOpenApiDataService service = new ConsoleOpenApiDataService();
        DmDsConfigService configService = mock(DmDsConfigService.class);
        DmAuthServiceForBiz authorization = mock(DmAuthServiceForBiz.class);
        DmResAuthService resourceAuth = mock(DmResAuthService.class);
        ConsoleQueryService consoleQueryService = mock(ConsoleQueryService.class);
        QueryService queryService = mock(QueryService.class);
        AuditService auditService = mock(AuditService.class);
        OpenApiPluginConfigService openApiPluginConfigService = mock(OpenApiPluginConfigService.class);
        when(openApiPluginConfigService.resolveOnlineMaxRecordCount("puid-1")).thenReturn(5000);
        when(openApiPluginConfigService.resolveApiMaxResponseBytes("puid-1")).thenReturn(8 * 1024 * 1024);

        ReflectionTestUtils.setField(service, "configService", configService);
        ReflectionTestUtils.setField(service, "authorization", authorization);
        ReflectionTestUtils.setField(service, "resourceAuth", resourceAuth);
        ReflectionTestUtils.setField(service, "consoleQueryService", consoleQueryService);
        ReflectionTestUtils.setField(service, "queryService", queryService);
        ReflectionTestUtils.setField(service, "auditService", auditService);
        ReflectionTestUtils.setField(service, "openApiPluginConfigService", openApiPluginConfigService);

        DmDsDO dsDO = new DmDsDO();
        dsDO.setId(10L);
        dsDO.setUid("puid-1");
        dsDO.setDataSourceType(DataSourceType.MySQL);

        DsLevels levels = new DsLevels("env-1", dsDO, List.of("env-1", "10", "app_db"), List.of("app_db"), List.of(UmiTypes.Catalog), Map.of(UmiTypes.Catalog, "app_db"));

        DsCategories categories = mock(DsCategories.class);
        when(categories.getLevels()).thenReturn(List.of("DataSource", "Catalog", "Table"));
        DsConfig dsConstant = mock(DsConfig.class);
        when(dsConstant.getCategories()).thenReturn(categories);

        when(authorization.checkRoleAuth("puid-1", "uid-1", DM_QUERY_CONSOLE)).thenReturn(true);
        when(configService.parseLevels(10L, List.of("app_db"))).thenReturn(levels);
        when(resourceAuth.listResByUserContainAnyAuth("uid-1", AuthKind.DataSource)).thenReturn(List.of(10L));
        when(configService.dsConstantSettings(DataSourceType.MySQL)).thenReturn(dsConstant);
        when(configService.fetchSqlParserParameters(eq(10L), anyMap())).thenReturn(SqlParserParameters.empty());

        SessionContextDTO ctxDto = new SessionContextDTO();
        ctxDto.setRdbCatalog("app_db");
        ctxDto.setRdbAutoCommit(true);
        ctxDto.setSqlParameters(Map.of());

        DataSourceConfig dsConfig = new DataSourceConfig();
        dsConfig.setOnlineMaxQueryTimeoutSec(15);
        dsConfig.setReadOnly(false);

        QueryCtx queryCtx = mock(QueryCtx.class);
        when(queryCtx.getCtxDTO()).thenReturn(ctxDto);
        when(queryCtx.getDsConfig()).thenReturn(dsConfig);
        when(queryCtx.getLevels()).thenReturn(levels);

        when(consoleQueryService.createQueryCtx(any(), eq(levels))).thenAnswer(invocation -> {
            ctxDto.setSessionId(((WsQueryFO) invocation.getArgument(0)).getSessionId());
            return queryCtx;
        });

        QueryRequest queryRequest = new QueryRequest();
        queryRequest.setQueryId("q-1");
        queryRequest.setResultConf(new QueryResultConf());
        when(consoleQueryService.prepareOpenApiQuery(any(), eq(queryCtx), any(), eq(Requester.MCP))).thenReturn(queryRequest);

        when(queryService.getSessionInfo(eq("uid-1"), anyString())).thenAnswer(invocation -> {
            DmExecSessionDO sessionDO = new DmExecSessionDO();
            sessionDO.setUid("uid-1");
            sessionDO.setSessionId(invocation.getArgument(1));
            sessionDO.setConfig(JsonUtils.toJson(ctxDto));
            return sessionDO;
        });

        doThrow(new RuntimeException("uncertain dispatch")).when(queryService).asyncExecuteQuery(any(), anyString(), anyList(), any(Runnable.class));

        try {
            service.executeOperation(new OpenApiCaller("uid-1", "puid-1", Requester.MCP), 10L, List.of("app_db"), "SELECT 1", 2500).toCompletableFuture().join();
            fail("Expected OpenApiException");
        } catch (CompletionException e) {
            assertTrue(e.getCause() instanceof OpenApiException);
            assertEquals(SQL_EXECUTION_FAILED, ((OpenApiException) e.getCause()).getCode());
        } finally {
            service.stop();
        }

        assertTrue(queryRequest.getResultConf().getQueryTimeoutSec() > 0);
        assertEquals(2501L, queryRequest.getResultConf().getFetchRecordCountLimit());
        assertEquals(8L * 1024 * 1024, queryRequest.getResultConf().getFetchEchoBytesLimit());
        verify(consoleQueryService).prepareOpenApiQuery(any(), eq(queryCtx), any(), eq(Requester.MCP));
        verify(auditService).prepareAudit(10L, "uid-1", queryRequest);
        verify(auditService, never()).recordAudit(any(), any());
        verify(queryService).cancelQuery(eq("uid-1"), anyString());
        verify(queryService).closeEphemeralSession(eq("uid-1"), anyString());
    }
}
