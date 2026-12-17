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

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clougence.clouddm.comm.BulkConnectionOwnership;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.mapper.system.DmSysWorkerMapper;
import com.clougence.clouddm.platform.dal.model.system.DmSysWorkerDO;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ConsoleBulkConnectionOwnership implements BulkConnectionOwnership {
    private final SystemDal             systemDal;
    private final ConsoleClusterService cluster;

    @Override
    @Transactional(rollbackFor = Throwable.class)
    public long claim(String wsn) {
        DmSysWorkerMapper workers = systemDal.workerMapper();
        // The update holds the row lock until we have read back this connection's generation.
        if (workers.claimBulkConnection(wsn, cluster.getInstanceId()) != 1) {
            throw new IllegalStateException("Cannot claim bulk connection for worker " + wsn);
        }
        return workers.getBulkConnectionByWsn(wsn).getBulkConnectionGeneration();
    }

    @Override
    public boolean isCurrent(String wsn, long generation) {
        DmSysWorkerDO worker = systemDal.workerMapper().getBulkConnectionByWsn(wsn);
        return worker != null && cluster.getInstanceId().equals(worker.getBulkOwnerInstanceId()) && worker.getBulkConnectionGeneration() == generation;
    }

    @Override
    public void release(String wsn, long generation) {
        systemDal.workerMapper().releaseBulkConnection(wsn, cluster.getInstanceId(), generation);
    }
}
