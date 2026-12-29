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
package com.clougence.clouddm.file.convert.sql.ds;

import com.clougence.clouddm.base.metadata.ds.ColMetaData;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultType;

public class OracleValueHandler extends DefaultValueHandler {

    public static final OracleValueHandler HANDLER = new OracleValueHandler();

    private OracleValueHandler(){
        super(DataSourceType.Oracle);
    }

    @Override
    public String literal(byte type, String data, ColMetaData colMeta) {
        return switch (type) {
            case ResultType.Date -> "DATE " + addQuotation(data);
            case ResultType.DateTimeZ, ResultType.DateTime -> "TIMESTAMP " + addQuotation(data);
            case ResultType.Bytes -> "HEXTORAW(" + addQuotation(data) + ")";
            case ResultType.Boolean -> Boolean.parseBoolean(data) ? "1" : "0";
            default -> super.literal(type, data, colMeta);
        };
    }
}
