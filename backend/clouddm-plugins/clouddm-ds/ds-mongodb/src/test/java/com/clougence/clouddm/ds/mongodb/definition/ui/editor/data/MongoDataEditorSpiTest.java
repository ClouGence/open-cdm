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

import static org.junit.Assert.*;

import java.io.StringReader;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.clougence.adapter.mongo.MongoAttributeNames;
import com.clougence.clouddm.ds.mongodb.i18n.MongoDsI18nKeys;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorMode;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorSqlType;
import com.clougence.clouddm.sdk.ui.editor.data.reload.EditorResultSet;
import com.clougence.clouddm.sdk.ui.editor.data.reload.Reload;
import com.clougence.clouddm.sdk.ui.editor.data.reload.SqlData;
import com.clougence.dslpaser.antlr.DslHelper;
import com.clougence.dslpaser.ast.StatementSet;
import com.clougence.schema.umi.special.rdb.RdbColumn;
import com.clougence.schema.umi.special.rdb.RdbTable;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.sql.mongodb.parser.MongoDslProvider;
import com.clougence.sql.mongodb.parser.ast.commands.AbstractMongoFunc;

public class MongoDataEditorSpiTest {

    private final MongoDataEditorSpi spi = new MongoDataEditorSpi();

    private RdbTable collection(String name) {
        RdbTable table = new RdbTable();
        table.setUmiType(UmiTypes.Table);
        table.setSchema("testdb");
        table.setName(name);
        return table;
    }

    private String parseAndToBson(String mql) {
        StatementSet set = DslHelper.parserDsl(MongoDslProvider.INSTANCE, new StringReader(mql));
        assertFalse("Failed to parse MQL: " + mql, set.getStatements().isEmpty());
        return ((AbstractMongoFunc) set.getStatements().get(0)).toBson();
    }

    @Test
    public void testModeAndReadOnlyBoundaries() {
        assertEquals(DataEditorMode.DOCUMENT, spi.editorMode());
        assertFalse(spi.isReadOnly(collection("orders")));

        RdbTable view = collection("orders_view");
        view.setUmiType(UmiTypes.View);
        assertTrue(spi.isReadOnly(view));

        RdbTable capped = collection("logs_capped");
        capped.setAttribute(MongoAttributeNames.CAPPED, "true");
        assertTrue(spi.isReadOnly(capped));

        RdbTable ts = collection("metrics");
        ts.setAttribute(MongoAttributeNames.COLLECTION_TYPE, "timeseries");
        assertTrue(spi.isReadOnly(ts));
    }

    @Test
    public void testSelectAndCountWithSpecialCollectionName() {
        RdbTable table = collection("edit_special.name-1");
        String selectMql = spi.buildSelect(table, "{\"status\": \"active\"}", "{\"age\": -1}", 10, 20);
        assertTrue(selectMql.contains("db.getCollection(\"edit_special.name-1\").find("));
        assertTrue(selectMql.contains("\"_id\""));
        assertTrue(selectMql.contains(".skip(10).limit(20)"));
        assertNotNull(parseAndToBson(selectMql));

        String countMql = spi.buildSelectCount(table, "{\"status\": \"active\"}");
        assertTrue(countMql.startsWith("db.getCollection(\"edit_special.name-1\").countDocuments("));
        assertNotNull(parseAndToBson(countMql));
    }

    private ThirdPartyApiException expectApiException(Runnable action) {
        try {
            action.run();
            fail("Expected ThirdPartyApiException");
            return null;
        } catch (ThirdPartyApiException e) {
            return e;
        }
    }

    @Test
    public void testInvalidFilterAndSortRejected() {
        RdbTable table = collection("users");
        ThirdPartyApiException filterEx = expectApiException(() -> spi.buildSelect(table, "{bad json", null, 0, 10));
        assertEquals(MongoDsI18nKeys.MONGO_INVALID_FILTER_JSON, filterEx.getMessageKey());

        ThirdPartyApiException sortEx = expectApiException(() -> spi.buildSelect(table, null, "[1,2]", 0, 10));
        assertEquals(MongoDsI18nKeys.MONGO_INVALID_SORT_JSON, sortEx.getMessageKey());
    }

    @Test
    public void testInsertUpdateDeleteWithShellAndEjsonLiterals() {
        RdbTable table = collection("edit_bson_types");

        // INSERT with shell literals, JSON, and plain strings
        Map<String, String> insertData = new LinkedHashMap<>();
        insertData.put("name", "Alice");
        insertData.put("price", "NumberDecimal(\"12.3456789\")");
        insertData.put("createdAt", "ISODate(\"2026-01-01T00:00:00Z\")");
        insertData.put("age", "30");
        String insertMql = spi.buildInsert(table, insertData);
        assertTrue(insertMql.contains(".insertOne("));
        assertTrue(insertMql.contains("\"$numberDecimal\":\"12.3456789\""));
        assertTrue(insertMql.contains("\"$date\""));
        assertNotNull(parseAndToBson(insertMql));

        // UPDATE with ObjectId shell literal + $set + $unset
        Map<String, String> oidWhere = Map.of("_id", "ObjectId(\"65f1234567890abcdef12345\")");
        Map<String, String> set = new LinkedHashMap<>();
        set.put("name", "Bob");
        set.put("nullableField", null);
        String updateMql = spi.buildUpdate(table, oidWhere, set, List.of("obsoleteField"));
        assertTrue(updateMql.contains(".updateOne("));
        assertTrue(updateMql.contains("\"$oid\":\"65f1234567890abcdef12345\""));
        assertTrue(updateMql.contains("\"$set\""));
        assertTrue(updateMql.contains("\"$unset\""));
        assertNotNull(parseAndToBson(updateMql));

        // 24-char hex string _id stays a plain string, distinct from ObjectId
        String strIdDelete = spi.buildDelete(table, Map.of("_id", "65f1234567890abcdef12345"));
        assertTrue(strIdDelete.contains("\"_id\":\"65f1234567890abcdef12345\""));
        assertFalse(strIdDelete.contains("$oid"));
        assertNotNull(parseAndToBson(strIdDelete));
    }

    @Test
    public void testImmutableIdAndMissingIdRejected() {
        RdbTable table = collection("users");
        ThirdPartyApiException missingEx = expectApiException(() -> spi.buildDelete(table, Collections.emptyMap()));
        assertEquals(MongoDsI18nKeys.MONGO_ID_REQUIRED, missingEx.getMessageKey());

        Map<String, String> where = Map.of("_id", "ObjectId(\"65f1234567890abcdef12345\")");
        ThirdPartyApiException immutableEx = expectApiException(() -> spi
            .buildUpdate(table, where, Map.of("_id", "ObjectId(\"65f1234567890abcdef99999\")"), null));
        assertEquals(MongoDsI18nKeys.MONGO_ID_IMMUTABLE, immutableEx.getMessageKey());

        ThirdPartyApiException unsetIdEx = expectApiException(() -> spi.buildUpdate(table, where, Collections.emptyMap(), List.of("_id")));
        assertEquals(MongoDsI18nKeys.MONGO_ID_IMMUTABLE, unsetIdEx.getMessageKey());
    }

    @Test
    public void testDynamicColumnsValidationAndReload() {
        spi.validateUpdateCount(1L);
        expectApiException(() -> spi.validateUpdateCount(0L));

        // resolveColumns puts _id first
        EditorResultSet fetchRes = new EditorResultSet();
        fetchRes.setColumnList(List.of("name", "_id"));
        List<RdbColumn> cols = spi.resolveColumns(collection("users"), fetchRes);
        assertEquals(2, cols.size());
        assertEquals("_id", cols.get(0).getName());
        assertEquals("name", cols.get(1).getName());

        // afterExecute reloads by _id
        SqlData sqlData = new SqlData();
        sqlData.setDmlType(DataEditorSqlType.UPDATE);
        sqlData.setWhereData(Map.of("_id", "ObjectId(\"65f1234567890abcdef12345\")"));
        Reload reload = spi.afterExecute(collection("users"), null, new EditorResultSet(), sqlData);
        assertTrue(reload.isEnable());
        assertTrue(reload.getReloadSql().contains("\"$oid\":\"65f1234567890abcdef12345\""));
        assertTrue(reload.getReloadSql().contains(".limit(1)"));
    }
}
