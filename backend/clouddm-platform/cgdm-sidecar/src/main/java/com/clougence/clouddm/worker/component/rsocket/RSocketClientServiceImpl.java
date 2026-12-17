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
package com.clougence.clouddm.worker.component.rsocket;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.comm.BulkFileReader;
import com.clougence.clouddm.comm.BulkRSocketClient;
import com.clougence.clouddm.comm.WorkerRSocketClient;
import com.clougence.clouddm.worker.component.plugin.WorkerPluginSyncService;
import com.clougence.clouddm.worker.component.report.ReportService;
import com.clougence.utils.ExceptionUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

/**
 * @author wanshao create time is 2021/1/14
 **/
@Slf4j
@Service
public class RSocketClientServiceImpl {

    @Resource
    private WorkerPluginSyncService pluginSyncService;
    @Resource
    private ReportService           reportService;
    @Resource
    private WorkerRSocketClient     workerRSocketClient;
    @Resource
    private BulkRSocketClient       bulkRSocketClient;
    @Resource
    private BulkFileReader          bulkFileReader;

    public void init() throws Exception {
        boolean aloneMode = GlobalConfUtils.isAloneMode();
        if (aloneMode) {
            log.info("-Dapp.mode=embedded");
        }

        log.info("Starting worker RSocket client");
        this.workerRSocketClient.start();
        this.reportService.init();
        if (!aloneMode) {
            pluginSyncService.start();
            bulkRSocketClient.start();
        }
    }

    public void stop() {
        try {
            log.info(this.getClass().getSimpleName() + " begin to stop.");

            // remote
            bulkRSocketClient.stop();
            bulkFileReader.close();
            pluginSyncService.stop();
            this.reportService.stop();
            this.workerRSocketClient.stop();

            log.info(this.getClass().getSimpleName() + " stop successfully.");
        } catch (Exception e) {
            String errMsg = this.getClass().getSimpleName() + " stop failed,but ignore,msg: " + ExceptionUtils.getRootCauseMessage(e);
            log.error(errMsg, e);
        }
    }
}
