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
package com.clougence.clouddm.ds.snowflake.execute.explain;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.clougence.clouddm.sdk.execute.explain.ExplainPlan;
import com.clougence.clouddm.sdk.execute.explain.ExplainPlanNode;
import com.clougence.clouddm.sdk.execute.explain.ExplainPlanSource;
import com.clougence.clouddm.sdk.execute.explain.ExplainPlanSpi;
import com.clougence.clouddm.sdk.execute.resultset.echo.Result;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultSet;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultSetRow;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultSetValue;
import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorRelation;
import com.clougence.utils.StringUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Parses native Snowflake EXPLAIN USING JSON output with explicit STATEMENT fallback. */
public class SfExplainPlanSpi implements ExplainPlanSpi {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Override
    public ExplainPlan analyze(List<Result> results, List<BehaviorRelation> relations) {
        ExplainPlan plan = new ExplainPlan();
        if (results != null) {
            parseNativeJson(plan, results);
        }

        if (!plan.getNodes().isEmpty()) {
            // Snowflake EXPLAIN USING JSON exposes partition/byte stats, not estimated row counts;
            // leave estimatedRows null so unknown row estimates are never fabricated.
            plan.setSource(ExplainPlanSource.NATIVE);
            return plan;
        }

        if (relations == null) {
            return plan;
        }

        for (BehaviorRelation relation : relations) {
            if (relation == null || !AFFECTED_ROW_ACTIONS.contains(relation.getAction())) {
                continue;
            }
            ExplainPlanNode node = new ExplainPlanNode();
            node.setNodeId("statement-" + plan.getNodes().size());
            node.setLogical(relation.getAction().name());
            if (relation.getSubject() != null) {
                node.setObjectPath(relation.getSubject().getObjectPath());
            }
            if (relation.getInsertRows() != null) {
                node.setEstimatedRows(relation.getInsertRows().doubleValue());
            }
            plan.getNodes().add(node);
        }
        if (!plan.getNodes().isEmpty()) {
            plan.setSource(ExplainPlanSource.STATEMENT);
        }
        return plan;
    }

    private static void parseNativeJson(ExplainPlan plan, List<Result> results) {
        for (Result result : results) {
            if (!(result instanceof ResultSet resultSet) || resultSet.getRowSet() == null) {
                continue;
            }

            for (ResultSetRow row : resultSet.getRowSet()) {
                if (row == null || row.getData() == null || row.getData().isEmpty()) {
                    continue;
                }

                for (ResultSetValue cell : row.getData()) {
                    String payload = cell == null ? null : cell.getValue();
                    if (StringUtils.isBlank(payload) || !payload.trim().startsWith("{")) {
                        continue;
                    }
                    if (parseJsonRoot(plan, payload)) {
                        return;
                    }
                }
            }
        }
    }

    private static boolean parseJsonRoot(ExplainPlan plan, String payload) {
        JsonNode root;
        try {
            root = JSON.readTree(payload);
        } catch (IOException ignored) {
            return false;
        }

        if (root == null || !root.isObject()) {
            return false;
        }

        JsonNode operations = root.get("Operations");
        if (operations == null || !operations.isArray()) {
            return false;
        }

        JsonNode globalStats = root.get("GlobalStats");
        if (globalStats != null && globalStats.isObject()) {
            for (Map.Entry<String, JsonNode> entry : globalStats.properties()) {
                if (!entry.getValue().isNull()) {
                    plan.getProperties().put(entry.getKey(), entry.getValue().asText());
                }
            }
        }

        boolean multiStep = operations.size() > 1;
        for (int stepIndex = 0; stepIndex < operations.size(); stepIndex++) {
            JsonNode step = operations.get(stepIndex);
            if (step == null || !step.isArray()) {
                continue;
            }

            for (JsonNode op : step) {
                ExplainPlanNode node = parseOperator(op, stepIndex, multiStep);
                if (node != null) {
                    plan.getNodes().add(node);
                }
            }
        }
        return !plan.getNodes().isEmpty();
    }

    private static ExplainPlanNode parseOperator(JsonNode op, int stepIndex, boolean multiStep) {
        if (op == null || !op.isObject()) {
            return null;
        }
        JsonNode idNode = op.get("id");
        String operation = op.path("operation").asText(null);
        if (idNode == null || idNode.isNull() || StringUtils.isBlank(operation)) {
            return null;
        }

        ExplainPlanNode node = new ExplainPlanNode();
        node.setNodeId(formatNodeId(stepIndex, idNode.asText(), multiStep));
        node.setLogical(operation);

        JsonNode parents = op.get("parentOperators");
        if (parents != null && parents.isArray() && !parents.isEmpty()) {
            node.setParentNodeId(formatNodeId(stepIndex, parents.get(0).asText(), multiStep));
        }

        JsonNode objects = op.get("objects");
        if (objects != null && objects.isArray() && !objects.isEmpty()) {
            node.setObjectPath(objects.get(0).asText());
        }

        String description = buildDescription(op.get("expressions"), op.path("alias").asText(null));
        if (StringUtils.isNotBlank(description)) {
            node.setDescription(description);
        }

        Map<String, String> properties = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> entry : op.properties()) {
            String key = entry.getKey();
            JsonNode value = entry.getValue();
            if ("id".equals(key) || "operation".equals(key) || value == null || value.isNull()) {
                continue;
            }

            if (value.isArray()) {
                List<String> items = new ArrayList<>(value.size());
                value.forEach(item -> items.add(item.asText()));
                properties.put(key, String.join(", ", items));
            } else {
                properties.put(key, value.asText());
            }
        }

        if (multiStep) {
            properties.put("step", Integer.toString(stepIndex));
        }
        node.setProperties(properties);
        return node;
    }

    private static String formatNodeId(int stepIndex, String rawId, boolean multiStep) {
        if (multiStep) {
            return stepIndex + "-" + rawId;
        }
        return rawId;
    }

    private static String buildDescription(JsonNode expressions, String alias) {
        List<String> parts = new ArrayList<>();
        if (expressions != null && expressions.isArray()) {
            expressions.forEach(expr -> {
                String text = expr.asText();
                if (StringUtils.isNotBlank(text)) {
                    parts.add(text);
                }
            });
        }

        String joined = String.join("; ", parts);
        if (StringUtils.isNotBlank(alias)) {
            return joined.isEmpty() ? "alias: " + alias : joined + " (alias: " + alias + ")";
        }
        return joined;
    }
}
