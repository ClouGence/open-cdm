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
package com.clougence.clouddm.sdk.sql.analysis.security.rdb;

import java.util.ArrayList;
import java.util.List;

import com.clougence.clouddm.sdk.service.secrules.RuleDomain;

import lombok.Getter;
import lombok.Setter;

/**
 * @Author: mode
 * @Date: 2024-11-20 11:00
 */
@Getter
@Setter
public abstract class RdbWhereDomain extends RdbQueryDomain {

    // for where
    private boolean      hasWhere;
    private List<String> whereColumns;
    private boolean      selectInWhere;

    // for join
    @Deprecated
    private RdbJoinType  joinType;

    // other mark
    private boolean      hasUnion;
    //    private boolean      hasExists;

    public void addWhereColumn(String whereCol) {
        if (whereCol == null || whereCol.isEmpty()) {
            return;
        }
        if (this.whereColumns == null) {
            this.whereColumns = new ArrayList<>();
        }
        if (!this.whereColumns.contains(whereCol)) {
            this.whereColumns.add(whereCol);
            this.hasWhere = true;
        }
    }

    /** adds the columns used in the arguments of a function, such as length(trim(name)) */
    public void addWhereColumns(RdbCallDomain callDomain) {
        if (callDomain.getChildren() == null) {
            return;
        }
        for (RuleDomain arg : callDomain.getChildren()) {
            if (arg instanceof RdbColumnDomain columnDomain) {
                addWhereColumn(columnDomain.getColumn());
            } else if (arg instanceof RdbCallDomain nestedCall) {
                addWhereColumns(nestedCall);
            }
        }
    }
}
