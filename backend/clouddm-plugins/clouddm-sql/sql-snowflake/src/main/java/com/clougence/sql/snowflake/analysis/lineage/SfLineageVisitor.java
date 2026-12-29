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
package com.clougence.sql.snowflake.analysis.lineage;

import java.util.*;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import com.clougence.clouddm.sdk.sql.analysis.lineage.LineageColumn;
import com.clougence.sql.common.analysis.lineage.model.*;
import com.clougence.sql.common.analysis.lineage.resolve.LineageMetadataResolver;
import com.clougence.sql.common.analysis.lineage.resolve.LineageResolver;
import com.clougence.sql.snowflake.analysis.reference.SfResourceRegistry;
import com.clougence.sql.snowflake.parser.SfDslProvider;
import com.clougence.sql.snowflake.parser.SnowflakeVersion;
import com.clougence.sql.snowflake.parser.antlr.SnowflakeParser;

/** Builds dialect-neutral lineage AST from Snowflake SELECT queries, preserving semi-structured and FLATTEN provenance. */
final class SfLineageVisitor {

    private static final List<String>     FLATTEN_OUTPUT_COLUMNS = List.of("SEQ", "KEY", "PATH", "INDEX", "VALUE", "THIS");

    private final LineageMetadataResolver metadataResolver;
    private final String                  activeSchema;
    private final SnowflakeVersion        version;

    SfLineageVisitor(LineageMetadataResolver metadataResolver, String activeSchema, SnowflakeVersion version){
        this.metadataResolver = metadataResolver;
        this.activeSchema = activeSchema == null || activeSchema.isBlank() ? "PUBLIC" : activeSchema;
        this.version = version == null ? SnowflakeVersion.LATEST : version;
    }

    LineageQuery query(SnowflakeParser.QueryContext context, List<LineageCte> outerCtes) {
        List<LineageCte> ctes = new ArrayList<>();
        List<LineageCte> visibleCtes = new ArrayList<>(outerCtes);
        if (context.withClause() != null) {
            boolean recursive = context.withClause().RECURSIVE() != null;
            for (SnowflakeParser.CteContext cte : context.withClause().cte()) {
                List<String> aliases = columnNames(cte.columnNames());
                LineageQuery cteQuery = query(cte.query(), visibleCtes);
                LineageCte lineageCte = new LineageCte(normalizeIdentifier(cte.identifier()), aliases, cteQuery, recursive);
                ctes.add(lineageCte);
                visibleCtes.add(lineageCte);
            }
        }

        for (SnowflakeParser.SetOperatorContext op : context.setOperator()) {
            if (op.BY() != null) {
                throw new IllegalArgumentException("Set operator BY NAME lineage is not supported");
            }
        }

        List<LineageQueryBlock> branches = new ArrayList<>();
        for (SnowflakeParser.QueryTermContext term : context.queryTerm()) {
            if (term.query() != null) {
                LineageQuery nested = query(term.query(), visibleCtes);
                nested.branches().forEach(branch -> branches.add(branch.withCtes(nested.ctes())));
            } else {
                branches.add(block(term.selectQuery(), visibleCtes));
            }
        }
        return new LineageQuery(ctes, branches);
    }

    private LineageQueryBlock block(SnowflakeParser.SelectQueryContext context, List<LineageCte> visibleCtes) {
        if (context.intoClause() != null) {
            throw new IllegalArgumentException("SELECT INTO does not expose a query result");
        }

        List<LineageRelation> relations = new ArrayList<>();
        if (context.fromClause() != null) {
            for (SnowflakeParser.TableSourceContext source : context.fromClause().tableSource()) {
                LineageRelation relation = relation(source.tablePrimary(), visibleCtes);
                for (SnowflakeParser.JoinClauseContext join : source.joinClause()) {
                    boolean natural = join.NATURAL() != null;
                    List<String> usingCols = columnNames(join.columnNames());
                    relation = new LineageJoinRelation(relation, relation(join.tablePrimary(), visibleCtes), natural, usingCols);
                }
                relations.add(relation);
            }
        }

        List<LineageSelectItem> items = new ArrayList<>();
        for (SnowflakeParser.SelectItemContext item : context.selectItem()) {
            if (item.STAR() != null) {
                if (item.starModifier().isEmpty()) {
                    String qualifier = starQualifier(item.qualifiedName());
                    items.add(new LineageSelectItem(null, qualifier, range(item), List.of()));
                } else {
                    items.addAll(expandStarWithModifiers(item, visibleCtes, relations));
                }
                continue;
            }

            List<LineageValue> values = new ArrayList<>();
            values(item.expression(), values, visibleCtes);
            String output = resolveOutputName(item, values);
            items.add(new LineageSelectItem(output, null, range(item), values));
        }
        return new LineageQueryBlock(items, relations);
    }

    private List<LineageSelectItem> expandStarWithModifiers(SnowflakeParser.SelectItemContext item, List<LineageCte> visibleCtes, List<LineageRelation> relations) {
        SourceRange itemRange = range(item);
        String qualifier = starQualifier(item.qualifiedName());
        LineageQuery synthetic = new LineageQuery(visibleCtes, List.of(new LineageQueryBlock(List.of(new LineageSelectItem(null, qualifier, itemRange, List.of())), relations)));
        List<LineageColumn> expanded = new LineageResolver(this.metadataResolver, true, false).resolve(synthetic);

        String[] qualParts = splitQualifierParts(item.qualifiedName());
        Map<String, Integer> nameCounts = new HashMap<>();
        for (LineageColumn col : expanded) {
            nameCounts.merge(col.column(), 1, Integer::sum);
        }

        List<String> leafQualifiers = qualifier.isEmpty() ? computeColumnQualifiers(expanded, visibleCtes, relations, itemRange) : List.of();
        List<SfStarEntry> entries = new ArrayList<>(expanded.size());
        for (int i = 0; i < expanded.size(); i++) {
            String colName = expanded.get(i).column();
            String entryCatalog = qualParts[0];
            String entrySchema = qualParts[1];
            String entryQualifier = qualParts[2];
            if (qualifier.isEmpty() && nameCounts.getOrDefault(colName, 0) > 1 && i < leafQualifiers.size()) {
                entryQualifier = leafQualifiers.get(i);
            }
            entries.add(new SfStarEntry(colName, colName, entryCatalog, entrySchema, entryQualifier));
        }

        for (SnowflakeParser.StarModifierContext mod : item.starModifier()) {
            if (mod.EXCLUDE() != null) {
                for (SnowflakeParser.IdentifierContext exId : mod.identifier()) {
                    String target = normalizeIdentifier(exId);
                    boolean removed = entries.removeIf(entry -> entry.outputName().equals(target));
                    if (!removed) {
                        throw new IllegalArgumentException("EXCLUDE column not found in wildcard expansion: " + target);
                    }
                }
            } else if (mod.REPLACE() != null) {
                for (int i = 0; i < mod.identifier().size(); i++) {
                    String target = normalizeIdentifier(mod.identifier(i));
                    SfStarEntry match = findUniqueEntry(entries, target, "REPLACE");
                    List<LineageValue> replaceVals = new ArrayList<>();
                    values(mod.expression(i), replaceVals, visibleCtes);
                    match.setReplaceValues(replaceVals);
                }
            } else if (mod.RENAME() != null) {
                for (SnowflakeParser.RenameItemContext renameItem : mod.renameItem()) {
                    String oldName = normalizeIdentifier(renameItem.identifier(0));
                    String newName = normalizeIdentifier(renameItem.identifier(1));
                    SfStarEntry match = findUniqueEntry(entries, oldName, "RENAME");
                    match.setOutputName(newName);
                }
            }
        }

        List<LineageSelectItem> result = new ArrayList<>(entries.size());
        for (SfStarEntry entry : entries) {
            if (entry.replaceValues() != null) {
                result.add(new LineageSelectItem(entry.outputName(), null, itemRange, entry.replaceValues()));
            } else {
                LineageColumnReference ref = new LineageColumnReference(entry.catalog(), entry.schema(), entry.qualifier(), entry.originalColumn(), itemRange);
                result.add(new LineageSelectItem(entry.outputName(), null, itemRange, List.of(ref)));
            }
        }
        return result;
    }

    private List<String> computeColumnQualifiers(List<LineageColumn> totalExpanded, List<LineageCte> visibleCtes, List<LineageRelation> relations, SourceRange range) {
        List<LineageRelation> leaves = new ArrayList<>();
        for (LineageRelation rel : relations) {
            collectLeafRelations(rel, leaves);
        }

        List<String> qualifiers = new ArrayList<>();
        List<LineageRelation> prefix = new ArrayList<>();
        int prevCount = 0;
        for (LineageRelation leaf : leaves) {
            prefix.add(leaf);
            LineageQuery partial = new LineageQuery(visibleCtes, List.of(new LineageQueryBlock(List.of(new LineageSelectItem(null, "", range, List.of())), prefix)));
            int curCount = new LineageResolver(this.metadataResolver, true, false).resolve(partial).size();
            String leafQual = leafQualifier(leaf);
            for (int i = prevCount; i < curCount; i++) {
                qualifiers.add(leafQual);
            }
            prevCount = curCount;
        }

        if (qualifiers.size() != totalExpanded.size()) {
            return List.of();
        }

        return qualifiers;
    }

    private static void collectLeafRelations(LineageRelation relation, List<LineageRelation> leaves) {
        if (relation instanceof LineageJoinRelation join) {
            collectLeafRelations(join.left(), leaves);
            collectLeafRelations(join.right(), leaves);
        } else {
            leaves.add(relation);
        }
    }

    private static String leafQualifier(LineageRelation leaf) {
        if (leaf.alias() != null && !leaf.alias().isBlank()) {
            return leaf.alias();
        }
        if (leaf instanceof LineageNamedRelation named) {
            return named.name();
        }
        return null;
    }

    private static SfStarEntry findUniqueEntry(List<SfStarEntry> entries, String name, String clause) {
        List<SfStarEntry> matches = entries.stream().filter(e -> e.outputName().equals(name)).toList();
        if (matches.isEmpty()) {
            throw new IllegalArgumentException(clause + " column not found in wildcard expansion: " + name);
        }
        if (matches.size() > 1) {
            throw new IllegalArgumentException(clause + " column is ambiguous in wildcard expansion: " + name);
        }
        return matches.get(0);
    }

    private LineageRelation relation(SnowflakeParser.TablePrimaryContext context, List<LineageCte> visibleCtes) {
        String alias = context.alias() != null ? normalizeIdentifier(context.alias().identifier()) : null;
        List<String> colAliases = columnNames(context.columnNames());

        if (context.query() != null) {
            return new LineageDerivedRelation(query(context.query(), visibleCtes), alias, colAliases, context.LATERAL() != null);
        }
        if (context.stageRef() != null) {
            throw new IllegalArgumentException("Stage file column provenance is not available");
        }
        if (context.tableFunctionCall() != null) {
            return tableFunctionRelation(context.tableFunctionCall(), alias, colAliases, visibleCtes);
        }
        return namedRelation(context.qualifiedName(), alias, colAliases);
    }

    private LineageRelation tableFunctionRelation(SnowflakeParser.TableFunctionCallContext ctx, String alias, List<String> colAliases, List<LineageCte> visibleCtes) {
        if (ctx.FLATTEN() != null) {
            return buildFlattenRelation(ctx.namedArg(), ctx.expression(), alias, colAliases, visibleCtes);
        }
        if (ctx.GENERATOR() != null) {
            return new LineageTableFunctionRelation(alias, List.of());
        }
        if (ctx.RESULT_SCAN() != null) {
            throw new IllegalArgumentException("RESULT_SCAN column provenance is not available");
        }
        if (ctx.IDENTIFIER() != null) {
            return staticIdentifierRelation(ctx.expression(0), alias, colAliases);
        }

        if (ctx.TABLE() != null && ctx.functionCall() != null) {
            SnowflakeParser.FunctionCallContext fn = ctx.functionCall();
            if (isSingleUnquoted(fn.qualifiedName())) {
                String fnName = normalizeIdentifier(fn.qualifiedName().identifier(0));
                if ("FLATTEN".equals(fnName)) {
                    return buildFlattenRelation(fn.namedArg(), fn.expression(), alias, colAliases, visibleCtes);
                }
                if ("GENERATOR".equals(fnName)) {
                    return new LineageTableFunctionRelation(alias, List.of());
                }
                if ("IDENTIFIER".equals(fnName) && !fn.expression().isEmpty()) {
                    return staticIdentifierRelation(fn.expression(0), alias, colAliases);
                }
            }
            throw new IllegalArgumentException("Table function column provenance is not available: " + fn.qualifiedName().getText());
        }
        if (ctx.TABLE() != null && !ctx.expression().isEmpty()) {
            return staticIdentifierRelation(ctx.expression(0), alias, colAliases);
        }

        throw new IllegalArgumentException("Table function column provenance is not available");
    }

    private LineageRelation buildFlattenRelation(List<SnowflakeParser.NamedArgContext> namedArgs, List<SnowflakeParser.ExpressionContext> exprArgs, String alias,
                                                 List<String> colAliases, List<LineageCte> visibleCtes) {
        SnowflakeParser.ExpressionContext inputExpr = null;
        for (SnowflakeParser.NamedArgContext named : namedArgs) {
            if ("INPUT".equals(normalizeIdentifier(named.identifier()))) {
                inputExpr = named.expression();
                break;
            }
        }

        if (inputExpr == null && !exprArgs.isEmpty()) {
            inputExpr = exprArgs.get(0);
        }
        if (inputExpr == null) {
            throw new IllegalArgumentException("FLATTEN requires an INPUT expression for column lineage");
        }
        List<LineageValue> inputValues = new ArrayList<>();
        values(inputExpr, inputValues, visibleCtes);

        List<String> outputCols = colAliases.isEmpty() ? FLATTEN_OUTPUT_COLUMNS : colAliases;
        if (!colAliases.isEmpty() && colAliases.size() != FLATTEN_OUTPUT_COLUMNS.size()) {
            throw new IllegalArgumentException("FLATTEN column alias count must match 6 output columns");
        }
        List<LineageTableFunctionColumn> columns = outputCols.stream().map(colName -> new LineageTableFunctionColumn(colName, inputValues)).toList();
        return new LineageTableFunctionRelation(alias, columns);
    }

    private LineageRelation staticIdentifierRelation(SnowflakeParser.ExpressionContext arg, String alias, List<String> colAliases) {
        Token start = arg == null ? null : arg.getStart();
        if (start == null || start != arg.getStop() || start.getType() != SnowflakeParser.STRING) {
            throw new IllegalArgumentException("Dynamic table identifier provenance is not available");
        }
        String raw = unquoteString(start).trim();
        var lexer = SfDslProvider.INSTANCE.createLexer(CharStreams.fromString(raw));
        lexer.removeErrorListeners();
        SnowflakeParser parser = (SnowflakeParser) SfDslProvider.INSTANCE.createParser(lexer);
        parser.removeErrorListeners();
        SnowflakeParser.QualifiedNameContext qn = parser.qualifiedName();
        if (parser.getNumberOfSyntaxErrors() > 0 || parser.getTokenStream().LA(1) != Token.EOF) {
            throw new IllegalArgumentException("Invalid static table identifier: " + raw);
        }
        return namedRelation(qn, alias, colAliases);
    }

    private LineageNamedRelation namedRelation(SnowflakeParser.QualifiedNameContext qn, String alias, List<String> colAliases) {
        List<String> parts = resolveQualifiedParts(qn);
        if (parts.size() > 3) {
            throw new IllegalArgumentException("Unsupported qualified table name: " + qn.getText());
        }
        if (parts.size() == 3) {
            return new LineageNamedRelation(parts.get(0), parts.get(1), parts.get(2), alias, colAliases);
        }
        if (parts.size() == 2) {
            return new LineageNamedRelation(null, parts.get(0), parts.get(1), alias, colAliases);
        }
        return new LineageNamedRelation(null, null, parts.get(0), alias, colAliases);
    }

    private void values(ParseTree tree, List<LineageValue> result, List<LineageCte> visibleCtes) {
        if (tree instanceof SnowflakeParser.QueryContext queryCtx) {
            result.add(new LineageSubqueryValue(query(queryCtx, visibleCtes)));
            return;
        }
        if (tree instanceof SnowflakeParser.ParameterMarkerContext || tree instanceof SnowflakeParser.DollarIdentContext) {
            throw new IllegalArgumentException("External or positional value provenance is not available");
        }
        if (tree instanceof SnowflakeParser.ContextFunctionContext) {
            return;
        }
        if (tree instanceof SnowflakeParser.CastExpressionContext castCtx) {
            values(castCtx.expression(), result, visibleCtes);
            return;
        }

        if (tree instanceof SnowflakeParser.PostfixExpressionContext postfix) {
            // Preserve base column lineage (e.g. col:a.b[0]::VARCHAR -> col) and any bracket expressions,
            // without misinterpreting JSON path keys or cast data types as table columns.
            values(postfix.primary(), result, visibleCtes);
            for (SnowflakeParser.ExpressionContext bracketExpr : postfix.expression()) {
                values(bracketExpr, result, visibleCtes);
            }
            return;
        }

        if (tree instanceof SnowflakeParser.FunctionCallContext function) {
            SnowflakeParser.QualifiedNameContext fnQn = function.qualifiedName();
            if (!isSingleUnquoted(fnQn) || !SfResourceRegistry.instance().isOrdinaryFunction(normalizeIdentifier(fnQn.identifier(0)), this.version)) {
                throw new IllegalArgumentException("Function result provenance is not available: " + fnQn.getText());
            }
            for (SnowflakeParser.NamedArgContext namedArg : function.namedArg()) {
                values(namedArg.expression(), result, visibleCtes);
            }
            for (SnowflakeParser.ExpressionContext expr : function.expression()) {
                values(expr, result, visibleCtes);
            }
            for (SnowflakeParser.OrderItemContext orderItem : function.orderItem()) {
                values(orderItem.expression(), result, visibleCtes);
            }
            if (function.orderByClause() != null) {
                for (SnowflakeParser.OrderItemContext orderItem : function.orderByClause().orderItem()) {
                    values(orderItem.expression(), result, visibleCtes);
                }
            }
            if (function.windowSpec() != null) {
                values(function.windowSpec(), result, visibleCtes);
            }
            return;
        }

        if (tree instanceof SnowflakeParser.PrimaryContext primary && primary.qualifiedName() != null) {
            SnowflakeParser.QualifiedNameContext qualified = primary.qualifiedName();
            List<String> parts = resolveQualifiedParts(qualified);
            SnowflakeParser.IdentifierContext last = qualified.identifier(qualified.identifier().size() - 1);
            if (last.QUOTED_IDENTIFIER() == null && parts.size() > 1 && "NEXTVAL".equals(normalizeIdentifier(last))) {
                return;
            }
            if (parts.size() > 4) {
                throw new IllegalArgumentException("Unsupported column reference: " + qualified.getText());
            }
            String catalog = null;
            String schema = null;
            String qualifier = null;
            String column = parts.get(parts.size() - 1);
            if (parts.size() >= 2) {
                qualifier = parts.get(parts.size() - 2);
            }
            if (parts.size() >= 3) {
                schema = parts.get(parts.size() - 3);
            }
            if (parts.size() == 4) {
                catalog = parts.get(0);
            }
            result.add(new LineageColumnReference(catalog, schema, qualifier, column, range(qualified)));
            return;
        }

        for (int i = 0; i < tree.getChildCount(); i++) {
            values(tree.getChild(i), result, visibleCtes);
        }
    }

    private String resolveOutputName(SnowflakeParser.SelectItemContext item, List<LineageValue> values) {
        if (item.identifier() != null) {
            return normalizeIdentifier(item.identifier());
        }
        if (values.size() == 1 && values.get(0) instanceof LineageColumnReference column && isBareColumnExpression(item.expression())) {
            return column.column();
        }
        if (values.isEmpty()) {
            return item.expression().getText();
        }
        return "";
    }

    private static boolean isBareColumnExpression(ParseTree tree) {
        if (tree instanceof SnowflakeParser.PrimaryContext primary) {
            return primary.qualifiedName() != null;
        }
        if (tree.getChildCount() == 1) {
            return isBareColumnExpression(tree.getChild(0));
        }
        return false;
    }

    private String starQualifier(SnowflakeParser.QualifiedNameContext qn) {
        if (qn == null) {
            return "";
        }
        return String.join(".", resolveQualifiedParts(qn));
    }

    private String[] splitQualifierParts(SnowflakeParser.QualifiedNameContext qn) {
        if (qn == null) {
            return new String[] { null, null, null };
        }
        List<String> parts = resolveQualifiedParts(qn);
        if (parts.size() == 3) {
            return new String[] { parts.get(0), parts.get(1), parts.get(2) };
        }
        if (parts.size() == 2) {
            return new String[] { null, parts.get(0), parts.get(1) };
        }
        return new String[] { null, null, parts.get(0) };
    }

    private List<String> resolveQualifiedParts(SnowflakeParser.QualifiedNameContext qn) {
        List<SnowflakeParser.IdentifierContext> ids = qn.identifier();
        if (qn.DOT().size() == 2 && ids.size() == 2) {
            return List.of(normalizeIdentifier(ids.get(0)), this.activeSchema, normalizeIdentifier(ids.get(1)));
        }
        return ids.stream().map(SfLineageVisitor::normalizeIdentifier).toList();
    }

    private static List<String> columnNames(SnowflakeParser.ColumnNamesContext ctx) {
        if (ctx == null) {
            return List.of();
        }
        return ctx.identifier().stream().map(SfLineageVisitor::normalizeIdentifier).toList();
    }

    private static boolean isSingleUnquoted(SnowflakeParser.QualifiedNameContext qn) {
        return qn != null && qn.identifier().size() == 1 && qn.identifier(0).QUOTED_IDENTIFIER() == null;
    }

    private static String normalizeIdentifier(SnowflakeParser.IdentifierContext id) {
        if (id.QUOTED_IDENTIFIER() != null) {
            String text = id.QUOTED_IDENTIFIER().getText();
            return text.substring(1, text.length() - 1).replace("\"\"", "\"");
        }
        return id.getText().toUpperCase(Locale.ROOT);
    }

    private static String unquoteString(Token token) {
        String text = token.getText();
        if (text.length() >= 2 && text.startsWith("'") && text.endsWith("'")) {
            return text.substring(1, text.length() - 1).replace("''", "'");
        }
        return text;
    }

    private static SourceRange range(ParserRuleContext context) {
        Token start = context.getStart();
        Token stop = context.getStop();
        int line = stop.getLine();
        int column = stop.getCharPositionInLine();
        String text = stop.getText();
        for (int index = 0; index < text.length();) {
            int cp = text.codePointAt(index);
            index += Character.charCount(cp);
            if (cp == '\n') {
                line++;
                column = 0;
            } else {
                column++;
            }
        }
        return new SourceRange(start.getLine(), start.getCharPositionInLine(), line, column);
    }
}
