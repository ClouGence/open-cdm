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
package com.clougence.clouddm.file.convert.config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import com.clougence.clouddm.base.metadata.ds.ColMetaData;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.JsonUtils;
import com.clougence.utils.StringUtils;

import lombok.Getter;

@Getter
public class ExportOption {

    private long               offset;
    private long               limit = -1;
    private List<ExportColumn> columns;

    // SQL INSERT options from the query console.
    private String             tableName;
    private DataSourceType     dataSourceType;
    private boolean            mergeInsert;
    private Long               valueSize;

    public static ExportOption parse(String json, ColMetaData[] metadata) throws IOException {
        ExportOption option = JsonUtils.toObj(json, ExportOption.class);
        if (option == null) {
            option = new ExportOption();
        }

        if (StringUtils.isBlank(option.tableName)) {
            option.tableName = "table_name";
        }

        if (CollectionUtils.isEmpty(option.columns)) {
            option.columns = new ArrayList<>(metadata.length);
            for (ColMetaData meta : metadata) {
                ExportColumn column = new ExportColumn();
                column.setColumnName(meta.getColumn());
                column.setExport(true);
                option.columns.add(column);
            }
        } else if (option.columns.size() != metadata.length) {
            throw new IOException("Export column count does not match result metadata");
        }

        return option;
    }
}
