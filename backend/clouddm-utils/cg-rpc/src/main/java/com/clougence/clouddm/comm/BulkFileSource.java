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
package com.clougence.clouddm.comm;

import java.io.IOException;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.*;

@FunctionalInterface
public interface BulkFileSource {

    /** Each call returns a new channel owned by the subscribing transfer. */
    SeekableByteChannel open(String fileKey) throws IOException;

    static BulkFileSource local(Path directory) {
        return fileKey -> {
            // Local keys identify a single file in the configured directory. Never follow a link out of it.
            if (fileKey.equals(".") || fileKey.equals("..") || fileKey.contains("/") || fileKey.contains("\\") || fileKey.contains(":")) {
                throw new IllegalArgumentException("Invalid bulk file key");
            }

            Path file = directory.resolve(fileKey);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new NoSuchFileException(fileKey);
            }
            return Files.newByteChannel(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
        };
    }
}
