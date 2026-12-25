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
package com.clougence.clouddm.init.component.scripts;

import java.util.List;

import com.clougence.clouddm.init.component.flyway.AbstractUpgradeJavaMigration;

/**
 * SQL audit details are deleted after the retention days, so the daily report statistics are kept in their own table.
 * One row is the SQL usage of one account on one data source within one hour; audit details are deleted only up to
 * the last day that has statistics.
 */
public class V202612170001__sql_audit_report_stat extends AbstractUpgradeJavaMigration {

    @Override
    // One index per statement: a statement is skipped as a whole when one of its indexes already exists.
    public List<String> collectScript() {
        return List.of("""
                CREATE TABLE dm_exec_sql_audit_stat (
                    id           BIGINT        NOT NULL AUTO_INCREMENT,
                    gmt_create   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    gmt_modified DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    puid         VARCHAR(36)   NOT NULL,
                    stat_time    DATETIME      NOT NULL,
                    uid          VARCHAR(36)   NOT NULL,
                    ds_id        BIGINT        NOT NULL,
                    ds_desc      VARCHAR(1024) NULL,
                    sql_count    INT           NOT NULL,
                    change_count INT           NOT NULL,
                    query_rows   BIGINT        NOT NULL,
                    affect_rows  BIGINT        NOT NULL,
                    PRIMARY KEY (id),
                    UNIQUE KEY uk_exec_sql_audit_stat (puid, stat_time, uid, ds_id)
                )
                """, """
                ALTER TABLE dm_exec_sql_audit
                    ADD INDEX idx_exec_sql_audit_gmt_create (gmt_create)
                """, """
                ALTER TABLE dm_exec_sql_audit
                    ADD INDEX idx_exec_sql_audit_gmt_modified (gmt_modified)
                """, """
                ALTER TABLE dm_mon_op_audit
                    ADD INDEX idx_mon_op_audit_owner_date (owner_uid, operate_date, uid, audit_type)
                """);
    }
}
