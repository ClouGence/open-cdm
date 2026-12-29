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
package com.clougence.clouddm.worker.component.autoexec;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.clougence.clouddm.api.sidecar.session.execute.AsyncWaitResult;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.execute.resultset.echo.Result;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultCount;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.SessionContextDTO;
import com.clougence.clouddm.sdk.execute.session.SessionSpi;
import com.clougence.clouddm.sdk.service.ddl.DdlExecResultRows;
import com.clougence.clouddm.sdk.service.ddl.DdlExecSqlRunner;
import com.clougence.clouddm.sdk.service.secrules.Requester;
import com.clougence.clouddm.worker.component.resource.TaskDsResourceManager;
import com.clougence.clouddm.worker.component.session.SessionAgent;
import com.clougence.clouddm.worker.component.session.SessionManager;
import com.clougence.utils.ThreadUtils;

/** One worker session per statement. Connection-scoped MySQL locks must survive until cleanup finishes. */
public class WorkerDdlExecSqlRunner implements DdlExecSqlRunner, AutoCloseable {

    private final SessionAgent     sessionAgent;

    private final DataSourceConfig dsConfig;

    private final Long             dsId;

    public WorkerDdlExecSqlRunner(SessionManager sessionManager, TaskDsResourceManager resourceManager, DataSourceConfig dsConfig, SessionContextDTO jobContext,
                                  Long dsId) throws Exception{
        this.dsConfig = dsConfig;
        this.dsId = dsId;

        SessionContextDTO contextDTO = new SessionContextDTO();
        contextDTO.setSessionId(UUID.randomUUID().toString().replace("-", ""));
        contextDTO.setMaxIdleTimeSec(0);
        contextDTO.setRdbCatalog(jobContext.getRdbCatalog());
        contextDTO.setRdbSchema(jobContext.getRdbSchema());
        contextDTO.setRdbAutoCommit(true);
        contextDTO.setRdbTxIsolation(jobContext.getRdbTxIsolation());
        contextDTO.setRdbReadOnly(jobContext.isRdbReadOnly());
        contextDTO.setSqlParameters(jobContext.getSqlParameters());

        this.sessionAgent = sessionManager.createSession(resourceManager, dsConfig, contextDTO);
    }

    @Override
    public void close() throws Exception {
        this.sessionAgent.close();
    }

    @Override
    public List<Map<String, Object>> query(String sql) throws Exception {
        return DdlExecResultRows.toRows(this.run(sql));
    }

    @Override
    public int execute(String sql) throws Exception {
        int affectLine = 0;
        for (Result result : this.run(sql)) {
            if (result instanceof ResultCount) {
                affectLine += Math.max(0, ((ResultCount) result).getUpdateCount());
            }
        }

        return affectLine;
    }

    private List<Result> run(String sql) throws Exception {
        SessionSpi sessionSpi = PluginManager.findSessionSpi(this.dsConfig.getDataSourceType());
        QueryRequest request = sessionSpi.createQueryRequest(this.dsConfig);
        request.setQueryBody(sql);
        request.setDsId(this.dsId);
        request.setRequester(Requester.TICKET);
        request.getResultConf().setDisplayChars(DdlExecResultRows.COMPLETE_VALUE_CHARS);

        AsyncWaitResult submitted = sessionAgent.submitQueries("ddl-exec-" + request.getQueryId(), List.of(request));
        if (!submitted.isSuccess()) {
            throw new IllegalStateException(submitted.getMessage());
        }

        List<Result> results = new ArrayList<>();
        do {
            results.addAll(sessionAgent.popList());
            if (sessionAgent.isExecuting()) {
                ThreadUtils.safeSleep(20);
            }
        } while (sessionAgent.isExecuting() || sessionAgent.hasMore());

        return results;
    }
}
