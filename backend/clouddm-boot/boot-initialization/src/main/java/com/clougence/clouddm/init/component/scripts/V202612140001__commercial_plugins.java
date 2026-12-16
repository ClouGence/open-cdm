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

public class V202612140001__commercial_plugins extends AbstractUpgradeJavaMigration {

    @Override
    public List<String> collectScript() {
        List<String> scripts = new ArrayList<>();
        scripts.add("RENAME TABLE dm_sys_console_plugin TO dm_sys_plugin");
        scripts.add("RENAME TABLE dm_sys_console_plugin_version TO dm_sys_plugin_version");
        scripts.add("RENAME TABLE dm_sys_console_plugin_state TO dm_sys_plugin_state");
        scripts.add("ALTER TABLE dm_sys_plugin ADD COLUMN plugin_type VARCHAR(32) NOT NULL DEFAULT 'CONSOLE'");
        scripts.add("ALTER TABLE dm_sys_plugin_state CHANGE COLUMN console_instance_id instance_id VARCHAR(128) COLLATE utf8mb4_bin NOT NULL");
        scripts.add("ALTER TABLE dm_sys_plugin_state ADD COLUMN instance_type VARCHAR(16) NOT NULL DEFAULT 'CONSOLE'");
        scripts.add("ALTER TABLE dm_sys_plugin_state MODIFY COLUMN version_id BIGINT NULL");
        scripts.add("ALTER TABLE dm_sys_plugin_state MODIFY COLUMN plugin_version VARCHAR(64) COLLATE utf8mb4_bin NULL");
        scripts.add("ALTER TABLE dm_sys_plugin_state ADD COLUMN plugin_status VARCHAR(32) NULL");
        scripts.add("ALTER TABLE dm_sys_plugin_state ADD COLUMN error_message VARCHAR(1024) NULL");
        scripts.add("ALTER TABLE dm_sys_plugin_state DROP INDEX uk_console_plugin_state");
        scripts.add("ALTER TABLE dm_sys_plugin_state ADD UNIQUE KEY uk_plugin_state (instance_type, instance_id, plugin_key)");
        return scripts;
    }
}
