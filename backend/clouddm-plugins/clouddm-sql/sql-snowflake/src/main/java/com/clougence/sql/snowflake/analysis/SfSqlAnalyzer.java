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
package com.clougence.sql.snowflake.analysis;

import java.util.Map;

import org.antlr.v4.runtime.CharStreams;

import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.clouddm.sdk.sql.parser.SplitScript;
import com.clougence.dslpaser.antlr.AntlerSyntaxException;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.sql.snowflake.i18n.SfSqlI18nKeys;
import com.clougence.sql.snowflake.parser.SfDslProvider;
import com.clougence.sql.snowflake.parser.SnowflakeVersion;
import com.clougence.sql.snowflake.parser.antlr.SnowflakeParser;

import lombok.extern.slf4j.Slf4j;

/** Strict AST analyzer shared by Snowflake behavior analysis and SQL audit security domains. */
@Slf4j
public final class SfSqlAnalyzer {

    private SfSqlAnalyzer(){
    }

    public static SfAnalysisResult analyze(SplitScript script, Map<UmiTypes, Object> levels, SnowflakeVersion version) {
        try {
            var lexer = SfDslProvider.INSTANCE.createLexer(CharStreams.fromString(script.getScript()));
            SnowflakeParser parser = (SnowflakeParser) SfDslProvider.INSTANCE.createParser(lexer);
            SnowflakeParser.StatementRootContext tree = parser.statementRoot();
            SfBehaviorParserVisitor visitor = new SfBehaviorParserVisitor(script, levels, version);
            visitor.visit(tree);
            return visitor.result();
        } catch (AntlerSyntaxException e) {
            String msg = "Cannot analyze Snowflake statement at line " + script.getBodyStartCodeLine();
            log.error(msg, e);
            int line = script.getBodyStartCodeLine() + e.getLine() - 1;
            int col = e.getColumn() + (e.getLine() == 1 ? script.getBodyStartCodeColumn() : 0);
            throw ThirdPartyApiException.as().with(e, SfSqlI18nKeys.SF_SQL_ANALYSIS_UNSUPPORTED, line, col, e.getMessage());
        }
    }
}
