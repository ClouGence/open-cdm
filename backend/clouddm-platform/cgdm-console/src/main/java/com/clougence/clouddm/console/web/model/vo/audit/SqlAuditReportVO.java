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
package com.clougence.clouddm.console.web.model.vo.audit;

import java.util.List;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class SqlAuditReportVO {

    /** Accounts that used the system, in the SQL audit or in the operation audit. */
    private long                        userCount;

    /** Accounts of userCount that executed SQL. */
    private long                        sqlUserCount;

    private long                        sqlCount;

    private long                        changeCount;

    private long                        affectRows;

    private long                        queryRows;

    /** Daily for multiple days, hourly for one day. Both can have 24 points. */
    private boolean                     daily;

    private List<SqlAuditReportTrendVO> trends;

    private List<SqlAuditReportDsVO>    topDataSources;
}
