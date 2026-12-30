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
package com.clougence.clouddm.console.web.component.execute.rollback;

import java.io.OutputStream;

import com.clougence.clouddm.api.console.rollback.RollbackArtifactDTO;
import com.clougence.clouddm.api.console.rollback.RollbackChunkDTO;
import com.clougence.clouddm.api.console.rollback.RollbackOutcomeDTO;
import com.clougence.clouddm.console.web.model.fo.ticket.DmListRollbackBackupFO;
import com.clougence.clouddm.console.web.model.vo.DmPageVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmTicketResultVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmTicketRollbackBackupVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmTicketRollbackPreviewVO;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecAutoJobDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecRollbackBackupDO;
import com.clougence.clouddm.sdk.rollback.DataRollbackSpi;
import com.clougence.clouddm.sdk.rollback.RollbackPolicyConfig;

public interface DataRollbackConsoleService {

    /** Returns the active rollback plugin or fails if it is unavailable. */
    DataRollbackSpi requirePlugin();

    /** Requires an enabled rollback policy for the primary account. */
    RollbackPolicyConfig requireEnabledPolicy(String primaryUid);

    /** Returns false unless capture is still in PREPARING. The checkpoint must contain a start position and no end position. */
    boolean prepareCaptureCommit(DmExecAutoJobDO job, String checkpoint);

    /** Returns the pending checkpoint for the job or fails if capture is no longer pending. */
    String readCheckpoint(DmExecAutoJobDO job);

    /** Marks a pending commit as confirmed in the job configuration and schedules capture. */
    void confirmCaptureCommit(DmExecAutoJobDO job);

    /** The caller must hold the job lock in the same transaction as the backup update. */
    void saveCaptureState(DmExecAutoJobDO job);

    /** Retries overwrite the same byte range at the supplied offset. */
    void uploadChunk(DmExecAutoJobDO job, RollbackChunkDTO chunk);

    /** Verifies the completed upload before publishing it for the current capture attempt. */
    void finishArtifact(DmExecAutoJobDO job, RollbackArtifactDTO artifact);

    /** Applies the worker outcome to the capture state for this job. */
    void reportOutcome(DmExecAutoJobDO job, RollbackOutcomeDTO outcome);

    /** Lists backups for tickets visible to the user within the primary account. */
    DmPageVO<DmTicketRollbackBackupVO> listBackups(String primaryUid, String uid, DmListRollbackBackupFO query);

    /** Returns the backup state and available actions for the supplied ticket. */
    DmTicketRollbackBackupVO queryBackupDetail(DmApprovalDO ticket);

    /** Reads a bounded SQL preview from a ready backup belonging to the ticket. */
    DmTicketRollbackPreviewVO previewRollbackSql(long ticketId, Long backupId);

    /** The caller is responsible for closing the output stream. */
    void writeRollbackSqlToStream(DmExecRollbackBackupDO backupDO, OutputStream outputStream);

    /** Only a null backup ID returns false. An unavailable backup or a different data source causes an exception. */
    boolean isRollbackReplay(Long backupId, Long dataSourceId);

    /** Creates a SQL ticket from the source ticket and its selected rollback backup. */
    DmTicketResultVO createRollbackTicket(String puid, String uid, long sourceTicketId, Long backupId);

    /** Marks an eligible backup as deleted before removing its attachment and recording the actor. */
    void deleteBackup(long ticketId, long backupId, String uid);

    /** Requeues a non-expired failed capture for the matching ticket and backup under the job lock. */
    void retryCapture(long ticketId, long backupId, String uid);

    /** Requires a ready, unexpired backup belonging to the specified ticket. */
    DmExecRollbackBackupDO requireReadyBackup(long ticketId, Long backupId);
}
