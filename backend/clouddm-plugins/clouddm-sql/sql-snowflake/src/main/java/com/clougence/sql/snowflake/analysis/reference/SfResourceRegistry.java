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
package com.clougence.sql.snowflake.analysis.reference;

import static com.clougence.sql.common.registry.RegisteredResourceType.FUNCTION;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorAction;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;
import com.clougence.sql.common.registry.FunctionBehavior;
import com.clougence.sql.common.registry.VersionedFunctionCatalogLoader;
import com.clougence.sql.common.registry.VersionedResourceRegistry;
import com.clougence.sql.snowflake.parser.SnowflakeVersion;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Snowflake-owned resource facts shared by split, behavior analysis, and permission exemption. */
public final class SfResourceRegistry {

    private static final String                               ANALYSIS_RESOURCES          = "/META-INF/clougence/snowflake-analysis-resources.json";
    private static final String                               BUILT_IN_FUNCTIONS_RESOURCE = "/META-INF/clougence/snowflake-built-in-functions.json";
    private static final FunctionBehavior                     SYSTEM_ADMIN_DEFAULT        = new FunctionBehavior(Set
        .of(SplitQueryType.ADMIN), BehaviorAction.CALL, null, null, false, false, true);
    private static final SfResourceRegistry                   INSTANCE                    = new SfResourceRegistry();

    private final VersionedResourceRegistry<FunctionBehavior> analysisFunctions           = new VersionedResourceRegistry<>(SfResourceDialect.INSTANCE);
    private final VersionedResourceRegistry<Boolean>          builtInFunctions            = new VersionedResourceRegistry<>(SfResourceDialect.INSTANCE);
    private final Set<String>                                 systemSchemas;

    public static SfResourceRegistry instance() {
        return INSTANCE;
    }

    private SfResourceRegistry(){
        VersionedFunctionCatalogLoader.load(SfResourceRegistry.class, BUILT_IN_FUNCTIONS_RESOURCE, builtInFunctions, version -> SnowflakeVersion.parse(version).major());
        VersionedFunctionCatalogLoader.loadAnalysisResources(SfResourceRegistry.class, ANALYSIS_RESOURCES, analysisFunctions, version -> SnowflakeVersion.parse(version).major());
        this.systemSchemas = loadSystemSchemas();
    }

    public String normalizeIdentifier(String identifier) {
        return SfResourceDialect.INSTANCE.normalizeIdentifier(identifier);
    }

    public boolean isQuotedIdentifier(String identifier) {
        return SfResourceDialect.INSTANCE.isQuotedIdentifier(identifier);
    }

    public boolean isSystemAdminFunction(String name) {
        if (name == null || name.isBlank() || isQuotedIdentifier(name) || name.indexOf('.') >= 0) {
            return false;
        }
        return name.trim().toUpperCase(Locale.ROOT).startsWith("SYSTEM$");
    }

    public boolean isBuiltInFunction(String name, SnowflakeVersion version) {
        if (name == null || name.isBlank() || isQuotedIdentifier(name) || name.indexOf('.') >= 0) {
            return false;
        }
        SnowflakeVersion release = version == null ? SnowflakeVersion.LATEST : version;
        return builtInFunctions.contains(FUNCTION, release.major(), name);
    }

    public boolean isOrdinaryFunction(String name, SnowflakeVersion version) {
        if (name == null || name.isBlank() || isQuotedIdentifier(name) || name.indexOf('.') >= 0) {
            return false;
        }
        if (isSystemAdminFunction(name)) {
            return false;
        }
        SnowflakeVersion release = version == null ? SnowflakeVersion.LATEST : version;
        if (!builtInFunctions.contains(FUNCTION, release.major(), name)) {
            return false;
        }
        FunctionBehavior behavior = functionBehavior(name, release);
        return behavior.action() == BehaviorAction.CALL && !behavior.privileged() && !behavior.unsafe();
    }

    public FunctionBehavior functionBehavior(String name, SnowflakeVersion version) {
        if (name == null || name.isBlank() || isQuotedIdentifier(name) || name.indexOf('.') >= 0) {
            return FunctionBehavior.DEFAULT;
        }
        SnowflakeVersion release = version == null ? SnowflakeVersion.LATEST : version;
        FunctionBehavior registered = analysisFunctions.find(FUNCTION, release.major(), name).orElse(null);
        if (registered != null) {
            return registered;
        }
        if (isSystemAdminFunction(name)) {
            return SYSTEM_ADMIN_DEFAULT;
        }
        return FunctionBehavior.DEFAULT;
    }

    public FunctionBehavior functionBehavior(String name, String databaseVersion) {
        return functionBehavior(name, SnowflakeVersion.parse(databaseVersion));
    }

    public Set<SplitQueryType> functionStatementTypes(String name, SnowflakeVersion version) {
        if (name == null || name.isBlank() || isQuotedIdentifier(name) || name.indexOf('.') >= 0) {
            return Set.of();
        }
        return functionBehavior(name, version).statementTypes();
    }

    public boolean isSystemSchema(String schemaName) {
        if (schemaName == null || schemaName.isBlank()) {
            return false;
        }
        return systemSchemas.contains(normalizeIdentifier(schemaName));
    }

    private static Set<String> loadSystemSchemas() {
        InputStream input = SfResourceRegistry.class.getResourceAsStream(ANALYSIS_RESOURCES);
        if (input == null) {
            throw new IllegalStateException("Missing Snowflake analysis resources: " + ANALYSIS_RESOURCES);
        }
        try (input) {
            JsonNode schemas = new ObjectMapper().readTree(input).path("systemSchemas");
            if (!schemas.isArray()) {
                throw new IllegalStateException("Invalid systemSchemas in " + ANALYSIS_RESOURCES);
            }
            Set<String> result = new HashSet<>();
            for (JsonNode schema : schemas) {
                if (schema.isTextual() && !schema.asText().isBlank()) {
                    result.add(SfResourceDialect.INSTANCE.normalizeIdentifier(schema.asText()));
                }
            }
            return Set.copyOf(result);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load Snowflake systemSchemas: " + ANALYSIS_RESOURCES, e);
        }
    }
}
