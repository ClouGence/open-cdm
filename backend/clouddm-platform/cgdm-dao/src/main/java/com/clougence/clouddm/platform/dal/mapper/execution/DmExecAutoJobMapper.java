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

import org.apache.ibatis.annotations.Param;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.clougence.clouddm.platform.dal.model.execution.AutoExecJobStatus;
import com.clougence.clouddm.platform.dal.model.execution.DmExecAutoJobDO;

public interface DmExecAutoJobMapper extends BaseMapper<DmExecAutoJobDO> {

    List<Long> listIdsByTicketBizIds(@Param("bizIds") List<String> bizIds, @Param("dsIds") List<Long> dsIds);

    List<DmExecAutoJobDO> queryJobInfoByIds(@Param("ids") Collection<Long> ids);

    DmExecAutoJobDO queryById(long jobId);

    DmExecAutoJobDO queryByDependOnBizId(@Param("bizId") String bizId);

    DmExecAutoJobDO queryByBizId(@Param("bizId") String bizId);

    DmExecAutoJobDO queryByBizIdForUpdate(@Param("bizId") String bizId);

    DmExecAutoJobDO queryByIdForUpdate(@Param("id") Long id);

    List<DmExecAutoJobDO> listCaptureCandidates(@Param("worker") String worker, @Param("staleBefore") Date staleBefore, @Param("jobIds") List<Long> jobIds);

    int startJob(@Param("jobId") Long jobId, @Param("wsn") String wsn);

    int startPreparedJob(@Param("jobId") Long jobId, @Param("uid") String uid);

    int claimJobForPackaging(@Param("jobId") Long jobId);

    int heartbeatPackaging(@Param("jobId") Long jobId);

    List<Long> listUnFinishJobIdList(@Param("time") Date date);

    int updateJobStatus(@Param("jobId") Long jobId, @Param("status") AutoExecJobStatus status);

    int markJobFailedIfActive(@Param("jobId") Long jobId);

    int finishJobIfActive(@Param("jobId") Long jobId);

    /**
     * Changes a non-terminal job to {@link AutoExecJobStatus#PAUSE} atomically.
     *
     * @return {@code 1} when this call changes the state; {@code 0} when the job is missing, already paused, or in
     *         a terminal state
     */
    int pauseJobIfActive(@Param("jobId") Long jobId);

    void finishJob(@Param("jobId") Long jobId);

    int retryJob(@Param("jobId") Long jobId);

    void updateReportTime(@Param("jobIdList") List<Long> jobIdList);

    List<DmExecAutoJobDO> queryByStatusesAndLastReportTimeBefore(List<AutoExecJobStatus> statuses, Date before);

    int updateStatusByIdAndLastReportTimeBefore(long jobId, AutoExecJobStatus toStatus, List<AutoExecJobStatus> statuses, Date before);

    void updateQueryIdByJobId(@Param("jobId") Long jobId, @Param("queryId") String queryId);

    List<DmExecAutoJobDO> queryErrorJob(@Param("wsn") String wsn);
}
