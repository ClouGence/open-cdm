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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.clougence.clouddm.ds.snowflake.i18n.SfDsI18nKeys;
import com.clougence.clouddm.sdk.execute.session.Session;
import com.clougence.clouddm.sdk.execute.session.rdb.DefaultRdbMetaService;
import com.clougence.clouddm.sdk.execute.session.rdb.DmRdbUmiService;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.clouddm.sdk.sql.SqlParserParameters;
import com.clougence.schema.editor.provider.SqlBuilder;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.utils.StringUtils;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public class SfMetaService extends DefaultRdbMetaService {

    private static final Set<UmiTypes> SCRIPT_SUPPORTED_TYPES = Set
        .of(UmiTypes.Table, UmiTypes.View, UmiTypes.Materialized, UmiTypes.Sequence, UmiTypes.Function, UmiTypes.Procedure);

    public SfMetaService(Session rdbSession){
        super(rdbSession);
    }

    @Override
    public Map<String, String> getSqlParserParameters() {
        String version = this.fetchVersion("SELECT CURRENT_VERSION()");
        if (StringUtils.isBlank(version)) {
            return Map.of();
        }
        return Map.of(SqlParserParameters.VERSION, version);
    }

    @Override
    public void testConnect() {
        try {
            int result = this.rdbSession.executeQuery(conn -> {
                try (Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery("SELECT 1")) {
                    if (!rs.next()) {
                        return 0;
                    }
                    return rs.getInt(1);
                }
            });

            if (result != 1) {
                throw new SQLException("Test SQL 'SELECT 1' failed.");
            }
        } catch (Exception e) {
            log.error("Snowflake testConnect failed", e);
            throw ThirdPartyApiException.as().with(e);
        }
    }

    @Override
    public String getVersion() {
        try {
            return this.rdbSession.executeQuery(conn -> {
                try (Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery("SELECT CURRENT_VERSION()")) {
                    if (!rs.next()) {
                        return null;
                    }
                    return rs.getString(1);
                }
            });
        } catch (Exception e) {
            log.error("Read Snowflake version failed", e);
            throw ThirdPartyApiException.as().with(e);
        }
    }

    @Override
    public String getCurrentCatalog() {
        try {
            return this.rdbSession.executeQuery(conn -> SfHooks.readCurrentContext(conn)[0]);
        } catch (Exception e) {
            log.error("Read Snowflake current database failed", e);
            throw ThirdPartyApiException.as().with(e);
        }
    }

    @Override
    public String getCurrentSchema() {
        try {
            return this.rdbSession.executeQuery(conn -> SfHooks.readCurrentContext(conn)[1]);
        } catch (Exception e) {
            log.error("Read Snowflake current schema failed", e);
            throw ThirdPartyApiException.as().with(e);
        }
    }

    @Override
    public List<String> requestObjectScript(Map<UmiTypes, Object> levelsParam, UmiTypes leafType, String leafName) {
        if (!SCRIPT_SUPPORTED_TYPES.contains(leafType)) {
            throw ThirdPartyApiException.as().with(SfDsI18nKeys.SF_SCRIPT_UNSUPPORTED, leafType);
        }

        String catalog = StringUtils.toString(levelsParam.get(UmiTypes.Catalog));
        String schema = StringUtils.toString(levelsParam.get(UmiTypes.Schema));
        try {
            return this.rdbSession.executeQuery(conn -> new SfMetaProviderDm(conn).requestObjectScript(catalog, schema, leafType, leafName));
        } catch (ThirdPartyApiException e) {
            throw e;
        } catch (Exception e) {
            log.error("Read Snowflake object DDL failed: {}.{}.{} ({})", catalog, schema, leafName, leafType, e);
            throw ThirdPartyApiException.as().with(e);
        }
    }

    @Override
    protected DmRdbUmiService rdbUmiService(Connection con) {
        return new SfUmiServiceDm(con);
    }

    @Override
    protected SqlBuilder getSqlBuilder() {
        throw new UnsupportedOperationException("Snowflake visual table editor is not supported in Phase 1/2");
    }
}
