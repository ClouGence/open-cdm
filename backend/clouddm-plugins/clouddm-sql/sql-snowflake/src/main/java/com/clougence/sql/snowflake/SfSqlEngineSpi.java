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
package com.clougence.sql.snowflake;

import com.clougence.clouddm.sdk.service.execute.MetaService;
import com.clougence.clouddm.sdk.sql.SqlEngineSpi;
import com.clougence.clouddm.sdk.sql.SqlParserParameters;
import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorAnalysisSpi;
import com.clougence.clouddm.sdk.sql.analysis.lineage.LineageAnalysisSpi;
import com.clougence.clouddm.sdk.sql.analysis.security.SecDomainResolveSpi;
import com.clougence.clouddm.sdk.sql.editor.rewrite.RewriteSpi;
import com.clougence.clouddm.sdk.sql.parser.SplitAnalysisSpi;
import com.clougence.dslpaser.antlr.DslProvider;
import com.clougence.sql.snowflake.analysis.behavior.SfBehaviorAnalysisSpi;
import com.clougence.sql.snowflake.analysis.lineage.SfLineageAnalysisSpi;
import com.clougence.sql.snowflake.analysis.security.SfSecDomainResolveSpi;
import com.clougence.sql.snowflake.editor.rewrite.SfRewriteSpi;
import com.clougence.sql.snowflake.parser.SfDslProvider;
import com.clougence.sql.snowflake.parser.SfSplitAnalysisSpi;

/** Snowflake SQL engine SPI. */
public class SfSqlEngineSpi implements SqlEngineSpi {

    public static final String NAME = "Snowflake SQL";

    private final MetaService  metaService;
    private final RewriteSpi   rewriteSpi;

    public SfSqlEngineSpi(MetaService metaService){
        this.metaService = metaService;
        this.rewriteSpi = new SfRewriteSpi();
    }

    @Override
    public String name() {
        return NAME;
    }

    protected MetaService getMetaService() { return this.metaService; }

    @Override
    public DslProvider dslProvider(SqlParserParameters parameters) {
        return SfDslProvider.INSTANCE;
    }

    @Override
    public SplitAnalysisSpi splitAnalysisSpi(SqlParserParameters parameters) {
        return new SfSplitAnalysisSpi(parameters);
    }

    @Override
    public SecDomainResolveSpi secDomainResolveSpi(SqlParserParameters parameters) {
        return new SfSecDomainResolveSpi(parameters);
    }

    @Override
    public BehaviorAnalysisSpi behaviorAnalysisSpi(SqlParserParameters parameters) {
        return new SfBehaviorAnalysisSpi(parameters);
    }

    @Override
    public LineageAnalysisSpi lineageAnalysisSpi(SqlParserParameters parameters) {
        return new SfLineageAnalysisSpi(this.metaService, parameters);
    }

    @Override
    public RewriteSpi rewriteSpi(SqlParserParameters parameters) {
        return this.rewriteSpi;
    }
}
