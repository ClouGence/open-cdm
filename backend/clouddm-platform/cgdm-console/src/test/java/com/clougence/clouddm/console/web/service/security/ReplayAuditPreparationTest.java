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
package com.clougence.clouddm.console.web.service.security;

import static org.mockito.Mockito.*;

import java.util.ArrayList;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Answers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import com.clougence.clouddm.console.web.component.config.SqlAuditExportPluginConfigService;
import com.clougence.clouddm.console.web.service.auth.RdpUserService;
import com.clougence.clouddm.platform.dal.access.DataSourceDal;
import com.clougence.clouddm.platform.dal.access.ExecutionDal;
import com.clougence.clouddm.platform.dal.mapper.execution.DmExecSqlAuditMapper;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecSqlAuditDO;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;

public class ReplayAuditPreparationTest {

    @Mock
    private ExecutionDal                      execution;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private DataSourceDal                     sources;

    @Mock
    private RdpUserService                    users;

    @Mock
    private SqlAuditExportPluginConfigService export;

    @Mock
    private DmExecSqlAuditMapper              mapper;

    @InjectMocks
    private AuditServiceImpl                  service;

    private final QueryRequest                request = new QueryRequest();

    @Before
    public void setup() {
        MockitoAnnotations.openMocks(this);
        when(execution.sqlAuditMapper()).thenReturn(mapper);
        when(sources.dsMapper().queryDsIdentityById(1L)).thenReturn(new DmDsDO());
        request.setQueryId("q1");
        request.setQueryBody("DELETE FROM t WHERE id=1");
        request.setRelations(new ArrayList<>());
    }

    @Test
    public void retrySkipsPreparedRows() {
        when(mapper.queryByQueryId("q1")).thenReturn(new DmExecSqlAuditDO());
        service.prepareAudit(1L, "u", request);
        verify(mapper, never()).insert(any(DmExecSqlAuditDO.class));
    }

    @Test
    public void keepsIndividualAnalysisAndAuditByteLimit() {
        request.setQueryBody("中".repeat(25000));
        service.prepareAudit(1L, "u", request);
        verify(mapper).insert(argThat((DmExecSqlAuditDO row) -> row.getBehaviors() == request.getRelations() && row.getExecSql().endsWith("...")));
    }
}
