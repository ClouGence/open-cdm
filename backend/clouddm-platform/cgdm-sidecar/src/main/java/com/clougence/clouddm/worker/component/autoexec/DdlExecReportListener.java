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

import com.clougence.clouddm.sdk.service.ddl.DdlExecListener;
import com.clougence.clouddm.sdk.service.ddl.DdlExecProgress;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public class DdlExecReportListener implements DdlExecListener {

    private final String queryId;

    public DdlExecReportListener(String queryId){
        this.queryId = queryId;
    }

    @Override
    public void onProgress(DdlExecProgress progress) {
        // The worker only reports task lifecycle events.
    }

    @Override
    public void onLog(String message) {
        log.info("DDL execution, query id: {}, message: {}", this.queryId, message);
    }
}
