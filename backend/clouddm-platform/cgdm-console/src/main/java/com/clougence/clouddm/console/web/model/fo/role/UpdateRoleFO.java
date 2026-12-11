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
package com.clougence.clouddm.console.web.model.fo.role;

import java.util.List;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import com.clougence.clouddm.platform.dal.model.auth.RsRoleResPathObj;
import lombok.Getter;
import lombok.Setter;

/**
 * @author bucketli 2021/1/11 15:13
 */
@Getter
@Setter
public class UpdateRoleFO {

    @Min(value = 1, message = "{min.roleid}")
    private long                   roleId;

    @NotBlank(message = "{notblank.rolename}")
    private String                 roleName;

    @NotEmpty(message = "{notempty.authlabellist}")
    private List<String>           authLabelList;

    /** Resource scope of the role; empty means no restriction. */
    private List<RsRoleResPathObj> roleResPaths;

}
