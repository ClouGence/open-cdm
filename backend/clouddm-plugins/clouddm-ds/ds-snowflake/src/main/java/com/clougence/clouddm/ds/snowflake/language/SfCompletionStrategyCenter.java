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
package com.clougence.clouddm.ds.snowflake.language;

import java.util.*;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.Token;
import com.clougence.clouddm.ds.snowflake.dialect.SfDialect;
import com.clougence.clouddm.ds.snowflake.execute.SfMetaProviderUtils;
import com.clougence.clouddm.dsfamily.language.completion.CompletionContext;
import com.clougence.clouddm.dsfamily.language.completion.CompletionStrategy;
import com.clougence.clouddm.dsfamily.language.completion.analyzer.CompletionAnalyzer;
import com.clougence.clouddm.dsfamily.language.completion.rdb.*;
import com.clougence.clouddm.sdk.language.completion.CompletionItem;
import com.clougence.clouddm.sdk.language.completion.CompletionItemKind;
import com.clougence.clouddm.sdk.language.completion.CompletionRequest;
import com.clougence.clouddm.sdk.service.execute.MetaObj;
import com.clougence.clouddm.sdk.service.execute.MetaService;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.sql.snowflake.parser.SfDslProvider;
import com.clougence.sql.snowflake.parser.antlr.SnowflakeLexer;
import com.clougence.utils.StringUtils;

public class SfCompletionStrategyCenter {

    private final List<CompletionStrategy> strategies = List.of(new QualifiedColumnCompletionStrategy(), //
            new SelectFromKeywordCompletionStrategy(), //
            new SelectColumnCompletionStrategy(), //
            new WhereColumnCompletionStrategy(), //
            new PredicateColumnCompletionStrategy(), //
            new OrderGroupByColumnCompletionStrategy(), //
            new ObjectCompletionStrategy(), //
            new AfterFromTableCompletionStrategy(),//
            new ExpressionCompletionStrategy());

    public List<CompletionItem> complete(CompletionRequest request, MetaService metaService) {
        if (request == null || request.getDataSourceId() == null || metaService == null) {
            return List.of();
        }

        CompletionContext context = CompletionAnalyzer.INSTANCE.analyze(request, SfDialect.INSTANCE);
        String sqlText = request.getSqlText();
        int cursor = sqlText.codePointCount(0, context.getCursorOffset());
        for (Token token : SfDslProvider.INSTANCE.createLexer(CharStreams.fromString(sqlText)).getAllTokens()) {
            if (token.getStartIndex() >= cursor) {
                break;
            }

            int type = token.getType();
            boolean insideTextOrComment = type == SnowflakeLexer.STRING || type == SnowflakeLexer.DOLLAR_STRING || type == SnowflakeLexer.LINE_COMMENT
                                          || type == SnowflakeLexer.BLOCK_COMMENT;
            if (insideTextOrComment && token.getStopIndex() + 1 >= cursor) {
                return List.of();
            }

            if (type == SnowflakeLexer.UNTERMINATED_COMMENT || type == SnowflakeLexer.UNTERMINATED_DOLLAR_STRING
                || (type == SnowflakeLexer.INVALID_CHARACTER && "'".equals(token.getText()))) {
                return List.of();
            }
        }

        // Scope completions to the active database and schema in the editor context.
        Object activeCatalog = request.getLevelsParam() == null ? null : request.getLevelsParam().get(UmiTypes.Catalog);
        Object activeSchema = request.getLevelsParam() == null ? null : request.getLevelsParam().get(UmiTypes.Schema);
        for (var table : context.getTableRefs()) {
            if ((table.getSchema() != null && !matchesIdentifier(table.getSchema(), activeSchema))
                || (table.getCatalog() != null && !matchesIdentifier(table.getCatalog(), activeCatalog))) {
                return List.of();
            }
        }

        MetaService authorized = new SfCompletionMetaService(metaService, request);
        List<String> callQualifiers = context.getPreviousSignificantChar() == '.' ? context.getQualifiers() : List.of();
        int callOffset = callQualifiers.size() + (StringUtils.isBlank(context.getPrefix()) ? 0 : 1);
        if ("CALL".equalsIgnoreCase(context.tokenFromEnd(callOffset))) {
            return completeProcedures(context, request, authorized, callQualifiers, activeCatalog, activeSchema);
        }

        List<CompletionItem> items = this.strategies.stream()
            .filter(strategy -> strategy.match(context))
            .max(Comparator.comparingInt(CompletionStrategy::weight))
            .map(strategy -> strategy.complete(context, authorized))
            .orElseGet(List::of);
        items = new ArrayList<>(items);
        items.removeIf(item -> item.getUmiType() == UmiTypes.Procedure);
        for (CompletionItem item : items) {
            if (item.getUmiType() == UmiTypes.Function) {
                String bareName = SfMetaProviderUtils.splitRoutineLeafName(item.getLabel())[0];
                item.setInsertText(SfDialect.INSTANCE.fmtName(true, bareName) + "()");
            } else if (item.getUmiType() != null) {
                item.setInsertText(SfDialect.INSTANCE.fmtName(true, item.getInsertText()));
            }
        }

        return items;
    }

    private List<CompletionItem> completeProcedures(CompletionContext context, CompletionRequest request, MetaService authorized, List<String> qualifiers, Object activeCatalog,
                                                    Object activeSchema) {
        if (qualifiers.size() == 1 && !matchesIdentifier(qualifiers.get(0), activeSchema)) {
            return List.of();
        }

        if (qualifiers.size() == 2 && (!matchesIdentifier(qualifiers.get(0), activeCatalog) || !matchesIdentifier(qualifiers.get(1), activeSchema))) {
            return List.of();
        }

        if (qualifiers.size() > 2) {
            return List.of();
        }

        List<CompletionItem> items = new ArrayList<>();
        List<MetaObj> objects = authorized
            .cachedObjectNames(request.getPrimaryUserId(), request.getCurrentUserId(), request.getDataSourceId(), request.getLevels(), request.getLevelsParam());
        for (MetaObj object : objects) {
            if (object.getType() != UmiTypes.Procedure) {
                continue;
            }

            String bareName = SfMetaProviderUtils.splitRoutineLeafName(object.getName())[0];
            if (!context.matchPrefix(object.getName()) && !context.matchPrefix(bareName)) {
                continue;
            }

            CompletionItem item = new CompletionItem();
            item.setLabel(object.getName());
            item.setInsertText(SfDialect.INSTANCE.fmtName(true, bareName) + "()");
            item.setKind(CompletionItemKind.PROCEDURE);
            item.setUmiType(UmiTypes.Procedure);
            items.add(item);
        }
        return items;
    }

    private static boolean matchesIdentifier(String input, Object activeObj) {
        if (activeObj == null) {
            return false;
        }
        String active = activeObj.toString();
        return Objects.equals(input, active) || Objects.equals(input.toUpperCase(Locale.ROOT), active);
    }
}
