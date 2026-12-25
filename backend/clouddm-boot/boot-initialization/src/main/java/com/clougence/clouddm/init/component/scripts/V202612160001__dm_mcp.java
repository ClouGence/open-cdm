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

public class V202612160001__dm_mcp extends AbstractUpgradeJavaMigration {

    @Override
    public List<String> collectScript() {
        return List.of("""
                CREATE TABLE IF NOT EXISTS dm_mcp_credential
                (
                    id               BIGINT NOT NULL AUTO_INCREMENT,
                    user_uid         VARCHAR(127) COLLATE utf8mb4_bin NOT NULL,
                    token_hash       CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                    token_ciphertext VARCHAR(512) NOT NULL,
                    gmt_create       DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
                    gmt_modified     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
                    PRIMARY KEY (id),
                    UNIQUE KEY uk_mcp_credential_user_uid (user_uid),
                    UNIQUE KEY uk_mcp_credential_token_hash (token_hash)
                ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4
                """);
    }
}
