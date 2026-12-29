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

import com.clougence.clouddm.api.console.autoexec.DdlExecType;
import com.clougence.clouddm.comm.constants.worker.WorkerConnStatus;
import com.clougence.clouddm.platform.dal.model.execution.AutoExecJobStatus;
import com.clougence.clouddm.platform.dal.model.execution.AutoExecType;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class DmAutoExecJobVO {

    private Long              id;
    private AutoExecJobStatus status;
    private String            lastReportTime;
    private AutoExecType      execType;
    private String            execTime;

    // use for kill query
    private String            queryId;

    private String            workerSeqNumber;
    private String            workerIP;
    private WorkerConnStatus  workerStatus;

    private boolean           canRestart;
    private boolean           canRetry;
    private boolean           canPause;
    private boolean           canEnd;

    private boolean           normal = true;
    private String            message;
    private boolean           enableTransactional;

    private DdlExecType       ddlExecType;
}
