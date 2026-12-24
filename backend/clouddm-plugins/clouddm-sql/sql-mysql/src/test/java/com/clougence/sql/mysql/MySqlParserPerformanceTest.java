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
package com.clougence.sql.mysql;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.Lexer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.UnbufferedCharStream;
import org.antlr.v4.runtime.atn.ParserATNSimulator;
import org.antlr.v4.runtime.tree.AbstractParseTreeVisitor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import com.clougence.dslpaser.antlr.DslHelper;
import com.clougence.sql.mysql.parser.MyDslProvider;
import com.clougence.sql.mysql.parser.MySqlParserConfig;
import com.clougence.sql.mysql.parser.MySqlParserConfig.Feature;
import com.clougence.sql.mysql.parser.antlr.MySqlLexer;

/** Guards the properties that keep parsing fast, and the results that depend on the same code. */
public class MySqlParserPerformanceTest {

    @Test
    public void lexerCachesItsStartState() {
        Lexer lexer = new MyDslProvider(MySqlParserConfig.unknownSqlMode(null)).createLexer(CharStreams.fromString("SELECT 1"));
        lexer.nextToken();
        Assertions.assertNotNull(lexer.getInterpreter().getDFA(Lexer.DEFAULT_MODE).s0, "a lexer rule starts with a predicate, so every token visits every rule again");
    }

    @Test
    public void predicatesAfterTheFirstCharacterKeepTheirMeaning() {
        MySqlParserConfig unknown = MySqlParserConfig.unknownSqlMode(null);
        MySqlParserConfig plain = known(Set.of());
        MySqlParserConfig ansi = known(EnumSet.of(Feature.ANSI_QUOTES, Feature.PIPES_AS_CONCAT));
        MySqlParserConfig noEscapes = known(EnumSet.of(Feature.NO_BACKSLASH_ESCAPES));

        Assertions.assertEquals(List.of(MySqlLexer.PIPES_AMBIGUOUS), types(unknown, "||"));
        Assertions.assertEquals(List.of(MySqlLexer.PIPES_LOGICAL_OR), types(plain, "||"));
        Assertions.assertEquals(List.of(MySqlLexer.PIPES_CONCAT), types(ansi, "||"));
        Assertions.assertEquals(List.of(MySqlLexer.DOUBLE_QUOTE_AMBIGUOUS), types(unknown, "\"a\""));
        Assertions.assertEquals(List.of(MySqlLexer.DOUBLE_QUOTE_STRING_LITERAL), types(plain, "\"a\""));
        Assertions.assertEquals(List.of(MySqlLexer.DOUBLE_QUOTE_ID), types(ansi, "\"a\""));
        Assertions.assertEquals(List.of(MySqlLexer.STRING_LITERAL), types(plain, "'a\\' b'"));
        Assertions.assertEquals(List.of(MySqlLexer.STRING_LITERAL, MySqlLexer.ID), types(noEscapes, "'a\\' b"));

        // A dot right after an identifier separates names; elsewhere it starts a number.
        Assertions.assertEquals(List.of(MySqlLexer.REAL_LITERAL), types(plain, ".5"));
        Assertions.assertEquals(List.of(MySqlLexer.ID, MySqlLexer.REAL_LITERAL), types(plain, "t .5"));
        Assertions.assertEquals(List.of(MySqlLexer.ID, MySqlLexer.DOT, MySqlLexer.DECIMAL_LITERAL), types(plain, "t.5"));
        Assertions.assertEquals(List.of(MySqlLexer.REVERSE_QUOTE_ID, MySqlLexer.DOT, MySqlLexer.DECIMAL_LITERAL), types(plain, "`t`.5"));
    }

    @Test
    public void statementAnalysisReusesThePredictionCache() {
        Assertions.assertSame(parseAndGetInterpreter("SELECT a FROM t1").decisionToDFA, parseAndGetInterpreter("SELECT b FROM t2").decisionToDFA);
    }

    private static ParserATNSimulator parseAndGetInterpreter(String sql) {
        ParserATNSimulator[] interpreter = new ParserATNSimulator[1];
        DslHelper.doVisitor(new MyDslProvider(MySqlParserConfig.unknownSqlMode(null)), new StringReader(sql), (lexer, parser) -> new AbstractParseTreeVisitor<Void>() {

            @Override
            public Void visit(org.antlr.v4.runtime.tree.ParseTree tree) {
                interpreter[0] = parser.getInterpreter();
                return null;
            }
        });
        return interpreter[0];
    }

    private static MySqlParserConfig known(Set<Feature> features) {
        return MySqlParserConfig.of("8.4.10", null, null, true, features);
    }

    private static List<Integer> types(MySqlParserConfig config, String sql) {
        List<Integer> buffered = types(new MyDslProvider(config).createLexer(CharStreams.fromString(sql)));
        Lexer streaming = new MyDslProvider(config).createLexer(new UnbufferedCharStream(new StringReader(sql)));
        streaming.setTokenFactory(new org.antlr.v4.runtime.CommonTokenFactory(true));
        Assertions.assertEquals(buffered, types(streaming));
        return buffered;
    }

    private static List<Integer> types(Lexer lexer) {
        List<Integer> types = new ArrayList<>();
        for (Token token = lexer.nextToken(); token.getType() != Token.EOF; token = lexer.nextToken()) {
            if (token.getChannel() == Token.DEFAULT_CHANNEL) {
                types.add(token.getType());
            }
        }
        return types;
    }
}
