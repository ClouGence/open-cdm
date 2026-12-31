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
package com.clougence.clouddm.sdk.sql.value;

import java.io.IOException;

import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultType;

public class McValueHandler extends ValueHandler {

    public McValueHandler(){
        super(DataSourceType.MaxCompute);
    }

    @Override
    public String fmtLiteral(byte type, String data, String columnType) throws IOException {
        return switch (type) {
            case ResultType.Byte -> "CAST(" + data + " AS TINYINT)";
            case ResultType.Short -> "CAST(" + data + " AS SMALLINT)";
            case ResultType.Date -> "DATE " + quoteExport(data);
            case ResultType.Float -> "CAST(" + data + " AS FLOAT)";
            case ResultType.Bytes -> "UNHEX(" + quoteExport(data) + ")";
            case ResultType.Time, ResultType.TimeZ, ResultType.DateTimeZ, ResultType.DateTime -> "DATETIME " + quoteExport(data);
            default -> super.fmtLiteral(type, data, columnType);
        };
    }
}
