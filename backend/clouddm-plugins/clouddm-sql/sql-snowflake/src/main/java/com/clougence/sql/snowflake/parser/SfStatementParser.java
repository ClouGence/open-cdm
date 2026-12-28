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

import java.util.ArrayList;
import java.util.List;

import org.antlr.v4.runtime.Lexer;
import org.antlr.v4.runtime.Parser;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStream;
import org.antlr.v4.runtime.tree.ParseTree;

import com.clougence.dslpaser.parse.AntlrStatementParser;
import com.clougence.sql.snowflake.parser.antlr.SnowflakeParser;

final class SfStatementParser implements AntlrStatementParser {

    @Override
    public List<ParseTree> statementList(Lexer lexer, Parser parser) {
        return new ArrayList<>(((SnowflakeParser) parser).splitRoot().splitStatement());
    }

    @Override
    public String getTextKeepComment(TokenStream tokens, ParseTree lastTree, Token startToken, Token endToken) {
        for (int i = startToken.getTokenIndex() - 1; i >= 0; i--) {
            Token prev = tokens.get(i);
            if (prev.getType() == SnowflakeParser.WS) {
                continue;
            }
            if (prev.getType() == SnowflakeParser.SEMI) {
                break;
            }
            if (prev.getType() == SnowflakeParser.LINE_COMMENT || prev.getType() == SnowflakeParser.BLOCK_COMMENT) {
                startToken = prev;
            } else {
                break;
            }
        }

        for (int i = endToken.getTokenIndex() + 1; i < tokens.size(); i++) {
            Token next = tokens.get(i);
            if (next.getType() == SnowflakeParser.WS) {
                continue;
            }
            if (next.getType() == SnowflakeParser.SEMI) {
                endToken = next;
                break;
            }
            if (next.getType() == SnowflakeParser.LINE_COMMENT || next.getType() == SnowflakeParser.BLOCK_COMMENT) {
                endToken = next;
            } else {
                break;
            }
        }

        return tokens.getText(startToken, endToken);
    }
}
