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
import java.nio.channels.SeekableByteChannel;

import com.clougence.clouddm.api.console.autoexec.ExportStorageType;

/** Worker storage for ticket exports. Keys are opaque to callers and independent of download names. */
public interface ExportStorage {
    /** Published keys include this namespace so the Bulk reader can route them to the configured storage. */
    String FILE_KEY_PREFIX = "ticket-export/";

    ExportStorageType storageType();

    ExportWriteSession create() throws IOException;

    /** Each reader owns its channel. Object stores can implement positioning with range requests. */
    SeekableByteChannel open(String fileKey) throws IOException;

    ExportFileInfo stat(String fileKey) throws IOException;

    /** Returns false when the object is already absent. */
    boolean delete(String fileKey) throws IOException;
}
