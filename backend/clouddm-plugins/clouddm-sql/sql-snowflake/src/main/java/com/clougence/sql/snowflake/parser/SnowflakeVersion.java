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
package com.clougence.sql.snowflake.parser;

/** Snowflake annual major release families supported by the SQL engine. */
public enum SnowflakeVersion {
    SNOWFLAKE_7(7),
    SNOWFLAKE_8(8),
    SNOWFLAKE_9(9),
    SNOWFLAKE_10(10);

    public static final SnowflakeVersion LATEST = values()[values().length - 1];

    private final int                    major;

    SnowflakeVersion(int major){
        this.major = major;
    }

    public static SnowflakeVersion parse(String version) {
        String value = version == null ? "" : version.trim();
        int end = 0;
        while (end < value.length() && Character.isDigit(value.charAt(end))) {
            end++;
        }
        if (end > 0) {
            try {
                int parsed = Integer.parseInt(value.substring(0, end));
                for (SnowflakeVersion candidate : values()) {
                    if (candidate.major == parsed) {
                        return candidate;
                    }
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return LATEST;
    }

    public int major() {
        return this.major;
    }

    public String versionString() {
        return Integer.toString(this.major);
    }
}
