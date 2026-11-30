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

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.clougence.clouddm.console.web.util.SqlAuditText;
import com.clougence.clouddm.platform.dal.access.ExecutionDal;
import com.clougence.clouddm.platform.dal.mapper.execution.DmExecSqlAuditOutboxMapper;
import com.clougence.clouddm.platform.dal.model.execution.DmExecSqlAuditOutboxDO;
import com.clougence.clouddm.sdk.audit.SqlAuditEvent;
import com.clougence.clouddm.sdk.audit.SqlAuditExportTask;
import com.clougence.clouddm.sdk.audit.SqlAuditFinalEvent;
import com.clougence.clouddm.sdk.audit.SqlAuditPrepareEvent;
import com.clougence.utils.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

@Service
public class SqlAuditOutboxStoreImpl implements SqlAuditOutboxStore {

    private static final long  LEASE_MS                  = Duration.ofMinutes(5).toMillis();
    private static final long  INITIAL_RETRY_DELAY_MS    = Duration.ofSeconds(10).toMillis();
    private static final long  MAX_RETRY_DELAY_MS        = Duration.ofMinutes(5).toMillis();
    private static final long  SENT_RETENTION_MS         = Duration.ofDays(7).toMillis();
    private static final int   SENT_CLEANUP_BATCH_SIZE   = 200;
    // Keep 16 KiB of the default 1 MiB Kafka request limit for keys, headers and framing.
    private static final int   PREPARE_PAYLOAD_MAX_BYTES = (1024 - 16) * 1024;

    private final ExecutionDal executionDal;

    public SqlAuditOutboxStoreImpl(ExecutionDal executionDal){
        this.executionDal = executionDal;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(SqlAuditEvent event) {
        int executionAttempt = 1;
        if (event instanceof SqlAuditFinalEvent finalEvent) {
            executionAttempt = finalEvent.executionAttempt();
        }

        DmExecSqlAuditOutboxDO record = new DmExecSqlAuditOutboxDO();
        record.setEventId(event.eventId());
        record.setPrimaryUid(event.primaryUid());
        record.setQueryId(event.queryId());
        record.setExecutionAttempt(executionAttempt);
        record.setEventType(event.eventType());
        if (event instanceof SqlAuditPrepareEvent prepareEvent) {
            record.setPayload(serializePreparePayload(prepareEvent));
        } else {
            record.setPayload(JsonUtils.toJson(event));
        }
        this.executionDal.sqlAuditOutboxMapper().insertIfAbsent(record);
    }

    private static String serializePreparePayload(SqlAuditPrepareEvent event) {
        ObjectNode payload = JsonUtils.defaultObjectMapper().valueToTree(event);
        ArrayNode objects = (ArrayNode) payload.get("objects");
        ArrayNode includedObjects = payload.putArray("objects");
        if (event.sqlSummary() != null) {
            payload.put("sqlSummary", "");
        }

        int remaining = PREPARE_PAYLOAD_MAX_BYTES - jsonSize(payload);
        for (JsonNode object : objects) {
            int size = jsonSize(object);
            if (!includedObjects.isEmpty()) {
                size++;
            }

            if (size > remaining) {
                payload.put("objectsTruncated", true);
                break;
            }
            includedObjects.add(object);
            remaining -= size;
        }

        if (event.sqlSummary() != null) {
            payload.put("sqlSummary", SqlAuditText.truncateJsonString(event.sqlSummary(), remaining));
        }

        return JsonUtils.toJson(payload);
    }

    private static int jsonSize(JsonNode node) {
        return JsonUtils.toJson(node).getBytes(StandardCharsets.UTF_8).length;
    }

    @Override
    @Transactional(rollbackFor = Throwable.class, isolation = Isolation.READ_COMMITTED)
    public List<SqlAuditExportTask> claimPendingTasks(int limit) {
        DmExecSqlAuditOutboxMapper mapper = this.executionDal.sqlAuditOutboxMapper();
        List<DmExecSqlAuditOutboxDO> records = mapper.lockClaimable(limit);
        if (records.isEmpty()) {
            return List.of();
        }

        String leaseToken = UUID.randomUUID().toString();
        List<Long> ids = new ArrayList<>(records.size());
        List<SqlAuditExportTask> tasks = new ArrayList<>(records.size());
        for (DmExecSqlAuditOutboxDO record : records) {
            SqlAuditEvent event = switch (record.getEventType()) {
                case PREPARE -> JsonUtils.toObj(record.getPayload(), SqlAuditPrepareEvent.class);
                case FINAL -> JsonUtils.toObj(record.getPayload(), SqlAuditFinalEvent.class);
            };
            ids.add(record.getId());
            tasks.add(new SqlAuditExportTask(event, leaseToken));
        }

        mapper.markSending(ids, leaseToken, LEASE_MS);
        return tasks;
    }

    @Override
    public boolean confirmDelivery(String primaryUid, String eventId, String leaseToken) {
        return this.executionDal.sqlAuditOutboxMapper().confirmDelivery(primaryUid, eventId, leaseToken) == 1;
    }

    @Override
    public boolean scheduleRetry(String primaryUid, String eventId, String leaseToken) {
        return this.executionDal.sqlAuditOutboxMapper().scheduleRetry(primaryUid, eventId, leaseToken, INITIAL_RETRY_DELAY_MS, MAX_RETRY_DELAY_MS) == 1;
    }

    @Override
    public void deleteExpiredSent() {
        DmExecSqlAuditOutboxMapper mapper = this.executionDal.sqlAuditOutboxMapper();
        while (!Thread.currentThread().isInterrupted() && mapper.deleteExpiredSent(SENT_RETENTION_MS, SENT_CLEANUP_BATCH_SIZE) == SENT_CLEANUP_BATCH_SIZE) {
            // Commit each batch before deleting the next one.
        }
    }
}
