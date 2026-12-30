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
package com.clougence.clouddm.component.dataimport.model;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

import com.clougence.clouddm.component.dataimport.reader.ImportFormat;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.Getter;

@Getter
public class ImportOptionsMO {
    private final ImportFormat         format;

    private final Map<String, Integer> sheetHeaders;

    @JsonCreator
    public ImportOptionsMO(@JsonProperty("format") ImportFormat format, @JsonProperty("sheetHeaders") Map<String, Integer> sheetHeaders){
        this.format = format;
        this.sheetHeaders = sheetHeaders == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(Map.copyOf(sheetHeaders)));
    }
}
