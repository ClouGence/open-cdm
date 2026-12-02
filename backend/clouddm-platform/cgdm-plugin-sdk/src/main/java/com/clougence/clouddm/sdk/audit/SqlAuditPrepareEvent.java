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
import java.util.List;

import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.sdk.service.secrules.Requester;

public record SqlAuditPrepareEvent(String eventId, String queryId, String primaryUid, String uid, String userName, long dataSourceId, DataSourceType dataSourceType, String dsDesc,
                                   Requester requester, Instant preparedAt, String sqlSummary, List<SqlAuditObject> objects, boolean objectsTruncated) implements SqlAuditEvent {
    public SqlAuditPrepareEvent{
        objects = List.copyOf(objects);
    }

    public SqlAuditPrepareEvent(String eventId, String queryId, String primaryUid, String uid, long dataSourceId, DataSourceType dataSourceType, Requester requester,
                                Instant preparedAt, String sqlSummary, List<SqlAuditObject> objects, boolean objectsTruncated){
        this(eventId, queryId, primaryUid, uid, null, dataSourceId, dataSourceType, null, requester, preparedAt, sqlSummary, objects, objectsTruncated);
    }

    public SqlAuditPrepareEvent(String eventId, String queryId, String primaryUid, String uid, long dataSourceId, DataSourceType dataSourceType, Requester requester,
                                Instant preparedAt, String sqlSummary, List<SqlAuditObject> objects){
        this(eventId, queryId, primaryUid, uid, dataSourceId, dataSourceType, requester, preparedAt, sqlSummary, objects, false);
    }

    @Override
    public SqlAuditEventType eventType() {
        return SqlAuditEventType.PREPARE;
    }
}
