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
package com.clougence.clouddm.ds.snowflake.execute;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import com.clougence.clouddm.dsfamily.execute.AbstractRdbUmiService;
import com.clougence.schema.umi.service.RdbUmiServiceDm;
import com.clougence.schema.umi.special.rdb.RdbColumn;
import com.clougence.schema.umi.special.rdb.RdbFunction;
import com.clougence.schema.umi.special.rdb.RdbProcedure;
import com.clougence.schema.umi.special.rdb.RdbTable;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.schema.umi.struts.Value;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.StringUtils;

public class SfUmiServiceDm extends AbstractRdbUmiService<SfMetaProviderDm> implements RdbUmiServiceDm {

    public SfUmiServiceDm(Connection con){
        super(() -> new SfMetaProviderDm(con));
    }

    @Override
    public List<Value> listLevels(List<UmiTypes> levels, Map<UmiTypes, Object> levelsParam) throws SQLException {
        if (levels.isEmpty()) {
            return this.metadataSupplier.eGet().selectCatalogs();
        }
        if (levels.size() == 1) {
            String catalog = StringUtils.toString(levelsParam.get(UmiTypes.Catalog));
            return this.metadataSupplier.eGet().selectSchemas(catalog);
        }
        throw new UnsupportedOperationException("listLevels[" + StringUtils.join(levels.toArray(), ",") + "] Unsupported.");
    }

    @Override
    public Value fetchSelectObject(Map<UmiTypes, Object> levelsParam, String leafName) throws SQLException {
        String catalog = StringUtils.toString(levelsParam.get(UmiTypes.Catalog));
        String schema = StringUtils.toString(levelsParam.get(UmiTypes.Schema));
        return this.metadataSupplier.eGet().loadSelectObject(catalog, schema, leafName);
    }

    @Override
    public List<Value> listLeaf(Map<UmiTypes, Object> levelsParam, UmiTypes leafType, String pattern) throws SQLException {
        String catalog = StringUtils.toString(levelsParam.get(UmiTypes.Catalog));
        String schema = StringUtils.toString(levelsParam.get(UmiTypes.Schema));
        switch (leafType) {
            case Table:
                return this.metadataSupplier.eGet().selectTables(catalog, schema);
            case View:
                return this.metadataSupplier.eGet().selectViews(catalog, schema);
            case Materialized:
                return this.metadataSupplier.eGet().selectMaterialized(catalog, schema);
            case Sequence:
                return this.metadataSupplier.eGet().selectSequences(catalog, schema);
            case Function:
                return this.metadataSupplier.eGet().selectFunctions(catalog, schema);
            case Procedure:
                return this.metadataSupplier.eGet().selectProcedures(catalog, schema);
            default:
                throw new UnsupportedOperationException("listLeaf of " + leafType + " Unsupported.");
        }
    }

    @Override
    public Value detailLeaf(Map<UmiTypes, Object> levelsParam, UmiTypes leafType, String leafName) throws SQLException {
        String catalog = StringUtils.toString(levelsParam.get(UmiTypes.Catalog));
        String schema = StringUtils.toString(levelsParam.get(UmiTypes.Schema));
        switch (leafType) {
            case Catalog:
                return this.metadataSupplier.eGet().selectCatalog(leafName);
            case Schema:
                return this.metadataSupplier.eGet().selectSchema(catalog, leafName);
            case Table: {
                List<RdbTable> tables = this.metadataSupplier.eGet().loadTables(catalog, schema, singleName(leafName));
                if (CollectionUtils.isEmpty(tables)) {
                    return null;
                }
                return tables.get(0);
            }
            case View: {
                List<RdbTable> views = this.metadataSupplier.eGet().loadViews(catalog, schema, singleName(leafName));
                if (CollectionUtils.isEmpty(views)) {
                    return null;
                }
                return views.get(0);
            }
            case Materialized: {
                List<RdbTable> mvs = this.metadataSupplier.eGet().loadMaterialized(catalog, schema, singleName(leafName));
                if (CollectionUtils.isEmpty(mvs)) {
                    return null;
                }
                return mvs.get(0);
            }
            case Sequence:
                return this.metadataSupplier.eGet().loadSequence(catalog, schema, leafName);
            case Function: {
                List<RdbFunction> functions = this.metadataSupplier.eGet().loadFunctions(catalog, schema, singleName(leafName));
                if (CollectionUtils.isEmpty(functions)) {
                    return null;
                }
                return functions.get(0);
            }
            case Procedure: {
                List<RdbProcedure> procedures = this.metadataSupplier.eGet().loadProcedures(catalog, schema, singleName(leafName));
                if (CollectionUtils.isEmpty(procedures)) {
                    return null;
                }
                return procedures.get(0);
            }
            default:
                throw new UnsupportedOperationException("detailLeaf of " + leafType + " Unsupported.");
        }
    }

    @Override
    public Map<String, List<RdbColumn>> loadColumns(Map<UmiTypes, Object> levelsParam, UmiTypes leafType, List<String> leafNames) throws SQLException {
        String catalog = StringUtils.toString(levelsParam.get(UmiTypes.Catalog));
        String schema = StringUtils.toString(levelsParam.get(UmiTypes.Schema));
        switch (leafType) {
            case Table:
            case View:
            case Materialized: {
                Map<String, List<RdbColumn>> result = this.metadataSupplier.eGet().loadColumns(catalog, schema, leafNames);
                if (result == null) {
                    return Collections.emptyMap();
                }
                return result;
            }
            default:
                throw new UnsupportedOperationException("loadColumns of " + leafType + " Unsupported.");
        }
    }

    private static List<String> singleName(String leafName) {
        if (StringUtils.isBlank(leafName)) {
            return Collections.emptyList();
        }
        return Collections.singletonList(leafName);
    }
}
