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
package com.clougence.clouddm.console.web.component.cluster;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.comm.BulkFileReader;
import com.clougence.clouddm.comm.BulkFileReceiver;
import com.clougence.clouddm.comm.model.BulkFileReadRequest;
import com.clougence.clouddm.console.web.component.cluster.model.BulkFileForwardRequest;
import com.clougence.clouddm.console.web.component.cluster.model.ConsoleLeaseState;
import com.clougence.clouddm.console.web.component.config.ConsoleClusterProperties;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.model.system.DmSysConsoleDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysWorkerDO;

import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

@Service
@RequiredArgsConstructor
public class ConsoleBulkFileRouter {
    private final ObjectProvider<BulkFileReader> localReader;
    private final BulkFileReceiver               receiver;
    private final ConsoleClusterProperties       properties;
    private final ConsoleClusterService          cluster;
    private final SystemDal                      systemDal;
    private final ConsoleInternalClient          internalClient;

    public Flux<byte[]> read(String wsn, BulkFileReadRequest request) {
        if (GlobalConfUtils.isAloneMode()) {
            return Flux.defer(() -> {
                if (wsn == null || !wsn.equals(GlobalConfUtils.config.get(GlobalConfUtils.WORKER_SEQUENCE_NUMBER))) {
                    return Flux.error(new IllegalArgumentException("Unknown embedded worker"));
                }
                return localReader.getObject().read(request);
            });
        }

        if (!properties.isEnabled()) {
            return receiver.read(wsn, request);
        }

        return readCluster(wsn, request, null);
    }

    public Flux<byte[]> readForwarded(BulkFileForwardRequest forward) {
        return readCluster(forward.workerSeqNumber(), forward.request(), forward.generation());
    }

    private Flux<byte[]> readCluster(String wsn, BulkFileReadRequest request, Long expectedGeneration) {
        return Flux.defer(() -> {
            if (!properties.isEnabled() || !cluster.isAcceptingWork()) {
                return Flux.error(new IllegalStateException("Console is not accepting bulk requests"));
            }

            DmSysWorkerDO worker = systemDal.workerMapper().getBulkConnectionByWsn(wsn);
            if (worker == null || worker.getBulkOwnerInstanceId() == null) {
                return Flux.error(new IllegalStateException("No bulk connection for worker " + wsn));
            }

            String owner = worker.getBulkOwnerInstanceId();
            long generation = worker.getBulkConnectionGeneration();
            boolean local = cluster.getInstanceId().equals(owner);
            // A peer request is bound to one specific connection and must never be forwarded again.
            if (expectedGeneration != null && (!local || expectedGeneration != generation)) {
                return Flux.error(new IllegalStateException("Bulk connection changed for worker " + wsn));
            }

            if (local) {
                return receiver.read(wsn, generation, request);
            }

            DmSysConsoleDO target = cluster.findAlive(owner);
            if (target == null || !ConsoleLeaseState.READY.name().equals(target.getState())) {
                return Flux.error(new IllegalStateException("Bulk owner unavailable for worker " + wsn));
            }

            return internalClient.forwardBulkFile(target, new BulkFileForwardRequest(wsn, generation, request));
        }).subscribeOn(Schedulers.boundedElastic());
    }
}
