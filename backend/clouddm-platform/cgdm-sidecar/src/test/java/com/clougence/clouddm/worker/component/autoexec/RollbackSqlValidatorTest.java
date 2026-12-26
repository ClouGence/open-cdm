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
package com.clougence.clouddm.worker.component.autoexec;

import java.util.Set;

import org.junit.Assert;
import org.junit.Test;

import com.clougence.clouddm.api.sidecar.autoexec.RollbackSqlValidator;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;

public class RollbackSqlValidatorTest {

    @Test
    public void acceptsSingleWritesFromTheSqlParser() {
        RollbackSqlValidator.requireDml(Set.of(SplitQueryType.UPDATE), true);
        RollbackSqlValidator.requireDml(Set.of(SplitQueryType.INSERT, SplitQueryType.SELECT), false);
        RollbackSqlValidator.requireDml(Set.of(SplitQueryType.MERGE), false);
        assertRejected(Set.of(SplitQueryType.MERGE), true);
        RollbackSqlValidator.requireDml(Set.of(SplitQueryType.INSERT, SplitQueryType.SELECT, SplitQueryType.SESSION_VARIABLE_RW), true);
        assertRejected(Set.of(SplitQueryType.SESSION_VARIABLE_RW), false);
        assertRejected(Set.of(SplitQueryType.SELECT), false);
        assertRejected(Set.of(SplitQueryType.UPDATE, SplitQueryType.TRANSACTION), false);
        assertRejected(Set.of(SplitQueryType.UPDATE, SplitQueryType.DELETE), false);
        assertRejected(Set.of(SplitQueryType.PERFORMANCE, SplitQueryType.UPDATE), false);
    }

    private void assertRejected(Set<SplitQueryType> types, boolean replay) {
        try {
            RollbackSqlValidator.requireDml(types, replay);
            Assert.fail("Unexpectedly accepted " + types);
        } catch (IllegalStateException expected) {
            Assert.assertNotNull(expected.getMessage());
        }
    }

    @Test
    public void replayRejectsUnexpectedResults() {
        QueryRequest request = new QueryRequest();
        request.setQueryId("update-task");
        RollbackSqlValidator.requireResult(request, 1, 1, true);
        RollbackSqlValidator.requireResult(request, 1, 0, false);
        for (int[] counts : new int[][] { { 0, 0 }, { 1, 0 }, { 1, 2 }, { 2, 1 } }) {
            try {
                RollbackSqlValidator.requireResult(request, counts[0], counts[1], true);
                Assert.fail("Expected a rollback conflict.");
            } catch (IllegalStateException expected) {
                Assert.assertTrue(expected.getMessage().contains(request.getQueryId()));
            }
        }
    }
}
