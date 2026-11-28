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

/**
 * A terminal update for one execution attempt of a prepared query.
 * Execution timestamps and duration are optional. The finalization time records when the audit reached its terminal state.
 */
public record SqlAuditFinalEvent(String eventId, String queryId, String primaryUid, int executionAttempt, SqlAuditFinalStatus status, long affectedRows, Instant operateTime,
                                 Instant endTime, Instant finalizedAt, Long executionDurationMs) implements SqlAuditEvent {

    @Override
    public SqlAuditEventType eventType() {
        return SqlAuditEventType.FINAL;
    }
}
