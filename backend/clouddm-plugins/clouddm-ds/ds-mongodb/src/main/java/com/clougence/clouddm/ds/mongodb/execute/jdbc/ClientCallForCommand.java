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
package com.clougence.clouddm.ds.mongodb.execute.jdbc;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;

import org.bson.Document;

import com.clougence.drivers.adapter.AdapterReceive;
import com.clougence.drivers.adapter.AdapterRequest;
import com.clougence.drivers.adapter.AdapterType;
import com.clougence.drivers.adapter.JdbcColumn;
import com.clougence.utils.future.CgFuture;
import com.mongodb.client.MongoClient;

public class ClientCallForCommand extends MongoUtils {

    private static final JdbcColumn COUNT_COLUMN = new JdbcColumn("n", AdapterType.Long, "", "", "");

    public static CgFuture<?> runCommand(CgFuture<Object> sync, MongoClient client, String command, AdapterRequest request, AdapterReceive receive,
                                         String database) throws SQLException, IOException {
        Document result = client.getDatabase(database).runCommand(Document.parse(command));
        return handleResult(sync, request, receive, new MongoResultBuffer(), Collections.singletonList(result).iterator());
    }

    public static CgFuture<?> runWriteCommand(CgFuture<Object> sync, MongoClient client, String command, AdapterRequest request, AdapterReceive receive,
                                              String database) throws SQLException, IOException {
        Document result = client.getDatabase(database).runCommand(Document.parse(command));
        validateWriteResult(result);
        Object nObj = result.get("n");
        long updateCount = nObj instanceof Number num ? num.longValue() : 0L;
        receive.responseUpdateCount(request, updateCount);
        return completed(sync);
    }

    public static CgFuture<?> runCountCommand(CgFuture<Object> sync, MongoClient client, String command, AdapterRequest request, AdapterReceive receive,
                                              String database) throws SQLException, IOException {
        Document result = client.getDatabase(database).runCommand(Document.parse(command));
        Object nObj = result.get("n");
        long count = nObj instanceof Number num ? num.longValue() : 0L;
        receive.responseResult(request, singleResult(request, COUNT_COLUMN, count));
        return completed(sync);
    }

    static void validateWriteResult(Document result) throws SQLException {
        if (result == null) {
            throw new SQLException("MongoDB write command returned empty result.");
        }

        Object writeErrorsObj = result.get("writeErrors");
        if (writeErrorsObj instanceof List<?> writeErrors && !writeErrors.isEmpty()) {
            Object first = writeErrors.get(0);
            if (first instanceof Document errDoc) {
                Integer code = errDoc.getInteger("code");
                String msg = errDoc.getString("errmsg");
                throw new SQLException((code != null ? "E" + code + " " : "") + (msg != null ? msg : errDoc.toJson()));
            }

            throw new SQLException("MongoDB write error: " + first);
        }

        Object wcErrObj = result.get("writeConcernError");
        if (wcErrObj instanceof Document wcErr) {
            Integer code = wcErr.getInteger("code");
            String msg = wcErr.getString("errmsg");
            throw new SQLException((code != null ? "E" + code + " " : "") + (msg != null ? msg : wcErr.toJson()));
        }

        Object okObj = result.get("ok");
        if (okObj instanceof Number okNum && okNum.doubleValue() != 1.0d) {
            String msg = result.getString("errmsg");
            throw new SQLException(msg != null ? msg : "MongoDB write command failed: " + result.toJson());
        }
    }

}
