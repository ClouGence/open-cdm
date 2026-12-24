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

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;

/** One writer per session. Close any wrapping encoders before publishing. */
public interface ExportWriteSession extends Closeable {

    OutputStream outputStream();

    ExportFileInfo publish() throws IOException;

    void abort() throws IOException;

    /** Unpublished writes are discarded on scope exit, including exceptions and cancellation. */
    @Override
    default void close() throws IOException {
        abort();
    }
}
