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
package com.clougence.sql.snowflake.parser;

import java.util.Set;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.Parser;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.AbstractParseTreeVisitor;

import com.clougence.clouddm.sdk.sql.SqlParserParameters;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;
import com.clougence.dslpaser.antlr.DslProvider;
import com.clougence.dslpaser.parse.AntlrStatementParser;
import com.clougence.sql.common.parser.AbstractSplitAnalysisSpi;
import com.clougence.sql.snowflake.parser.antlr.SnowflakeParser;

public class SfSplitAnalysisSpi extends AbstractSplitAnalysisSpi {

    private final SnowflakeVersion version;

    public SfSplitAnalysisSpi(){
        this(SqlParserParameters.empty());
    }

    public SfSplitAnalysisSpi(SqlParserParameters parameters){
        SqlParserParameters safe = SqlParserParameters.nullToEmpty(parameters);
        this.version = SnowflakeVersion.parse(safe.version());
    }

    @Override
    protected DslProvider dslProvider() {
        return SfDslProvider.INSTANCE;
    }

    @Override
    protected AbstractParseTreeVisitor<SplitQueryType> splitVisitor() {
        return SfSplitVisitor.INSTANCE;
    }

    @Override
    protected Set<SplitQueryType> collectTypes(ParserRuleContext context, String script) {
        Set<SplitQueryType> types = SfSplitVisitor.INSTANCE.collectTypes((SnowflakeParser.SplitStatementContext) context);
        var lexer = dslProvider().createLexer(CharStreams.fromString(script));
        lexer.removeErrorListeners();
        SnowflakeParser parser = (SnowflakeParser) dslProvider().createParser(lexer);
        parser.removeErrorListeners();
        SnowflakeParser.StatementRootContext statement = parser.statementRoot();
        // Structural splitting also accepts statements beyond the strict analysis grammar.
        if (parser.getNumberOfSyntaxErrors() == 0) {
            SfSplitVisitor.INSTANCE.collectFunctionTypes(statement, types, this.version);
        }
        return types;
    }

    @Override
    protected void parseRoot(Parser parser) {
        ((SnowflakeParser) parser).splitRoot();
    }

    @Override
    protected boolean isStatementContext(ParserRuleContext context) {
        return context instanceof SnowflakeParser.SplitStatementContext && context.getParent() instanceof SnowflakeParser.SplitRootContext;
    }

    @Override
    protected boolean isStatementTerminated(Parser parser) {
        int next = parser.getTokenStream().LA(1);
        return next == SnowflakeParser.SEMI || next == Token.EOF;
    }

    @Override
    protected AntlrStatementParser statementParser() {
        return new SfStatementParser();
    }
}
