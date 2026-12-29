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
package com.clougence.clouddm.worker.component.autoexec.storage;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.console.autoexec.ExportSettings;
import com.clougence.clouddm.api.console.configs.ConfigRService;
import com.clougence.clouddm.sdk.service.config.ConfigData;

@Configuration(proxyBeanMethods = false)
public class ExportStorageConfig {

    @Bean
    public LocalExportStorage exportStorage(ConfigRService configService) {
        return new LocalExportStorage(Path.of(GlobalConfUtils.getAppDataHome(), "ticket-export"), () -> {
            Map<String, String> values = new HashMap<>();
            for (ConfigData setting : configService.fetchSettings(ExportSettings.KEYS)) {
                values.put(setting.getConfigName(), setting.getConfigValue());
            }
            return ExportSettings.from(values);
        });
    }
}
