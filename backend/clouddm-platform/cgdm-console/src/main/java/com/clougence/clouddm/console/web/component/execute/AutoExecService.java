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
package com.clougence.clouddm.console.web.component.execute;

import java.util.List;
import java.util.stream.Stream;

import com.clougence.clouddm.api.console.autoexec.AutoExecTaskPackageInfo;
import com.clougence.clouddm.api.console.rollback.RollbackCaptureDTO;
import com.clougence.clouddm.console.web.component.execute.model.AutoExecCreateMO;
import com.clougence.clouddm.console.web.model.vo.DmPageVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmAutoExecExportFileVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmAutoExecJobVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmAutoExecProgressVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmAutoExecTaskVO;
import com.clougence.clouddm.platform.dal.model.execution.AutoExecTaskFileStatus;
import com.clougence.clouddm.platform.dal.model.execution.AutoExecTaskStatus;
import com.clougence.clouddm.platform.dal.model.execution.DmExecAutoTaskFileDO;
import com.clougence.clouddm.platform.dal.util.PageObj;
import com.clougence.clouddm.sdk.sql.parser.SplitScript;

public interface AutoExecService {

    void createJob(AutoExecCreateMO request, Stream<SplitScript> scripts);

    void startJob(String jobBizId, String operatorUid);

    void deleteJob(String jobBizId);

    void dispatchJob(Long jobId);

    /** Reserve one eligible retry for the worker, or return null if none can be claimed. */
    RollbackCaptureDTO pollRollbackCapture(String worker, List<Long> runningJobIds);

    boolean skipTask(String bizId, long taskId);

    void continueTask(String bizId, long taskId);

    void retryJob(String bizId);

    void endJob(String bizId);

    void stopJob(String bizId);

    DmAutoExecJobVO queryAutoExecJob(String bizId, boolean canOperate);

    DmAutoExecProgressVO queryAutoExecProgress(String bizId);

    List<DmAutoExecExportFileVO> queryAutoExecExportFiles(String bizId, boolean canDownload);

    DmPageVO<DmAutoExecTaskVO> queryAutoExecTaskSummaryList(String bizId, boolean canOperate, AutoExecTaskStatus status, PageObj page, int sqlSummaryLength);

    String queryAutoExecTaskSql(String bizId, long taskId);

    static AutoExecTaskFileStatus effectiveFileStatus(DmExecAutoTaskFileDO file, long nowMs) {
        if (file.getStatus() == AutoExecTaskFileStatus.READY && (file.getExpireTimeMs() == null || file.getExpireTimeMs() <= nowMs)) {
            return AutoExecTaskFileStatus.EXPIRED;
        }

        return file.getStatus();
    }

    //

    AutoExecTaskPackageInfo create(long jobId);

    byte[] read(long jobId, long attachmentId, long offset, int length);

    void delete(long attachmentId);

}
