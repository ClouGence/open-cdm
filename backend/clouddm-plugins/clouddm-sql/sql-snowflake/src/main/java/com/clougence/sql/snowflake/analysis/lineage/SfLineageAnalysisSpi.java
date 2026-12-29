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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.antlr.v4.runtime.CharStreams;

import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.clouddm.sdk.service.execute.MetaCol;
import com.clougence.clouddm.sdk.service.execute.MetaService;
import com.clougence.clouddm.sdk.sql.SqlParserParameters;
import com.clougence.clouddm.sdk.sql.analysis.lineage.LineageAnalysisSpi;
import com.clougence.clouddm.sdk.sql.analysis.lineage.LineageColumn;
import com.clougence.clouddm.sdk.sql.analysis.lineage.LineageContext;
import com.clougence.clouddm.sdk.sql.analysis.lineage.SourceName;
import com.clougence.dslpaser.antlr.AntlerSyntaxException;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.sql.common.analysis.lineage.model.LineageQuery;
import com.clougence.sql.common.analysis.lineage.resolve.LineageMetadataResolver;
import com.clougence.sql.common.analysis.lineage.resolve.LineageResolver;
import com.clougence.sql.common.analysis.lineage.resolve.LineageTableName;
import com.clougence.sql.snowflake.i18n.SfSqlI18nKeys;
import com.clougence.sql.snowflake.parser.SfDslProvider;
import com.clougence.sql.snowflake.parser.SnowflakeVersion;
import com.clougence.sql.snowflake.parser.antlr.SnowflakeParser;

import lombok.extern.slf4j.Slf4j;

/** Resolves Snowflake SELECT result column lineage for sensitive data masking governance. */
@Slf4j
public final class SfLineageAnalysisSpi implements LineageAnalysisSpi {

    private final MetaService      metaService;
    private final SnowflakeVersion version;

    public SfLineageAnalysisSpi(MetaService metaService){
        this(metaService, SqlParserParameters.empty());
    }

    public SfLineageAnalysisSpi(MetaService metaService, SqlParserParameters parameters){
        this.metaService = metaService;
        this.version = SnowflakeVersion.parse(SqlParserParameters.nullToEmpty(parameters).version());
    }

    @Override
    public List<LineageColumn> analyze(String sql, LineageContext context) {
        try {
            var lexer = SfDslProvider.INSTANCE.createLexer(CharStreams.fromString(sql));
            SnowflakeParser parser = (SnowflakeParser) SfDslProvider.INSTANCE.createParser(lexer);
            SnowflakeParser.StatementContext statement = parser.statementRoot().statement();
            if (statement.query() == null) {
                throw new IllegalArgumentException("Result lineage requires a SELECT query");
            }

            Map<LineageTableName, List<SourceName>> columnCache = new HashMap<>();
            LineageMetadataResolver resolver = table -> columnCache.computeIfAbsent(table, name -> resolveColumns(context, name));
            String activeSchema = activeSchema(context);
            LineageQuery query = new SfLineageVisitor(resolver, activeSchema, this.version).query(statement.query(), List.of());
            List<LineageColumn> result = new LineageResolver(resolver, true, false).resolve(query);
            if (result.stream().anyMatch(column -> column.column().isEmpty())) {
                throw new IllegalArgumentException("A result expression with source columns requires an explicit alias");
            }
            return result;
        } catch (AntlerSyntaxException | IllegalArgumentException e) {
            String msg = "Cannot resolve Snowflake result lineage";
            log.error(msg, e);
            throw ThirdPartyApiException.as().with(e, SfSqlI18nKeys.SF_SQL_LINEAGE_UNSUPPORTED, e.getMessage());
        }
    }

    private List<SourceName> resolveColumns(LineageContext context, LineageTableName table) {
        if (this.metaService == null || context == null) {
            throw new IllegalArgumentException("Metadata service is required to resolve columns for " + table.table());
        }

        Map<UmiTypes, Object> levels = new HashMap<>();
        if (context.getLevelsParam() != null) {
            levels.putAll(context.getLevelsParam());
        }
        if (table.catalog() != null) {
            levels.put(UmiTypes.Catalog, table.catalog());
        }
        if (table.schema() != null) {
            levels.put(UmiTypes.Schema, table.schema());
        }

        List<MetaCol> columns = this.metaService.fetchTableColumns(context.getUserUID(), context.getDsId(), levels, table.table());
        if (columns == null || columns.isEmpty()) {
            throw new IllegalArgumentException("No column metadata for " + table.table());
        }

        return columns.stream().map(column -> {
            String catalog = column.getCatalog();
            if (catalog == null || catalog.isBlank()) {
                catalog = Objects.toString(levels.get(UmiTypes.Catalog), null);
            }

            String schema = column.getSchema();
            if (schema == null || schema.isBlank()) {
                schema = Objects.toString(levels.get(UmiTypes.Schema), null);
            }

            String sourceTable = column.getTable();
            if (sourceTable == null || sourceTable.isBlank()) {
                sourceTable = table.table();
            }

            if (List.of(Objects.toString(catalog, ""), Objects.toString(schema, ""), sourceTable, column.getColumn()).stream().anyMatch(n -> n.contains("/"))) {
                throw new IllegalArgumentException("Column source contains a resource path separator");
            }

            return new SourceName(catalog, schema, sourceTable, column.getColumn());
        }).toList();
    }

    private static String activeSchema(LineageContext context) {
        if (context == null || context.getLevelsParam() == null) {
            return "PUBLIC";
        }

        Object schema = context.getLevelsParam().get(UmiTypes.Schema);
        return schema == null || schema.toString().isBlank() ? "PUBLIC" : schema.toString();
    }
}
