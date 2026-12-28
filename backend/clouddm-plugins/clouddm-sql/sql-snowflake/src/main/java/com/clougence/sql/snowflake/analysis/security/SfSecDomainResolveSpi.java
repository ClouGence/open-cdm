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
package com.clougence.sql.snowflake.analysis.security;

import java.io.Reader;
import java.util.Map;
import java.util.stream.Stream;

import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.sdk.service.secrules.RuleDomain;
import com.clougence.clouddm.sdk.sql.SqlParserParameters;
import com.clougence.clouddm.sdk.sql.analysis.security.ContextInfo;
import com.clougence.clouddm.sdk.sql.analysis.security.SecDomainResolveSpi;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.sql.snowflake.analysis.SfSqlAnalyzer;
import com.clougence.sql.snowflake.parser.SfSplitAnalysisSpi;
import com.clougence.sql.snowflake.parser.SnowflakeVersion;

public class SfSecDomainResolveSpi implements SecDomainResolveSpi {

    private final SqlParserParameters parameters;
    private final SnowflakeVersion    version;

    public SfSecDomainResolveSpi(){
        this(SqlParserParameters.empty());
    }

    public SfSecDomainResolveSpi(SqlParserParameters parameters){
        this.parameters = SqlParserParameters.nullToEmpty(parameters);
        this.version = SnowflakeVersion.parse(this.parameters.version());
    }

    @Override
    public Stream<RuleDomain> resolveDomainStream(DataSourceType dsType, Reader queryReader, int baseLine, int baseColumn, ContextInfo context) {
        Map<UmiTypes, Object> levels = context == null ? Map.of() : context.getLevelsParam();
        return new SfSplitAnalysisSpi(this.parameters).splitScriptStream(queryReader, null, baseLine, baseColumn)
            .flatMap(script -> SfSqlAnalyzer.analyze(script, levels, this.version).getDomains().stream())
            .peek(domain -> domain.setDsType(dsType));
    }
}
