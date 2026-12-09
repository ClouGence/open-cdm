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
 * 一个自定义角色的资源配置，用来过滤子账号申请权限时看到的资源树。
 *
 * @author zkzhu02 2026/12/03
 */
@Getter
public class RoleResScope {

    /** 被整个勾选的环境。 */
    private final Set<Long>                     envIds;

    /** 有勾选记录的数据源，对应它下面各条勾选的名称路径；空路径表示勾了整个数据源。 */
    private final Map<Long, List<List<String>>> dsPaths;

    /** 申请时能看到的数据源：有勾选记录的，加上子账号自己创建的。 */
    private final Set<Long>                     visibleDsIds;

    public RoleResScope(Set<Long> envIds, Map<Long, List<List<String>>> dsPaths, Set<Long> visibleDsIds){
        this.envIds = envIds;
        this.dsPaths = dsPaths;
        this.visibleDsIds = visibleDsIds;
    }
}
