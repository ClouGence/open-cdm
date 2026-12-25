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
package com.clougence.clouddm.sdk.rollback;

import java.nio.file.Path;
import java.util.Objects;

import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;

/** The checkpoint is source-specific JSON. Connection credentials stay outside it. */
public class RollbackRequest {

    private final DataSourceConfig config;

    private final long             jobId;

    private final long             attemptId;

    private final String           checkpoint;

    private final Path             workDir;

    private final long             maxBytes;

    public RollbackRequest(DataSourceConfig config, long jobId, long attemptId, String checkpoint, Path workDir, long maxBytes){
        Objects.requireNonNull(config, "Missing rollback source.");
        Objects.requireNonNull(workDir, "Missing rollback work directory.");
        boolean invalidExecution = jobId <= 0 || attemptId <= 0;
        boolean missingCheckpoint = checkpoint == null || checkpoint.isBlank();
        if (invalidExecution || missingCheckpoint || maxBytes <= 0) {
            throw new IllegalArgumentException("Invalid rollback checkpoint or payload limit.");
        }

        this.config = config;
        this.jobId = jobId;
        this.attemptId = attemptId;
        this.checkpoint = checkpoint;
        this.workDir = workDir;
        this.maxBytes = maxBytes;
    }

    public DataSourceConfig config() {
        return config;
    }

    public long jobId() {
        return jobId;
    }

    public long attemptId() {
        return attemptId;
    }

    public String checkpoint() {
        return checkpoint;
    }

    public Path workDir() {
        return workDir;
    }

    public long maxBytes() {
        return maxBytes;
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof RollbackRequest other)) {
            return false;
        }

        boolean sameExecution = jobId == other.jobId && attemptId == other.attemptId;
        boolean sameSource = config.equals(other.config) && checkpoint.equals(other.checkpoint);
        boolean sameOutput = workDir.equals(other.workDir) && maxBytes == other.maxBytes;
        return sameExecution && sameSource && sameOutput;
    }

    @Override
    public int hashCode() {
        int hash = config.hashCode();
        hash = 31 * hash + Long.hashCode(jobId);
        hash = 31 * hash + Long.hashCode(attemptId);
        hash = 31 * hash + checkpoint.hashCode();
        hash = 31 * hash + workDir.hashCode();
        return 31 * hash + Long.hashCode(maxBytes);
    }

    public String executionId() {
        return jobId + ":" + attemptId;
    }

    public static String mark(long jobId, long attemptId, int statement, String sql) {
        return "/*cdm_rb:v1:" + jobId + ":" + attemptId + ":" + statement + "*/ " + sql;
    }

    @Override
    public String toString() {
        return "RollbackRequest[" + config.getDataSourceType() + "]";
    }
}
