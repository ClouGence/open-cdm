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

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import com.clougence.clouddm.api.sidecar.autoexec.AutoExecMessageDTO;
import com.clougence.clouddm.sdk.service.ddl.DdlExecListener;
import com.clougence.clouddm.sdk.service.ddl.DdlExecProgress;
import com.clougence.utils.JsonUtils;

/**
 * Forwards what a DDL execution plugin reports to the console. A log line is queued and sent with the next progress
 * report, so the engine's output costs one message per progress report instead of one per line.
 */
public class DdlExecReportListener implements DdlExecListener {

    private final AutoExecJob               job;

    private final String                    queryId;

    private final Queue<AutoExecMessageDTO> pendingLogs = new ConcurrentLinkedQueue<>();

    public DdlExecReportListener(AutoExecJob job, String queryId){
        this.job = job;
        this.queryId = queryId;
    }

    @Override
    public void onProgress(DdlExecProgress progress) {
        // gh-ost can overrun its row estimate. Only a confirmed table swap means completion.
        boolean done = "DONE".equals(progress.getState());
        progress.setPercent(done ? 100 : Math.max(0, Math.min(99, progress.getPercent())));
        if (progress.getCopiedRows() > progress.getTotalRows()) {
            progress.setTotalRows(done ? progress.getCopiedRows() : 0);
            progress.setEtaSeconds(done ? 0 : -1);
        }

        List<AutoExecMessageDTO> messages = this.drainLogs();
        String progressInfo = JsonUtils.toJson(progress);
        messages.add(AutoExecMessageDTO.taskProgressMessage(this.queryId, progressInfo));
        this.job.sendDdlMessages(messages);
    }

    @Override
    public void onLog(String log) {
        this.pendingLogs.add(AutoExecMessageDTO.taskLogMessage(this.queryId, log));
    }

    /** Log lines reported since the last progress report, possibly empty. */
    public List<AutoExecMessageDTO> drainLogs() {
        List<AutoExecMessageDTO> logs = new ArrayList<>();
        for (AutoExecMessageDTO log = this.pendingLogs.poll(); log != null; log = this.pendingLogs.poll()) {
            logs.add(log);
        }

        return logs;
    }
}
