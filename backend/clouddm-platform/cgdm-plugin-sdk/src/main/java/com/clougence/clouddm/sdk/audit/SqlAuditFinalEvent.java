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
package com.clougence.clouddm.sdk.audit;

import java.time.Instant;

import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.sdk.service.secrules.Requester;

/**
 * A terminal update for one execution attempt of a prepared query.
 * Execution timestamps and duration are optional. The finalization time records when the audit reached its terminal state.
 * The execution text in {@code execSql} comes from the stored SQL audit record.
 */
public record SqlAuditFinalEvent(String eventId, String queryId, String primaryUid, String uid, String userName, Long dataSourceId, DataSourceType dataSourceType, String dsDesc,
                                 Requester requester, String execSql, int executionAttempt, SqlAuditFinalStatus status, long affectedRows, long queryCount, Instant operateTime,
                                 Instant endTime, Instant finalizedAt, Long executionDurationMs) implements SqlAuditEvent {

    public SqlAuditFinalEvent(String eventId, String queryId, String primaryUid, int executionAttempt, SqlAuditFinalStatus status, long affectedRows, Instant operateTime,
                              Instant endTime, Instant finalizedAt, Long executionDurationMs){
        this(eventId,
            queryId,
            primaryUid,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            executionAttempt,
            status,
            affectedRows,
            0,
            operateTime,
            endTime,
            finalizedAt,
            executionDurationMs);
    }

    @Override
    public SqlAuditEventType eventType() {
        return SqlAuditEventType.FINAL;
    }
}
