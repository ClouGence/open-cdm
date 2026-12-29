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

public class V202612170001__bulk_connection_owner extends AbstractUpgradeJavaMigration {

    @Override
    public List<String> collectScript() {
        return List.of(
            "ALTER TABLE dm_sys_worker ADD COLUMN bulk_owner_instance_id VARCHAR(64) NULL",
            "ALTER TABLE dm_sys_worker ADD COLUMN bulk_connection_generation BIGINT NOT NULL DEFAULT 0",
            """
                CREATE TABLE IF NOT EXISTS dm_exec_auto_task_file
                (
                    id                 BIGINT NOT NULL AUTO_INCREMENT,
                    gmt_create         DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
                    gmt_modified       DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
                    auto_exec_task_id  BIGINT NOT NULL,
                    batch_id           VARCHAR(255) COLLATE utf8mb4_bin NOT NULL,
                    worker_seq_number  VARCHAR(255) NOT NULL,
                    storage_type       VARCHAR(32) NOT NULL,
                    file_key           VARCHAR(1024) COLLATE utf8mb4_bin NOT NULL,
                    file_name          VARCHAR(255) NOT NULL,
                    file_format        VARCHAR(16) NOT NULL,
                    file_size          BIGINT UNSIGNED NOT NULL,
                    row_count          BIGINT UNSIGNED NOT NULL,
                    file_sha256        CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
                    status             VARCHAR(16) NOT NULL,
                    expire_time_ms     BIGINT NOT NULL,
                    PRIMARY KEY (id),
                    UNIQUE KEY uk_auto_task_file_batch (auto_exec_task_id, batch_id),
                    KEY idx_auto_task_file_expire (status, expire_time_ms)
                ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4
                """);
    }
}
