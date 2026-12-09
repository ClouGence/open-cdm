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
package com.clougence.clouddm.console.web.service.ai.tool;

import java.util.*;

import com.clougence.clouddm.console.web.component.approval.model.AiFindingMO;
import com.clougence.clouddm.console.web.model.ai.AiSqlConstants;
import com.clougence.clouddm.ds.ai.ChatResponse;
import com.clougence.clouddm.ds.ai.ChatToolArguments;
import com.clougence.clouddm.ds.ai.ChatToolCall;
import com.clougence.utils.StringUtils;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Structured function-tool schema and parser for SQL ticket AI analysis.
 */
public final class AiTicketAnalysisTool {

    public static final String        TOOL_SUBMIT_TICKET_ANALYSIS = "submit_ticket_analysis";

    private static final List<String> SEVERITIES                  = List.of("HIGH", "MEDIUM", "LOW", "INFO");

    private static final List<String> CATEGORIES                  = List.of(//
            "PERFORMANCE",                                                  //
            "LOCK_RISK",                                                    //
            "DATA_SAFETY",                                                  //
            "SCHEMA_CHANGE",                                                //
            "INDEX_SUGGESTION",                                             //
            "SYNTAX_LOGIC");

    private AiTicketAnalysisTool(){
    }

    public static Map<String, Object> toolDefinition() {
        Map<String, Object> findingProps = new LinkedHashMap<>();
        findingProps.put("statementIndex", integerSchema("1-based SQL statement index from the provided statements list."));
        findingProps.put("statementStartLine", integerSchema("1-based starting line number of the SQL statement."));
        findingProps.put("severity", enumSchema(SEVERITIES, "Severity of the finding."));
        findingProps.put("category", enumSchema(CATEGORIES, "Category of the finding."));
        findingProps.put("title", stringSchema("Short issue title (<= 16 Chinese chars or <= 8 English words)."));
        findingProps.put("reason", stringSchema("1 concise plain-language sentence explaining the risk; do not dump raw EXPLAIN flags."));
        findingProps.put("suggestion", stringSchema("1 concise actionable remediation recommendation."));
        findingProps.put("suggestedSql", stringSchema("Optional rewritten SQL or CREATE INDEX statement, otherwise empty string."));

        Map<String, Object> findingSchema = new LinkedHashMap<>();
        findingSchema.put(AiSqlConstants.FIELD_TYPE, AiSqlConstants.SCHEMA_TYPE_OBJECT);
        findingSchema.put(AiSqlConstants.FIELD_ADDITIONAL_PROPERTIES, false);
        findingSchema.put(AiSqlConstants.FIELD_PROPERTIES, findingProps);
        findingSchema.put(AiSqlConstants.FIELD_REQUIRED, List.of(//
                "statementIndex",                                //
                "statementStartLine",                            //
                "severity",                                      //
                "category",                                      //
                "title",                                         //
                "reason",                                        //
                "suggestion"));

        Map<String, Object> findingsSchema = new LinkedHashMap<>();
        findingsSchema.put(AiSqlConstants.FIELD_TYPE, "array");
        findingsSchema.put(AiSqlConstants.FIELD_DESCRIPTION, "Per-SQL structured diagnostic findings. Empty array if no significant risks.");
        findingsSchema.put("items", findingSchema);

        Map<String, Object> rootProps = new LinkedHashMap<>();
        rootProps.put("findings", findingsSchema);

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put(AiSqlConstants.FIELD_TYPE, AiSqlConstants.SCHEMA_TYPE_OBJECT);
        parameters.put(AiSqlConstants.FIELD_ADDITIONAL_PROPERTIES, false);
        parameters.put(AiSqlConstants.FIELD_PROPERTIES, rootProps);
        parameters.put(AiSqlConstants.FIELD_REQUIRED, List.of("findings"));

        Map<String, Object> function = new LinkedHashMap<>();
        function.put(AiSqlConstants.FIELD_NAME, TOOL_SUBMIT_TICKET_ANALYSIS);
        function.put(AiSqlConstants.FIELD_DESCRIPTION, "Submit the structured SQL ticket analysis findings. Always call this tool once to deliver the review.");
        function.put(AiSqlConstants.FIELD_PARAMETERS, parameters);

        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put(AiSqlConstants.FIELD_TYPE, AiSqlConstants.TYPE_FUNCTION);
        tool.put(AiSqlConstants.FIELD_FUNCTION, function);
        return tool;
    }

    public static List<AiFindingMO> parseResponse(ChatResponse response) {
        if (response == null) {
            return Collections.emptyList();
        }

        if (response.getTools() != null && !response.getTools().isEmpty()) {
            ChatToolCall target = null;
            for (ChatToolCall call : response.getTools()) {
                if (TOOL_SUBMIT_TICKET_ANALYSIS.equals(call.getName())) {
                    target = call;
                    break;
                }
            }

            if (target == null) {
                target = response.getTools().get(0);
            }

            try {
                JsonNode args = ChatToolArguments.parse(target.getArguments());
                if (args != null && args.isObject()) {
                    return parseJsonObject(args);
                }
            } catch (IllegalArgumentException ignored) {
                // Fall through to raw text parsing if tool arguments are malformed.
            }
        }
        return parseRawText(response.getText());
    }

    public static List<AiFindingMO> parseRawText(String rawText) {
        if (StringUtils.isBlank(rawText)) {
            return Collections.emptyList();
        }

        String trimmed = rawText.trim();
        try {
            return parseJsonObject(ChatToolArguments.parse(trimmed));
        } catch (IllegalArgumentException e) {
            return fallbackFindings(trimmed);
        }
    }

    private static List<AiFindingMO> parseJsonObject(JsonNode root) {
        List<AiFindingMO> findings = new ArrayList<>();
        JsonNode findingsNode = root.path("findings");
        if (findingsNode.isArray()) {
            for (JsonNode node : findingsNode) {
                if (!node.isObject()) {
                    continue;
                }

                AiFindingMO finding = new AiFindingMO();
                if (node.hasNonNull("statementIndex")) {
                    finding.setStatementIndex(node.path("statementIndex").asLong());
                }

                if (node.hasNonNull("statementStartLine")) {
                    finding.setStatementStartLine(node.path("statementStartLine").asInt());
                }

                finding.setSeverity(normalizeSeverity(node.path("severity").asText("INFO")));
                finding.setCategory(node.path("category").asText("PERFORMANCE"));
                finding.setTitle(node.path("title").asText(""));
                finding.setReason(node.path("reason").asText(""));
                finding.setSuggestion(node.path("suggestion").asText(""));
                finding.setSuggestedSql(node.path("suggestedSql").asText(""));
                findings.add(finding);
            }
        }
        return findings;
    }

    private static List<AiFindingMO> fallbackFindings(String text) {
        AiFindingMO finding = new AiFindingMO();
        finding.setSeverity("INFO");
        finding.setCategory("PERFORMANCE");
        finding.setTitle("AI Review");
        finding.setReason(text);
        finding.setSuggestion("");
        finding.setSuggestedSql("");
        return List.of(finding);
    }

    private static String normalizeSeverity(String severity) {
        String upper = severity == null ? "" : severity.trim().toUpperCase(Locale.ROOT);
        if (SEVERITIES.contains(upper)) {
            return upper;
        }

        return "INFO";
    }

    private static Map<String, Object> stringSchema(String description) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put(AiSqlConstants.FIELD_TYPE, AiSqlConstants.SCHEMA_TYPE_STRING);
        schema.put(AiSqlConstants.FIELD_DESCRIPTION, description);
        return schema;
    }

    private static Map<String, Object> integerSchema(String description) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put(AiSqlConstants.FIELD_TYPE, "integer");
        schema.put(AiSqlConstants.FIELD_DESCRIPTION, description);
        return schema;
    }

    private static Map<String, Object> enumSchema(List<String> values, String description) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put(AiSqlConstants.FIELD_TYPE, AiSqlConstants.SCHEMA_TYPE_STRING);
        schema.put("enum", values);
        schema.put(AiSqlConstants.FIELD_DESCRIPTION, description);
        return schema;
    }
}
