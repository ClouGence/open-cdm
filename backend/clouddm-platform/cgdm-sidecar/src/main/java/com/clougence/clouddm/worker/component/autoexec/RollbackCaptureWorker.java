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
package com.clougence.clouddm.worker.component.autoexec;

import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;

import com.clougence.clouddm.api.console.rollback.DataRollbackRService;
import com.clougence.clouddm.api.console.rollback.RollbackCaptureDTO;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;
import com.clougence.clouddm.sdk.rollback.DataRollbackSpi;
import com.clougence.clouddm.worker.component.resource.TaskDsResourceManager;
import com.clougence.drivers.DsObject;

import lombok.extern.slf4j.Slf4j;

/** Restores a confirmed commit from its checkpoint without opening an execution session. */
@Slf4j
public class RollbackCaptureWorker {
    private final DataRollbackRService  rpc;

    private final TaskDsResourceManager backgroundRM;

    private final Path                  execDir;

    public RollbackCaptureWorker(DataRollbackRService rpc, TaskDsResourceManager backgroundRM, Path execDir){
        this.rpc = rpc;
        this.backgroundRM = backgroundRM;
        this.execDir = execDir;
    }

    public void poll(WorkerIdentity identity, DataRollbackSpi plugin, List<Long> runningJobIds) {
        RollbackCaptureDTO task = rpc.pollCapture(identity, runningJobIds);
        if (task == null) {
            return;
        }

        RollbackTransfer transfer = new RollbackTransfer(rpc, task.getJobId(), task.getAttachmentId(), task.getCaptureAttempt(), execDir);
        try {
            transfer.generate(identity, plugin, task.getDsConfig(), task.getCheckpoint(), task.getRollbackPolicy(), callback -> {
                try (DsObject<Connection> resource = backgroundRM.requestResource(task.getDsConfig())) {
                    return callback.doCallback(resource.getTarget());
                }
            });
        } catch (Exception | LinkageError e) {
            log.error("Rollback capture failed, jobId: {}", task.getJobId(), e);
            transfer.reportOutcome(identity, "CAPTURE_FAILED", e.getMessage());
        }
    }
}
