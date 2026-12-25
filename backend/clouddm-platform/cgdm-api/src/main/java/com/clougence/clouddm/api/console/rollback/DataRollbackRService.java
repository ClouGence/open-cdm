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
package com.clougence.clouddm.api.console.rollback;

import java.util.List;

import com.clougence.clouddm.comm.RSocketApiClass;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;

@RSocketApiClass
public interface DataRollbackRService {

    /** Append a worker chunk to the staging file for this attempt. */
    void uploadChunk(WorkerIdentity identity, RollbackChunkDTO chunk);

    /** Verify the uploaded file and publish the backup for this attempt. */
    void finishArtifact(WorkerIdentity identity, RollbackArtifactDTO artifact);

    /** Authorize a guarded commit, persisting the pre-commit checkpoint when backup capture is enabled. */
    boolean prepareCommit(WorkerIdentity identity, Long jobId, Long attachmentId, String checkpoint);

    /** Claim a due capture for this worker, or return null when none is available. */
    RollbackCaptureDTO pollCapture(WorkerIdentity identity, List<Long> runningJobIds);

    /** Record the capture result reported by the worker for its active attempt. */
    void reportOutcome(WorkerIdentity identity, RollbackOutcomeDTO outcome);

}
