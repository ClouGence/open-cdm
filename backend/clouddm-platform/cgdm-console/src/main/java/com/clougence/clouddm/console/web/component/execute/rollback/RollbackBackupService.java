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
package com.clougence.clouddm.console.web.component.execute.rollback;

import java.nio.file.Path;
import java.util.Date;

import com.clougence.clouddm.api.console.rollback.RollbackArtifactDTO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecAutoJobDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecRollbackBackupDO;

public interface RollbackBackupService {

    /** Publishes the staged file under the job lock and verifies an already published artifact on retry. */
    void publish(DmExecAutoJobDO job, RollbackArtifactDTO artifact, Path stagingFile, String actualSha256, String checkpoint, Date expireTime);

    /** Deletes the attachment only if the backup is successfully marked expired. */
    void expire(DmExecRollbackBackupDO item, Date now);
}
