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
package com.clougence.clouddm.file.convert.sql;

import java.util.ArrayList;
import java.util.List;

import com.clougence.clouddm.file.convert.config.sql.SqlOption;

import lombok.Getter;

@Getter
public class SqlRowData {

    private List<String> rowData     = new ArrayList<>();
    private List<Byte>   entityTypes = new ArrayList<>();

    public void addData(String rowData, byte entityType) {
        this.rowData.add(rowData);
        this.entityTypes.add(entityType);
    }

    public String toString(List<SqlOption.ColumnOption> options) {
        StringBuilder sb = new StringBuilder("(");
        for (int i = 0; i < rowData.size(); i++) {
            if (options.get(i).isExport()) {
                sb.append(rowData.get(i)).append(",");
            }
        }
        sb.deleteCharAt(sb.length() - 1);
        sb.append(")");
        return sb.toString();
    }

    public String toSelectValues(List<SqlOption.ColumnOption> options) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rowData.size(); i++) {
            if (options.get(i).isExport()) {
                if (sb.length() > 0) {
                    sb.append(",");
                }
                sb.append(rowData.get(i));
            }
        }
        return sb.toString();
    }
}
