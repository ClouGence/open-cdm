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

import java.util.Map;

import com.clougence.clouddm.api.console.autoexec.DdlExecType;
import com.clougence.clouddm.api.console.autoexec.ErrorStrategy;
import com.clougence.clouddm.api.console.autoexec.ExportFormat;
import com.clougence.clouddm.sdk.rollback.RollbackPolicyConfig;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class RsExecAutoJobConfigObj {

    private boolean              enableTransactional;

    private ExportFormat         exportFormat;

    private ErrorStrategy        errorStrategy;

    private Long                 retryWaitTime;

    private Long                 retryCount;

    private String               languageTag;

    private DdlExecType          ddlExecType;
    
    private Map<String, Object>  ddlExecOptions;

    private Boolean              enableRollbackBackup;

    private RollbackPolicyConfig rollbackPolicy;

    private Boolean              rollbackReplay;

    private Long                 rollbackAttemptId;

    private RollbackCaptureState capture;

    private Boolean              rollbackCommitPending;

    private String               replayTaskDigest;

    public RollbackPolicyConfig requireRollbackPolicy() {
        if (rollbackPolicy == null) {
            throw new IllegalStateException("Missing rollback backup policy.");
        }
        return rollbackPolicy;
    }

    public boolean requiresCompleteExecution() {
        return Boolean.TRUE.equals(enableRollbackBackup) || Boolean.TRUE.equals(rollbackReplay);
    }
}
