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

import java.util.List;
import java.util.Map;

import lombok.Getter;

@Getter
public class ImportReportMO {
    private final List<String>      columns;

    private final long              rowCount;

    private final Map<String, Long> sheetRows;

    private final List<String>      hiddenSheets;

    private final long              hiddenRows;

    public ImportReportMO(List<String> columns, long rowCount, Map<String, Long> sheetRows, List<String> hiddenSheets, long hiddenRows){
        this.columns = columns;
        this.rowCount = rowCount;
        this.sheetRows = sheetRows;
        this.hiddenSheets = hiddenSheets;
        this.hiddenRows = hiddenRows;
    }
}
