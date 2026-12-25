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
package com.clougence.clouddm.sdk.openapi.role;

import java.util.List;

/**
 * One selection record in a role's resource scope (used to filter the resource tree when applying for permissions).
 * Matches the Console {@code RsRoleResPathObj} structure: either {@code all=true}, {@code envId!=null}, or
 * {@code dsId!=null} with an optional {@code path} below the data source.
 */
public record OpenApiRoleResPath(boolean all, Long envId, Long dsId, List<String> path) {

    public OpenApiRoleResPath{
        path = path == null ? null : List.copyOf(path);
    }
}
