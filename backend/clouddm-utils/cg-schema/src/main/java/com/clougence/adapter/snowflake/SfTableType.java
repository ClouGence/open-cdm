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
package com.clougence.adapter.snowflake;

import com.clougence.schema.metadata.TableType;

/** Snowflake table categories returned by SHOW TABLES metadata. */
public enum SfTableType implements TableType {

    TABLE("TABLE"),
    TRANSIENT("TRANSIENT"),
    TEMPORARY("TEMPORARY"),
    EXTERNAL("EXTERNAL"),
    HYBRID("HYBRID"),
    DYNAMIC("DYNAMIC"),
    ICEBERG("ICEBERG"),
    EVENT("EVENT");

    private final String typeName;

    SfTableType(String typeName){
        this.typeName = typeName;
    }

    @Override
    public String getTypeName() { return this.typeName; }

    public static SfTableType valueOfCode(String code) {
        if (code == null) {
            return null;
        }
        String trimmed = code.trim();
        for (SfTableType tableType : SfTableType.values()) {
            if (tableType.typeName.equalsIgnoreCase(trimmed)) {
                return tableType;
            }
        }
        return null;
    }
}
