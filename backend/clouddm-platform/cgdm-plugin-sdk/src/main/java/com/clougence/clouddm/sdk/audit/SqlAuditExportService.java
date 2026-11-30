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

import java.util.List;
import java.util.Optional;

import com.clougence.clouddm.sdk.service.Service;

public interface SqlAuditExportService extends Service {

    /**
     * Returns active settings for the given primary account, or an empty result when delivery is disabled or unavailable.
     * Resolve the settings at delivery time so pending tasks use the current destination.
     */
    Optional<SqlAuditExportConfig> findEnabledConfig(String primaryUid);

    /** Claims up to the positive limit. A FINAL waits for any corresponding PREPARE to be sent. */
    List<SqlAuditExportTask> claimPendingTasks(int limit);

    /** Confirms broker acknowledgement using the current lease. Returns true only when the task is marked sent. */
    boolean confirmDelivery(String primaryUid, String eventId, String leaseToken);

    /** Releases the current lease and schedules a retry of the same event with backoff. */
    boolean scheduleRetry(String primaryUid, String eventId, String leaseToken);
}
