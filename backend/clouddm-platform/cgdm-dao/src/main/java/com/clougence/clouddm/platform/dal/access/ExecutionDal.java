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
package com.clougence.clouddm.platform.dal.access;

import com.clougence.clouddm.platform.dal.mapper.execution.*;

public interface ExecutionDal {

    DmExecAsyncTaskMapper asyncTaskMapper();

    DmExecAutoJobMapper autoJobMapper();

    DmExecAutoTaskMapper autoTaskMapper();

    DmExecAutoTaskFileMapper autoTaskFileMapper();

    DmExecFileMapper fileMapper();

    DmExecSessionMapper sessionMapper();

    DmExecSqlAuditMapper sqlAuditMapper();

    DmExecSqlAuditOutboxMapper sqlAuditOutboxMapper();

    DmExecSqlAuditStatMapper sqlAuditStatMapper();

    DmExecSqlScriptMapper sqlScriptMapper();

    /** Provide access to backup metadata and the stored checkpoint. */
    DmExecRollbackBackupMapper rollbackBackupMapper();

    // ---------- dal service methods ----------
}
