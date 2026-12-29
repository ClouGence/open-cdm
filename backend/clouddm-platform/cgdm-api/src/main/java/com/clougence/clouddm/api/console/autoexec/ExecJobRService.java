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
package com.clougence.clouddm.api.console.autoexec;

import java.util.List;

import com.clougence.clouddm.api.sidecar.autoexec.AutoExecMessageDTO;
import com.clougence.clouddm.comm.RSocketApiClass;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;

@RSocketApiClass
public interface ExecJobRService {

    boolean startJob(WorkerIdentity identity, Long jobId);

    byte[] readPackage(WorkerIdentity identity, Long jobId, long attachmentId, long offset, int length);

    void reportMessage(WorkerIdentity identity, List<AutoExecMessageDTO> messages);

    void reportActiveJobs(WorkerIdentity identity, List<Long> jobIdList);

    List<ExpiredExportFile> listExpiredExports(WorkerIdentity identity, long afterId);

    void reportDeletedExports(WorkerIdentity identity, List<Long> fileIds);

}
