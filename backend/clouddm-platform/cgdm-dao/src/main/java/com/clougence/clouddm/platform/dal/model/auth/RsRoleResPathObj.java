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
 * 角色资源配置里的一条勾选记录，只描述最上层的勾选，被它包含的下级不单独记录。
 *
 * @author zkzhu02 2026/12/03
 */
@Getter
@Setter
public class RsRoleResPathObj {

    /** 勾了“全部”，其余字段不填。 */
    private boolean      all;

    /** 勾了整个环境，其余字段不填。 */
    private Long         envId;

    /** 数据源。 */
    private Long         dsId;

    /** 数据源下面的节点，从数据源往下逐级的名称；为空表示勾了整个数据源。 */
    private List<String> path;
}
