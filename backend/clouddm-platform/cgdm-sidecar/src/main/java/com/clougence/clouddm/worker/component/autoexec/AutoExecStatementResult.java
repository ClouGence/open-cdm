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

import com.clougence.clouddm.api.sidecar.session.execute.ResultPhaseOfBatch;
import com.clougence.clouddm.sdk.execute.resultset.echo.Result;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultCount;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultMessage;
import com.clougence.clouddm.sdk.execute.session.MessageLevel;

import lombok.Getter;

@Getter
public class AutoExecStatementResult {

    private int    updateResults;

    private long   affectedRows;

    private String errorMessage;

    public void accept(Result result, boolean requireComplete, boolean fileOnly) {
        if (result instanceof ResultCount count) {
            updateResults++;
            if (requireComplete && count.getUpdateCount() < 0) {
                errorMessage = "Unknown update count for rollback operation.";
            }

            affectedRows += Math.max(0, count.getUpdateCount());
            return;
        }

        if (result instanceof ResultMessage message && message.getLevel() == MessageLevel.Error) {
            errorMessage = message.getMessage();
            return;
        }

        boolean checkFailure = requireComplete || fileOnly;
        if (checkFailure && errorMessage == null && result instanceof ResultPhaseOfBatch phase) {
            if (phase.getFailure() != null) {
                errorMessage = requireComplete ? "Query execution failed: " + phase.getFailure() : phase.getFailure().name();
            }
        }
    }
}
