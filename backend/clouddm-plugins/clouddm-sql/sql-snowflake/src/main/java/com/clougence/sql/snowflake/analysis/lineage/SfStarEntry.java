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
package com.clougence.sql.snowflake.analysis.lineage;

import java.util.List;

import com.clougence.sql.common.analysis.lineage.model.LineageValue;

/** Mutable expanded column slot used while applying Snowflake * EXCLUDE / REPLACE / RENAME modifiers. */
final class SfStarEntry {

    private String             outputName;
    private final String       originalColumn;
    private final String       catalog;
    private final String       schema;
    private final String       qualifier;
    private List<LineageValue> replaceValues;

    SfStarEntry(String outputName, String originalColumn, String catalog, String schema, String qualifier){
        this.outputName = outputName;
        this.originalColumn = originalColumn;
        this.catalog = catalog;
        this.schema = schema;
        this.qualifier = qualifier;
    }

    String outputName() {
        return this.outputName;
    }

    void setOutputName(String outputName) {
        this.outputName = outputName;
    }

    String originalColumn() {
        return this.originalColumn;
    }

    String catalog() {
        return this.catalog;
    }

    String schema() {
        return this.schema;
    }

    String qualifier() {
        return this.qualifier;
    }

    List<LineageValue> replaceValues() {
        return this.replaceValues;
    }

    void setReplaceValues(List<LineageValue> replaceValues) {
        this.replaceValues = replaceValues;
    }
}
