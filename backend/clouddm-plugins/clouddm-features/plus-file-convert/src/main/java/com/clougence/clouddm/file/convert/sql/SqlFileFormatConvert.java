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

import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.file.convert.AbstractResultFileFormatConvert;
import com.clougence.clouddm.file.convert.ResultExportRows;
import com.clougence.clouddm.file.convert.config.ExportColumn;
import com.clougence.clouddm.file.convert.config.ExportOption;
import com.clougence.clouddm.file.convert.i18n.ConvertI18nKeys;
import com.clougence.clouddm.sdk.execute.resultset.file.ResultType;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.service.config.ConfigService;
import com.clougence.clouddm.sdk.service.execute.SessionService;
import com.clougence.clouddm.sdk.sql.value.ValueHandler;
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
        ValueHandler handler = ValueHandler.forType(dsType);

        StringJoiner header = new StringJoiner(",");
        for (ExportColumn column : option.getColumns()) {
            if (column.isExport()) {
                header.add(formatIdentifier(dialect, column.getColumnName(), false));
            }
        }

        String source = query.getResultConf().isFileOnly() ? rows.sourceTable() : null;
        String table = source == null ? formatIdentifier(dialect, option.getTableName(), true) : formatIdentifier(dialect, source, false);
        String insert = "INSERT INTO " + table + " (" + header + ") VALUES ";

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

        writeInserts(writer, rows, option.getColumns(), handler, insert, batchSize);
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

    private void writeInserts(Writer writer, ResultExportRows rows, List<ExportColumn> columns, ValueHandler handler, String insert, long batchSize) throws IOException {
        // Stream tuples even for merged INSERTs so the batch size never determines memory usage.
        long batchLength = 0;
        while (rows.next()) {
            if (batchLength == 0) {
                writer.write(insert);
            } else {
                writer.write(',');
            }

            writer.write('(');
            boolean first = true;
            for (int i = 0; i < columns.size(); i++) {
                if (!columns.get(i).isExport()) {
                    continue;
                }

                if (!first) {
                    writer.write(',');
                }

                first = false;
                String literal = literal(rows, i, handler);
                writer.write(literal);
                batchLength += literal.length();
            }

            writer.write(')');
            if (batchLength >= batchSize) {
                writer.write(";\n");
                batchLength = 0;
            }
        }

        if (batchLength > 0) {
            writer.write(";\n");
        }
    }

    private String literal(ResultExportRows rows, int index, ValueHandler handler) throws IOException {
        String data = rows.getValues().get(index);
        if (data == null) {
            return "NULL";
        }

        byte type = rows.getTypes()[index];
        if (type == ResultType.JsonDoc) {
            type = ResultType.String;
        }

        String columnType = rows.getMasked().get(index) ? null : rows.columnType(index);
        return handler.fmtLiteral(type, data, columnType);
    }
}
