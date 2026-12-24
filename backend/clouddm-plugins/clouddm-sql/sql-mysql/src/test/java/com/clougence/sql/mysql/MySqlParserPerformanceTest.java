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
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.Lexer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.UnbufferedCharStream;
import org.antlr.v4.runtime.atn.ParserATNSimulator;
import org.antlr.v4.runtime.tree.AbstractParseTreeVisitor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import com.clougence.clouddm.sdk.sql.analysis.security.ContextInfo;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;
import com.clougence.clouddm.sdk.sql.parser.SplitScript;
import com.clougence.dslpaser.antlr.AntlerSyntaxException;
import com.clougence.dslpaser.antlr.DslHelper;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.sql.mysql.analysis.behavior.MyBehaviorAnalysisSpi;
import com.clougence.sql.mysql.parser.MyDslProvider;
import com.clougence.sql.mysql.parser.MySplitAnalysisSpi;
import com.clougence.sql.mysql.parser.MySqlParserConfig;
import com.clougence.sql.mysql.parser.MySqlParserConfig.Feature;
import com.clougence.sql.mysql.parser.antlr.MySqlLexer;
import com.fasterxml.jackson.databind.ObjectMapper;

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

    @Test
    public void everyRoutineSeesOnlyItsOwnLocalNames() {
        String script = """
                CREATE PROCEDURE p1(IN a INT) BEGIN DECLARE x INT; SET x = 1; SET a = 2; SET autocommit = 0; END;
                CREATE PROCEDURE p2() BEGIN DECLARE y INT; SET y = 1; SET x = 2; END;
                """;
        MySqlParserConfig config = MySqlParserConfig.unknownSqlMode(null);
        List<List<Set<SplitQueryType>>> setTypes = new ArrayList<>();
        try (Stream<SplitScript> scripts = new MySplitAnalysisSpi(new MyDslProvider(config)).splitScriptStream(new StringReader(script), List.of(), 1, 0)) {
            scripts.forEach(statement -> {
                List<Set<SplitQueryType>> types = new ArrayList<>();
                collectSets(statement, types);
                setTypes.add(types);
            });
        }
        // The splitter lists each type once, so a SET of a local name hides behind its DECLARE.
        List<Set<SplitQueryType>> setting = List.of(Set.of(SplitQueryType.SESSION_SETTING_WRITE));
        Assertions.assertEquals(List.of(setting, setting), setTypes);

        try (var behaviors = new MyBehaviorAnalysisSpi(config).analysisBehaviorStream(new StringReader(script), Map.of(), 1, 0)) {
            List<Integer> relations = behaviors.map(behavior -> behavior.getRelations().size()).toList();
            Assertions.assertEquals(List.of(2, 2), relations, "one relation for the procedure and one for the setting");
        }
    }

    @Test
    public void aSplitStatementGivesTheSameBehaviorsWithoutASecondSplit() throws Exception {
        String script = """
                -- leading comment; with a semicolon
                INSERT INTO t (a, b) VALUES (1, 'x;y'), (2, 'it''s');
                  /* block */ UPDATE s.t SET a = 1 WHERE b = "q;"; SELECT a FROM t1 JOIN t2 USING (id);
                /*!80000 CREATE TABLE c (id INT) */;
                CREATE PROCEDURE p(IN a INT) BEGIN DECLARE x INT; SET x = 1; DELETE FROM t WHERE id = a; END;
                GRANT SELECT ON d.* TO 'u'@'%'; SELECT 'a\\'; DROP TABLE a, b
                """;
        MySqlParserConfig config = MySqlParserConfig.unknownSqlMode(null);
        MyBehaviorAnalysisSpi spi = new MyBehaviorAnalysisSpi(config);
        ContextInfo context = ContextInfo.builder().levelsParam(Map.of(UmiTypes.Schema, "d")).build();
        ObjectMapper json = new ObjectMapper();
        List<SplitScript> statements;
        try (Stream<SplitScript> scripts = new MySplitAnalysisSpi(new MyDslProvider(config)).splitScriptStream(new StringReader(script), List.of(), 3, 0)) {
            statements = scripts.toList();
        }
        Assertions.assertEquals(8, statements.size());
        for (SplitScript statement : statements) {
            int line = statement.getBodyStartCodeLine();
            int column = statement.getBodyStartCodeColumn();
            try (var expected = spi.analysisBehaviorWithContextStream(new StringReader(statement.getScript()), context, line, column);
                    var actual = spi.analysisStatementWithContextStream(new StringReader(statement.getScript()), context, line, column)) {
                Assertions.assertEquals(json.writeValueAsString(expected.toList()), json.writeValueAsString(actual.toList()), statement.getScript());
            }
        }

        AntlerSyntaxException expected = Assertions
            .assertThrows(AntlerSyntaxException.class, () -> spi.analysisBehaviorWithContextStream(new StringReader("SELECT FROM WHERE"), context, 7, 0).toList());
        AntlerSyntaxException actual = Assertions
            .assertThrows(AntlerSyntaxException.class, () -> spi.analysisStatementWithContextStream(new StringReader("SELECT FROM WHERE"), context, 7, 0).toList());
        Assertions.assertEquals(expected.getMessage(), actual.getMessage());
    }

    private static void collectSets(SplitScript script, List<Set<SplitQueryType>> types) {
        if (script.getScript().startsWith("SET ")) {
            types.add(script.getType());
        }
        if (script.getChildren() != null) {
            script.getChildren().forEach(child -> collectSets(child, types));
        }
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
