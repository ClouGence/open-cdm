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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.clougence.adapter.mongo.MongoAttributeNames;
import com.clougence.adapter.mongo.MongoTypes;
import com.clougence.clouddm.ds.mongodb.i18n.MongoDsI18nKeys;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorColumn;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorMode;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorSpi;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorSqlType;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorUiStyle;
import com.clougence.clouddm.sdk.ui.editor.data.reload.DataEditorReloadSpi;
import com.clougence.clouddm.sdk.ui.editor.data.reload.EditorResultSet;
import com.clougence.clouddm.sdk.ui.editor.data.reload.Reload;
import com.clougence.clouddm.sdk.ui.editor.data.reload.SqlData;
import com.clougence.schema.umi.special.rdb.RdbColumn;
import com.clougence.schema.umi.special.rdb.RdbTable;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.schema.umi.struts.constraint.Primary;
import com.clougence.utils.StringUtils;
import com.clougence.utils.i18n.I18nUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

public class MongoDataEditorSpi implements DataEditorSpi, DataEditorReloadSpi {

    @Override
    public DataEditorMode editorMode() {
        return DataEditorMode.DOCUMENT;
    }

    @Override
    public boolean requiresServerMetadata() {
        return true;
    }

    @Override
    public boolean isReadOnly(RdbTable tableMeta) {
        if (tableMeta == null || tableMeta.getUmiType() != UmiTypes.Table) {
            return true;
        }

        if (Boolean.parseBoolean(tableMeta.getAttribute(MongoAttributeNames.CAPPED))) {
            return true;
        }

        String collectionType = tableMeta.getAttribute(MongoAttributeNames.COLLECTION_TYPE);
        return "view".equalsIgnoreCase(collectionType) || "timeseries".equalsIgnoreCase(collectionType);
    }

    @Override
    public List<RdbColumn> resolveColumns(RdbTable tableMeta, EditorResultSet resultSet) {
        List<String> orderedNames = new ArrayList<>();
        if (resultSet != null && resultSet.getColumnList() != null) {
            for (String colName : resultSet.getColumnList()) {
                if (MongoDataEditorUtils.ID_FIELD.equals(colName)) {
                    orderedNames.add(0, colName);
                } else {
                    orderedNames.add(colName);
                }
            }
        }

        if (orderedNames.isEmpty()) {
            orderedNames.add(MongoDataEditorUtils.ID_FIELD);
        }

        List<RdbColumn> columns = new ArrayList<>(orderedNames.size());
        for (String name : orderedNames) {
            RdbColumn col = new RdbColumn();
            col.setName(name);
            boolean isId = MongoDataEditorUtils.ID_FIELD.equals(name);
            col.setSqlType(isId ? MongoTypes.ObjectId : MongoTypes.String);
            if (isId) {
                col.addConstraint(new Primary());
            }

            columns.add(col);
        }
        return columns;
    }

    @Override
    public void configTableHeader(RdbTable rdbTable, List<DataEditorColumn> headerCols, Map<String, RdbColumn> colMap, I18nUtils i18nUtils) {
        boolean tableReadOnly = isReadOnly(rdbTable);
        for (DataEditorColumn header : headerCols) {
            boolean isId = MongoDataEditorUtils.ID_FIELD.equals(header.getColumn());
            header.setIsPk(isId);
            header.setWhereKey(isId);
            header.setSpareWhere(false);
            header.setInsertReadOnly(tableReadOnly);
            header.setUpdateReadOnly(tableReadOnly || isId);
            header.setUiType(DataEditorUiStyle.INPUT);
        }
    }

    @Override
    public String buildSelect(RdbTable tableMeta, String condition, String orderBy, Integer offset, Integer limit) {
        if (limit != null && limit < 0 || offset != null && offset < 0) {
            throw ThirdPartyApiException.as().with(MongoDsI18nKeys.MONGO_PAGE_RANGE_INVALID);
        }

        String filter = MongoDataEditorUtils.normalizeFilter(condition);
        String sort = MongoDataEditorUtils.normalizeSort(orderBy);

        StringBuilder sb = new StringBuilder();
        sb.append(MongoDataEditorUtils.collectionRef(tableMeta.getName()));
        sb.append(".find(").append(filter).append(")");
        sb.append(".sort(").append(sort).append(")");
        if (offset != null) {
            sb.append(".skip(").append(offset).append(")");
        }

        if (limit != null) {
            sb.append(".limit(").append(limit).append(")");
        }
        return sb.toString();
    }

    @Override
    public String buildSelectCount(RdbTable tableMeta, String condition) {
        String filter = MongoDataEditorUtils.normalizeFilter(condition);
        return MongoDataEditorUtils.collectionRef(tableMeta.getName()) + ".countDocuments(" + filter + ")";
    }

    @Override
    public String buildInsert(RdbTable tableMeta, Map<String, String> recordData) {
        requireEditable(tableMeta);
        ObjectNode doc = MongoDataEditorUtils.MAPPER.createObjectNode();
        if (recordData != null) {
            for (Map.Entry<String, String> entry : recordData.entrySet()) {
                doc.set(entry.getKey(), MongoDataEditorUtils.parseBsonValue(entry.getValue()));
            }
        }
        return MongoDataEditorUtils.collectionRef(tableMeta.getName()) + ".insertOne(" + MongoDataEditorUtils.toJson(doc) + ")";
    }

    @Override
    public String buildUpdate(RdbTable tableMeta, Map<String, String> whereData, Map<String, String> setData) {
        return buildUpdate(tableMeta, whereData, setData, null);
    }

    @Override
    public String buildUpdate(RdbTable tableMeta, Map<String, String> whereData, Map<String, String> setData, List<String> unsetFields) {
        requireEditable(tableMeta);
        String rawId = whereData != null ? whereData.get(MongoDataEditorUtils.ID_FIELD) : null;
        ObjectNode filter = MongoDataEditorUtils.buildIdFilter(rawId);
        JsonNode originalId = filter.get(MongoDataEditorUtils.ID_FIELD);

        ObjectNode setDoc = MongoDataEditorUtils.MAPPER.createObjectNode();
        if (setData != null) {
            for (Map.Entry<String, String> entry : setData.entrySet()) {
                String key = entry.getKey();
                if (MongoDataEditorUtils.ID_FIELD.equals(key)) {
                    JsonNode newId = MongoDataEditorUtils.parseBsonValue(entry.getValue());
                    if (!originalId.equals(newId)) {
                        throw ThirdPartyApiException.as().with(MongoDsI18nKeys.MONGO_ID_IMMUTABLE);
                    }
                    continue;
                }

                setDoc.set(key, MongoDataEditorUtils.parseBsonValue(entry.getValue()));
            }
        }

        ObjectNode unsetDoc = MongoDataEditorUtils.MAPPER.createObjectNode();
        if (unsetFields != null) {
            for (String field : unsetFields) {
                if (StringUtils.isBlank(field)) {
                    continue;
                }

                if (MongoDataEditorUtils.ID_FIELD.equals(field)) {
                    throw ThirdPartyApiException.as().with(MongoDsI18nKeys.MONGO_ID_IMMUTABLE);
                }

                unsetDoc.put(field, "");
            }
        }

        ObjectNode updateOp = MongoDataEditorUtils.MAPPER.createObjectNode();
        if (!setDoc.isEmpty()) {
            updateOp.set("$set", setDoc);
        }

        if (!unsetDoc.isEmpty()) {
            updateOp.set("$unset", unsetDoc);
        }

        if (updateOp.isEmpty()) {
            throw ThirdPartyApiException.as().with(MongoDsI18nKeys.MONGO_NO_UPDATE_FIELD);
        }
        return MongoDataEditorUtils.collectionRef(tableMeta.getName()) + ".updateOne(" + MongoDataEditorUtils.toJson(filter) + ", " + MongoDataEditorUtils.toJson(updateOp) + ")";
    }

    @Override
    public String buildDelete(RdbTable tableMeta, Map<String, String> whereData) {
        requireEditable(tableMeta);
        String rawId = whereData != null ? whereData.get(MongoDataEditorUtils.ID_FIELD) : null;
        ObjectNode filter = MongoDataEditorUtils.buildIdFilter(rawId);
        return MongoDataEditorUtils.collectionRef(tableMeta.getName()) + ".deleteOne(" + MongoDataEditorUtils.toJson(filter) + ")";
    }

    @Override
    public void validateUpdateCount(long updateCount) {
        if (updateCount != 1) {
            throw ThirdPartyApiException.as().with(MongoDsI18nKeys.MONGO_AFFECTED_ROWS_UNEXPECTED, updateCount);
        }
    }

    @Override
    public void beforeExecute(RdbTable tableMeta, DataEditorSqlType dmlType, QueryRequest request) {
        // No special pre-execution configuration required.
    }

    @Override
    public Reload afterExecute(RdbTable tableMeta, QueryRequest request, EditorResultSet result, SqlData data) {
        ObjectNode filter = resolveReloadFilter(data);
        if (filter == null) {
            return Reload.success(result);
        }

        String sql = MongoDataEditorUtils.collectionRef(tableMeta.getName()) + ".find(" + MongoDataEditorUtils.toJson(filter) + ").limit(1)";
        return Reload.reload(sql);
    }

    private ObjectNode resolveReloadFilter(SqlData data) {
        if (data == null) {
            return null;
        }

        if (data.getWhereData() != null && StringUtils.isNotBlank(data.getWhereData().get(MongoDataEditorUtils.ID_FIELD))) {
            return MongoDataEditorUtils.buildIdFilter(data.getWhereData().get(MongoDataEditorUtils.ID_FIELD));
        }

        if (data.getUpdateData() != null && StringUtils.isNotBlank(data.getUpdateData().get(MongoDataEditorUtils.ID_FIELD))) {
            return MongoDataEditorUtils.buildIdFilter(data.getUpdateData().get(MongoDataEditorUtils.ID_FIELD));
        }
        return null;
    }

    private void requireEditable(RdbTable tableMeta) {
        if (isReadOnly(tableMeta)) {
            throw ThirdPartyApiException.as().with(MongoDsI18nKeys.MONGO_COLLECTION_READ_ONLY);
        }
    }
}
