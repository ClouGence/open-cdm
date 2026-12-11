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
package com.clougence.clouddm.platform.dal.model.auth;

import java.util.List;

import lombok.Getter;
import lombok.Setter;

/**
 * One selection record in the resource scope of a role. It only describes the top-most selection; descendants covered by it are not recorded separately.
 *
 * @author zkzhu02 2026/12/03
 */
@Getter
@Setter
public class RsRoleResPathObj {

    /** "All" is selected; the other fields are left empty. */
    private boolean      all;

    /** The whole environment is selected; the other fields are left empty. */
    private Long         envId;

    /** Data source. */
    private Long         dsId;

    /** The node below the data source, given as the names from the data source downwards level by level; empty means the whole data source is selected. */
    private List<String> path;
}
