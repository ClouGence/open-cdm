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
package com.clougence.clouddm.console.web.model.vo.editor.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.clougence.clouddm.sdk.ui.editor.data.DataEditorMode;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

import lombok.Getter;
import lombok.Setter;

@Setter
@Getter
public class DataEditorResultVO {

    private String                    catalog;

    private String                    schema;

    private String                    table;

    private DataEditorMode            editorMode    = DataEditorMode.RDB;

    private List<DataEditorColumnVO>  columnList    = new ArrayList<>();

    @JsonInclude()
    private List<Map<String, Object>> resultSet     = new ArrayList<>();

    @JsonInclude()
    private List<Map<String, Long>>   resultSetMore = new ArrayList<>();

    private boolean                   readOnly;

    private Integer                   offset;

    private Integer                   pageSize;

    private Integer                   maxPageSize;

    private String                    resultId;

    private Boolean                   hasNext;

    private Boolean                   isFirst;

    @JsonIgnore
    private Boolean                   executeSuccess;

    @JsonIgnore
    private String                    message;
}
