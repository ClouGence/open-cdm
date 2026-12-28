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

import java.util.*;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.misc.Interval;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.clouddm.sdk.service.secrules.RuleDomain;
import com.clougence.clouddm.sdk.service.secrules.RuleQueryType;
import com.clougence.clouddm.sdk.sql.analysis.behavior.*;
import com.clougence.clouddm.sdk.sql.analysis.security.rdb.*;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;
import com.clougence.clouddm.sdk.sql.parser.SplitScript;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.sql.common.analysis.behavior.RdbBehaviorObjectFactory;
import com.clougence.sql.common.registry.FunctionBehavior;
import com.clougence.sql.snowflake.analysis.reference.SfResourceRegistry;
import com.clougence.sql.snowflake.i18n.SfSqlI18nKeys;
import com.clougence.sql.snowflake.parser.SfDslProvider;
import com.clougence.sql.snowflake.parser.SnowflakeVersion;
import com.clougence.sql.snowflake.parser.antlr.SnowflakeParser;
import com.clougence.sql.snowflake.parser.antlr.SnowflakeParserBaseVisitor;
import com.clougence.utils.StringUtils;

/** Extracts Snowflake resource behaviors and SQL audit rule domains from strict ASTs. */
final class SfBehaviorParserVisitor extends SnowflakeParserBaseVisitor<Void> {

    private final SfAnalysisResult                         result      = new SfAnalysisResult();
    private final SplitScript                              script;
    private final Map<UmiTypes, Object>                    levels;
    private final SnowflakeVersion                         version;
    private final RdbBehaviorObjectFactory                 objects;
    private final Deque<Map<String, List<BehaviorObject>>> cteScopes   = new ArrayDeque<>();
    private final Deque<Set<String>>                       aliasScopes = new ArrayDeque<>();
    private boolean                                        explaining;

    SfBehaviorParserVisitor(SplitScript script, Map<UmiTypes, Object> levels, SnowflakeVersion version){
        this.script = script;
        this.levels = levels == null ? new HashMap<>() : new HashMap<>(levels);
        this.version = version == null ? SnowflakeVersion.LATEST : version;
        this.objects = new RdbBehaviorObjectFactory(this.levels, script.getBodyStartCodeLine(), script.getBodyStartCodeColumn());
        SplitQueryType initialType = SplitQueryType.UNKNOWN;
        if (script.getType() != null && !script.getType().isEmpty()) {
            initialType = script.getType().iterator().next();
        }
        this.result.getBehavior().setStatementType(initialType);
    }

    SfAnalysisResult result() {
        if (this.result.getDomains().isEmpty()) {
            addDomain(new RdbResourceDomain(), RuleQueryType.BLOCK);
        }
        if (this.result.getBehavior().getRelations().isEmpty()) {
            BehaviorObject session = new BehaviorObject();
            session.setObjectType(TargetType.Session);
            session.setObjectPath("/");
            addRelation(BehaviorAction.SWITCH, session);
        }
        return this.result;
    }

    // -----------------------------------------------------------------------
    // Queries
    // -----------------------------------------------------------------------

    @Override
    public Void visitQuery(SnowflakeParser.QueryContext ctx) {
        Map<String, List<BehaviorObject>> scope = new LinkedHashMap<>();
        this.cteScopes.push(scope);
        if (ctx.withClause() != null) {
            boolean recursive = ctx.withClause().RECURSIVE() != null;
            for (SnowflakeParser.CteContext cte : ctx.withClause().cte()) {
                String cteName = normalizeIdentifier(cte.identifier());
                if (scope.containsKey(cteName)) {
                    throw unsupported(cte, "Duplicate CTE name: " + cteName);
                }
                if (recursive) {
                    // Register recursive CTE name before visiting body so self-references do not create fake tables.
                    scope.put(cteName, List.of());
                }
                int start = this.result.getBehavior().getRelations().size();
                visit(cte.query());
                scope.put(cteName, readObjectsSince(start));
            }
        }
        for (SnowflakeParser.QueryTermContext term : ctx.queryTerm()) {
            visit(term);
        }
        if (ctx.orderByClause() != null) {
            visit(ctx.orderByClause());
        }
        if (ctx.limitClause() != null) {
            visit(ctx.limitClause());
        }
        this.cteScopes.pop();
        return null;
    }

    @Override
    public Void visitSelectQuery(SnowflakeParser.SelectQueryContext ctx) {
        Set<String> localAliases = collectLocalAliases(ctx.fromClause());
        this.aliasScopes.push(localAliases);
        int start = this.result.getBehavior().getRelations().size();
        visitChildren(ctx);
        this.aliasScopes.pop();

        List<BehaviorObject> tables = readObjectsSince(start);
        SfSelectDomain domain = new SfSelectDomain(tables.stream().map(this::resourceMap).toList());
        domain.setMode(RdbQueryMode.NORMAL);
        domain.setHasWith(this.cteScopes.stream().anyMatch(scope -> !scope.isEmpty()));
        SnowflakeParser.QueryContext ownerQuery = ancestor(ctx, SnowflakeParser.QueryContext.class);
        domain.setHasUnion(ownerQuery != null && !ownerQuery.setOperator().isEmpty());
        domain.setHasLimit(ctx.TOP() != null || (ownerQuery != null && ownerQuery.limitClause() != null));
        domain.setEmptyFrom(ctx.fromClause() == null);
        domain.setHasSelectAll(ctx.selectItem().stream().anyMatch(item -> item.STAR() != null));
        domain.setHasAs(ctx.selectItem().stream().anyMatch(item -> item.identifier() != null));
        domain.setSelectInSelect(ctx.selectItem().stream().anyMatch(item -> contains(item, SnowflakeParser.QueryContext.class)));
        domain.setSelectInFrom(contains(ctx.fromClause(), SnowflakeParser.QueryContext.class));
        domain.setHasSubQuery(contains(ctx, SnowflakeParser.QueryContext.class));
        domain.setJoinTypes(extractJoinTypes(ctx.fromClause()));

        if (tables.size() == 1) {
            configureName(domain, tables.get(0));
        }

        domain.setExprInSelect(ctx.selectItem()
            .stream()
            .anyMatch(item -> descendants(item, SnowflakeParser.AdditiveExpressionContext.class).stream().anyMatch(e -> e.multiplicativeExpression().size() > 1)
                              || descendants(item, SnowflakeParser.MultiplicativeExpressionContext.class).stream().anyMatch(e -> e.unaryExpression().size() > 1)));
        domain.setSelectColumns(ctx.selectItem().stream().flatMap(item -> columnNamesIn(item).stream()).distinct().toList());

        List<String> selectedFunctions = new ArrayList<>();
        for (SnowflakeParser.SelectItemContext item : ctx.selectItem()) {
            for (SnowflakeParser.FunctionCallContext fn : descendants(item, SnowflakeParser.FunctionCallContext.class)) {
                selectedFunctions.add(fn.qualifiedName().getText());
            }
            for (SnowflakeParser.ContextFunctionContext fn : descendants(item, SnowflakeParser.ContextFunctionContext.class)) {
                if (fn.getParent() instanceof SnowflakeParser.PrimaryContext) {
                    selectedFunctions.add(fn.getText());
                }
            }
        }
        domain.setSelectFunc(selectedFunctions);
        domain.setFuncInSelect(!selectedFunctions.isEmpty());
        domain.setSelectVariables(ctx.selectItem()
            .stream()
            .flatMap(item -> descendants(item, SnowflakeParser.ParameterMarkerContext.class).stream())
            .map(ParseTree::getText)
            .toList());
        domain.setSelectValue(ctx.selectItem().stream().flatMap(item -> descendants(item, SnowflakeParser.LiteralContext.class).stream()).map(ParseTree::getText).toList());

        configureWhere(domain, ctx.whereClause());
        addDomain(domain, RuleQueryType.SELECT);

        if (ctx.intoClause() != null) {
            addRelation(BehaviorAction.CONFIGURE, this.objects.unnamedObject(TargetType.Session, ctx.intoClause(), UmiTypes.Catalog));
        }
        if (tables.isEmpty()) {
            addRelation(BehaviorAction.READ, this.objects.unnamedObject(TargetType.Query, ctx, UmiTypes.Schema));
        }
        return null;
    }

    @Override
    public Void visitTablePrimary(SnowflakeParser.TablePrimaryContext ctx) {
        if (ctx.stageRef() != null) {
            // Querying a stage directly accesses external/internal stage files; require IMPORT/MAINTAIN.
            addRelation(BehaviorAction.IMPORT, stageFileObject(ctx.stageRef()));
            for (SnowflakeParser.NamedArgContext arg : ctx.namedArg()) {
                visit(arg);
            }
            return null;
        }
        if (ctx.qualifiedName() != null) {
            SnowflakeParser.QualifiedNameContext qn = ctx.qualifiedName();
            if (isSingleUnquoted(qn)) {
                String tableName = normalizeIdentifier(qn.identifier(0));
                for (Map<String, List<BehaviorObject>> scope : this.cteScopes) {
                    if (scope.containsKey(tableName)) {
                        scope.get(tableName).forEach(obj -> addRelation(BehaviorAction.READ, obj));
                        return null;
                    }
                }
            }
            addRelation(BehaviorAction.READ, object(TargetType.Table, qn));
            if (ctx.timeTravelClause() != null) {
                visit(ctx.timeTravelClause());
            }
            if (ctx.sampleClause() != null) {
                visit(ctx.sampleClause());
            }
            return null;
        }
        return visitChildren(ctx);
    }

    @Override
    public Void visitTableFunctionCall(SnowflakeParser.TableFunctionCallContext ctx) {
        if (ctx.RESULT_SCAN() != null) {
            invokeBuiltInTableFunction("RESULT_SCAN", ctx.RESULT_SCAN().getSymbol(), ctx);
            return visitChildren(ctx);
        }
        if (ctx.FLATTEN() != null) {
            invokeBuiltInTableFunction("FLATTEN", ctx.FLATTEN().getSymbol(), ctx);
            return visitChildren(ctx);
        }
        if (ctx.GENERATOR() != null) {
            invokeBuiltInTableFunction("GENERATOR", ctx.GENERATOR().getSymbol(), ctx);
            return visitChildren(ctx);
        }
        if (ctx.IDENTIFIER() != null) {
            handleDynamicIdentifier(ctx, ctx.expression(0));
            return visitChildren(ctx);
        }
        if (ctx.TABLE() != null && ctx.functionCall() != null) {
            visit(ctx.functionCall());
            return null;
        }
        if (ctx.TABLE() != null && !ctx.expression().isEmpty()) {
            // TABLE(expression) with a non-functionCall expression (e.g. bind variable or dynamic string) is dynamic.
            SnowflakeParser.ExpressionContext arg = ctx.expression(0);
            if (!resolveStaticTableLiteral(ctx, arg)) {
                addRelation(BehaviorAction.UNSAFE, this.objects.unnamedObject(TargetType.Table, ctx, UmiTypes.Schema));
            }
            return visitChildren(ctx);
        }
        return visitChildren(ctx);
    }

    // -----------------------------------------------------------------------
    // DML
    // -----------------------------------------------------------------------

    @Override
    public Void visitInsertStatement(SnowflakeParser.InsertStatementContext ctx) {
        boolean overwrite = ctx.OVERWRITE() != null;
        List<SnowflakeParser.QualifiedNameContext> targets = ctx.qualifiedName();
        boolean singleValues = ctx.valuesClause().size() == 1 && ctx.query() == null;

        for (int i = 0; i < targets.size(); i++) {
            BehaviorObject target = object(TargetType.Table, targets.get(i));
            BehaviorRelation relation = addRelation(BehaviorAction.INSERT, target);
            if (overwrite) {
                // INSERT OVERWRITE truncates existing rows before inserting.
                addRelation(BehaviorAction.DELETE, target);
            }
            if (singleValues) {
                relation.setInsertRows((long) ctx.valuesClause(0).valueRow().size());
            }

            SfInsertDomain domain = new SfInsertDomain();
            configureName(domain, target);
            SnowflakeParser.ColumnNamesContext colsCtx = i < ctx.columnNames().size() ? ctx.columnNames(i) : null;
            domain.setColumns(columnNamesList(colsCtx));
            domain.setHasSpecifyColumn(colsCtx != null);
            domain.setConflict(overwrite ? RdbInsertConflictStrategy.UPDATE : RdbInsertConflictStrategy.NONE);
            domain.setHasWith(ctx.query() != null && ctx.query().withClause() != null);
            domain.setHasUnion(ctx.query() != null && !ctx.query().setOperator().isEmpty());
            domain.setOnlyValues(!ctx.valuesClause().isEmpty() && ctx.query() == null);
            domain.setMultipleValues(singleValues && ctx.valuesClause(0).valueRow().size() > 1);
            domain.setFromSelect(ctx.query() != null);
            domain.setHasSubQuery(contains(ctx, SnowflakeParser.QueryContext.class));
            domain.setHasNullValue(descendants(ctx, SnowflakeParser.LiteralContext.class).stream().anyMatch(l -> l.NULL() != null));
            addDomain(domain, RuleQueryType.INSERT);
        }

        if (ctx.expression() != null) {
            visit(ctx.expression());
        }
        for (SnowflakeParser.ValuesClauseContext vc : ctx.valuesClause()) {
            visit(vc);
        }
        if (ctx.query() != null) {
            visit(ctx.query());
        }
        return null;
    }

    @Override
    public Void visitUpdateStatement(SnowflakeParser.UpdateStatementContext ctx) {
        SnowflakeParser.QualifiedNameContext targetName = resolveUpdateTarget(ctx);
        BehaviorObject target = object(TargetType.Table, targetName);
        addRelation(BehaviorAction.UPDATE, target);

        SfUpdateDomain domain = new SfUpdateDomain();
        configureName(domain, target);
        domain.setSetColumns(ctx.assignment().stream().map(a -> lastIdentifier(a.qualifiedName())).toList());
        domain.setSelectInSet(ctx.assignment().stream().anyMatch(a -> contains(a, SnowflakeParser.QueryContext.class)));
        domain.setJoinTypes(extractJoinTypes(ctx.fromClause()));
        configureWhere(domain, ctx.whereClause());
        configureQueryFlags(domain, ctx);
        addDomain(domain, RuleQueryType.UPDATE);

        for (SnowflakeParser.AssignmentContext assignment : ctx.assignment()) {
            visit(assignment.expression());
        }
        if (ctx.fromClause() != null) {
            visit(ctx.fromClause());
        }
        if (ctx.whereClause() != null) {
            visit(ctx.whereClause());
        }
        return null;
    }

    @Override
    public Void visitDeleteStatement(SnowflakeParser.DeleteStatementContext ctx) {
        BehaviorObject target = object(TargetType.Table, ctx.qualifiedName());
        addRelation(BehaviorAction.DELETE, target);

        SfDeleteDomain domain = new SfDeleteDomain();
        configureName(domain, target);
        configureWhere(domain, ctx.whereClause());
        configureQueryFlags(domain, ctx);
        addDomain(domain, RuleQueryType.DELETE);

        for (SnowflakeParser.TableSourceContext usingSource : ctx.tableSource()) {
            visit(usingSource);
        }
        if (ctx.whereClause() != null) {
            visit(ctx.whereClause());
        }
        return null;
    }

    @Override
    public Void visitMergeStatement(SnowflakeParser.MergeStatementContext ctx) {
        BehaviorObject target = object(TargetType.Table, ctx.qualifiedName());
        addRelation(BehaviorAction.MERGE, target);

        SfUpdateDomain mergeDomain = new SfUpdateDomain();
        configureName(mergeDomain, target);
        mergeDomain.setHasWhere(true);
        mergeDomain.setWhereColumns(columnNamesIn(ctx.expression()));
        addDomain(mergeDomain, RuleQueryType.MERGE);

        for (SnowflakeParser.MergeClauseContext clause : ctx.mergeClause()) {
            if (clause.UPDATE() != null) {
                SfUpdateDomain updateDomain = new SfUpdateDomain();
                configureName(updateDomain, target);
                updateDomain.setSetColumns(clause.assignment().stream().map(a -> lastIdentifier(a.qualifiedName())).toList());
                updateDomain.setSelectInSet(clause.assignment().stream().anyMatch(a -> contains(a, SnowflakeParser.QueryContext.class)));
                updateDomain.setHasWhere(true);
                updateDomain.setWhereColumns(columnNamesIn(ctx.expression()));
                addDomain(updateDomain, RuleQueryType.UPDATE);
            } else if (clause.DELETE() != null) {
                SfDeleteDomain deleteDomain = new SfDeleteDomain();
                configureName(deleteDomain, target);
                deleteDomain.setHasWhere(true);
                deleteDomain.setWhereColumns(columnNamesIn(ctx.expression()));
                addDomain(deleteDomain, RuleQueryType.DELETE);
            } else if (clause.INSERT() != null) {
                SfInsertDomain insertDomain = new SfInsertDomain();
                configureName(insertDomain, target);
                insertDomain.setColumns(columnNamesList(clause.columnNames()));
                insertDomain.setHasSpecifyColumn(clause.columnNames() != null);
                insertDomain.setFromSelect(true);
                addDomain(insertDomain, RuleQueryType.INSERT);
            }
        }

        visit(ctx.tablePrimary());
        visit(ctx.expression());
        for (SnowflakeParser.MergeClauseContext clause : ctx.mergeClause()) {
            visit(clause);
        }
        return null;
    }

    // -----------------------------------------------------------------------
    // DDL
    // -----------------------------------------------------------------------

    @Override
    public Void visitCreateTable(SnowflakeParser.CreateTableContext ctx) {
        BehaviorObject dst = object(TargetType.Table, ctx.qualifiedName(0));
        addRelation(BehaviorAction.CREATE, dst);

        if ((ctx.CLONE() != null || ctx.LIKE() != null) && ctx.qualifiedName().size() > 1) {
            // CLONE / LIKE reads source table data or structure; require READ on source.
            BehaviorObject src = object(TargetType.Table, ctx.qualifiedName(1));
            addRelation(BehaviorAction.READ, src);
        }

        RdbTableDomain tableDomain = new RdbTableDomain();
        Map<TargetType, String> dstRes = resourceMap(dst);
        tableDomain.setCatalog(dstRes.get(TargetType.Catalog));
        tableDomain.setSchema(dstRes.get(TargetType.Schema));
        tableDomain.setTable(dstRes.get(TargetType.Table));

        List<String> colNames = new ArrayList<>();
        for (SnowflakeParser.TableElementContext element : ctx.tableElement()) {
            if (element.columnDefinition() != null) {
                buildColumnDomain(tableDomain, colNames, element.columnDefinition());
            } else if (element.tableConstraint() != null) {
                buildConstraintDomain(tableDomain, element.tableConstraint());
            }
        }
        tableDomain.setColumns(colNames);

        for (SnowflakeParser.TableOptionContext option : ctx.tableOption()) {
            if (option.COMMENT() != null && option.STRING() != null) {
                tableDomain.setComment(unquoteString(option.STRING().getSymbol()));
            }
        }
        if ((ctx.CLONE() != null || ctx.LIKE() != null) && ctx.qualifiedName().size() > 1) {
            Map<TargetType, String> srcRes = resourceMap(object(TargetType.Table, ctx.qualifiedName(1)));
            tableDomain.setSourceSchema(srcRes.get(TargetType.Schema));
            tableDomain.setSourceTable(srcRes.get(TargetType.Table));
        }

        addDomain(tableDomain, RuleQueryType.CREATE_TABLE);

        if (ctx.query() != null) {
            visit(ctx.query());
        }
        return null;
    }

    @Override
    public Void visitCreateView(SnowflakeParser.CreateViewContext ctx) {
        TargetType targetType = ctx.MATERIALIZED() != null ? TargetType.Materialized : TargetType.View;
        BehaviorObject view = object(targetType, ctx.qualifiedName());
        addRelation(BehaviorAction.CREATE, view);

        RdbViewDomain domain = (RdbViewDomain) SfRuleDomains.objectDomain(targetType, resourceMap(view));
        for (SnowflakeParser.ViewOptionContext option : ctx.viewOption()) {
            if (option.COMMENT() != null && option.STRING() != null) {
                domain.setComment(unquoteString(option.STRING().getSymbol()));
            }
        }
        addDomain(domain, RuleQueryType.CREATE_VIEW);

        if (ctx.query() != null) {
            visit(ctx.query());
        }
        return null;
    }

    @Override
    public Void visitCreateDatabase(SnowflakeParser.CreateDatabaseContext ctx) {
        BehaviorObject db = object(TargetType.Catalog, ctx.qualifiedName(0));
        addRelation(BehaviorAction.CREATE, db);
        if (ctx.CLONE() != null && ctx.qualifiedName().size() > 1) {
            addRelation(BehaviorAction.READ, object(TargetType.Catalog, ctx.qualifiedName(1)));
        } else if (ctx.SHARE() != null && ctx.qualifiedName().size() > 1) {
            addRelation(BehaviorAction.READ, object(TargetType.Object, ctx.qualifiedName(1)));
        }
        addDomain(SfRuleDomains.objectDomain(TargetType.Catalog, resourceMap(db)), RuleQueryType.CREATE_CATALOG);
        return null;
    }

    @Override
    public Void visitCreateSchema(SnowflakeParser.CreateSchemaContext ctx) {
        BehaviorObject schema = object(TargetType.Schema, ctx.qualifiedName(0));
        addRelation(BehaviorAction.CREATE, schema);
        if (ctx.CLONE() != null && ctx.qualifiedName().size() > 1) {
            addRelation(BehaviorAction.READ, object(TargetType.Schema, ctx.qualifiedName(1)));
        }
        addDomain(SfRuleDomains.objectDomain(TargetType.Schema, resourceMap(schema)), RuleQueryType.CREATE_SCHEMA);
        return null;
    }

    @Override
    public Void visitCreateSequence(SnowflakeParser.CreateSequenceContext ctx) {
        BehaviorObject seq = object(TargetType.Sequence, ctx.qualifiedName());
        addRelation(BehaviorAction.CREATE, seq);
        addDomain(SfRuleDomains.objectDomain(TargetType.Sequence, resourceMap(seq)), RuleQueryType.CREATE_SEQUENCE);
        return null;
    }

    @Override
    public Void visitCreateRoutine(SnowflakeParser.CreateRoutineContext ctx) {
        TargetType type = ctx.PROCEDURE() != null ? TargetType.Procedure : TargetType.Function;
        BehaviorObject routine = object(type, ctx.qualifiedName());
        addRelation(BehaviorAction.CREATE, routine);
        addDomain(SfRuleDomains.objectDomain(type, resourceMap(routine)), RuleQueryType.CREATE_PROG_OBJ);
        return null;
    }

    @Override
    public Void visitCreateOtherObject(SnowflakeParser.CreateOtherObjectContext ctx) {
        TargetType type = resolveOtherObjectType(ctx.STAGE() != null, ctx.PIPE() != null, ctx.TASK() != null, ctx.WAREHOUSE() != null, ctx.USER() != null, ctx.ROLE() != null, ctx
            .MASKING() != null, ctx.POLICY() != null, ctx.INTEGRATION() != null);
        BehaviorObject obj = object(type, ctx.qualifiedName());
        addRelation(BehaviorAction.CREATE, obj);
        RuleQueryType ruleType = ruleTypeForObject("CREATE", type);
        addDomain(SfRuleDomains.objectDomain(type, resourceMap(obj)), ruleType);
        return null;
    }

    @Override
    public Void visitAlterStatement(SnowflakeParser.AlterStatementContext ctx) {
        if (ctx.SESSION() != null) {
            addRelation(BehaviorAction.CONFIGURE, this.objects.unnamedObject(TargetType.ConfigKey, ctx, UmiTypes.Catalog));
            addDomain(new RdbResourceDomain(), RuleQueryType.SESSION_SETTING_WRITE);
            return null;
        }
        if (ctx.ACCOUNT() != null) {
            addRelation(BehaviorAction.CONFIGURE, this.objects.instanceObject(TargetType.ConfigKey, ctx));
            addDomain(new RdbResourceDomain(), RuleQueryType.SYSTEM_SETTING_WRITE);
            return null;
        }

        TargetType type = resolveDdlTargetType(ctx.TABLE() != null, ctx.VIEW() != null, ctx.MATERIALIZED() != null, ctx.DATABASE() != null, ctx.SCHEMA() != null, ctx
            .SEQUENCE() != null, ctx.FUNCTION() != null, ctx.PROCEDURE() != null, ctx
                .STAGE() != null, ctx.PIPE() != null, ctx.TASK() != null, ctx.WAREHOUSE() != null, ctx.USER() != null, ctx.ROLE() != null, false, ctx.POLICY() != null, false);

        SnowflakeParser.QualifiedNameContext targetQn = ctx.qualifiedName().isEmpty() ? null : ctx.qualifiedName(0);
        BehaviorObject subject = targetQn != null ? object(type, targetQn) : this.objects.unnamedObject(type, ctx, UmiTypes.Schema);

        if (ctx.renameTarget != null) {
            BehaviorObject newObj = object(type, ctx.renameTarget);
            BehaviorRelation rel = addRelation(BehaviorAction.RENAME, subject);
            rel.setTarget(List.of(newObj));
            RuleDomain domain = SfRuleDomains.objectDomain(type, resourceMap(subject));
            if (domain instanceof RdbTableDomain tableDomain) {
                tableDomain.setNewName(resourceMap(newObj).get(TargetType.Table));
            }
            addDomain(domain, renameRuleType(type));
            return null;
        }

        if (ctx.swapTarget != null) {
            // SWAP WITH mutates both objects; require ALTER on both.
            BehaviorObject other = object(type, ctx.swapTarget);
            addRelation(BehaviorAction.ALTER, subject);
            addRelation(BehaviorAction.ALTER, other);
            addDomain(SfRuleDomains.objectDomain(type, resourceMap(subject)), ruleTypeForObject("ALTER", type));
            addDomain(SfRuleDomains.objectDomain(type, resourceMap(other)), ruleTypeForObject("ALTER", type));
            return null;
        }

        addRelation(BehaviorAction.ALTER, subject);
        addDomain(SfRuleDomains.objectDomain(type, resourceMap(subject)), ruleTypeForObject("ALTER", type));
        return null;
    }

    @Override
    public Void visitDropStatement(SnowflakeParser.DropStatementContext ctx) {
        TargetType type = resolveDdlTargetType(ctx.TABLE() != null, ctx.VIEW() != null, ctx.MATERIALIZED() != null, ctx.DATABASE() != null, ctx.SCHEMA() != null, ctx
            .SEQUENCE() != null, ctx.FUNCTION() != null, ctx.PROCEDURE() != null, ctx
                .STAGE() != null, ctx.PIPE() != null, ctx.TASK() != null, ctx.WAREHOUSE() != null, ctx.USER() != null, ctx.ROLE() != null, false, ctx.POLICY() != null, false);
        BehaviorObject obj = object(type, ctx.qualifiedName());
        addRelation(BehaviorAction.DROP, obj);
        addDomain(SfRuleDomains.objectDomain(type, resourceMap(obj)), ruleTypeForObject("DROP", type));
        return null;
    }

    @Override
    public Void visitUndropStatement(SnowflakeParser.UndropStatementContext ctx) {
        TargetType type = TargetType.SchemaObject;
        if (ctx.TABLE() != null) {
            type = TargetType.Table;
        } else if (ctx.SCHEMA() != null) {
            type = TargetType.Schema;
        } else if (ctx.DATABASE() != null) {
            type = TargetType.Catalog;
        }
        BehaviorObject obj = object(type, ctx.qualifiedName());
        addRelation(BehaviorAction.RESTORE, obj);
        addDomain(SfRuleDomains.objectDomain(type, resourceMap(obj)), ruleTypeForObject("CREATE", type));
        return null;
    }

    @Override
    public Void visitTruncateStatement(SnowflakeParser.TruncateStatementContext ctx) {
        BehaviorObject tbl = object(TargetType.Table, ctx.qualifiedName());
        addRelation(BehaviorAction.DELETE, tbl);
        addDomain(SfRuleDomains.objectDomain(TargetType.Table, resourceMap(tbl)), RuleQueryType.TRUNCATE_TABLE);
        return null;
    }

    @Override
    public Void visitCommentStatement(SnowflakeParser.CommentStatementContext ctx) {
        if (ctx.COLUMN() != null) {
            List<String> parts = resolveQualifiedParts(TargetType.Column, ctx.qualifiedName(), false);
            List<String> tableParts = parts.size() > 1 ? parts.subList(0, parts.size() - 1) : parts;
            BehaviorObject tbl = this.objects.object(TargetType.Table, ctx.qualifiedName(), tableParts);
            addRelation(BehaviorAction.ALTER, tbl);
            addDomain(SfRuleDomains.objectDomain(TargetType.Table, resourceMap(tbl)), RuleQueryType.ALTER_TABLE);
            return null;
        }
        TargetType type = resolveDdlTargetType(ctx.TABLE() != null, ctx.VIEW() != null, false, ctx.DATABASE() != null, ctx.SCHEMA() != null, ctx.SEQUENCE() != null, ctx
            .FUNCTION() != null, ctx.PROCEDURE() != null, ctx
                .STAGE() != null, ctx.PIPE() != null, ctx.TASK() != null, ctx.WAREHOUSE() != null, ctx.USER() != null, ctx.ROLE() != null, false, ctx.POLICY() != null, false);
        BehaviorObject obj = object(type, ctx.qualifiedName());
        addRelation(BehaviorAction.ALTER, obj);
        addDomain(SfRuleDomains.objectDomain(type, resourceMap(obj)), RuleQueryType.COMMENT_TABLE);
        return null;
    }

    // -----------------------------------------------------------------------
    // Data Transfer, Stage Files, Calls, Dynamic SQL, Session, Security, Explain
    // -----------------------------------------------------------------------

    @Override
    public Void visitCopyIntoStatement(SnowflakeParser.CopyIntoStatementContext ctx) {
        int fromIdx = ctx.FROM().getSymbol().getTokenIndex();
        SnowflakeParser.StageRefContext dstStage = null;
        SnowflakeParser.StageRefContext srcStage = null;
        for (SnowflakeParser.StageRefContext stage : ctx.stageRef()) {
            if (stage.getStart().getTokenIndex() < fromIdx) {
                dstStage = stage;
            } else {
                srcStage = stage;
            }
        }
        TerminalNode dstUrl = null;
        TerminalNode srcUrl = null;
        for (TerminalNode str : ctx.STRING()) {
            if (str.getSymbol().getTokenIndex() < fromIdx) {
                dstUrl = str;
            } else {
                srcUrl = str;
            }
        }
        SnowflakeParser.QualifiedNameContext dstTable = null;
        SnowflakeParser.QualifiedNameContext srcTable = null;
        for (SnowflakeParser.QualifiedNameContext qn : ctx.qualifiedName()) {
            if (qn.getStart().getTokenIndex() < fromIdx) {
                dstTable = qn;
            } else {
                srcTable = qn;
            }
        }

        if (dstStage != null || dstUrl != null) {
            // Export: COPY INTO @stage|'s3://...' FROM tbl|(query)
            BehaviorObject fileObj = dstStage != null ? stageFileObject(dstStage) : urlFileObject(dstUrl.getSymbol());
            addRelation(BehaviorAction.EXPORT, fileObj);
            if (ctx.query() != null) {
                visit(ctx.query());
            } else if (srcTable != null) {
                addRelation(BehaviorAction.READ, object(TargetType.Table, srcTable));
            }
            addDomain(new RdbResourceDomain(), RuleQueryType.DATA_EXPORT);
            return null;
        }

        // Import: COPY INTO target_table FROM @stage|'url'|(query)|src_table
        if (dstTable != null) {
            BehaviorObject target = object(TargetType.Table, dstTable);
            addRelation(BehaviorAction.IMPORT, target);
            addRelation(BehaviorAction.INSERT, target);
            addDomain(SfRuleDomains.objectDomain(TargetType.Table, resourceMap(target)), RuleQueryType.DATA_IMPORT);
        }
        if (srcStage != null) {
            addRelation(BehaviorAction.READ, stageFileObject(srcStage));
        } else if (srcUrl != null) {
            addRelation(BehaviorAction.READ, urlFileObject(srcUrl.getSymbol()));
        } else if (ctx.query() != null) {
            visit(ctx.query());
        } else if (srcTable != null) {
            addRelation(BehaviorAction.READ, object(TargetType.Table, srcTable));
        }
        return null;
    }

    @Override
    public Void visitStageFileStatement(SnowflakeParser.StageFileStatementContext ctx) {
        BehaviorObject file = extractStageFileFromOpaque(ctx, ctx.opaqueClauseItem());
        if (ctx.PUT() != null) {
            addRelation(BehaviorAction.IMPORT, file);
            addDomain(new RdbResourceDomain(), RuleQueryType.DATA_IMPORT);
        } else if (ctx.GET() != null) {
            addRelation(BehaviorAction.EXPORT, file);
            addDomain(new RdbResourceDomain(), RuleQueryType.DATA_EXPORT);
        } else if (ctx.REMOVE() != null || ctx.RM() != null) {
            addRelation(BehaviorAction.PURGE, file);
            addRelation(BehaviorAction.DELETE, file);
            addDomain(new RdbResourceDomain(), RuleQueryType.ADMIN);
        } else {
            addRelation(BehaviorAction.READ, file);
            addDomain(new RdbResourceDomain(), RuleQueryType.METADATA);
        }
        return null;
    }

    @Override
    public Void visitCallStatement(SnowflakeParser.CallStatementContext ctx) {
        BehaviorObject proc = object(TargetType.Procedure, ctx.qualifiedName());
        addRelation(BehaviorAction.CALL, proc);

        RdbCallDomain domain = new RdbCallDomain();
        configureName(domain, proc);
        domain.setFunc(false);
        List<String> args = new ArrayList<>();
        for (SnowflakeParser.NamedArgContext namedArg : ctx.namedArg()) {
            args.add(namedArg.getText());
            visit(namedArg.expression());
        }
        for (SnowflakeParser.ExpressionContext expr : ctx.expression()) {
            args.add(expr.getText());
            visit(expr);
        }
        domain.setArgs(args);
        domain.setEmptyArg(args.isEmpty());
        addDomain(domain, RuleQueryType.CALL);
        return null;
    }

    @Override
    public Void visitExecuteImmediateStatement(SnowflakeParser.ExecuteImmediateStatementContext ctx) {
        // Dynamic SQL cannot be statically verified; always require UNSAFE authorization.
        addRelation(BehaviorAction.UNSAFE, this.objects.instanceObject(TargetType.ProgramObject, ctx));
        addDomain(new RdbResourceDomain(), RuleQueryType.BLOCK);
        if (ctx.expression() != null) {
            visit(ctx.expression());
        }
        return null;
    }

    @Override
    public Void visitScriptingBlock(SnowflakeParser.ScriptingBlockContext ctx) {
        // Anonymous Snowflake Scripting blocks can execute arbitrary control flow and mutations.
        addRelation(BehaviorAction.UNSAFE, this.objects.instanceObject(TargetType.ProgramObject, ctx));
        for (SnowflakeParser.SplitBlockStatementContext inner : descendants(ctx, SnowflakeParser.SplitBlockStatementContext.class)) {
            if (inner.splitBodyHead() != null && inner.getStart() != null && inner.getStop() != null) {
                String originalText = inner.getStart().getInputStream().getText(Interval.of(inner.getStart().getStartIndex(), inner.getStop().getStopIndex()));
                analyzeEmbeddedBlockStatement(originalText);
            }
        }
        addDomain(new RdbResourceDomain(), RuleQueryType.BLOCK);
        return null;
    }

    @Override
    public Void visitUseStatement(SnowflakeParser.UseStatementContext ctx) {
        String targetName = firstNonEmptyOpaqueWord(ctx.opaqueClauseItem());
        if (ctx.DATABASE() != null) {
            BehaviorObject db = targetName != null ? this.objects.object(TargetType.Catalog, ctx, List.of(targetName)) : this.objects
                .unnamedObject(TargetType.Catalog, ctx, UmiTypes.Instance);
            addRelation(BehaviorAction.SWITCH, db);
            addDomain(new RdbResourceDomain(), RuleQueryType.SWITCH_CATALOG);
        } else if (ctx.SCHEMA() != null) {
            BehaviorObject sc = targetName != null ? this.objects.object(TargetType.Schema, ctx, List.of(targetName)) : this.objects
                .unnamedObject(TargetType.Schema, ctx, UmiTypes.Catalog);
            addRelation(BehaviorAction.SWITCH, sc);
            addDomain(new RdbResourceDomain(), RuleQueryType.SWITCH_SCHEMA);
        } else if (ctx.WAREHOUSE() != null) {
            BehaviorObject wh = targetName != null ? this.objects.instanceObject(TargetType.ResourceGroup, ctx, targetName) : this.objects
                .instanceObject(TargetType.ResourceGroup, ctx);
            addRelation(BehaviorAction.CONFIGURE, wh);
            addDomain(new RdbResourceDomain(), RuleQueryType.SESSION_SETTING_WRITE);
        } else {
            BehaviorObject role = targetName != null ? this.objects.instanceObject(TargetType.Role, ctx, targetName) : this.objects.instanceObject(TargetType.Role, ctx);
            addRelation(BehaviorAction.SWITCH, role);
            addDomain(new RdbResourceDomain(), RuleQueryType.SWITCH_ROLE);
        }
        return null;
    }

    @Override
    public Void visitShowStatement(SnowflakeParser.ShowStatementContext ctx) {
        addRelation(BehaviorAction.READ, this.objects.unnamedObject(TargetType.Query, ctx, UmiTypes.Schema));
        addDomain(new RdbResourceDomain(), RuleQueryType.METADATA);
        return null;
    }

    @Override
    public Void visitDescribeStatement(SnowflakeParser.DescribeStatementContext ctx) {
        addRelation(BehaviorAction.READ, this.objects.unnamedObject(TargetType.Query, ctx, UmiTypes.Schema));
        addDomain(new RdbResourceDomain(), RuleQueryType.METADATA);
        return null;
    }

    @Override
    public Void visitTransactionStatement(SnowflakeParser.TransactionStatementContext ctx) {
        addRelation(BehaviorAction.SWITCH, this.objects.unnamedObject(TargetType.Transaction, ctx, UmiTypes.Catalog));
        addDomain(new RdbResourceDomain(), RuleQueryType.TRANSACTION);
        return null;
    }

    @Override
    public Void visitSessionVarStatement(SnowflakeParser.SessionVarStatementContext ctx) {
        BehaviorAction action = ctx.UNSET() != null ? BehaviorAction.RESET : BehaviorAction.CONFIGURE;
        String varName = firstNonEmptyOpaqueWord(ctx.opaqueClauseItem());
        BehaviorObject key = varName != null ? this.objects.instanceObject(TargetType.ConfigKey, ctx, varName) : this.objects.instanceObject(TargetType.ConfigKey, ctx);
        addRelation(action, key);
        addDomain(new RdbResourceDomain(), RuleQueryType.SESSION_VARIABLE_RW);
        return null;
    }

    @Override
    public Void visitGrantStatement(SnowflakeParser.GrantStatementContext ctx) {
        String firstWord = firstNonEmptyOpaqueWord(ctx.opaqueClauseItem());
        BehaviorAction action = "OWNERSHIP".equalsIgnoreCase(firstWord) ? BehaviorAction.TRANSFER : BehaviorAction.GRANT;
        addRelation(action, this.objects.instanceObject(TargetType.Instance, ctx));
        addDomain(new RdbResourceDomain(), action == BehaviorAction.TRANSFER ? RuleQueryType.TRANSFER_PRIVILEGE : RuleQueryType.GRANT);
        return null;
    }

    @Override
    public Void visitRevokeStatement(SnowflakeParser.RevokeStatementContext ctx) {
        addRelation(BehaviorAction.REVOKE, this.objects.instanceObject(TargetType.Instance, ctx));
        addDomain(new RdbResourceDomain(), RuleQueryType.REVOKE);
        return null;
    }

    @Override
    public Void visitExplainStatement(SnowflakeParser.ExplainStatementContext ctx) {
        boolean previous = this.explaining;
        this.explaining = true;
        int start = this.result.getBehavior().getRelations().size();
        visit(ctx.statement());
        this.explaining = previous;

        // EXPLAIN inspects plans without executing writes, but still requires READ on referenced objects.
        for (int i = start; i < this.result.getBehavior().getRelations().size(); i++) {
            BehaviorRelation rel = this.result.getBehavior().getRelations().get(i);
            if (rel.getSubject() != null && rel.getSubject().getObjectType() == TargetType.Function) {
                rel.setAction(BehaviorAction.CALL);
            } else if (rel.getAction() != BehaviorAction.UNSAFE) {
                rel.setAction(BehaviorAction.READ);
            }
        }
        this.result.getBehavior().setStatementType(SplitQueryType.PERFORMANCE);
        return null;
    }

    // -----------------------------------------------------------------------
    // Functions, Context Functions & Sequences
    // -----------------------------------------------------------------------

    @Override
    public Void visitFunctionCall(SnowflakeParser.FunctionCallContext ctx) {
        SnowflakeParser.QualifiedNameContext qn = ctx.qualifiedName();
        boolean bareUnquoted = isSingleUnquoted(qn);
        BehaviorObject fnObj = functionObject(qn);

        if (bareUnquoted && executesFunction(ctx)) {
            String fnName = normalizeIdentifier(qn.identifier(0));
            FunctionBehavior behavior = SfResourceRegistry.instance().functionBehavior(fnName, this.version);
            int relStart = this.result.getBehavior().getRelations().size();
            this.objects.applyFunctionBehavior(this.result.getBehavior(), fnObj, behavior, ctx);
            if (behavior.targetType() == TargetType.File && !ctx.expression().isEmpty() && this.result.getBehavior().getRelations().size() > relStart + 1) {
                SnowflakeParser.ExpressionContext firstArg = ctx.expression(0);
                Token argStart = firstArg.getStart();
                if (argStart == firstArg.getStop() && argStart.getType() == SnowflakeParser.STRING) {
                    String path = unquoteString(argStart).replaceFirst("^/+", "");
                    BehaviorObject fileTarget = this.objects.instanceObject(TargetType.File, argStart, path);
                    fileTarget.setObjectName(new ObjectName(null, null, path));
                    this.result.getBehavior().getRelations().get(relStart + 1).setSubject(fileTarget);
                }
            }
        } else {
            addRelation(BehaviorAction.CALL, fnObj);
        }

        RdbCallDomain domain = new RdbCallDomain();
        configureName(domain, fnObj);
        domain.setFunc(true);
        List<String> args = new ArrayList<>();
        for (SnowflakeParser.NamedArgContext namedArg : ctx.namedArg()) {
            args.add(namedArg.getText());
        }
        for (SnowflakeParser.ExpressionContext expr : ctx.expression()) {
            args.add(expr.getText());
        }
        domain.setArgs(args);
        domain.setEmptyArg(args.isEmpty());
        addDomain(domain, RuleQueryType.CALL);

        return visitChildren(ctx);
    }

    @Override
    public Void visitContextFunction(SnowflakeParser.ContextFunctionContext ctx) {
        if (!(ctx.getParent() instanceof SnowflakeParser.PrimaryContext)) {
            return null;
        }
        String fnName = ctx.getText().toUpperCase(Locale.ROOT);
        BehaviorObject fnObj = this.objects.object(TargetType.Function, ctx, List.of(fnName));
        if (executesFunction(ctx)) {
            FunctionBehavior behavior = SfResourceRegistry.instance().functionBehavior(fnName, this.version);
            this.objects.applyFunctionBehavior(this.result.getBehavior(), fnObj, behavior, ctx);
        } else {
            addRelation(BehaviorAction.CALL, fnObj);
        }
        RdbCallDomain domain = new RdbCallDomain();
        configureName(domain, fnObj);
        domain.setFunc(true);
        domain.setArgs(List.of());
        domain.setEmptyArg(true);
        addDomain(domain, RuleQueryType.CALL);
        return null;
    }

    @Override
    public Void visitPrimary(SnowflakeParser.PrimaryContext ctx) {
        SnowflakeParser.QualifiedNameContext qn = ctx.qualifiedName();
        if (qn != null && qn.identifier().size() > 1) {
            SnowflakeParser.IdentifierContext tail = qn.identifier(qn.identifier().size() - 1);
            if (tail.QUOTED_IDENTIFIER() == null && "NEXTVAL".equals(normalizeIdentifier(tail))) {
                List<String> parts = resolveQualifiedParts(TargetType.Sequence, qn, false);
                String prefix = parts.get(0);
                boolean isTableAlias = parts.size() == 2 && isVisibleTableAlias(prefix);
                if (!isTableAlias) {
                    BehaviorObject seq = this.objects.object(TargetType.Sequence, qn, parts.subList(0, parts.size() - 1));
                    addRelation(BehaviorAction.UPDATE, seq);
                }
            }
        }
        return visitChildren(ctx);
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private void invokeBuiltInTableFunction(String fnName, Token token, ParserRuleContext ctx) {
        BehaviorObject fnObj = this.objects.object(TargetType.Function, token, List.of(fnName));
        if (executesFunction(ctx)) {
            FunctionBehavior behavior = SfResourceRegistry.instance().functionBehavior(fnName, this.version);
            this.objects.applyFunctionBehavior(this.result.getBehavior(), fnObj, behavior, ctx);
        } else {
            addRelation(BehaviorAction.CALL, fnObj);
        }
    }

    private void handleDynamicIdentifier(ParserRuleContext ctx, SnowflakeParser.ExpressionContext arg) {
        if (!resolveStaticTableLiteral(ctx, arg)) {
            addRelation(BehaviorAction.UNSAFE, this.objects.unnamedObject(TargetType.Table, ctx, UmiTypes.Schema));
        }
    }

    private boolean resolveStaticTableLiteral(ParserRuleContext ctx, SnowflakeParser.ExpressionContext arg) {
        if (arg == null) {
            return false;
        }
        Token start = arg.getStart();
        if (start != arg.getStop() || start.getType() != SnowflakeParser.STRING) {
            return false;
        }
        String raw = unquoteString(start).trim();
        if (raw.isEmpty() || raw.contains("/") || raw.contains(";")) {
            return false;
        }
        // Parse static IDENTIFIER('db.s.t') or IDENTIFIER('db..t') through SnowflakeParser.qualifiedName.
        try {
            var lexer = SfDslProvider.INSTANCE.createLexer(CharStreams.fromString(raw));
            lexer.removeErrorListeners();
            SnowflakeParser parser = (SnowflakeParser) SfDslProvider.INSTANCE.createParser(lexer);
            parser.removeErrorListeners();
            SnowflakeParser.QualifiedNameContext qn = parser.qualifiedName();
            if (parser.getNumberOfSyntaxErrors() == 0 && parser.getTokenStream().LA(1) == Token.EOF) {
                List<String> parts = resolveQualifiedParts(TargetType.Table, qn, false);
                addRelation(BehaviorAction.READ, this.objects.object(TargetType.Table, ctx, parts));
                return true;
            }
        } catch (RuntimeException ignored) {
        }
        return false;
    }

    private void analyzeEmbeddedBlockStatement(String stmtText) {
        if (StringUtils.isBlank(stmtText)) {
            return;
        }
        try {
            var lexer = SfDslProvider.INSTANCE.createLexer(CharStreams.fromString(stmtText));
            lexer.removeErrorListeners();
            SnowflakeParser parser = (SnowflakeParser) SfDslProvider.INSTANCE.createParser(lexer);
            parser.removeErrorListeners();
            SnowflakeParser.StatementRootContext tree = parser.statementRoot();
            if (parser.getNumberOfSyntaxErrors() == 0) {
                visit(tree);
            }
        } catch (RuntimeException ignored) {
            // Block already carries BehaviorAction.UNSAFE; best-effort inner extraction never relaxes it.
        }
    }

    private SnowflakeParser.QualifiedNameContext resolveUpdateTarget(SnowflakeParser.UpdateStatementContext ctx) {
        SnowflakeParser.QualifiedNameContext targetName = ctx.qualifiedName();
        if (ctx.fromClause() == null || !isSingleUnquoted(targetName) || ctx.alias() != null) {
            return targetName;
        }
        String targetIdent = normalizeIdentifier(targetName.identifier(0));
        List<SnowflakeParser.QualifiedNameContext> matches = new ArrayList<>();
        for (SnowflakeParser.TableSourceContext source : ctx.fromClause().tableSource()) {
            List<SnowflakeParser.TablePrimaryContext> primaries = new ArrayList<>();
            primaries.add(source.tablePrimary());
            for (SnowflakeParser.JoinClauseContext join : source.joinClause()) {
                primaries.add(join.tablePrimary());
            }
            for (SnowflakeParser.TablePrimaryContext primary : primaries) {
                if (primary.alias() != null && normalizeIdentifier(primary.alias().identifier()).equals(targetIdent)) {
                    if (primary.qualifiedName() == null) {
                        throw unsupported(primary, "Update target alias references a derived table or stage");
                    }
                    matches.add(primary.qualifiedName());
                }
            }
        }
        if (matches.size() > 1) {
            throw unsupported(ctx, "Ambiguous UPDATE target alias: " + targetIdent);
        }
        if (matches.size() == 1) {
            return matches.get(0);
        }
        return targetName;
    }

    private void buildColumnDomain(RdbTableDomain tableDomain, List<String> colNames, SnowflakeParser.ColumnDefinitionContext colDef) {
        String colName = normalizeIdentifier(colDef.identifier());
        colNames.add(colName);

        RdbColumnDomain colDomain = new RdbColumnDomain();
        colDomain.setCatalog(tableDomain.getCatalog());
        colDomain.setSchema(tableDomain.getSchema());
        colDomain.setTable(tableDomain.getTable());
        colDomain.setColumn(colName);
        colDomain.setTypeName(colDef.dataType().identifier().getText().toUpperCase(Locale.ROOT));
        colDomain.setTypeDesc(colDef.dataType().getText());
        colDomain.setNullable(true);

        for (SnowflakeParser.ColumnOptionContext opt : colDef.columnOption()) {
            if (opt.NOT() != null && opt.NULL() != null) {
                colDomain.setNullable(false);
            } else if (opt.PRIMARY() != null) {
                colDomain.setPrimary(true);
                tableDomain.setHasPrimary(true);
            } else if (opt.UNIQUE() != null) {
                colDomain.setUnique(true);
                tableDomain.setHasUnique(true);
            } else if (opt.REFERENCES() != null) {
                colDomain.setForeign(true);
                tableDomain.setHasForeignKey(true);
                if (opt.qualifiedName() != null) {
                    addRelation(BehaviorAction.READ, object(TargetType.Table, opt.qualifiedName()));
                }
            } else if (opt.COMMENT() != null && opt.STRING() != null) {
                colDomain.setComment(unquoteString(opt.STRING().getSymbol()));
            } else if (opt.DEFAULT() != null && opt.expression() != null) {
                colDomain.setDefaultValue(opt.expression().getText());
            }
        }
        tableDomain.getColumnDomains().add(colDomain);
    }

    private void buildConstraintDomain(RdbTableDomain tableDomain, SnowflakeParser.TableConstraintContext conCtx) {
        RdbConstraintDomain conDomain = new RdbConstraintDomain();
        conDomain.setTableCatalog(tableDomain.getCatalog());
        conDomain.setTableSchema(tableDomain.getSchema());
        conDomain.setTableName(tableDomain.getTable());
        if (conCtx.identifier() != null) {
            conDomain.setName(normalizeIdentifier(conCtx.identifier()));
        }
        if (conCtx.PRIMARY() != null) {
            conDomain.setType(SqlConstraintType.Primary);
            conDomain.setColumns(columnNamesList(conCtx.columnNames(0)));
            tableDomain.setHasPrimary(true);
        } else if (conCtx.UNIQUE() != null) {
            conDomain.setType(SqlConstraintType.Unique);
            conDomain.setColumns(columnNamesList(conCtx.columnNames(0)));
            tableDomain.setHasUnique(true);
        } else if (conCtx.FOREIGN() != null) {
            conDomain.setType(SqlConstraintType.ForeignKey);
            conDomain.setColumns(columnNamesList(conCtx.columnNames(0)));
            tableDomain.setHasForeignKey(true);
            if (conCtx.qualifiedName() != null) {
                addRelation(BehaviorAction.READ, object(TargetType.Table, conCtx.qualifiedName()));
            }
        } else if (conCtx.CHECK() != null) {
            conDomain.setType(SqlConstraintType.Check);
        }
        tableDomain.getConstraintDomains().add(conDomain);
    }

    private BehaviorObject object(TargetType type, SnowflakeParser.QualifiedNameContext qn) {
        List<String> parts = resolveQualifiedParts(type, qn, false);
        return this.objects.object(type, qn, parts);
    }

    private BehaviorObject functionObject(SnowflakeParser.QualifiedNameContext qn) {
        // Retain surrounding double quotes on function identifiers so AbstractSysObjectRegistrySpi
        // rejects quoted function names from built-in exemption, while BehaviorRelations strips quotes for grants.
        List<String> parts = resolveQualifiedParts(TargetType.Function, qn, true);
        return this.objects.object(TargetType.Function, qn, parts);
    }

    private List<String> resolveQualifiedParts(TargetType type, SnowflakeParser.QualifiedNameContext qn, boolean preserveQuotes) {
        List<SnowflakeParser.IdentifierContext> ids = qn.identifier();
        if (qn.DOT().size() == 2 && ids.size() == 2) {
            // Snowflake omitted-schema syntax: db..obj resolves schema to active schema (or PUBLIC).
            String catalog = preserveQuotes ? rawIdentPart(ids.get(0)) : normalizeIdentifier(ids.get(0));
            String schema = activeSchemaOrPublic();
            String obj = preserveQuotes ? rawIdentPart(ids.get(1)) : normalizeIdentifier(ids.get(1));
            return List.of(catalog, schema, obj);
        }
        List<String> parts = new ArrayList<>(ids.size());
        for (SnowflakeParser.IdentifierContext id : ids) {
            parts.add(preserveQuotes ? rawIdentPart(id) : normalizeIdentifier(id));
        }
        return parts;
    }

    private String activeSchemaOrPublic() {
        Object schema = this.levels.get(UmiTypes.Schema);
        if (schema != null && StringUtils.isNotBlank(schema.toString())) {
            return schema.toString();
        }
        return "PUBLIC";
    }

    private BehaviorObject stageFileObject(SnowflakeParser.StageRefContext stageRef) {
        String text = stageRef.getText();
        String path = text.replaceFirst("^@+", "").replaceFirst("^/+", "").replaceFirst("/+$", "");
        if (path.isBlank()) {
            path = text;
        }
        BehaviorObject obj = this.objects.instanceObject(TargetType.File, stageRef, path);
        obj.setObjectName(new ObjectName(null, null, path));
        return obj;
    }

    private BehaviorObject urlFileObject(Token strToken) {
        String url = unquoteString(strToken).replaceFirst("^/+", "").replaceFirst("/+$", "");
        BehaviorObject obj = this.objects.instanceObject(TargetType.File, strToken, url);
        obj.setObjectName(new ObjectName(null, null, url));
        return obj;
    }

    private BehaviorObject extractStageFileFromOpaque(ParserRuleContext ctx, List<SnowflakeParser.OpaqueClauseItemContext> items) {
        for (SnowflakeParser.OpaqueClauseItemContext item : items) {
            String text = item.getText();
            if (text.startsWith("@")) {
                String path = text.replaceFirst("^@+", "").replaceFirst("^/+", "").replaceFirst("/+$", "");
                String safePath = path.isBlank() ? text : path;
                BehaviorObject obj = this.objects.instanceObject(TargetType.File, item, safePath);
                obj.setObjectName(new ObjectName(null, null, safePath));
                return obj;
            }
        }
        return this.objects.instanceObject(TargetType.File, ctx);
    }

    private boolean executesFunction(ParseTree tree) {
        if (this.explaining) {
            return false;
        }
        for (ParseTree parent = tree.getParent(); parent != null; parent = parent.getParent()) {
            if (parent instanceof SnowflakeParser.CreateRoutineContext || parent instanceof SnowflakeParser.CreateViewContext) {
                return false;
            }
        }
        return true;
    }

    private BehaviorRelation addRelation(BehaviorAction action, BehaviorObject subject) {
        BehaviorRelation relation = new BehaviorRelation();
        relation.setAction(action);
        relation.setSubject(subject);
        this.result.getBehavior().getRelations().add(relation);
        return relation;
    }

    private void addDomain(RuleDomain domain, RuleQueryType type) {
        domain.setSqlType(type);
        domain.setSplitScript(this.script);
        this.result.getDomains().add(domain);
    }

    private List<BehaviorObject> readObjectsSince(int startIndex) {
        List<BehaviorObject> list = new ArrayList<>();
        List<BehaviorRelation> relations = this.result.getBehavior().getRelations();
        for (int i = startIndex; i < relations.size(); i++) {
            BehaviorRelation rel = relations.get(i);
            if (rel.getAction() == BehaviorAction.READ && rel.getSubject() != null) {
                TargetType type = rel.getSubject().getObjectType();
                if (type == TargetType.Table || type == TargetType.View || type == TargetType.Materialized) {
                    list.add(rel.getSubject());
                }
            }
        }
        return list;
    }

    private Map<TargetType, String> resourceMap(BehaviorObject object) {
        Map<TargetType, String> map = new HashMap<>();
        ObjectName name = object == null ? null : object.getObjectName();
        String activeCatalog = this.levels.get(UmiTypes.Catalog) == null ? null : this.levels.get(UmiTypes.Catalog).toString();
        String activeSchema = this.levels.get(UmiTypes.Schema) == null ? null : this.levels.get(UmiTypes.Schema).toString();
        if (name == null) {
            if (activeCatalog != null) {
                map.put(TargetType.Catalog, activeCatalog);
            }
            if (activeSchema != null) {
                map.put(TargetType.Schema, activeSchema);
            }
            return map;
        }

        TargetType type = object.getObjectType();
        if (type == TargetType.Catalog) {
            map.put(TargetType.Catalog, name.getCatalog() != null ? name.getCatalog() : name.getObjectName());
        } else if (type == TargetType.Schema) {
            map.put(TargetType.Catalog, name.getCatalog() != null ? name.getCatalog() : activeCatalog);
            map.put(TargetType.Schema, name.getSchema() != null ? name.getSchema() : name.getObjectName());
        } else {
            map.put(TargetType.Catalog, name.getCatalog() != null ? name.getCatalog() : activeCatalog);
            map.put(TargetType.Schema, name.getSchema() != null ? name.getSchema() : activeSchema);
            map.put(type, stripQuotes(name.getObjectName()));
        }
        return map;
    }

    private void configureName(RdbConfigNames domain, BehaviorObject object) {
        Map<TargetType, String> map = resourceMap(object);
        String name = map.get(object.getObjectType());
        domain.configName(map.get(TargetType.Catalog), map.get(TargetType.Schema), name);
    }

    private void configureWhere(RdbWhereDomain domain, SnowflakeParser.WhereClauseContext where) {
        if (where == null) {
            return;
        }
        domain.setHasWhere(true);
        domain.setWhereColumns(columnNamesIn(where.expression()));
        domain.setSelectInWhere(contains(where, SnowflakeParser.QueryContext.class));
    }

    private void configureQueryFlags(RdbQueryDomain domain, ParserRuleContext ctx) {
        domain.setHasWith(this.cteScopes.stream().anyMatch(scope -> !scope.isEmpty()) || contains(ctx, SnowflakeParser.WithClauseContext.class));
    }

    private List<RdbJoinType> extractJoinTypes(SnowflakeParser.FromClauseContext fromClause) {
        if (fromClause == null) {
            return List.of();
        }
        List<RdbJoinType> joins = new ArrayList<>();
        if (fromClause.tableSource().size() > 1) {
            joins.add(RdbJoinType.CROSS_JOIN);
        }
        for (SnowflakeParser.TableSourceContext source : fromClause.tableSource()) {
            for (SnowflakeParser.JoinClauseContext join : source.joinClause()) {
                if (join.LEFT() != null) {
                    joins.add(RdbJoinType.LEFT_JOIN);
                } else if (join.RIGHT() != null) {
                    joins.add(RdbJoinType.RIGHT_JOIN);
                } else if (join.FULL() != null) {
                    joins.add(RdbJoinType.OTHER_JOIN);
                } else if (join.CROSS() != null) {
                    joins.add(RdbJoinType.CROSS_JOIN);
                } else {
                    joins.add(RdbJoinType.INNER_JOIN);
                }
            }
        }
        return joins;
    }

    private Set<String> collectLocalAliases(SnowflakeParser.FromClauseContext fromClause) {
        if (fromClause == null) {
            return Set.of();
        }
        Set<String> aliases = new java.util.HashSet<>();
        for (SnowflakeParser.TableSourceContext source : fromClause.tableSource()) {
            collectPrimaryAlias(source.tablePrimary(), aliases);
            for (SnowflakeParser.JoinClauseContext join : source.joinClause()) {
                collectPrimaryAlias(join.tablePrimary(), aliases);
            }
        }
        return aliases;
    }

    private void collectPrimaryAlias(SnowflakeParser.TablePrimaryContext primary, Set<String> aliases) {
        if (primary == null) {
            return;
        }
        if (primary.alias() != null) {
            aliases.add(normalizeIdentifier(primary.alias().identifier()));
        } else if (primary.qualifiedName() != null) {
            aliases.add(lastIdentifier(primary.qualifiedName()));
        }
    }

    private boolean isVisibleTableAlias(String ident) {
        for (Set<String> scope : this.aliasScopes) {
            if (scope.contains(ident)) {
                return true;
            }
        }
        return false;
    }

    private List<String> columnNamesIn(ParseTree tree) {
        if (tree == null) {
            return List.of();
        }
        List<String> cols = new ArrayList<>();
        for (SnowflakeParser.PrimaryContext primary : descendants(tree, SnowflakeParser.PrimaryContext.class)) {
            if (primary.qualifiedName() != null) {
                String col = lastIdentifier(primary.qualifiedName());
                if (!cols.contains(col)) {
                    cols.add(col);
                }
            }
        }
        return cols;
    }

    private List<String> columnNamesList(SnowflakeParser.ColumnNamesContext ctx) {
        if (ctx == null) {
            return List.of();
        }
        return ctx.identifier().stream().map(SfBehaviorParserVisitor::normalizeIdentifier).toList();
    }

    private static TargetType resolveDdlTargetType(boolean table, boolean view, boolean materialized, boolean database, boolean schema, boolean sequence, boolean function,
                                                   boolean procedure, boolean stage, boolean pipe, boolean task, boolean warehouse, boolean user, boolean role, boolean masking,
                                                   boolean policy, boolean integration) {
        if (table) {
            return TargetType.Table;
        }
        if (materialized) {
            return TargetType.Materialized;
        }
        if (view) {
            return TargetType.View;
        }
        if (database) {
            return TargetType.Catalog;
        }
        if (schema) {
            return TargetType.Schema;
        }
        if (sequence) {
            return TargetType.Sequence;
        }
        if (function) {
            return TargetType.Function;
        }
        if (procedure) {
            return TargetType.Procedure;
        }
        return resolveOtherObjectType(stage, pipe, task, warehouse, user, role, masking, policy, integration);
    }

    private static TargetType resolveOtherObjectType(boolean stage, boolean pipe, boolean task, boolean warehouse, boolean user, boolean role, boolean masking, boolean policy,
                                                     boolean integration) {
        if (stage) {
            return TargetType.StorageVolume;
        }
        if (pipe) {
            return TargetType.Pipe;
        }
        if (task) {
            return TargetType.Job;
        }
        if (warehouse) {
            return TargetType.ResourceGroup;
        }
        if (user) {
            return TargetType.User;
        }
        if (role) {
            return TargetType.Role;
        }
        if (masking && policy) {
            return TargetType.MaskingPolicy;
        }
        if (policy) {
            return TargetType.Policy;
        }
        if (integration) {
            return TargetType.SecurityIntegration;
        }
        return TargetType.SchemaObject;
    }

    private static RuleQueryType ruleTypeForObject(String verb, TargetType type) {
        String obj = switch (type) {
            case Catalog -> "CATALOG";
            case Schema -> "SCHEMA";
            case Table -> "TABLE";
            case View, Materialized -> "VIEW";
            case Sequence -> "SEQUENCE";
            case Function, Procedure -> "PROG_OBJ";
            case User -> "USER";
            case Role -> "ROLE";
            case Policy, MaskingPolicy -> "POLICY";
            case ResourceGroup -> "RESOURCE_GROUP";
            case Job -> "JOB";
            default -> null;
        };
        if (obj == null) {
            return RuleQueryType.ADMIN;
        }
        try {
            return RuleQueryType.valueOf(verb + "_" + obj);
        } catch (IllegalArgumentException ignored) {
            return RuleQueryType.ADMIN;
        }
    }

    private static RuleQueryType renameRuleType(TargetType type) {
        return switch (type) {
            case Catalog -> RuleQueryType.RENAME_CATALOG;
            case Schema -> RuleQueryType.RENAME_SCHEMA;
            case Table -> RuleQueryType.RENAME_TABLE;
            case View, Materialized -> RuleQueryType.RENAME_VIEW;
            default -> ruleTypeForObject("ALTER", type);
        };
    }

    private static String firstNonEmptyOpaqueWord(List<SnowflakeParser.OpaqueClauseItemContext> items) {
        if (items == null) {
            return null;
        }
        for (SnowflakeParser.OpaqueClauseItemContext item : items) {
            String text = item.getText();
            if (StringUtils.isBlank(text) || "=".equals(text) || "(".equals(text) || ")".equals(text)) {
                continue;
            }
            if (text.length() >= 2 && text.startsWith("\"") && text.endsWith("\"")) {
                return text.substring(1, text.length() - 1).replace("\"\"", "\"");
            }
            return text.toUpperCase(Locale.ROOT);
        }
        return null;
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

    private static String rawIdentPart(SnowflakeParser.IdentifierContext id) {
        if (id.QUOTED_IDENTIFIER() != null) {
            return id.QUOTED_IDENTIFIER().getText();
        }
        return id.getText().toUpperCase(Locale.ROOT);
    }

    private static String lastIdentifier(SnowflakeParser.QualifiedNameContext qn) {
        List<SnowflakeParser.IdentifierContext> ids = qn.identifier();
        return normalizeIdentifier(ids.get(ids.size() - 1));
    }

    private static String stripQuotes(String value) {
        if (value == null || value.length() < 2) {
            return value;
        }
        if (value.charAt(0) == '"' && value.charAt(value.length() - 1) == '"') {
            return value.substring(1, value.length() - 1).replace("\"\"", "\"");
        }
        return value;
    }

    private static String unquoteString(Token token) {
        String text = token.getText();
        if (text.length() >= 2 && text.startsWith("'") && text.endsWith("'")) {
            return text.substring(1, text.length() - 1).replace("''", "'");
        }
        return text;
    }

    private ThirdPartyApiException unsupported(ParserRuleContext ctx, String detail) {
        Token start = ctx.getStart();
        int line = this.script.getBodyStartCodeLine() + start.getLine() - 1;
        int col = start.getCharPositionInLine() + (start.getLine() == 1 ? this.script.getBodyStartCodeColumn() : 0);
        return ThirdPartyApiException.as().with(SfSqlI18nKeys.SF_SQL_ANALYSIS_UNSUPPORTED, line, col, detail);
    }

    private static <T extends ParserRuleContext> T ancestor(ParseTree tree, Class<T> type) {
        for (ParseTree current = tree == null ? null : tree.getParent(); current != null; current = current.getParent()) {
            if (type.isInstance(current)) {
                return type.cast(current);
            }
        }
        return null;
    }

    private static <T extends ParseTree> boolean contains(ParseTree root, Class<T> type) {
        return !descendants(root, type).isEmpty();
    }

    private static <T extends ParseTree> List<T> descendants(ParseTree root, Class<T> type) {
        if (root == null) {
            return List.of();
        }
        List<T> found = new ArrayList<>();
        collectDescendants(root, type, found, true);
        return found;
    }

    private static <T extends ParseTree> void collectDescendants(ParseTree node, Class<T> type, List<T> found, boolean isRoot) {
        if (!isRoot && type.isInstance(node)) {
            found.add(type.cast(node));
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectDescendants(node.getChild(i), type, found, false);
        }
    }
}
