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

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import com.clougence.clouddm.init.component.flyway.AbstractUpgradeJavaMigration;

public class V202612230001__database_timestamps extends AbstractUpgradeJavaMigration {

    @Override
    public List<String> collectScript() {
        List<String> scripts = new ArrayList<>();
        // @formatter:off
        scripts.add("ALTER TABLE dm_ai_event MODIFY COLUMN gmt_create DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), MODIFY COLUMN gmt_modified DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)");
        scripts.add("ALTER TABLE dm_ai_history MODIFY COLUMN gmt_create DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), MODIFY COLUMN gmt_modified DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)");
        scripts.add("ALTER TABLE dm_ai_model_config MODIFY COLUMN gmt_create DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), MODIFY COLUMN gmt_modified DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)");
        scripts.add("ALTER TABLE dm_ai_provider_config MODIFY COLUMN gmt_create DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), MODIFY COLUMN gmt_modified DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)");
        scripts.add("ALTER TABLE dm_ai_session MODIFY COLUMN gmt_create DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), MODIFY COLUMN gmt_modified DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)");
        scripts.add("ALTER TABLE dm_ai_turn_event MODIFY COLUMN gmt_create DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), MODIFY COLUMN gmt_modified DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)");
        scripts.add("ALTER TABLE dm_ai_turn_run MODIFY COLUMN gmt_create DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), MODIFY COLUMN gmt_modified DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)");
        // @formatter:on

        scripts.add("ALTER TABLE dm_approval_person MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_approval_template MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_change MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_change_flow MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_change_flow_item MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_change_item MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_change_version MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_ds_meta_config MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_ds_meta_data MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_ds_tag MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_exec_async_task MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_exec_file MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_exec_sql_audit MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_exec_sql_script MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_git_ops_scm MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_sec_referer MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_sec_rules MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_sec_sensitive MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_sec_spec MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_sys_attachment MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_sys_messenger MODIFY COLUMN gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");

        scripts.add("ALTER TABLE dm_sec_range MODIFY COLUMN gmt_modified DATETIME NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");
        scripts.add("ALTER TABLE dm_sys_env_param MODIFY COLUMN gmt_modified DATETIME NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP");

        return scripts;
    }

    @Override
    protected void afterMigrate(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            // DDL commits independently. A retry may find the converted column already in place.
            try (ResultSet column = statement.executeQuery("""
                    SELECT DATA_TYPE FROM information_schema.columns
                    WHERE table_schema = DATABASE() AND table_name = 'dm_auth_session' AND column_name = 'gmt_create'
                    """)) {
                if (!column.next()) {
                    throw new SQLException("Missing dm_auth_session.gmt_create");
                }
                if ("datetime".equalsIgnoreCase(column.getString(1))) {
                    return;
                }
            }

            // Keep the original epoch milliseconds until every creation time round-trips exactly.
            safeExecute(connection, "ALTER TABLE dm_auth_session ADD COLUMN gmt_create_dt DATETIME(3) NULL AFTER gmt_create");
            statement.executeUpdate("UPDATE dm_auth_session SET gmt_create_dt = FROM_UNIXTIME(gmt_create / 1000.000)");
            try (ResultSet invalid = statement.executeQuery("""
                    SELECT 1 FROM dm_auth_session
                    WHERE NOT (UNIX_TIMESTAMP(gmt_create_dt) * 1000 <=> gmt_create)
                    LIMIT 1
                    """)) {
                if (invalid.next()) {
                    throw new SQLException("Cannot preserve dm_auth_session creation time in milliseconds");
                }
            }

            statement.execute("""
                    ALTER TABLE dm_auth_session
                        DROP COLUMN gmt_create,
                        CHANGE COLUMN gmt_create_dt gmt_create DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                    """);
        }
    }
}
