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

import com.clougence.clouddm.platform.dal.model.execution.DmExecSqlAuditStatDO;

public interface DmExecSqlAuditStatMapper {

    void insertBatch(@Param("stats") List<DmExecSqlAuditStatDO> stats);

    /** Replaces the statistics of the days in [startTime, endTime). */
    int deleteStatByTimeRange(@Param("puid") String puid, @Param("startTime") Date startTime, @Param("endTime") Date endTime);

    List<DmExecSqlAuditStatDO> listStatByTimeRange(@Param("puid") String puid, @Param("startTime") Date startTime, @Param("endTime") Date endTime);

    /** The start of the latest hour that has statistics, or null when the account has none. */
    Date queryLastStatTime(@Param("puid") String puid);
}
