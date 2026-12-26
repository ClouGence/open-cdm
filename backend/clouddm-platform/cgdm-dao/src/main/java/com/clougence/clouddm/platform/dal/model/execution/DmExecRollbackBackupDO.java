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

import java.util.Date;

import com.baomidou.mybatisplus.annotation.*;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.platform.dal.model.approval.ApprovalStatus;

import lombok.Data;

@Data
@TableName(value = "dm_exec_rollback_backup")
public class DmExecRollbackBackupDO {

    @TableId(type = IdType.AUTO)
    private Long           id;

    @TableField(insertStrategy = FieldStrategy.NOT_NULL, updateStrategy = FieldStrategy.NOT_NULL)
    private Date           gmtCreate;

    @TableField(insertStrategy = FieldStrategy.NOT_NULL, updateStrategy = FieldStrategy.NOT_NULL)
    private Date           gmtModified;

    private Long           ticketId;

    @TableField(exist = false)
    private String         ticketBizId;

    private Long           jobId;

    @TableField(exist = false)
    private String         jobBizId;

    @TableField(exist = false)
    private Long           dataSourceId;

    @TableField(exist = false)
    private String         ownerUid;

    private BackupStatus   status;

    private String         checkpoint;

    private Long           attachmentId;

    private Long           backupRows;

    private Integer        statementCount;

    @TableField(exist = false)
    private Long           fileSize;

    @TableField(exist = false)
    private String         fileSha256;

    private Long           rollbackTicketId;

    @TableField(exist = false)
    private String         rollbackTicketBizId;

    @TableField(exist = false)
    private ApprovalStatus rollbackTicketStatus;

    @TableField(exist = false)
    private String         ticketTitle;

    @TableField(exist = false)
    private String         dataSourceName;

    @TableField(exist = false)
    private DataSourceType dataSourceType;

    @TableField(exist = false)
    private String         errorMessage;

    private Date           expireTime;

    public boolean hasPublishedArtifact() {
        return status == BackupStatus.COMMITTED && attachmentId != null;
    }

    // A verified result may arrive after the final claim timed out.
    public boolean hasPendingCheckpoint() {
        return status == BackupStatus.PREPARING || status == BackupStatus.CAPTURE_FAILED;
    }

    public boolean isExpired(Date now) {
        return expireTime != null && !expireTime.after(now);
    }

    public BackupStatus effectiveStatus(Date now) {
        if (status == BackupStatus.COMMITTED && isExpired(now)) {
            return BackupStatus.EXPIRED;
        }
        return status;
    }

    public boolean canDelete(Date now) {
        return isAvailable(now) && (rollbackTicketId == null || ApprovalStatus.isEndStatus(rollbackTicketStatus));
    }

    public boolean canRetryCapture(Date now) {
        return status == BackupStatus.CAPTURE_FAILED && attachmentId == null && !isExpired(now);
    }

    public boolean isAvailable(Date now) {
        return effectiveStatus(now) == BackupStatus.COMMITTED && attachmentId != null;
    }
}
