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
package com.clougence.clouddm.console.web.component.file;

import java.nio.file.Path;

import org.apache.commons.lang3.function.FailableBiFunction;

import com.clougence.clouddm.platform.dal.model.system.DmSysAttachmentDO;
import com.clougence.clouddm.platform.dal.model.system.SysAttachmentType;
import com.clougence.utils.function.EFunction;

public interface LocalFileService {

    /** Use the confirmed attachment selected for the ticket. The cache path must be under the temporary directory. */
    <T> T consumeLocked(DmSysAttachmentDO attachment, Path cacheFile, EFunction<Path, T, Exception> visitor);

    /** Store the file as a confirmed attachment for the approval and return its ID. */
    long addAsConfirmed(String userUid, Path sourceFile, String fileName, SysAttachmentType attachmentType, long approvalId);

    //

    /** Visits the editing file after checking its owner and attachment type. Use the path only during the callback. */
    <T> T consumeEditing(String userUid, long fileId, SysAttachmentType expectedType, EFunction<Path, T, Exception> visitor);

    /** Share the checked attachment and its local file for the duration of the callback. */
    <T> T consumeEditing(String userUid, long fileId, SysAttachmentType expectedType, FailableBiFunction<DmSysAttachmentDO, Path, T, Exception> visitor);

    void renewEditing(String userUid, long fileId);

    void lockEditing(String userUid, long fileId, long approvalId);

    /** Return the stored attachment with its generated ID, size and hash. */
    DmSysAttachmentDO addAsEditing(String userUid, Path temporaryFile, String fileName, SysAttachmentType attachmentType);

    //

    boolean exists(long fileId);

    void deleteRecord(long fileId);

    void invalidateCache(Path cacheFile);
}
