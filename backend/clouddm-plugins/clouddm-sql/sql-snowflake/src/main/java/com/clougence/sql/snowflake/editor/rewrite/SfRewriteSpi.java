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
package com.clougence.sql.snowflake.editor.rewrite;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.antlr.v4.runtime.*;
import com.clougence.clouddm.sdk.sql.editor.rewrite.RewriteContext;
import com.clougence.clouddm.sdk.sql.editor.rewrite.RewriteSpi;
import com.clougence.sql.snowflake.parser.SfDslProvider;
import com.clougence.sql.snowflake.parser.antlr.SnowflakeParser;

public class SfRewriteSpi implements RewriteSpi {

    @Override
    public String rewriteLimit(String queryId, String queryStr, RewriteContext context) {
        long maxLimit = context.getFetchLimit();
        if (maxLimit <= 0) {
            return queryStr;
        }

        Lexer lexer = SfDslProvider.INSTANCE.createLexer(CharStreams.fromString(queryStr));
        SnowflakeParser parser = (SnowflakeParser) SfDslProvider.INSTANCE.createParser(lexer);
        CommonTokenStream tokenStream = (CommonTokenStream) parser.getTokenStream();
        if (parser.splitRoot().splitStatement().size() != 1) {
            return queryStr;
        }
        tokenStream.fill();
        List<Token> tokens = defaultTokens(tokenStream);
        List<Integer> topLevel = topLevelTokenIndexes(tokens);

        if (topLevel.isEmpty() || !(isWord(tokens.get(topLevel.get(0)), "SELECT") || isWord(tokens.get(topLevel.get(0)), "WITH"))) {
            return queryStr;
        }
        if (hasMultipleStatements(tokens, topLevel)) {
            return queryStr;
        }
        // SELECT INTO assigns Scripting variables; UI row limits must not alter its semantics.
        if (firstWordPosition(tokens, topLevel, "INTO", 0) >= 0) {
            return queryStr;
        }
        int selectPosition = firstWordPosition(tokens, topLevel, "SELECT", 0);
        if (selectPosition < 0) {
            return queryStr;
        }

        TokenStreamRewriter rewriter = new TokenStreamRewriter(tokenStream);
        int lastSelect = lastWordPosition(tokens, topLevel, "SELECT", selectPosition);

        // 1. Existing LIMIT clause at outer query tail (after final SELECT / QUALIFY / ORDER BY)
        int limitPosition = firstWordPosition(tokens, topLevel, "LIMIT", lastSelect + 1);
        if (limitPosition >= 0) {
            return rewriteLimitClause(queryStr, rewriter, tokens, topLevel, limitPosition, maxLimit);
        }

        // 2. Existing FETCH FIRST/NEXT [n] ROW(S) ONLY clause at outer query tail
        int fetchPosition = firstWordPosition(tokens, topLevel, "FETCH", lastSelect + 1);
        if (fetchPosition >= 0) {
            return rewriteFetchClause(queryStr, rewriter, tokens, topLevel, fetchPosition, maxLimit);
        }

        // 3. Existing SELECT [DISTINCT|ALL] TOP n (only when there is a single outer SELECT, not a set op)
        if (countWord(tokens, topLevel, "SELECT") == 1) {
            int topPosition = findTopAfterSelect(tokens, topLevel, selectPosition);
            if (topPosition >= 0) {
                return rewriteNumericLimit(queryStr, rewriter, tokens, topLevel, topPosition, maxLimit);
            }
        }

        // 4. Append LIMIT <maxLimit> right before trailing semicolon (or at end of query)
        int semiPos = firstWordPosition(tokens, topLevel, ";", selectPosition + 1);
        if (semiPos >= 0) {
            rewriter.insertBefore(tokens.get(topLevel.get(semiPos)), " LIMIT " + maxLimit);
        } else {
            rewriter.insertAfter(tokens.get(tokens.size() - 1), " LIMIT " + maxLimit);
        }
        return rewriter.getText();
    }

    @Override
    public String rewriteToExplain(String queryId, String queryStr, RewriteContext context) {
        Lexer lexer = SfDslProvider.INSTANCE.createLexer(CharStreams.fromString(queryStr));
        SnowflakeParser parser = (SnowflakeParser) SfDslProvider.INSTANCE.createParser(lexer);
        CommonTokenStream tokenStream = (CommonTokenStream) parser.getTokenStream();
        if (parser.splitRoot().splitStatement().size() != 1) {
            return null;
        }
        tokenStream.fill();
        List<Token> tokens = defaultTokens(tokenStream);
        List<Integer> topLevel = topLevelTokenIndexes(tokens);
        if (tokens.isEmpty() || topLevel.isEmpty() || hasMultipleStatements(tokens, topLevel)) {
            return null;
        }

        Token first = tokens.get(topLevel.get(0));
        if (isWord(first, "EXPLAIN")) {
            int targetPosition = explainTargetPosition(tokens, topLevel);
            if (targetPosition < 0) {
                return null;
            }
            int offset = queryStr.offsetByCodePoints(0, tokens.get(topLevel.get(targetPosition)).getStartIndex());
            queryStr = queryStr.substring(offset);
            first = tokens.get(topLevel.get(targetPosition));
        }

        if (!isExplainableStatement(first)) {
            return null;
        }
        return "EXPLAIN USING JSON " + queryStr;
    }

    private static List<Token> defaultTokens(CommonTokenStream tokenStream) {
        List<Token> result = new ArrayList<>();
        for (Token token : tokenStream.getTokens()) {
            if (token.getChannel() == Token.DEFAULT_CHANNEL && token.getType() != Token.EOF) {
                result.add(token);
            }
        }
        return result;
    }

    private static List<Integer> topLevelTokenIndexes(List<Token> tokens) {
        List<Integer> result = new ArrayList<>();
        int depth = 0;
        int caseDepth = 0;
        for (int i = 0; i < tokens.size(); i++) {
            String text = tokens.get(i).getText();
            if ("CASE".equalsIgnoreCase(text)) {
                caseDepth++;
                continue;
            }
            if ("END".equalsIgnoreCase(text) && caseDepth > 0) {
                caseDepth--;
                continue;
            }
            if ("(".equals(text)) {
                depth++;
                continue;
            }
            if (")".equals(text)) {
                if (depth > 0) {
                    depth--;
                }
                continue;
            }
            if (depth == 0 && caseDepth == 0) {
                result.add(i);
            }
        }
        return result;
    }

    private static int findTopAfterSelect(List<Token> tokens, List<Integer> topLevel, int selectPosition) {
        int pos = selectPosition + 1;
        if (pos < topLevel.size() && (isWord(tokens.get(topLevel.get(pos)), "DISTINCT") || isWord(tokens.get(topLevel.get(pos)), "ALL"))) {
            pos++;
        }
        if (pos < topLevel.size() && isWord(tokens.get(topLevel.get(pos)), "TOP")) {
            return pos;
        }
        return -1;
    }

    private static String rewriteLimitClause(String query, TokenStreamRewriter rewriter, List<Token> tokens, List<Integer> topLevel, int limitPosition, long maxLimit) {
        if (limitPosition + 1 >= topLevel.size()) {
            return query;
        }
        Token valueToken = tokens.get(topLevel.get(limitPosition + 1));
        String text = valueToken.getText();
        // Snowflake allows LIMIT NULL or LIMIT '' to mean unlimited; cap it to maxLimit.
        if ("NULL".equalsIgnoreCase(text) || "''".equals(text)) {
            rewriter.replace(valueToken, String.valueOf(maxLimit));
            return rewriter.getText();
        }
        return rewriteNumericLimit(query, rewriter, tokens, topLevel, limitPosition, maxLimit);
    }

    private static String rewriteFetchClause(String query, TokenStreamRewriter rewriter, List<Token> tokens, List<Integer> topLevel, int fetchPosition, long maxLimit) {
        int pos = fetchPosition + 1;
        if (pos < topLevel.size() && (isWord(tokens.get(topLevel.get(pos)), "FIRST") || isWord(tokens.get(topLevel.get(pos)), "NEXT"))) {
            pos++;
        }
        if (pos >= topLevel.size()) {
            return query;
        }
        Token countToken = tokens.get(topLevel.get(pos));
        // FETCH FIRST ROW ONLY means 1 row (already <= maxLimit).
        if (isWord(countToken, "ROW") || isWord(countToken, "ROWS")) {
            return query;
        }
        String text = countToken.getText();
        if (!isUnsignedInteger(text)) {
            return query;
        }
        BigInteger sqlLimit = new BigInteger(text);
        if (sqlLimit.compareTo(BigInteger.valueOf(maxLimit)) <= 0) {
            return query;
        }
        rewriter.replace(countToken, String.valueOf(maxLimit));
        return rewriter.getText();
    }

    private static String rewriteNumericLimit(String query, TokenStreamRewriter rewriter, List<Token> tokens, List<Integer> topLevel, int clausePosition, long maxLimit) {
        if (clausePosition + 1 >= topLevel.size()) {
            return query;
        }
        Token valueToken = tokens.get(topLevel.get(clausePosition + 1));
        String value = valueToken.getText();
        if (!isUnsignedInteger(value)) {
            return query;
        }
        BigInteger sqlLimit = new BigInteger(value);
        if (sqlLimit.compareTo(BigInteger.valueOf(maxLimit)) <= 0) {
            return query;
        }
        rewriter.replace(valueToken, String.valueOf(maxLimit));
        return rewriter.getText();
    }

    private static int explainTargetPosition(List<Token> tokens, List<Integer> topLevel) {
        int pos = 1;
        if (pos + 1 < topLevel.size() && isWord(tokens.get(topLevel.get(pos)), "USING")) {
            pos += 2;
        }
        if (pos < topLevel.size() && isExplainableStatement(tokens.get(topLevel.get(pos)))) {
            return pos;
        }
        return -1;
    }

    private static boolean isExplainableStatement(Token first) {
        return switch (first.getText().toUpperCase(Locale.ROOT)) {
            case "SELECT", "WITH", "INSERT", "UPDATE", "DELETE", "MERGE" -> true;
            default -> false;
        };
    }

    private static int firstWordPosition(List<Token> tokens, List<Integer> topLevel, String word, int startPosition) {
        for (int i = startPosition; i < topLevel.size(); i++) {
            if (isWord(tokens.get(topLevel.get(i)), word)) {
                return i;
            }
        }
        return -1;
    }

    private static int lastWordPosition(List<Token> tokens, List<Integer> topLevel, String word, int startPosition) {
        int last = startPosition;
        for (int i = startPosition + 1; i < topLevel.size(); i++) {
            if (isWord(tokens.get(topLevel.get(i)), word)) {
                last = i;
            }
        }
        return last;
    }

    private static int countWord(List<Token> tokens, List<Integer> topLevel, String word) {
        int count = 0;
        for (int index : topLevel) {
            if (isWord(tokens.get(index), word)) {
                count++;
            }
        }
        return count;
    }

    private static boolean hasMultipleStatements(List<Token> tokens, List<Integer> topLevel) {
        int semiPos = firstWordPosition(tokens, topLevel, ";", 0);
        return semiPos >= 0 && semiPos != topLevel.size() - 1;
    }

    private static boolean isUnsignedInteger(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isWord(Token token, String word) {
        return word.equalsIgnoreCase(token.getText());
    }
}
