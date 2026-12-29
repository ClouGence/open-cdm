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

public class DefaultValueHandler implements SqlValueHandler {

    private final DataSourceType dsType;

    public DefaultValueHandler(DataSourceType dsType){
        this.dsType = dsType;
    }

    protected String addQuotation(String value) {
        String escaped = value.replace("'", "''");
        switch (dsType) {
            case MySQL, MariaDB, TiDB, OceanBase, PolarDbMySQL, PolarDbX, AdbForMySQL, KingbaseESMySQL, GoldenDBMySQL, YashanDBMySQL, ClickHouse, Doris, StarRocks, SelectDB,
                    MaxCompute -> {
                escaped = escaped.replace("\\", "\\\\").replace("\0", "\\0").replace("\r", "\\r").replace("\n", "\\n").replace("\032", "\\Z");
            }
        }

        return "'" + escaped + "'";
    }

    @Override
    public String literal(byte type, String data, ColMetaData colMeta) {
        return switch (type) {
            case ResultType.Byte, ResultType.Short, ResultType.Integer, ResultType.Long, ResultType.BigInteger, ResultType.BigDecimal -> data;
            case ResultType.Boolean -> data.toUpperCase(java.util.Locale.ROOT);
            case ResultType.Float, ResultType.Double -> switch (data) {
                case "NaN", "Infinity", "-Infinity" -> addQuotation(data);
                default -> data;
            };
            case ResultType.Bytes -> switch (dsType) {
                case PostgreSQL, PolarDBPg, KingbaseESPostgreSQL, Greenplum, Cloudberry, GaussDB, GaussDBForOpenGauss, Hologres, CockroachDB, Halo ->
                    "decode('" + data + "','hex')";
                case ClickHouse, StarRocks, Doris, SelectDB -> "unhex('" + data + "')";
                default -> "X'" + data + "'";
            };
            default -> addQuotation(data);
        };
    }
}
