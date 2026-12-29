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
package com.clougence.clouddm.sdk.service.ddl;

import java.util.*;

import com.clougence.clouddm.sdk.execute.resultset.echo.*;
import com.clougence.clouddm.sdk.execute.session.MessageLevel;

/**
 * Collects the streamed results of one query into rows keyed by column name, the shape {@link DdlExecSqlRunner} returns.
 */
public class DdlExecResultRows {

    /**
     * Display width to ask for when the query of a plugin is run. The platform cuts a value to the display width of
     * the query grid, which leaves nothing of the value when the query carries no width at all.
     */
    public static final int COMPLETE_VALUE_CHARS = 1_000_000;

    private DdlExecResultRows(){
    }

    public static List<Map<String, Object>> toRows(List<Result> results) {
        List<Map<String, Object>> rows = new ArrayList<>();
        List<String> columns = Collections.emptyList();
        for (Result result : results) {
            if (result instanceof ResultSetMeta) {
                columns = ((ResultSetMeta) result).getColumnList();
            } else if (result instanceof ResultSet) {
                ResultSet set = (ResultSet) result;
                // The platform stops echoing rows of a large result and keeps the rest in a cache file instead.
                if (set.getFetchCount() > set.getRowSet().size()) {
                    throw new IllegalStateException("The query returned more rows than a DDL execution plugin can read.");
                }

                for (ResultSetRow row : set.getRowSet()) {
                    List<ResultSetValue> values = row.getData();
                    Map<String, Object> rowMap = new LinkedHashMap<>();
                    for (int index = 0; index < columns.size() && index < values.size(); index++) {
                        ResultSetValue value = values.get(index);
                        if (value.isError() || value.isMask() || !value.isComplete() || value.getMoreSize() > 0) {
                            throw new IllegalStateException("DDL metadata is incomplete or masked for column " + columns.get(index));
                        }

                        rowMap.put(columns.get(index), value.getValue());
                    }

                    rows.add(rowMap);
                }
            } else if (result instanceof ResultMessage && ((ResultMessage) result).getLevel() == MessageLevel.Error) {
                throw new IllegalStateException(((ResultMessage) result).getMessage());
            }
        }

        return rows;
    }
}
