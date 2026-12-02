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

/**
 * An event snapshot stored in the Outbox. The Kafka exporter adds {@code eventType} alongside the event fields at the top level.
 * Older payloads can omit the added context and SQL text. A missing or null query count is read as zero.
 */
public sealed interface SqlAuditEvent permits SqlAuditPrepareEvent, SqlAuditFinalEvent {

    String eventId();

    String queryId();

    String primaryUid();

    SqlAuditEventType eventType();
}
