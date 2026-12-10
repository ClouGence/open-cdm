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
package com.clougence.clouddm.ds.mongodb.definition.ui.editor.data;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.clougence.clouddm.ds.mongodb.i18n.MongoDsI18nKeys;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.utils.StringUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;

public final class MongoDataEditorUtils {

    public static final String       ID_FIELD         = "_id";
    public static final ObjectMapper MAPPER           = new ObjectMapper();
    private static final Pattern     OID_PATTERN      = Pattern.compile("^ObjectId\\([\"']([0-9a-fA-F]{24})[\"']\\)$");
    private static final Pattern     ISO_DATE_PATTERN = Pattern.compile("^ISODate\\([\"']([^\"']+)[\"']\\)$");
    private static final Pattern     DECIMAL_PATTERN  = Pattern.compile("^NumberDecimal\\([\"']([^\"']+)[\"']\\)$");
    private static final Pattern     LONG_PATTERN     = Pattern.compile("^NumberLong\\([\"']?(-?\\d+)[\"']?\\)$");
    private static final Pattern     INT_PATTERN      = Pattern.compile("^NumberInt\\([\"']?(-?\\d+)[\"']?\\)$");

    private MongoDataEditorUtils(){
    }

    public static String quoteCollection(String collectionName) {
        return toJson(TextNode.valueOf(collectionName == null ? "" : collectionName));
    }

    public static String collectionRef(String collectionName) {
        return "db.getCollection(" + quoteCollection(collectionName) + ")";
    }

    public static ObjectNode parseJsonObject(String json, String i18nKey) {
        try {
            JsonNode node = MAPPER.readTree(json);
            if (node == null || !node.isObject()) {
                throw ThirdPartyApiException.as().with(i18nKey, "Expected a JSON object");
            }
            return (ObjectNode) node;
        } catch (JsonProcessingException e) {
            throw ThirdPartyApiException.as().with(e, i18nKey, e.getOriginalMessage());
        }
    }

    public static String toJson(JsonNode node) {
        try {
            return MAPPER.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw ThirdPartyApiException.as().with(e, MongoDsI18nKeys.MONGO_INVALID_DOCUMENT_JSON, e.getOriginalMessage());
        }
    }

    public static String normalizeFilter(String condition) {
        if (StringUtils.isBlank(condition)) {
            return "{}";
        }

        ObjectNode doc = parseJsonObject(condition.trim(), MongoDsI18nKeys.MONGO_INVALID_FILTER_JSON);
        return toJson(doc);
    }

    public static String normalizeSort(String orderBy) {
        if (StringUtils.isBlank(orderBy)) {
            return "{\"" + ID_FIELD + "\":1}";
        }

        ObjectNode doc = parseJsonObject(orderBy.trim(), MongoDsI18nKeys.MONGO_INVALID_SORT_JSON);
        if (!doc.has(ID_FIELD)) {
            doc.put(ID_FIELD, 1);
        }
        return toJson(doc);
    }

    public static JsonNode parseBsonValue(String rawValue) {
        if (rawValue == null) {
            return NullNode.getInstance();
        }

        String trimmed = rawValue.trim();
        if (trimmed.isEmpty()) {
            return TextNode.valueOf(rawValue);
        }

        JsonNode shellNode = parseBsonShellLiteral(trimmed);
        if (shellNode != null) {
            return shellNode;
        }

        try {
            JsonNode parsed = MAPPER.readTree(trimmed);
            return parsed != null ? parsed : NullNode.getInstance();
        } catch (JsonProcessingException ignored) {
            return TextNode.valueOf(rawValue);
        }
    }

    private static JsonNode parseBsonShellLiteral(String trimmed) {
        Matcher matcher = OID_PATTERN.matcher(trimmed);
        if (matcher.matches()) {
            return MAPPER.createObjectNode().put("$oid", matcher.group(1));
        }

        matcher = ISO_DATE_PATTERN.matcher(trimmed);
        if (matcher.matches()) {
            return MAPPER.createObjectNode().put("$date", matcher.group(1));
        }

        matcher = DECIMAL_PATTERN.matcher(trimmed);
        if (matcher.matches()) {
            return MAPPER.createObjectNode().put("$numberDecimal", matcher.group(1));
        }

        matcher = LONG_PATTERN.matcher(trimmed);
        if (matcher.matches()) {
            return MAPPER.createObjectNode().put("$numberLong", matcher.group(1));
        }

        matcher = INT_PATTERN.matcher(trimmed);
        if (matcher.matches()) {
            return MAPPER.createObjectNode().put("$numberInt", matcher.group(1));
        }
        return null;
    }

    public static ObjectNode buildIdFilter(String rawId) {
        if (rawId == null || rawId.isEmpty()) {
            throw ThirdPartyApiException.as().with(MongoDsI18nKeys.MONGO_ID_REQUIRED);
        }

        ObjectNode filter = MAPPER.createObjectNode();
        filter.set(ID_FIELD, parseBsonValue(rawId));
        return filter;
    }
}
