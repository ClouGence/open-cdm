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
package com.clougence.clouddm.worker.component.export;

import java.sql.SQLException;
import java.util.Map;

import com.clougence.clouddm.sdk.execute.session.ResultBuilder;
import com.clougence.clouddm.sdk.execute.session.ResultColMeta;

public class StreamExportMetaBuild implements ResultBuilder.ResultSetMetaBuild {

    private final StreamExportResultBuilder owner;

    public StreamExportMetaBuild(StreamExportResultBuilder owner){
        this.owner = owner;
    }

    @Override
    public void setRefreshOnProgress(boolean refreshOnProgress) {

    }

    @Override
    public ResultBuilder.ResultSetRowsBuild receiveMeta(Map<String, ResultColMeta> rowMeta) throws SQLException {
        return this.owner.startResult(rowMeta);
    }

    @Override
    public void collectCost(long costTimeMs) {

    }

    @Override
    public void finishRecord(boolean success) {

    }

    @Override
    public void finishRecord(boolean success, String message, Throwable e) {
        if (!success) {
            this.owner.recordFailure(message == null ? "Export query failed." : message);
        }
    }
}
