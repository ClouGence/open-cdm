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
package com.clougence.clouddm.console.web.model.fo.auth;

import java.util.List;

import com.clougence.clouddm.sdk.security.auth.AuthKind;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ListElementsOfLevelFO {

    @NotNull(message = "authKind can not be null.")
    private AuthKind     authKind;

    @NotNull(message = "resPaths can not be null.")
    private List<String> resPaths;

    /** Set to true only when a sub-account applies for permissions: shows only the selected content, according to the resource scope of the role. It only affects the display, not permission checks. */
    private boolean      filterByRole;

    private String       uid;
}
