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
package com.clougence.clouddm.api.sidecar.autoexec;

import java.util.Set;

import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;

public class RollbackSqlValidator {

    private RollbackSqlValidator(){
    }

    public static void requireResult(QueryRequest request, int updateResults, long affected, boolean replay) {
        boolean unexpectedRows = replay ? affected != 1 : affected < 0;
        if (updateResults != 1 || unexpectedRows) {
            String order = request.getIndex() > 0 ? ", statement #" + request.getIndex() : "";
            String line = request.getBodyStartCodeLine() > 0 ? ", SQL line " + request.getBodyStartCodeLine() : "";
            String expected = replay ? "one affected row" : "one DML result";
            throw new IllegalStateException("Rollback conflict for query " + request.getQueryId() + order + line + ": expected " + expected + ", got " + affected
                                            + " affected rows in " + updateResults + " results.");
        }
    }

    /** Use the SQL parser's classification of a single statement. */
    public static void requireDml(Set<SplitQueryType> types, boolean replay) {
        if (types == null || types.isEmpty()) {
            throw new IllegalStateException("Missing rollback DML.");
        }

        int writes = 0;
        for (SplitQueryType type : types) {
            if (replay && type == SplitQueryType.MERGE) {
                throw new IllegalStateException("Unexpected MERGE in inverse SQL.");
            }

            switch (type) {
                case INSERT, UPDATE, DELETE, MERGE -> writes++;
                case SELECT, SESSION_VARIABLE_RW -> {
                    // Subqueries and session expressions are not standalone writes.
                }
                default -> throw new IllegalStateException("Unsupported rollback statement type: " + type);
            }
        }

        if (writes != 1) {
            throw new IllegalStateException("Expected one rollback DML statement.");
        }
    }
}
