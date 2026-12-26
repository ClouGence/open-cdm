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
package com.clougence.clouddm.console.web.model.vo.ticket;

import java.util.Date;

import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.platform.dal.model.execution.BackupStatus;
import com.clougence.clouddm.platform.dal.model.execution.DmExecRollbackBackupDO;

import lombok.Data;

@Data
public class DmTicketRollbackBackupVO {

    private Date           gmtCreate;

    private String         ticketTitle;

    private String         dataSourceName;

    private DataSourceType dataSourceType;

    private Long           dataSourceId;

    private Boolean        pluginAvailable;

    private Boolean        supported;

    private Boolean        enabled;

    private Long           id;

    private Long           ticketId;

    private String         ticketBizId;

    private Long           jobId;

    private BackupStatus   status;

    private Long           backupRows;

    private Integer        statementCount;

    private Long           fileSize;

    private Long           rollbackTicketId;

    private String         rollbackTicketBizId;

    private String         errorMessage;

    private Boolean        captureRetryScheduled;

    private Date           expireTime;

    private Boolean        canCreateRollbackTicket;

    private Boolean        canDownload;

    private boolean        canDelete;

    private boolean        canRetry;

    public static DmTicketRollbackBackupVO fromDO(DmExecRollbackBackupDO backupDO, boolean enabled, Date now) {
        DmTicketRollbackBackupVO vo = new DmTicketRollbackBackupVO();
        vo.setPluginAvailable(true);
        vo.setEnabled(enabled);
        if (backupDO == null) {
            vo.setCanCreateRollbackTicket(false);
            vo.setCanDownload(false);
            return vo;
        }

        vo.setId(backupDO.getId());
        vo.setGmtCreate(backupDO.getGmtCreate());
        vo.setTicketTitle(backupDO.getTicketTitle());
        vo.setDataSourceName(backupDO.getDataSourceName());
        vo.setDataSourceType(backupDO.getDataSourceType());
        vo.setDataSourceId(backupDO.getDataSourceId());
        vo.setTicketId(backupDO.getTicketId());
        vo.setTicketBizId(backupDO.getTicketBizId());
        vo.setJobId(backupDO.getJobId());
        vo.setStatus(backupDO.effectiveStatus(now));
        vo.setBackupRows(backupDO.getBackupRows());
        vo.setStatementCount(backupDO.getStatementCount());
        vo.setFileSize(backupDO.getFileSize());
        vo.setRollbackTicketId(backupDO.getRollbackTicketId());
        vo.setRollbackTicketBizId(backupDO.getRollbackTicketBizId());
        vo.setErrorMessage(backupDO.getErrorMessage());
        vo.setExpireTime(backupDO.getExpireTime());

        boolean available = backupDO.isAvailable(now);
        vo.setCanDownload(available);
        vo.setCanDelete(backupDO.canDelete(now));
        vo.setCanRetry(backupDO.canRetryCapture(now));
        vo.setCanCreateRollbackTicket(available && backupDO.getRollbackTicketId() == null);
        return vo;
    }
}
