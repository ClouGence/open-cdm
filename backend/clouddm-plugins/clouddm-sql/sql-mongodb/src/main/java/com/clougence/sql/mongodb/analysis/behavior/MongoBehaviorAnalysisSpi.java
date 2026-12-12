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
package com.clougence.sql.mongodb.analysis.behavior;

import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import com.clougence.clouddm.sdk.sql.analysis.behavior.*;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;
import com.clougence.dslpaser.antlr.DslHelper;
import com.clougence.dslpaser.ast.Statement;
import com.clougence.dslpaser.ast.StatementSet;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.sql.mongodb.parser.MongoDslProvider;
import com.clougence.sql.mongodb.parser.MongoSplitAnalysisSpi;
import com.clougence.sql.mongodb.parser.ast.MongoFilterSubquery;
import com.clougence.sql.mongodb.parser.ast.MongoFilterSubqueryHost;
import com.clougence.sql.mongodb.parser.ast.MongoFuncType;
import com.clougence.sql.mongodb.parser.ast.commands.AbstractMongoFunc;
import com.clougence.sql.mongodb.parser.ast.commands.collection.CollectionFunc;
import com.clougence.utils.StringUtils;
import com.clougence.utils.io.IOUtils;

public class MongoBehaviorAnalysisSpi implements BehaviorAnalysisSpi {

    @Override
    public Stream<StatementBehavior> analysisBehaviorStream(Reader queryReader, Map<UmiTypes, Object> levels, int baseLine, int baseColumn) {
        var scripts = new MongoSplitAnalysisSpi().splitScriptStream(queryReader, List.of(), baseLine, baseColumn);
        return scripts.flatMap(script -> {
            StringReader reader = new StringReader(script.getScript());
            int codeLine = script.getBodyStartCodeLine();
            int codeColumn = script.getBodyStartCodeColumn();

            return analyzeStatement(reader, levels, codeLine, codeColumn).stream();
        }).onClose(scripts::close);
    }

    private List<StatementBehavior> analyzeStatement(Reader queryReader, Map<UmiTypes, Object> levels, int baseLine, int baseColumn) {
        String query;
        try {
            query = IOUtils.readToString(queryReader);
        } catch (java.io.IOException e) {
            throw new UncheckedIOException(e);
        }

        StatementSet statementSet;
        try (StringReader reader = new StringReader(query)) {
            statementSet = DslHelper.parserDsl(MongoDslProvider.INSTANCE, reader);
        }
        List<StatementBehavior> result = new ArrayList<>();
        int searchOffset = 0;
        for (Statement statement : statementSet.getStatements()) {
            if (!(statement instanceof AbstractMongoFunc mongoFunc)) {
                continue;
            }
            MongoFuncType funcType = mongoFunc.getFuncType();
            SplitQueryType statementType = statementType(funcType);
            StatementBehavior behavior = new StatementBehavior();
            behavior.setStatementType(statementType);

            String collection = mongoFunc instanceof CollectionFunc collectionFunc && funcType != MongoFuncType.AGGREGATE ? collectionFunc.getCollectionName() : null;
            String marker = StringUtils.isNotBlank(collection) ? collection : funcType.getFuncStr();
            int offset = indexOfIgnoreCase(query, marker, searchOffset);
            if (offset < 0) {
                offset = searchOffset;
            }
            searchOffset = Math.min(query.length(), offset + marker.length());

            BehaviorObject object = new BehaviorObject();
            object.setObjectType(StringUtils.isNotBlank(collection) ? TargetType.Table : TargetType.Schema);
            object.setObjectPath(resourcePath(levels, collection));
            object.setObjectName(new ObjectName(null, level(levels, UmiTypes.Schema), collection));
            setRange(object, query, offset, marker.length(), baseLine, baseColumn);

            BehaviorRelation relation = new BehaviorRelation();
            relation.setSubject(object);
            relation.setAction(action(funcType, statementType));
            behavior.getRelations().add(relation);
            addNestedFindRelations(behavior, mongoFunc, levels, query, searchOffset, baseLine, baseColumn);
            result.add(behavior);
        }
        return result;
    }

    /** Nested filter subqueries perform real finds; require READ on each nested collection. */
    private void addNestedFindRelations(StatementBehavior behavior, AbstractMongoFunc mongoFunc, Map<UmiTypes, Object> levels, String query, int searchOffset, int baseLine,
                                        int baseColumn) {
        if (!(mongoFunc instanceof MongoFilterSubqueryHost host) || !host.hasFilterSubqueries()) {
            return;
        }
        int nestedOffset = searchOffset;
        for (MongoFilterSubquery subquery : host.getFilterSubqueries()) {
            String nestedCollection = subquery.getCollectionName();
            if (StringUtils.isBlank(nestedCollection)) {
                throw new UnsupportedOperationException("Filter subquery collection is required for authorization");
            }
            int offset = indexOfIgnoreCase(query, nestedCollection, nestedOffset);
            if (offset < 0) {
                offset = nestedOffset;
            }
            nestedOffset = Math.min(query.length(), offset + nestedCollection.length());

            BehaviorObject nestedObject = new BehaviorObject();
            nestedObject.setObjectType(TargetType.Table);
            nestedObject.setObjectPath(resourcePath(levels, nestedCollection));
            nestedObject.setObjectName(new ObjectName(null, level(levels, UmiTypes.Schema), nestedCollection));
            setRange(nestedObject, query, offset, nestedCollection.length(), baseLine, baseColumn);

            BehaviorRelation nestedRelation = new BehaviorRelation();
            nestedRelation.setSubject(nestedObject);
            nestedRelation.setAction(BehaviorAction.READ);
            behavior.getRelations().add(nestedRelation);
        }
    }

    @Deprecated
    private SplitQueryType statementType(MongoFuncType type) {
        return switch (type) {
            case FIND, AGGREGATE, FIND_ONE, COUNT, DISTINCT, COUNT_DOCUMENTS -> SplitQueryType.SELECT;
            case DATA_SIZE, HELLO, EXPLAIN -> SplitQueryType.PERFORMANCE;
            case LIST_COLLECTIONS, LIST_INDEXES, SHOW_DATABASES, SHOW_COLLECTIONS, RS_STATUS, RS_CONF, RS_REPLICATION_INFO, SH_STATUS, SH_BALANCER_STATUS ->
                SplitQueryType.METADATA;
            case VALIDATE -> SplitQueryType.ADMIN_TABLE;
            case CREATE_INDEX, CREATE_INDEXES -> SplitQueryType.ADD_INDEX;
            case CREATE_VIEW -> SplitQueryType.CREATE_VIEW;
            case CREATE_COLLECTION -> SplitQueryType.CREATE_TABLE;
            case INSERT, INSERT_ONE, INSERT_MANY -> SplitQueryType.INSERT;
            case UPDATE, UPDATE_MANY, UPDATE_ONE, REPLACE_ONE, FIND_ONE_AND_REPLACE, FIND_ONE_AND_UPDATE -> SplitQueryType.UPDATE;
            case FIND_ONE_AND_DELETE, DELETE_ONE, DELETE_MANY -> SplitQueryType.DELETE;
            case DROP -> SplitQueryType.DROP_TABLE;
            case DROP_DATABASE -> SplitQueryType.DROP_SCHEMA;
            case RENAME_COLLECTION -> SplitQueryType.RENAME_TABLE;
            case ALTER_INDEX -> SplitQueryType.ALTER_INDEX;
            case DROP_INDEXES, DROP_INDEX -> SplitQueryType.DROP_INDEX;
            case USE -> SplitQueryType.SWITCH_SCHEMA;
            case HOST_INFO, FSYNC_LOCK, CURRENT_OP, KILL_OP, SERVER_STATUS, BUILD_INFO, GET_LOG_COMPONENTS, PROFILE, FSYNC_UNLOCK, DB_STATS, LATENCY_STATS -> SplitQueryType.ADMIN;
            default -> SplitQueryType.UNKNOWN;
        };
    }

    private BehaviorAction action(MongoFuncType funcType, SplitQueryType type) {
        BehaviorAction commandAction = switch (funcType) {
            case VALIDATE -> BehaviorAction.VALIDATE;
            case FSYNC_LOCK -> BehaviorAction.LOCK;
            case FSYNC_UNLOCK -> BehaviorAction.UNLOCK;
            case PROFILE -> BehaviorAction.CONFIGURE;
            case KILL_OP -> BehaviorAction.TERMINATE;
            case HOST_INFO, CURRENT_OP, SERVER_STATUS, BUILD_INFO, GET_LOG_COMPONENTS, DB_STATS, LATENCY_STATS, RS_STATUS, RS_CONF, RS_REPLICATION_INFO, SH_STATUS,
                    SH_BALANCER_STATUS ->
                BehaviorAction.READ;
            default -> null;
        };
        if (commandAction != null) {
            return commandAction;
        }
        return switch (type) {
            case SELECT, METADATA, PERFORMANCE, LOG_READ -> BehaviorAction.READ;
            case CREATE_TABLE, CREATE_VIEW, ADD_INDEX -> BehaviorAction.CREATE;
            case ALTER_TABLE, ALTER_VIEW, ALTER_INDEX -> BehaviorAction.ALTER;
            case DROP_TABLE, DROP_VIEW, DROP_SCHEMA, DROP_INDEX -> BehaviorAction.DROP;
            case RENAME_TABLE, RENAME_VIEW -> BehaviorAction.RENAME;
            case INSERT -> BehaviorAction.INSERT;
            case UPDATE -> BehaviorAction.UPDATE;
            case DELETE -> BehaviorAction.DELETE;
            case MERGE -> BehaviorAction.MERGE;
            case SWITCH_SCHEMA -> BehaviorAction.SWITCH;
            case ADMIN, ADMIN_TABLE -> BehaviorAction.UNKNOWN;
            default -> BehaviorAction.UNKNOWN;
        };
    }

    private String resourcePath(Map<UmiTypes, Object> levels, String collection) {
        List<String> nodes = new ArrayList<>();
        addPath(nodes, levels == null ? null : levels.get(UmiTypes.Instance));
        addPath(nodes, levels == null ? null : levels.get(UmiTypes.Schema));
        addPath(nodes, collection);
        return nodes.isEmpty() ? "/" : "/" + String.join("/", nodes) + "/";
    }

    private void addPath(List<String> nodes, Object value) {
        if (value == null) {
            return;
        }
        String path = StringUtils.toString(value);
        int start = 0;
        for (int i = 0; i <= path.length(); i++) {
            if (i == path.length() || path.charAt(i) == '/') {
                String node = path.substring(start, i);
                if (StringUtils.isNotBlank(node)) {
                    nodes.add(node);
                }
                start = i + 1;
            }
        }
    }

    private String level(Map<UmiTypes, Object> levels, UmiTypes type) {
        return levels == null || levels.get(type) == null ? null : StringUtils.toString(levels.get(type));
    }

    private int indexOfIgnoreCase(String text, String marker, int fromIndex) {
        if (StringUtils.isBlank(marker)) {
            return -1;
        }
        return text.toLowerCase(Locale.ROOT).indexOf(marker.toLowerCase(Locale.ROOT), Math.max(0, fromIndex));
    }

    private void setRange(BehaviorObject object, String query, int offset, int length, int baseLine, int baseColumn) {
        int line = Math.max(1, baseLine);
        int column = Math.max(0, baseColumn);
        for (int i = 0; i < offset; i++) {
            if (query.charAt(i) == '\n') {
                line++;
                column = 0;
            } else {
                column++;
            }
        }
        object.setStartLine(line);
        object.setStartColumn(column);
        object.setEndLine(line);
        object.setEndColumn(column + length);
    }
}
