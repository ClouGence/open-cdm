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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.clougence.clouddm.platform.dal.access.ExecutionDal;
import com.clougence.clouddm.platform.dal.mapper.execution.DmExecSqlAuditOutboxMapper;
import com.clougence.clouddm.platform.dal.model.execution.DmExecSqlAuditOutboxDO;
import com.clougence.clouddm.sdk.audit.SqlAuditEvent;
import com.clougence.clouddm.sdk.audit.SqlAuditExportTask;
import com.clougence.clouddm.sdk.audit.SqlAuditFinalEvent;
import com.clougence.clouddm.sdk.audit.SqlAuditPrepareEvent;
import com.clougence.utils.JsonUtils;

@Service
public class SqlAuditOutboxStoreImpl implements SqlAuditOutboxStore {

    private static final long  LEASE_MS = Duration.ofMinutes(5).toMillis();

    private final ExecutionDal executionDal;

    public SqlAuditOutboxStoreImpl(ExecutionDal executionDal){
        this.executionDal = executionDal;
    }

    @Override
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
        record.setPayload(JsonUtils.toJson(event));
        this.executionDal.sqlAuditOutboxMapper().insertIfAbsent(record);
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
}
