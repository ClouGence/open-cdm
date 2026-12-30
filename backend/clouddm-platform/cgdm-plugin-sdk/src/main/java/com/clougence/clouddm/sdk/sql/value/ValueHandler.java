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
import java.util.HexFormat;
import java.util.Locale;

import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultType;

public class ValueHandler {

    protected final DataSourceType dsType;

    protected ValueHandler(DataSourceType dsType){
        this.dsType = dsType;
    }

    public static ValueHandler forType(DataSourceType dsType) {
        return switch (dsType) {
            case MySQL, MariaDB, TiDB, OceanBase, PolarDbMySQL, PolarDbX, AdbForMySQL, KingbaseESMySQL, GoldenDBMySQL, YashanDBMySQL, Doris, StarRocks, SelectDB, GreptimeDB ->
                new MySqlValueHandler(dsType);
            case PostgreSQL, PolarDBPg, KingbaseESPostgreSQL, Greenplum, Cloudberry, GaussDB, GaussDBForOpenGauss, Hologres, CockroachDB, Halo -> new PostgreValueHandler(dsType);
            case Oracle, ObForOracle, KingbaseESOracle, GoldenDBOracle, YashanDBOracle -> new OracleValueHandler(dsType);
            case SQLServer, KingbaseESSQLServer -> new SqlServerValueHandler(dsType);
            case Hana -> new HanaValueHandler();
            case MaxCompute -> new McValueHandler();
            default -> new ValueHandler(dsType);
        };
    }

    /** Return null to use standard conversion for this non-null source value. */
    public Object convertImportValue(String type, Object value) {
        return null;
    }

    /** Render a converted import value. */
    public String fmtLiteral(Object value) {
        if (value == null) {
            return "NULL";
        } else if (value instanceof Number) {
            return value.toString();
        } else if (value instanceof Boolean flag) {
            return flag ? "1" : "0";
        } else if (value instanceof byte[] bytes) {
            return fmtBinary(HexFormat.of().formatHex(bytes));
        }
        return quote(value.toString());
    }

    /** Render a non-null result cell. Masked cells omit the original column type. */
    public String fmtLiteral(byte type, String data, String columnType) throws IOException {
        return switch (type) {
            case ResultType.Byte, ResultType.Short, ResultType.Integer, ResultType.Long, ResultType.BigInteger, ResultType.BigDecimal -> data;
            case ResultType.Boolean -> data.toUpperCase(Locale.ROOT);
            case ResultType.Float, ResultType.Double -> switch (data) {
                case "NaN", "Infinity", "-Infinity" -> quoteExport(data);
                default -> data;
            };
            case ResultType.Bytes -> switch (dsType) {
                case ClickHouse, StarRocks, Doris, SelectDB -> "unhex('" + data + "')";
                case KingbaseESOracle, GoldenDBOracle, YashanDBOracle, KingbaseESSQLServer -> "X'" + data + "'";
                default -> fmtBinary(data);
            };
            default -> quoteExport(data);
        };
    }

    protected String fmtBinary(String hex) {
        return "X'" + hex + "'";
    }

    protected String quote(String value) {
        return usesBackslashEscapes() ? SqlLiterals.quoteBackslash(value) : SqlLiterals.quote(value);
    }

    protected String quoteExport(String value) {
        if (dsType == DataSourceType.GreptimeDB || !usesBackslashEscapes()) {
            return SqlLiterals.quote(value);
        }
        return SqlLiterals.quoteBackslash(value).replace("\r", "\\r").replace("\n", "\\n").replace("\032", "\\Z");
    }

    protected boolean usesBackslashEscapes() {
        return dsType == DataSourceType.ClickHouse || dsType == DataSourceType.MaxCompute;
    }
}
