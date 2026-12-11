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
package com.clougence.clouddm.console.web.component.auth.model;

import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.Getter;

/**
 * Resource scope of a custom role, used to filter the resource tree that a sub-account sees when applying for permissions.
 *
 * @author zkzhu02 2026/12/03
 */
@Getter
public class RoleResScope {

    /** Environments that are selected as a whole. */
    private final Set<Long>                     envIds;

    /** Data sources that have selection records, mapped to the name paths selected below each of them; an empty path means the whole data source is selected. */
    private final Map<Long, List<List<String>>> dsPaths;

    /** Data sources visible when applying: those that have selection records, plus those created by the sub-account itself. */
    private final Set<Long>                     visibleDsIds;

    public RoleResScope(Set<Long> envIds, Map<Long, List<List<String>>> dsPaths, Set<Long> visibleDsIds){
        this.envIds = envIds;
        this.dsPaths = dsPaths;
        this.visibleDsIds = visibleDsIds;
    }
}
