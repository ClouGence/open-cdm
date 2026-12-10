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
package com.clougence.clouddm.console.web.util;

import com.fasterxml.jackson.core.io.CharTypes;

public final class SqlAuditText {

    private static final String TRUNCATION_SUFFIX  = "...";
    private static final int[]  JSON_ASCII_ESCAPES = CharTypes.get7BitOutputEscapes();

    private SqlAuditText(){
    }

    public static String truncateUtf8(String text, int maxBytes) {
        return truncate(text, maxBytes, null);
    }

    /** Limits the UTF-8 bytes of the JSON string content, excluding the surrounding quotes. */
    public static String truncateJsonString(String text, int maxBytes) {
        return truncate(text, maxBytes, JSON_ASCII_ESCAPES);
    }

    private static String truncate(String text, int maxBytes, int[] asciiEscapes) {
        if (text == null || text.length() <= maxBytes / (asciiEscapes == null ? 3 : 6)) {
            return text;
        }

        int remaining = maxBytes;
        int end = 0;
        int endWithSuffix = 0;
        while (end < text.length()) {
            int codePoint = text.codePointAt(end);
            int size = encodedSize(codePoint, asciiEscapes);
            if (size > remaining) {
                break;
            }
            remaining -= size;
            end += Character.charCount(codePoint);
            if (remaining >= TRUNCATION_SUFFIX.length()) {
                endWithSuffix = end;
            }
        }

        if (end == text.length()) {
            return text;
        }

        if (maxBytes < TRUNCATION_SUFFIX.length()) {
            return "";
        }
        return text.substring(0, endWithSuffix) + TRUNCATION_SUFFIX;
    }

    private static int encodedSize(int codePoint, int[] asciiEscapes) {
        if (codePoint <= 0x7f) {
            if (asciiEscapes != null && asciiEscapes[codePoint] != 0) {
                return asciiEscapes[codePoint] < 0 ? 6 : 2;
            }
            return 1;
        }

        if (codePoint <= 0x7ff) {
            return 2;
        }

        if (codePoint <= 0xffff) {
            return 3;
        }
        return 4;
    }
}
