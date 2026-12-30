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

import java.util.Date;
import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.clougence.clouddm.api.console.sqlaudit.SqlStatus;
import com.clougence.clouddm.platform.dal.model.execution.DmExecSqlAuditDO;
import com.clougence.clouddm.sdk.service.secrules.Requester;

public interface DmExecSqlAuditMapper extends BaseMapper<DmExecSqlAuditDO> {

    int markRunningByQueryId(DmExecSqlAuditDO audit);

    int completeByQueryId(@Param("queryId") String queryId, @Param("sessionId") String sessionId, @Param("status") String status, @Param("affectLine") long affectLine,
                          @Param("queryCount") long queryCount, @Param("message") String message, @Param("time") Date time, @Param("wsn") String wsn);

    List<DmExecSqlAuditDO> pageByCondition(@Param("puid") String puid, @Param("uid") String uid, @Param("dsId") Long dsId, @Param("envId") Long envId,
                                           @Param("requester") Requester requester, @Param("status") SqlStatus status, @Param("dateStart") Date dateStart,
                                           @Param("dateEnd") Date dateEnd, @Param("offset") int offset, @Param("pageSize") int pageSize);

    long countByCondition(@Param("puid") String puid, @Param("uid") String uid, @Param("dsId") Long dsId, @Param("envId") Long envId, @Param("requester") Requester requester,
                          @Param("status") SqlStatus status, @Param("dateStart") Date dateStart, @Param("dateEnd") Date dateEnd);

    DmExecSqlAuditDO queryByQueryId(@Param("queryId") String queryId);

    List<DmExecSqlAuditDO> lockWaitConfirmBySessionId(@Param("sessionId") String sessionId, @Param("time") Date time, @Param("afterId") long afterId,
                                                      @Param("details") boolean details);

    List<DmExecSqlAuditDO> lockUnfinishedByWorker(@Param("wsn") String wsn);

    void finalizeByIds(@Param("ids") List<Long> ids, @Param("status") String status);

    List<DmExecSqlAuditDO> queryByCondition(String uid, Long dsId, Requester requester, SqlStatus status, Date dateStart, Date dateEnd, long startId, int pageSize);

    int deleteAuditBeforeDate(@Param("puid") String puid, @Param("date") Date date, @Param("archivedUntil") Date archivedUntil);

    List<DmExecSqlAuditDO> listForStat(@Param("puid") String puid, @Param("startTime") Date startTime, @Param("endTime") Date endTime, @Param("cursorTime") Date cursorTime,
                                       @Param("cursorId") long cursorId, @Param("limit") int limit);

    Date queryNextStatTime(@Param("puid") String puid, @Param("startTime") Date startTime, @Param("endTime") Date endTime, @Param("changedSince") Date changedSince);
}
