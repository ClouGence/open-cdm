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
package com.clougence.clouddm.platform.dal.model.execution;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.*;
import com.clougence.clouddm.api.console.autoexec.ExportStorageType;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("dm_exec_auto_task_file")
public class DmExecAutoTaskFileDO {

    @TableId(type = IdType.AUTO)
    private Long                   id;

    @TableField(insertStrategy = FieldStrategy.NOT_NULL, updateStrategy = FieldStrategy.NOT_NULL)
    private LocalDateTime          gmtCreate;

    @TableField(insertStrategy = FieldStrategy.NOT_NULL, updateStrategy = FieldStrategy.NOT_NULL)
    private LocalDateTime          gmtModified;

    private Long                   autoExecTaskId;

    private String                 batchId;

    private String                 workerSeqNumber;

    private ExportStorageType      storageType = ExportStorageType.LOCAL;

    private String                 fileKey;

    private String                 fileName;

    private String                 fileFormat;

    private Long                   fileSize;

    private Long                   rowCount;

    private String                 fileSha256;

    private AutoExecTaskFileStatus status      = AutoExecTaskFileStatus.READY;

    private Long                   expireTimeMs;

    @TableField(exist = false)
    private Integer                execOrder;
}
