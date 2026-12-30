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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultType;

public class OracleValueHandler extends ValueHandler {

    public OracleValueHandler(DataSourceType dsType){
        super(dsType);
    }

    @Override
    public Object convertImportValue(String type, Object value) {
        String text = value.toString();
        if (text.isEmpty() && !"RAW".equals(type) && !"BLOB".equals(type)) {
            throw new IllegalArgumentException();
        }

        if (("DATE".equals(type) || "DATEV2".equals(type)) && text.length() > 10) {
            return LocalDateTime.parse(text.replace(' ', 'T'));
        }
        return null;
    }

    @Override
    public String fmtLiteral(Object value) {
        if (value instanceof LocalDate date) {
            return "DATE '" + date + "'";
        }

        if (value instanceof LocalDateTime timestamp) {
            return "TIMESTAMP '" + timestamp.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).replace('T', ' ') + "'";
        }

        if (value instanceof OffsetDateTime timestamp) {
            String local = timestamp.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).replace('T', ' ');
            String offset = timestamp.getOffset().getId().replace("Z", "+00:00");
            return "TIMESTAMP '" + local + " " + offset + "'";
        }
        return super.fmtLiteral(value);
    }

    @Override
    public String fmtLiteral(byte type, String data, String columnType) throws IOException {
        if (dsType != DataSourceType.Oracle && dsType != DataSourceType.ObForOracle) {
            return super.fmtLiteral(type, data, columnType);
        }
        return switch (type) {
            case ResultType.Date -> "DATE " + quoteExport(data);
            case ResultType.DateTimeZ, ResultType.DateTime -> "TIMESTAMP " + quoteExport(data);
            case ResultType.Bytes -> "HEXTORAW(" + quoteExport(data) + ")";
            case ResultType.Boolean -> Boolean.parseBoolean(data) ? "1" : "0";
            default -> super.fmtLiteral(type, data, columnType);
        };
    }

    @Override
    protected String fmtBinary(String hex) {
        return "HEXTORAW('" + hex + "')";
    }
}
