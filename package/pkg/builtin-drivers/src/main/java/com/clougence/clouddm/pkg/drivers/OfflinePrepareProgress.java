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
package com.clougence.clouddm.pkg.drivers;

import com.clougence.drivers.DriverPrepareProgress;
import com.clougence.drivers.DriverVersion;
import com.clougence.drivers.def.ResDef;

import lombok.extern.slf4j.Slf4j;

/**
 * Per-version progress logging for the offline driver bundler. Progress lines always carry the
 * family/version key because parallel preparation interleaves output from multiple versions.
 */
@Slf4j
public class OfflinePrepareProgress implements DriverPrepareProgress {

    private final String versionKey;

    public OfflinePrepareProgress(String versionKey){
        this.versionKey = versionKey;
    }

    @Override
    public void onStart(DriverVersion driverVersion, ResDef resDef, int index, int totalCount) {
        log.info("resolving {} resource {}/{}, coordinate={}", versionKey, index, totalCount, resDef == null ? null : resDef.getCoordinate());
    }

    @Override
    public void onError(DriverVersion driverVersion, ResDef resource, Exception exception) {
        log.error("resolve {} failed, coordinate={}, error={}", versionKey, resource == null ? null : resource.getCoordinate(), exception.getMessage());
    }
}
