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
package com.clougence.clouddm.worker.component.session;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import org.junit.Assert;
import org.junit.Test;

import com.clougence.clouddm.api.sidecar.session.execute.ResultPhaseOfBatch;
import com.clougence.clouddm.sdk.execute.meta.DsMetaService;
import com.clougence.clouddm.sdk.execute.resource.DsResourceManager;
import com.clougence.clouddm.sdk.execute.resultset.echo.Result;
import com.clougence.clouddm.sdk.execute.session.QueryFailure;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.ResultBuilder;
import com.clougence.clouddm.sdk.execute.session.Session;
import com.clougence.clouddm.worker.component.notify.SidecarSqlNotifyService;

public class SessionAgentRollbackTest {

    @Test
    public void sessionExpiresAtIdleDeadline() throws Exception {
        try (SessionAgent agent = new SessionAgent(stub(Session.class), new SessionSupport(), stub(DsResourceManager.class), 0)) {
            Assert.assertTrue(agent.tryIdle());
        }
    }

    @Test
    public void reportsEachReplayDmlAndPropagatesSessionFailure() throws Exception {
        List<String> audit = new ArrayList<>();
        SessionSupport support = new SessionSupport();
        Class<SidecarSqlNotifyService> type = SidecarSqlNotifyService.class;
        support.setNotifyService(type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (proxy, method, args) -> {
            if ("beginForQuery".equals(method.getName())) {
                audit.add("begin " + ((QueryRequest) args[0]).getQueryId());
            } else if ("finishForQuery".equals(method.getName())) {
                audit.add(((QueryRequest) args[0]).getQueryId() + " " + args[2] + " " + args[3]);
            }
            return null;
        })));

        Session delegate = stub(Session.class);
        Session session = (Session) Proxy.newProxyInstance(Session.class.getClassLoader(), new Class<?>[] { Session.class }, (proxy, method, args) -> {
            if ("executeQuery".equals(method.getName())) {
                QueryRequest query = (QueryRequest) args[0];
                if ("second".equals(query.getQueryId())) {
                    throw new IllegalStateException("SQL failed");
                }

                ResultBuilder.ResultCountBuild count = ((ResultBuilder) args[1]).newResultCount(query);
                count.receiveUpdateCount(1);
                count.finishRecord(true);
                return null;
            }
            return method.invoke(delegate, args);
        });

        try (SessionAgent agent = new SessionAgent(session, support, stub(DsResourceManager.class), 0)) {
            QueryFailure failure = null;
            for (String id : List.of("first", "second")) {
                QueryRequest query = new QueryRequest();
                query.setQueryId(id);
                query.setQueryBody("DELETE FROM test_table WHERE id = 1");
                Assert.assertTrue(agent.submitQueries(id, List.of(query)).isSuccess());
                for (Result result : agent.popList()) {
                    if (result instanceof ResultPhaseOfBatch phase && phase.getFailure() != null) {
                        failure = phase.getFailure();
                    }
                }
            }

            Assert.assertEquals(QueryFailure.FAILED, failure);
            Assert.assertEquals(List.of("begin first", "first WAIT_CONFIRM 1", "begin second", "second FAILURE 0"), audit);
        }
    }

    private <T> T stub(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (proxy, method, args) -> {
            if (method.getReturnType() == boolean.class) {
                return false;
            }

            if (method.getReturnType() == Executor.class) {
                return (Executor) Runnable::run;
            }

            if (method.getReturnType() == DsMetaService.class) {
                return stub(DsMetaService.class);
            }
            return null;
        }));
    }
}
