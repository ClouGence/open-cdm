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

import java.util.*;

import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;

import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;
import com.clougence.sql.snowflake.analysis.reference.SfResourceRegistry;
import com.clougence.sql.snowflake.parser.antlr.SnowflakeParser;
import com.clougence.sql.snowflake.parser.antlr.SnowflakeParserBaseVisitor;

final class SfSplitVisitor extends SnowflakeParserBaseVisitor<SplitQueryType> {

    static final SfSplitVisitor      INSTANCE         = new SfSplitVisitor();
    private static final Set<String> CREATE_MODIFIERS = Set
        .of("OR", "REPLACE", "LOCAL", "GLOBAL", "TEMP", "TEMPORARY", "VOLATILE", "TRANSIENT", "EXTERNAL", "HYBRID", "DYNAMIC", "ICEBERG", "EVENT", "SECURE", "RECURSIVE", "MATERIALIZED");
    private static final Set<String> DML_WORDS        = Set.of("SELECT", "INSERT", "UPDATE", "DELETE", "MERGE");

    private SfSplitVisitor(){
    }

    void collectFunctionTypes(ParseTree tree, Set<SplitQueryType> types, SnowflakeVersion version) {
        if (tree instanceof SnowflakeParser.CreateRoutineContext || tree instanceof SnowflakeParser.CreateViewContext || tree instanceof SnowflakeParser.ExplainStatementContext) {
            return;
        }
        SfResourceRegistry registry = SfResourceRegistry.instance();
        if (tree instanceof SnowflakeParser.FunctionCallContext function) {
            SnowflakeParser.QualifiedNameContext qualified = function.qualifiedName();
            boolean bareUnquoted = qualified.identifier().size() == 1 && qualified.identifier(0).QUOTED_IDENTIFIER() == null;
            if (bareUnquoted) {
                String fnName = qualified.identifier(0).getText();
                Set<SplitQueryType> fnTypes = registry.functionStatementTypes(fnName, version);
                if (!fnTypes.isEmpty()) {
                    types.addAll(fnTypes);
                } else if (!registry.isBuiltInFunction(fnName, version)) {
                    types.add(SplitQueryType.CALL_PROG_OBJ);
                }
            } else {
                types.add(SplitQueryType.CALL_PROG_OBJ);
            }
        } else if (tree instanceof SnowflakeParser.TableFunctionCallContext tableFn) {
            if (tableFn.RESULT_SCAN() != null) {
                types.addAll(registry.functionStatementTypes("RESULT_SCAN", version));
            } else if (tableFn.IDENTIFIER() != null) {
                SnowflakeParser.ExpressionContext arg = tableFn.expression(0);
                Token start = arg.getStart();
                if (start != arg.getStop() || start.getType() != SnowflakeParser.STRING) {
                    types.add(SplitQueryType.UNSAFE);
                }
            }
        } else if (tree instanceof SnowflakeParser.ContextFunctionContext contextFn && tree.getParent() instanceof SnowflakeParser.PrimaryContext) {
            types.addAll(registry.functionStatementTypes(contextFn.getText(), version));
        }
        for (int i = 0; i < tree.getChildCount(); i++) {
            collectFunctionTypes(tree.getChild(i), types, version);
        }
    }

    @Override
    public SplitQueryType visitSplitStatement(SnowflakeParser.SplitStatementContext context) {
        return collectTypes(context).iterator().next();
    }

    Set<SplitQueryType> collectTypes(SnowflakeParser.SplitStatementContext context) {
        Set<SplitQueryType> types = new LinkedHashSet<>();
        if (context.splitTransactionBegin() != null) {
            types.add(SplitQueryType.TRANSACTION);
            return types;
        }
        if (context.splitDeclareBlock() != null) {
            types.add(SplitQueryType.BLOCK);
            return types;
        }
        if (!context.splitItem().isEmpty() && context.splitItem(0).splitBlock() != null) {
            types.add(SplitQueryType.BLOCK);
            return types;
        }

        List<String> words = statementWords(context);
        SplitQueryType primary = classifyWords(words);
        types.add(primary);

        // CREATE TABLE ... CLONE / AS SELECT also reads from source objects.
        if (primary == SplitQueryType.CREATE_TABLE && words.contains("CLONE")) {
            types.add(SplitQueryType.SELECT);
        }
        if (startsWith(words, "EXECUTE", "IMMEDIATE")) {
            types.add(SplitQueryType.UNSAFE);
        }
        return types;
    }

    private SplitQueryType classifyWords(List<String> words) {
        if (words.isEmpty()) {
            return SplitQueryType.UNKNOWN;
        }

        String first = words.get(0);
        if ("WITH".equals(first)) {
            for (String word : words) {
                if (DML_WORDS.contains(word)) {
                    return SplitQueryType.valueOf(word);
                }
            }
            return SplitQueryType.UNKNOWN;
        }

        return switch (first) {
            case "SELECT", "INSERT", "UPDATE", "DELETE", "MERGE" -> SplitQueryType.valueOf(first);
            case "CREATE", "ALTER", "DROP", "UNDROP", "COMMENT" -> classifyDdl(words);
            case "TRUNCATE" -> SplitQueryType.TRUNCATE_TABLE;
            case "CALL" -> SplitQueryType.CALL_PROG_OBJ;
            case "COPY" -> classifyCopy(words);
            case "PUT" -> SplitQueryType.DATA_IMPORT;
            case "GET" -> SplitQueryType.DATA_EXPORT;
            case "REMOVE", "RM" -> SplitQueryType.ADMIN;
            case "LIST", "LS", "SHOW", "DESCRIBE", "DESC" -> SplitQueryType.METADATA;
            case "USE" -> classifyUse(words);
            case "EXPLAIN" -> SplitQueryType.PERFORMANCE;
            case "BEGIN", "START", "COMMIT", "ROLLBACK" -> SplitQueryType.TRANSACTION;
            case "SET", "UNSET" -> SplitQueryType.SESSION_VARIABLE_RW;
            case "GRANT" -> classifyGrant(words);
            case "REVOKE" -> SplitQueryType.REVOKE;
            case "EXECUTE" -> classifyExecute(words);
            default -> SplitQueryType.UNKNOWN;
        };
    }

    private SplitQueryType classifyDdl(List<String> words) {
        String action = words.get(0);
        if ("ALTER".equals(action) && words.size() > 1) {
            String target = words.get(1);
            if ("SESSION".equals(target)) {
                return SplitQueryType.SESSION_SETTING_WRITE;
            }
            if ("ACCOUNT".equals(target)) {
                return SplitQueryType.SYSTEM_SETTING_WRITE;
            }
        }

        int index = 1;
        if ("CREATE".equals(action)) {
            while (index < words.size() && CREATE_MODIFIERS.contains(words.get(index))) {
                index++;
            }
        } else if ("COMMENT".equals(action)) {
            if (index + 1 < words.size() && "IF".equals(words.get(index)) && "EXISTS".equals(words.get(index + 1))) {
                index += 2;
            }
            if (index < words.size() && "ON".equals(words.get(index))) {
                index++;
            }
        } else if ("ALTER".equals(action) || "DROP".equals(action)) {
            if (index < words.size() && "MATERIALIZED".equals(words.get(index))) {
                index++;
            }
        }

        if (index >= words.size()) {
            return SplitQueryType.UNKNOWN;
        }
        String obj = words.get(index);
        if ("MASKING".equals(obj) && index + 1 < words.size() && "POLICY".equals(words.get(index + 1))) {
            obj = "POLICY";
        }

        // UNDROP restores dropped objects into the catalog/schema/table hierarchy.
        String effectiveAction = action;
        if ("UNDROP".equals(action)) {
            effectiveAction = "CREATE";
        }
        if ("ALTER".equals(action) && words.contains("RENAME") && words.contains("TO")) {
            if ("DATABASE".equals(obj)) {
                return SplitQueryType.RENAME_CATALOG;
            }
            if ("SCHEMA".equals(obj)) {
                return SplitQueryType.RENAME_SCHEMA;
            }
            if ("TABLE".equals(obj)) {
                return SplitQueryType.RENAME_TABLE;
            }
            if ("VIEW".equals(obj)) {
                return SplitQueryType.RENAME_VIEW;
            }
        }

        if ("DATABASE".equals(obj)) {
            obj = "CATALOG";
        } else if ("FUNCTION".equals(obj) || "PROCEDURE".equals(obj)) {
            if ("COMMENT".equals(effectiveAction)) {
                return "FUNCTION".equals(obj) ? SplitQueryType.COMMENT_FUNCTION : SplitQueryType.COMMENT_PROCEDURE;
            }
            obj = "PROG_OBJ";
        } else if ("WAREHOUSE".equals(obj)) {
            obj = "RESOURCE_GROUP";
        } else if ("TASK".equals(obj)) {
            obj = "JOB";
        } else if ("STAGE".equals(obj) || "STREAM".equals(obj) || "PIPE".equals(obj) || "FILE".equals(obj) || "TAG".equals(obj) || "INTEGRATION".equals(obj)
                   || "SHARE".equals(obj)) {
            return SplitQueryType.ADMIN;
        }

        try {
            return SplitQueryType.valueOf(effectiveAction + "_" + obj);
        } catch (IllegalArgumentException ignored) {
            return SplitQueryType.UNKNOWN;
        }
    }

    private SplitQueryType classifyCopy(List<String> words) {
        if (startsWith(words, "COPY", "INTO") && words.size() > 2) {
            String target = words.get(2);
            // COPY INTO @stage / 's3://...' / 'gcs://...' / 'azure://...' exports data out of Snowflake.
            if (target.startsWith("@") || target.startsWith("'")) {
                return SplitQueryType.DATA_EXPORT;
            }
            return SplitQueryType.DATA_IMPORT;
        }
        return SplitQueryType.UNKNOWN;
    }

    private SplitQueryType classifyUse(List<String> words) {
        if (words.size() < 2) {
            return SplitQueryType.UNKNOWN;
        }
        return switch (words.get(1)) {
            case "DATABASE" -> SplitQueryType.SWITCH_CATALOG;
            case "SCHEMA" -> SplitQueryType.SWITCH_SCHEMA;
            case "ROLE", "SECONDARY" -> SplitQueryType.SWITCH_ROLE;
            case "WAREHOUSE" -> SplitQueryType.SESSION_SETTING_WRITE;
            default -> SplitQueryType.UNKNOWN;
        };
    }

    private SplitQueryType classifyGrant(List<String> words) {
        if (startsWith(words, "GRANT", "OWNERSHIP")) {
            return SplitQueryType.TRANSFER_PRIVILEGE;
        }
        return SplitQueryType.GRANT;
    }

    private SplitQueryType classifyExecute(List<String> words) {
        if (startsWith(words, "EXECUTE", "IMMEDIATE")) {
            return SplitQueryType.BLOCK;
        }
        if (startsWith(words, "EXECUTE", "TASK")) {
            return SplitQueryType.ADMIN_JOB;
        }
        return SplitQueryType.UNKNOWN;
    }

    private List<String> statementWords(SnowflakeParser.SplitStatementContext context) {
        List<String> words = new ArrayList<>();
        for (SnowflakeParser.SplitItemContext item : context.splitItem()) {
            if (item.splitAtom() != null) {
                int tokenType = item.getStart().getType();
                if (tokenType == SnowflakeParser.STRING || tokenType == SnowflakeParser.DOLLAR_STRING) {
                    words.add(item.getText());
                } else {
                    words.add(item.getText().toUpperCase(Locale.ROOT));
                }
            } else {
                words.add("");
            }
        }
        return words;
    }

    private static boolean startsWith(List<String> words, String... prefix) {
        return words.size() >= prefix.length && words.subList(0, prefix.length).equals(List.of(prefix));
    }
}
