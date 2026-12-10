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

import java.util.Date;
import java.util.List;

import com.clougence.clouddm.api.console.sqlaudit.SqlStatus;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.sdk.service.secrules.Requester;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class SqlAuditVO {

    private Long                    id;

    private String                  uid;
    private String                  userName;
    private Date                    operateTime;
    private Long                    cost;
    private String                  clientIp;
    private String                  logIp;
    private String                  execSql;
    private Requester               requester;
    private List<SqlAuditRequestVO> requests;
    private long                    affectLine;
    private long                    queryCount;
    private SqlStatus               status;

    private boolean                 rewrite;
    private String                  originalSql;

    private Long                    dsId;
    private Long                    envId;
    private String                  dsDesc;
    private String                  dsResourceId;
    private String                  dsRemark;
    private DataSourceType          dataSourceType;
    private String                  message;

}
