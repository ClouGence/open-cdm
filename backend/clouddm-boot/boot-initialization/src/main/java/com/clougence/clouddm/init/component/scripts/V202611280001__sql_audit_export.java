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

public class V202611280001__sql_audit_export extends AbstractUpgradeJavaMigration {

    @Override
    public List<String> collectScript() {
        return List.of("""
                CREATE TABLE IF NOT EXISTS dm_exec_sql_audit_outbox
                (
                    id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
                    event_id             VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
                    primary_uid          VARCHAR(127) COLLATE utf8mb4_bin NOT NULL,
                    query_id             VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
                    execution_attempt    INT UNSIGNED NOT NULL,
                    event_type           VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                    payload              JSON NOT NULL,
                    status               VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
                    lease_token          CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
                    lease_expire_time_ms BIGINT,
                    next_retry_time_ms   BIGINT NOT NULL DEFAULT 0,
                    delivery_attempts    INT UNSIGNED NOT NULL DEFAULT 0,
                    sent_time_ms         BIGINT,
                    gmt_create           DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
                    gmt_modified         DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
                    PRIMARY KEY (id),
                    UNIQUE KEY uk_exec_sql_audit_outbox_event (event_id),
                    UNIQUE KEY uk_exec_sql_audit_outbox_query (primary_uid, query_id, event_type, execution_attempt),
                    KEY idx_exec_sql_audit_outbox_retry (status, next_retry_time_ms),
                    KEY idx_exec_sql_audit_outbox_lease (status, lease_expire_time_ms),
                    KEY idx_exec_sql_audit_outbox_sent (status, sent_time_ms)
                ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4
                """, """
                ALTER TABLE dm_exec_sql_audit
                    ADD COLUMN execution_attempt INT UNSIGNED NOT NULL DEFAULT 1 AFTER query_id,
                    ADD COLUMN query_count BIGINT NULL AFTER affect_line,
                    ADD INDEX idx_exec_sql_audit_worker_status (work_seq_number, status)
                """, """
                ALTER TABLE dm_auth_user
                    ADD COLUMN audit_export_valid TINYINT(1) NULL DEFAULT NULL
                """);
    }
}
