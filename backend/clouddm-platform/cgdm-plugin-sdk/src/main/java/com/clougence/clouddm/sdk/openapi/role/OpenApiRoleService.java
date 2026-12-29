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
import java.util.function.Supplier;

import com.clougence.clouddm.sdk.openapi.OpenApiCaller;
import com.clougence.clouddm.sdk.service.Service;

public interface OpenApiRoleService extends Service {

    List<OpenApiRole> listRoles(OpenApiCaller caller, String roleNamePrefix, Boolean innerTag);

    OpenApiRole getRole(OpenApiCaller caller, long roleId);

    List<OpenApiRoleAuthLabel> listRoleAuthLabels(OpenApiCaller caller);

    /**
     * Authorizes creating a custom role under the caller's primary account.
     *
     * @param roleResPaths {@code null} or empty means unrestricted resource scope.
     */
    Supplier<OpenApiRole> prepareCreateRole(OpenApiCaller caller, String roleName, List<String> authLabelList, List<OpenApiRoleResPath> roleResPaths);

    /**
     * Authorizes partially updating a custom role. Any {@code null} parameter preserves the existing value;
     * passing an empty {@code roleResPaths} list explicitly clears the resource scope to unrestricted.
     */
    Runnable prepareUpdateRole(OpenApiCaller caller, long roleId, String roleName, List<String> authLabelList, List<OpenApiRoleResPath> roleResPaths);

    Runnable prepareDeleteRole(OpenApiCaller caller, long roleId);
}
