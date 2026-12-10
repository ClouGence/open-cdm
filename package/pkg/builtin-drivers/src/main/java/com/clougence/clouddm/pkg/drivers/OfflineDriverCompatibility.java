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

import com.clougence.drivers.def.ResDef;

import lombok.Getter;

@Getter
final class OfflineDriverCompatibility {

    private final String versionKey;
    private final String legacyCoordinate;
    private final String currentCoordinate;

    OfflineDriverCompatibility(String versionKey, String legacyCoordinate, String currentCoordinate){
        this.versionKey = versionKey;
        this.legacyCoordinate = legacyCoordinate;
        this.currentCoordinate = currentCoordinate;
    }

    long legacyFilesIndexId() {
        return filesIndexId(this.legacyCoordinate);
    }

    long currentFilesIndexId() {
        return filesIndexId(this.currentCoordinate);
    }

    private static long filesIndexId(String coordinate) {
        ResDef resource = new ResDef();
        resource.setResourceType("maven");
        resource.setCoordinate(coordinate);
        return resource.getFilesIndexId();
    }
}
