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
package com.clougence.clouddm.api.sidecar.autoexec;

/**
 * Snapshot of one statement attempt. Counts use the current phase's unit.
 * A null total is unknown. Estimates are display hints and may be exceeded.
 * Completion is determined by task and job status, never by these counters.
 */
public record AutoExecProgress(String queryId, String batchId, AutoExecPhase phase, AutoExecProgressUnit unit, long processedCount, Long totalCount, boolean estimated) {

    public AutoExecProgress{
        // Only a confirmed zero denotes an empty result.
        if (totalCount == null || totalCount < 0 || (estimated && totalCount == 0)) {
            totalCount = null;
            estimated = false;
        }
    }

    public static AutoExecProgress rows(String queryId, String batchId, AutoExecPhase phase, long processedCount, Long totalCount) {
        return new AutoExecProgress(queryId, batchId, phase, AutoExecProgressUnit.ROWS, processedCount, totalCount, false);
    }
}
