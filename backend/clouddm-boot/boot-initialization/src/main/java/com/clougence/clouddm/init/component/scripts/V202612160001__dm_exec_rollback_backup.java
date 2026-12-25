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

public class V202612160001__dm_exec_rollback_backup extends AbstractUpgradeJavaMigration {

    @Override
    public List<String> collectScript() {
        List<String> scripts = new ArrayList<>();
        scripts.add("CREATE TABLE IF NOT EXISTS `dm_exec_rollback_backup` (" + //
                    "`id` BIGINT NOT NULL AUTO_INCREMENT," + //
                    "`gmt_create` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP," + //
                    "`gmt_modified` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," + //
                    "`ticket_id` BIGINT NOT NULL," + //
                    "`job_id` BIGINT NOT NULL," + //
                    "`status` VARCHAR(32) NOT NULL," + //
                    "`checkpoint` LONGTEXT NULL," + //
                    "`backup_rows` BIGINT NOT NULL DEFAULT 0," + //
                    "`statement_count` INT NOT NULL DEFAULT 0," + //
                    "`rollback_ticket_id` BIGINT NULL," + //
                    "`expire_time` DATETIME NULL," + //
                    "`attachment_id` BIGINT NULL," + //
                    "PRIMARY KEY (`id`)," + //
                    "UNIQUE KEY `uk_rollback_job_id` (`job_id`)," + //
                    "UNIQUE KEY `uk_rollback_attachment` (`attachment_id`)," + //
                    "KEY `idx_rollback_ticket_id` (`ticket_id`)," + //
                    "KEY `idx_rollback_expire` (`status`, `expire_time`)" + //
                    ") ENGINE = InnoDB DEFAULT CHARSET = utf8mb4");

        scripts.add("ALTER TABLE `dm_approval` DROP COLUMN `roll_back_sql`");
        scripts.add("ALTER TABLE dm_exec_auto_task ADD COLUMN source_line INT NULL");
        scripts.add("ALTER TABLE dm_approval_process_activity MODIFY COLUMN context LONGTEXT NULL");
        return scripts;
    }
}
