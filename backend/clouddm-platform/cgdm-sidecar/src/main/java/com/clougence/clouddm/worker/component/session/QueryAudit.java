/*
 * Copyright 2026 杭州开云集致科技有限公司
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * http://www.apache.org/licenses/LICENSE-2.0
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.clougence.clouddm.worker.component.session;

import java.util.Objects;

import com.clougence.clouddm.sdk.execute.resultset.echo.*;
import com.clougence.clouddm.sdk.execute.session.MessageLevel;
import com.clougence.clouddm.sdk.execute.session.QueryFailure;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.utils.StringUtils;

import lombok.Getter;

final class QueryAudit {

    private final String batchId;
    private final String queryId;
    @Getter
    private long         affectLine;
    @Getter
    private QueryFailure failure;
    @Getter
    private String       message;

    QueryAudit(QueryRequest query){
        this.batchId = query.getBatchId();
        this.queryId = query.getQueryId();
    }

    boolean matches(QueryRequest query) {
        return Objects.equals(this.batchId, query.getBatchId()) && Objects.equals(this.queryId, query.getQueryId());
    }

    void recordResult(Result result) {
        if (result instanceof ResultCount count) {
            this.affectLine += Math.max(0, count.getUpdateCount());
        }

        if (result instanceof ResultMessage resultMessage) {
            if (!resultMessage.isNotify()) {
                return;
            }
            if (resultMessage.getLevel() == MessageLevel.Error || !resultMessage.isSuccess()) {
                this.recordFailure(QueryFailure.FAILED, resultMessage.getMessage());
            } else if (resultMessage.getLevel() == MessageLevel.Info && this.failure == null && StringUtils.isBlank(this.message)) {
                this.message = resultMessage.getMessage();
            }
        } else if (result instanceof ResultPhase phase && phase.getPhaseType() == ResultPhaseType.Cancel) {
            this.recordFailure(QueryFailure.CANCELED, phase.getMessage());
        } else if (!result.isSuccess()) {
            this.recordFailure(QueryFailure.FAILED, result.getMessage());
        }
    }

    void recordFailure(QueryFailure failure, String message) {
        if (this.failure == null || StringUtils.isBlank(this.message)) {
            this.message = message;
        }
        if (this.failure == null || this.failure == QueryFailure.FAILED) {
            this.failure = failure;
        }
    }
}
