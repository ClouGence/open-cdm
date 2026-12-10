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

import java.util.List;

import com.clougence.clouddm.sdk.audit.SqlAuditEvent;
import com.clougence.clouddm.sdk.audit.SqlAuditExportTask;

public interface SqlAuditOutboxStore {

    /** Persists an event snapshot in the caller's audit transaction. */
    void enqueue(SqlAuditEvent event);

    /** Claims tasks eligible for delivery and atomically assigns their leases. */
    List<SqlAuditExportTask> claimPendingTasks(int limit);

    /** Marks an event as sent only when the primary account and current lease match. */
    boolean confirmDelivery(String primaryUid, String eventId, String leaseToken);

    /** Reschedules the original event only when the primary account and current lease match. */
    boolean scheduleRetry(String primaryUid, String eventId, String leaseToken);

    /** Deletes sent events older than the outbox retention period in separate batches. */
    void deleteExpiredSent();
}
