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
package com.clougence.clouddm.ds.snowflake.language;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.clougence.clouddm.sdk.language.completion.CompletionRequest;
import com.clougence.clouddm.sdk.service.execute.MetaCol;
import com.clougence.clouddm.sdk.service.execute.MetaObj;
import com.clougence.clouddm.sdk.service.execute.MetaService;
import com.clougence.schema.umi.struts.UmiTypes;

final class SfCompletionMetaService implements MetaService {

    private final MetaService   delegate;
    private final List<MetaObj> objects;
    private final Set<String>   readableObjects;

    SfCompletionMetaService(MetaService delegate, CompletionRequest request){
        this.delegate = delegate;
        this.objects = delegate.cachedObjectNames(request.getPrimaryUserId(), request.getCurrentUserId(), request.getDataSourceId(), request.getLevels(), request.getLevelsParam());
        this.readableObjects = this.objects.stream()
            .filter(obj -> obj.getType() == UmiTypes.Table || obj.getType() == UmiTypes.View || obj.getType() == UmiTypes.Materialized)
            .map(MetaObj::getName)
            .collect(Collectors.toSet());
    }

    @Override
    public List<MetaCol> fetchTableColumns(String uid, long dsId, Map<UmiTypes, Object> levelsParam, String tableName) {
        // Guard against leaking columns of unauthorized tables, views, or materialized views.
        if (tableName == null) {
            return List.of();
        }
        String resolved = null;
        if (this.readableObjects.contains(tableName)) {
            resolved = tableName;
        } else {
            String upper = tableName.toUpperCase(Locale.ROOT);
            if (this.readableObjects.contains(upper)) {
                resolved = upper;
            }
        }
        if (resolved == null) {
            return List.of();
        }
        return this.delegate.fetchTableColumns(uid, dsId, levelsParam, resolved);
    }

    @Override
    public List<MetaObj> cachedObjectNames(String puid, String uid, long dsId, List<UmiTypes> levels, Map<UmiTypes, Object> levelsParam) {
        return this.objects;
    }
}
