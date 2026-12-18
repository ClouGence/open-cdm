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
package com.clougence.clouddm.api.console.autoexec;

import java.util.List;
import java.util.Map;

public record ExportSettings(int retentionDays, int concurrency, int downloadConcurrency, long capacityBytes) {

    public static final String RETENTION_DAYS = "exportRetentionDays";
    public static final String DEFAULT_RETENTION_DAYS = "7";
    public static final String CONCURRENCY = "exportConcurrency";
    public static final String DEFAULT_CONCURRENCY = "2";
    public static final String DOWNLOAD_CONCURRENCY = "exportDownloadConcurrency";
    public static final String DEFAULT_DOWNLOAD_CONCURRENCY = "4";
    public static final String STORAGE_CAPACITY_MB = "exportStorageCapacityMegaByte";
    public static final String DEFAULT_STORAGE_CAPACITY_MB = "10240";
    public static final List<String> KEYS = List.of(RETENTION_DAYS, CONCURRENCY, DOWNLOAD_CONCURRENCY, STORAGE_CAPACITY_MB);

    public static ExportSettings from(Map<String, String> values) {
        return new ExportSettings(positive(values.getOrDefault(RETENTION_DAYS, DEFAULT_RETENTION_DAYS), 365),
            positive(values.getOrDefault(CONCURRENCY, DEFAULT_CONCURRENCY), 128),
            positive(values.getOrDefault(DOWNLOAD_CONCURRENCY, DEFAULT_DOWNLOAD_CONCURRENCY), 128),
            positive(values.getOrDefault(STORAGE_CAPACITY_MB, DEFAULT_STORAGE_CAPACITY_MB), 1048576) * 1024L * 1024L);
    }

    private static int positive(String value, int max) {
        int number = Integer.parseInt(value);
        if (number < 1 || number > max) {
            throw new IllegalArgumentException("Export setting outside allowed range");
        }
        return number;
    }
}
