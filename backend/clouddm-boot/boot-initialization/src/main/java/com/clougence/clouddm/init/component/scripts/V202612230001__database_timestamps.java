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

        // Session expiry uses Unix milliseconds for the absolute deadline.
        scripts.add("ALTER TABLE dm_auth_session ALTER COLUMN gmt_create SET DEFAULT (UNIX_TIMESTAMP(CURRENT_TIMESTAMP(3)) * 1000)");
        return scripts;
    }
}
