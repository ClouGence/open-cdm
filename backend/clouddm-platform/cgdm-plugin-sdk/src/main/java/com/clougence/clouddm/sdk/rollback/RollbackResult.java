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
package com.clougence.clouddm.sdk.rollback;

/** Counts the emitted row inverses and the source statements they belong to. */
public class RollbackResult {

    private final long rows;

    private final int  statements;

    public RollbackResult(long rows, int statements){
        boolean missingStatement = rows > 0 && statements == 0;
        if (statements < 0 || rows < statements || missingStatement) {
            throw new IllegalArgumentException("Invalid rollback SQL counts.");
        }

        this.rows = rows;
        this.statements = statements;
    }

    public long rows() {
        return rows;
    }

    public int statements() {
        return statements;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof RollbackResult other && rows == other.rows && statements == other.statements;
    }

    @Override
    public int hashCode() {
        return 31 * Long.hashCode(rows) + Integer.hashCode(statements);
    }

    @Override
    public String toString() {
        return "RollbackResult[rows=" + rows + ", statements=" + statements + "]";
    }
}
