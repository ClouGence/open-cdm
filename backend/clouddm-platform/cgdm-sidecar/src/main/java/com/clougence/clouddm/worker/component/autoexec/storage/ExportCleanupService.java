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
package com.clougence.clouddm.worker.component.autoexec.storage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.api.common.boot.UnifiedPostConstruct;
import com.clougence.clouddm.api.console.autoexec.ExecJobRService;
import com.clougence.clouddm.api.console.autoexec.ExpiredExportFile;
import com.clougence.clouddm.comm.model.auth.WorkerIdentity;
import com.clougence.clouddm.worker.component.report.ReportUtils;
import com.clougence.utils.ThreadUtils;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class ExportCleanupService implements UnifiedPostConstruct {
    private final LocalExportStorage       storage;
    private final ExecJobRService          service;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(ThreadUtils.daemonThreadFactory(getClass().getClassLoader(), "export-cleanup-%s"));

    public ExportCleanupService(LocalExportStorage storage, ExecJobRService service){
        this.storage = storage;
        this.service = service;
    }

    @Override
    public void init() {
        executor.scheduleAtFixedRate(this::clean, 10, TimeUnit.MINUTES.toSeconds(10), TimeUnit.SECONDS);
    }

    @Override
    public void stop() {
        executor.shutdownNow();
    }

    private void clean() {
        try {
            storage.cleanLocalFiles(DmTime.millis());
        } catch (Exception e) {
            log.error("Failed to scan local export files", e);
        }

        try {
            WorkerIdentity identity = ReportUtils.getIdentity();
            long afterId = 0;
            while (!executor.isShutdown()) {
                List<ExpiredExportFile> files = service.listExpiredExports(identity, afterId);
                if (files.isEmpty()) {
                    return;
                }
                List<Long> deleted = new ArrayList<>();
                for (ExpiredExportFile file : files) {
                    // Busy or inaccessible files stay EXPIRED for the next sweep without blocking later pages.
                    afterId = file.id();
                    try {
                        if (storage.deleteIfIdle(file.fileKey())) {
                            deleted.add(file.id());
                        }
                    } catch (IOException | IllegalArgumentException e) {
                        log.error("Failed to delete expired export {}", file.id(), e);
                    }
                }
                if (!deleted.isEmpty()) {
                    service.reportDeletedExports(identity, deleted);
                }
            }
        } catch (Exception e) {
            log.error("Failed to reconcile expired export files", e);
        }
    }
}
