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
package com.clougence.sql.snowflake.analysis;

import java.util.Map;

import com.clougence.clouddm.sdk.service.secrules.RuleDomain;
import com.clougence.clouddm.sdk.sql.analysis.behavior.TargetType;
import com.clougence.clouddm.sdk.sql.analysis.security.rdb.*;

final class SfRuleDomains {

    private SfRuleDomains(){
    }

    static RuleDomain objectDomain(TargetType type, Map<TargetType, String> resource) {
        String catalog = resource.get(TargetType.Catalog);
        String schema = resource.get(TargetType.Schema);
        String name = resource.get(type);
        return switch (type) {
            case Catalog -> {
                RdbCatalogDomain domain = new RdbCatalogDomain();
                domain.setCatalog(catalog);
                yield domain;
            }
            case Schema -> {
                RdbSchemaDomain domain = new RdbSchemaDomain();
                domain.setCatalog(catalog);
                domain.setSchema(schema);
                yield domain;
            }
            case Table -> {
                RdbTableDomain domain = new RdbTableDomain();
                domain.setCatalog(catalog);
                domain.setSchema(schema);
                domain.setTable(name);
                yield domain;
            }
            case View, Materialized -> {
                RdbViewDomain domain = new RdbViewDomain();
                domain.setCatalog(catalog);
                domain.setSchema(schema);
                domain.setView(name);
                yield domain;
            }
            case Sequence -> {
                RdbSequenceDomain domain = new RdbSequenceDomain();
                domain.setCatalog(catalog);
                domain.setSchema(schema);
                domain.setName(name);
                yield domain;
            }
            case Function -> {
                RdbFunctionDomain domain = new RdbFunctionDomain();
                domain.setCatalog(catalog);
                domain.setSchema(schema);
                domain.setName(name);
                yield domain;
            }
            case Procedure -> {
                RdbProcedureDomain domain = new RdbProcedureDomain();
                domain.setCatalog(catalog);
                domain.setSchema(schema);
                domain.setName(name);
                yield domain;
            }
            default -> new RdbResourceDomain();
        };
    }
}
