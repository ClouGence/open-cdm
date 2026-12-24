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
package com.clougence.sql.mysql.analysis.behavior;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorAnalysisSpi;
import com.clougence.clouddm.sdk.sql.analysis.behavior.StatementBehavior;
import com.clougence.clouddm.sdk.sql.analysis.security.ContextInfo;
import com.clougence.dslpaser.antlr.AntlerSyntaxException;
import com.clougence.dslpaser.antlr.DslHelper;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.sql.mysql.analysis.reference.MySqlResourceRegistry;
import com.clougence.sql.mysql.parser.MyDslProvider;
import com.clougence.sql.mysql.parser.MySplitAnalysisSpi;
import com.clougence.sql.mysql.parser.MySqlParserConfig;

public class MyBehaviorAnalysisSpi implements BehaviorAnalysisSpi {

    private final MyDslProvider         provider;
    private final MySqlResourceRegistry resources;
    private final MySplitAnalysisSpi    splitter;

    public MyBehaviorAnalysisSpi(MySqlParserConfig config){
        this.provider = new MyDslProvider(config);
        if (config.isMariaDb()) {
            this.resources = new MySqlResourceRegistry(config);
        } else {
            this.resources = MySqlResourceRegistry.instance();
        }

        this.splitter = new MySplitAnalysisSpi(this.provider);
    }

    @Override
    public Stream<StatementBehavior> analysisBehaviorStream(Reader queryReader, Map<UmiTypes, Object> levels, int baseLine, int baseColumn) {
        var scripts = this.splitter.splitScriptStream(queryReader, List.of(), baseLine, baseColumn);
        return scripts.flatMap(script -> {
            StringReader reader = new StringReader(script.getScript());
            int codeLine = script.getBodyStartCodeLine();
            int codeColumn = script.getBodyStartCodeColumn();

            return analyzeStatement(reader, levels, codeLine, codeColumn).stream();
        }).onClose(scripts::close);
    }

    @Override
    public Stream<StatementBehavior> analysisStatementWithContextStream(Reader reader, ContextInfo context, int baseLine, int baseColumn) {
        String statement = readAll(reader);
        try {
            return analyzeStatement(new StringReader(statement), context.getLevelsParam(), baseLine, baseColumn).stream();
        } catch (AntlerSyntaxException e) {
            // The splitter reports the position in the script, not in the statement.
            return analysisBehaviorStream(new StringReader(statement), context.getLevelsParam(), baseLine, baseColumn);
        }
    }

    private static String readAll(Reader reader) {
        StringWriter text = new StringWriter();
        try {
            reader.transferTo(text);
        } catch (IOException e) {
            throw new UncheckedIOException("read SQL statement failed", e);
        }
        return text.toString();
    }

    private List<StatementBehavior> analyzeStatement(Reader queryReader, Map<UmiTypes, Object> levels, int baseLine, int baseColumn) {

        MyBehaviorParserVisitor[] holder = new MyBehaviorParserVisitor[1];
        DslHelper.doVisitor(provider, queryReader, (lexer, parser) -> {
            holder[0] = new MyBehaviorParserVisitor(parser, provider, levels, baseLine, baseColumn, resources);
            return holder[0];
        });
        return holder[0].behaviors();
    }
}
