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

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

import com.clougence.adapter.snowflake.SfSqlValues;
import com.clougence.adapter.snowflake.SfTypes;
import com.clougence.clouddm.base.metadata.ds.ColMetaData;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.file.convert.AbstractResultFileFormatConvert;
import com.clougence.clouddm.file.convert.ResultExportRows;
import com.clougence.clouddm.file.convert.config.ExportColumn;
import com.clougence.clouddm.file.convert.config.ExportOption;
import com.clougence.clouddm.file.convert.i18n.ConvertI18nKeys;
import com.clougence.clouddm.file.convert.sql.ds.*;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultType;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.service.config.ConfigService;
import com.clougence.clouddm.sdk.service.execute.SessionService;
import com.clougence.schema.dialect.Dialect;
import com.clougence.utils.format.WellKnowFormat;

public class SqlFileFormatConvert extends AbstractResultFileFormatConvert {

    private static final List<DataSourceType> SINGLE_INSERT = List.of(DataSourceType.Oracle, DataSourceType.ObForOracle, DataSourceType.Hana);

    private final ConfigService               configService;

    public SqlFileFormatConvert(SessionService service, ConfigService configService){
        super(service);
        this.configService = configService;
    }

    @Override
    public String name() {
        return "application/sql";
    }

    @Override
    public String extension() {
        return "sql";
    }

    @Override
    public String descriptionI18n() {
        return ConvertI18nKeys.FORMAT_RESULT_SET_TO_SQL_DESC;
    }

    @Override
    public String iconName() {
        return "icon-v2-FileSql";
    }

    @Override
    public Map<String, Object> getOption() {
        return Map.of("unsupportedDataSource", List.of(DataSourceType.Redis, DataSourceType.MongoDB), "unsupportedMergeInsert", SINGLE_INSERT);
    }

    @Override
    protected void writeRows(OutputStream output, ResultExportRows rows, ExportOption option) throws IOException {
        Writer writer = new BufferedWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
        QueryRequest query = rows.getQuery();
        DataSourceType dsType = option.getDataSourceType();
        if (dsType == null) {
            dsType = Objects.requireNonNullElse(query.getDsType(), DataSourceType.MySQL);
        }

        Dialect dialect = configService.findDialectByDsType(dsType);
        SqlValueHandler handler = switch (dsType) {
            case Hana -> HanaValueHandler.HANDLER;
            case Oracle, ObForOracle -> OracleValueHandler.HANDLER;
            case SQLServer -> SqlServerValueHandler.HANDLER;
            case MaxCompute -> McValueHandler.HANDLER;
            case Snowflake -> SnowflakeValueHandler.HANDLER;
            default -> new DefaultValueHandler(dsType);
        };

        StringJoiner header = new StringJoiner(",");
        for (ExportColumn column : option.getColumns()) {
            if (column.isExport()) {
                header.add(formatIdentifier(dialect, column.getColumnName(), false));
            }
        }

        String table = formatIdentifier(dialect, option.getTableName(), true);
        boolean selectInsert = requiresSelectInsert(dsType, option.getColumns(), rows.getMetadata());
        String insert;
        if (selectInsert) {
            insert = "INSERT INTO " + table + " (" + header + ") SELECT ";
        } else {
            insert = "INSERT INTO " + table + " (" + header + ") VALUES ";
        }

        writer.write("/*");
        if (query.getRequestTime() != null) {
            writer.write("\n  Execute Time : " + WellKnowFormat.WKF_DATE_TIME24_S3.format(query.getRequestTime()));
        }

        writer.write("\n  Current Time : " + WellKnowFormat.WKF_DATE_TIME24_S3.format(new Date()));
        if (!query.isUsingValueProcess() && query.getQueryBody() != null) {
            writer.write("\n  SQL Command  : " + query.getQueryBody().replace("/*", "/ *").replace("*/", "* /"));
        }

        writer.write("\n*/\n");

        long batchSize = 0;
        if (option.isMergeInsert() && !SINGLE_INSERT.contains(dsType) && option.getValueSize() != null && option.getValueSize() > 0) {
            batchSize = Math.multiplyExact(option.getValueSize(), 1024L * 1024);
        }

        writeInserts(writer, rows, option.getColumns(), handler, insert, selectInsert, batchSize);
        writer.flush();
    }

    private String formatIdentifier(Dialect dialect, String name, boolean table) {
        // Some double-quote dialects delimit identifiers without escaping embedded quotes.
        if ("\"".equals(dialect.rightQualifier()) && name.contains("\"")) {
            return "\"" + name.replace("\"", "\"\"") + "\"";
        }

        if (table) {
            return dialect.fmtTableName(false, null, null, name);
        }

        return dialect.fmtName(true, name);
    }

    private void writeInserts(Writer writer, ResultExportRows rows, List<ExportColumn> columns, SqlValueHandler handler, String insert, boolean selectInsert, long batchSize)
            throws IOException {
        // Stream tuples even for merged INSERTs so the batch size never determines memory usage.
        long batchLength = 0;
        ColMetaData[] metadata = rows.getMetadata();
        while (rows.next()) {
            if (batchLength == 0) {
                writer.write(insert);
            } else if (selectInsert) {
                writer.write(" UNION ALL SELECT ");
            } else {
                writer.write(',');
            }

            if (!selectInsert) {
                writer.write('(');
            }
            boolean first = true;
            for (int i = 0; i < columns.size(); i++) {
                if (!columns.get(i).isExport()) {
                    continue;
                }

                if (!first) {
                    writer.write(',');
                }

                first = false;
                String data = rows.getValues().get(i);
                byte type = rows.getTypes()[i];
                if (type == ResultType.JsonDoc) {
                    type = ResultType.String;
                }

                // Omit source column metadata for masked values so dialect handlers emit plain string literals.
                ColMetaData colMeta = null;
                if (!rows.getMasked().get(i) && metadata != null && i < metadata.length) {
                    colMeta = metadata[i];
                }

                String literal;
                if (data == null) {
                    literal = "NULL";
                } else {
                    literal = handler.literal(type, data, colMeta);
                }
                writer.write(literal);
                batchLength += literal.length();
            }

            if (!selectInsert) {
                writer.write(')');
            }
            if (batchLength >= batchSize) {
                writer.write(";\n");
                batchLength = 0;
            }
        }

        if (batchLength > 0) {
            writer.write(";\n");
        }
    }

    private static boolean requiresSelectInsert(DataSourceType dsType, List<ExportColumn> columns, ColMetaData[] metadata) {
        if (dsType != DataSourceType.Snowflake || metadata == null) {
            return false;
        }
        int count = Math.min(columns.size(), metadata.length);
        for (int i = 0; i < count; i++) {
            if (!columns.get(i).isExport()) {
                continue;
            }
            SfTypes sfType = SnowflakeValueHandler.resolveSnowflakeType(metadata[i]);
            if (SfSqlValues.requiresSelectInsert(sfType)) {
                return true;
            }
        }
        return false;
    }
}
