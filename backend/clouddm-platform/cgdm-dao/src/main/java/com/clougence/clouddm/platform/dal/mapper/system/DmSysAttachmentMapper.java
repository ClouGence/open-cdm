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
package com.clougence.clouddm.platform.dal.mapper.system;

import java.util.Collection;
import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.clougence.clouddm.platform.dal.model.system.DmSysAttachmentDO;
import com.clougence.clouddm.platform.dal.model.system.SysAttachmentType;

public interface DmSysAttachmentMapper extends BaseMapper<DmSysAttachmentDO> {

    List<DmSysAttachmentDO> queryRollbackFilesByIds(@Param("ids") Collection<Long> ids);

    DmSysAttachmentDO selectByIdWithExpiry(@Param("id") long id);

    DmSysAttachmentDO selectByIdForUpdate(@Param("id") long id);

    DmSysAttachmentDO selectConfirmedByApprovalId(@Param("approvalId") long approvalId);

    List<DmSysAttachmentDO> listEditingByTypeAndFileName(@Param("attachmentType") SysAttachmentType attachmentType, @Param("fileName") String fileName);

    List<DmSysAttachmentDO> listExpiredEditing(@Param("limit") int limit);

    int deleteRollbackBackup(@Param("id") long id);

    int deleteExpiredEditing(@Param("id") long id);

    int touchEditing(@Param("id") long id, @Param("ownerUid") String ownerUid);

    int lock(@Param("id") long id, @Param("approvalId") long approvalId, @Param("ownerUid") String ownerUid);
}
