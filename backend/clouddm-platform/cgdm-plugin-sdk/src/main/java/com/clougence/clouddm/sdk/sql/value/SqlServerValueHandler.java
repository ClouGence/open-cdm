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

public class SqlServerValueHandler extends ValueHandler {

    public SqlServerValueHandler(DataSourceType dsType){
        super(dsType);
    }

    @Override
    public String fmtLiteral(Object value) {
        if (value instanceof String text) {
            return "N" + quote(text);
        }
        return super.fmtLiteral(value);
    }

    @Override
    public String fmtLiteral(byte type, String data, String columnType) throws IOException {
        if (dsType != DataSourceType.SQLServer) {
            return super.fmtLiteral(type, data, columnType);
        }
        return switch (type) {
            case ResultType.Date, ResultType.Time, ResultType.TimeZ, ResultType.DateTimeZ, ResultType.DateTime, ResultType.String -> "N" + quoteExport(data);
            case ResultType.Bytes -> fmtBinary(data);
            case ResultType.Boolean -> Boolean.parseBoolean(data) ? "1" : "0";
            default -> super.fmtLiteral(type, data, columnType);
        };
    }

    @Override
    protected String fmtBinary(String hex) {
        return "0x" + hex;
    }
}
