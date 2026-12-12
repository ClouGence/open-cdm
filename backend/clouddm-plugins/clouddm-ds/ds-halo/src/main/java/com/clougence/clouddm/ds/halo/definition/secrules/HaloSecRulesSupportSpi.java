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
package com.clougence.clouddm.ds.halo.definition.secrules;

import com.clougence.clouddm.sdk.sql.analysis.behavior.TargetType;
import com.clougence.clouddm.sdk.sql.analysis.security.SecRulesSupportSpi;

import java.util.Arrays;
import java.util.List;

public class HaloSecRulesSupportSpi implements SecRulesSupportSpi {

    private static final List<TargetType> QUERY_RANGE = Arrays.asList(TargetType.Catalog, TargetType.Schema, TargetType.Table, TargetType.View, TargetType.Materialized);
    private static final List<TargetType> SEN_RANGE   = Arrays
        .asList(TargetType.Catalog, TargetType.Schema, TargetType.Table, TargetType.View, TargetType.Materialized, TargetType.Column);

    @Override
    public boolean isSupport() { return true; }

    @Override
    public List<TargetType> supportModel() {
        return Arrays
            .asList(TargetType.Catalog, TargetType.Schema, TargetType.Table, TargetType.View, TargetType.Column, TargetType.Index, TargetType.Constraint, TargetType.Query, TargetType.Update, TargetType.Delete, TargetType.Insert);
    }

    @Override
    public List<TargetType> exactRangeForQuery() {
        return QUERY_RANGE;
    }

    @Override
    public List<TargetType> prefixRangeForQuery() {
        return QUERY_RANGE;
    }

    @Override
    public List<TargetType> suffixRangeForQuery() {
        return QUERY_RANGE;
    }

    @Override
    public List<TargetType> includeRangeForQuery() {
        return QUERY_RANGE;
    }

    @Override
    public List<TargetType> exactRangeForSen() {
        return SEN_RANGE;
    }

    @Override
    public List<TargetType> prefixRangeForSen() {
        return SEN_RANGE;
    }

    @Override
    public List<TargetType> suffixRangeForSen() {
        return SEN_RANGE;
    }

    @Override
    public List<TargetType> includeRangeForSen() {
        return SEN_RANGE;
    }
}
