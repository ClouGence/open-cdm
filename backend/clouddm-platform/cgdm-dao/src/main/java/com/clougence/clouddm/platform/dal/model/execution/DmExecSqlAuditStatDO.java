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
package com.clougence.clouddm.platform.dal.model.execution;

import java.util.Date;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Getter;
import lombok.Setter;

/**
 * The report statistics of one primary account: the SQL usage of one account on one data source within one hour of one day.
 */
@Getter
@Setter
@TableName(value = "dm_exec_sql_audit_stat", autoResultMap = true)
public class DmExecSqlAuditStatDO {

    @TableId(type = IdType.AUTO)
    private Long   id;

    private String puid;

    /** The start of the hour, so the value tells the day and the hour of the statistics. */
    private Date   statTime;

    private String uid;

    private Long   dsId;

    private String dsDesc;

    private int    sqlCount;

    private int    changeCount;

    private long   queryRows;

    private long   affectRows;
}
