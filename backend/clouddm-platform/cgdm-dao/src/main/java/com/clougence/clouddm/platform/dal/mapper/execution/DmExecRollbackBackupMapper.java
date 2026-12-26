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

import java.util.Collection;
import java.util.Date;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.clougence.clouddm.platform.dal.model.execution.DmExecRollbackBackupDO;

@Mapper
public interface DmExecRollbackBackupMapper extends BaseMapper<DmExecRollbackBackupDO> {

    IPage<DmExecRollbackBackupDO> listBackups(Page<?> page, @Param("ticketIds") Collection<Long> ticketIds, @Param("jobIds") Collection<Long> jobIds);

    List<Long> listPendingCaptureJobIds(@Param("now") Date now, @Param("afterJobId") long afterJobId, @Param("limit") int limit);

    DmExecRollbackBackupDO queryById(@Param("id") Long id);

    DmExecRollbackBackupDO queryByJobId(@Param("jobId") Long jobId);

    DmExecRollbackBackupDO queryByJobIdForUpdate(@Param("jobId") Long jobId);

    DmExecRollbackBackupDO queryLatestByTicketId(@Param("ticketId") Long ticketId);

    int updateCheckpoint(@Param("jobId") Long jobId, @Param("checkpoint") String checkpoint);

    int markCaptureFailed(@Param("jobId") Long jobId);

    int reopenForCapture(@Param("id") Long id);

    int publish(@Param("item") DmExecRollbackBackupDO item);

    int deletePending(@Param("jobId") Long jobId);

    int deleteExpiredPending(@Param("now") Date now, @Param("limit") int limit);

    int updateRollbackTicket(@Param("id") Long id, //
                             @Param("rollbackTicketId") Long rollbackTicketId, //
                             @Param("now") Date now);

    List<DmExecRollbackBackupDO> listExpiredBackups(@Param("now") Date now, //
                                                    @Param("limit") int limit);

    int markDeleted(@Param("item") DmExecRollbackBackupDO item, @Param("now") Date now);

    int markExpired(@Param("item") DmExecRollbackBackupDO item, @Param("now") Date now);
}
