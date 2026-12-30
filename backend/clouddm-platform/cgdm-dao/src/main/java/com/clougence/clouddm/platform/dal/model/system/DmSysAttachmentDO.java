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
package com.clougence.clouddm.platform.dal.model.system;

import java.util.Date;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("dm_sys_attachment")
public class DmSysAttachmentDO {

    @TableId(type = IdType.AUTO)
    private Long                id;

    private Date                gmtCreate;

    private Date                gmtModified;

    private String              ownerUid;

    private Long                approvalId;

    private SysAttachmentType   attachmentType;

    private SysAttachmentStatus attachmentStatus;

    private String              fileName;

    private Long                fileSize;

    private String              fileHash;

    @TableField(exist = false)
    private boolean             editingExpired;
}
