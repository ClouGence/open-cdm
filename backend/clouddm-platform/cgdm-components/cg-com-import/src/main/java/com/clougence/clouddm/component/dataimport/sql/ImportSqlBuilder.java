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
package com.clougence.clouddm.component.dataimport.sql;

import java.io.IOException;
import java.io.Writer;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

import com.clougence.clouddm.component.dataimport.reader.ImportRowConsumer;
import com.clougence.clouddm.sdk.sql.value.ValueHandler;
import com.clougence.schema.dialect.Dialect;

public class ImportSqlBuilder implements ImportRowConsumer {
    private final Dialect      dialect;

    private final ValueHandler handler;

    private final String       table;

    private final Writer       writer;

    private final int          rowsPerStatement;

    private String             prefix;

    private int                statementRows;

    public ImportSqlBuilder(List<String> levels, String table, Dialect dialect, ValueHandler handler, Writer writer, int rowsPerStatement){
        if (rowsPerStatement <= 0) {
            throw new IllegalArgumentException("Rows per statement must be positive");
        }

        this.rowsPerStatement = dialect.supportsMultiRowInsert() ? rowsPerStatement : 1;
        this.dialect = dialect;
        this.handler = handler;
        this.table = dialect.fmtTableName(levels, table);
        this.writer = writer;
    }

    @Override
    public void accept(long row, long sourceRow, Map<String, Object> values) throws IOException {
        if (row == 1) {
            StringJoiner fields = new StringJoiner(", ");
            for (String column : values.keySet()) {
                fields.add(dialect.fmtName(true, column));
            }

            prefix = "INSERT INTO " + table + " (" + fields + ") VALUES" + (rowsPerStatement == 1 ? " " : "\n");
        }

        if (statementRows == rowsPerStatement) {
            writer.write(";\n");
            statementRows = 0;
        }

        if (statementRows == 0) {
            writer.write(prefix);
        } else {
            writer.write(",\n");
        }

        StringJoiner literals = new StringJoiner(", ", "(", ")");
        for (Object value : values.values()) {
            literals.add(handler.fmtLiteral(value));
        }

        writer.write(literals.toString());
        statementRows++;
    }
}
