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
package com.clougence.clouddm.component.dataimport.metadata;

import java.util.*;

import com.clougence.clouddm.component.dataimport.model.ImportColumnMO;

import lombok.Getter;

@Getter
public class ImportTarget {
    private final String               table;

    private final List<ImportColumnMO> columns;

    private final Map<String, String>  mapping;

    public ImportTarget(String table, List<ImportColumnMO> columns, Map<String, String> mapping){
        this.table = table;
        this.columns = columns;
        this.mapping = mapping;
    }

    public Map<String, ImportColumnMO> bind(Collection<String> sources) {
        Map<String, ImportColumnMO> byName = new HashMap<>();
        for (ImportColumnMO column : columns) {
            byName.put(column.getName(), column);
        }

        Map<String, ImportColumnMO> targets = new LinkedHashMap<>();
        for (String source : sources) {
            String name = mapping.get(source);
            if (!name.isEmpty()) {
                targets.put(source, Objects.requireNonNull(byName.get(name)));
            }
        }
        return targets;
    }
}
