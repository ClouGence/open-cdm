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
package com.clougence.clouddm.platform.dal.mapper.execution;

import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.clougence.clouddm.platform.dal.model.execution.DmExecSqlAuditOutboxDO;

public interface DmExecSqlAuditOutboxMapper {

    void insertIfAbsent(DmExecSqlAuditOutboxDO record);

    List<DmExecSqlAuditOutboxDO> lockClaimable(@Param("limit") int limit);

    void markSending(@Param("ids") List<Long> ids, @Param("leaseToken") String leaseToken, @Param("leaseMs") long leaseMs);

    int confirmDelivery(@Param("primaryUid") String primaryUid, @Param("eventId") String eventId, @Param("leaseToken") String leaseToken);

    int scheduleRetry(@Param("primaryUid") String primaryUid, @Param("eventId") String eventId, @Param("leaseToken") String leaseToken,
                      @Param("initialDelayMs") long initialDelayMs, @Param("maxDelayMs") long maxDelayMs);

    int deleteExpiredSent(@Param("retentionMs") long retentionMs, @Param("limit") int limit);
}
