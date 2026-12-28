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
package com.clougence.clouddm.ds.snowflake.definition.ui.template;

import java.util.Collections;
import java.util.List;

import com.clougence.clouddm.ds.snowflake.dialect.SfDialect;
import com.clougence.clouddm.ds.snowflake.execute.SfMetaProviderUtils;
import com.clougence.clouddm.ds.snowflake.i18n.SfDsI18nKeys;
import com.clougence.clouddm.sdk.ui.template.AbstractCmdTemplateSpi;
import com.clougence.clouddm.sdk.ui.template.CmdExample;
import com.clougence.clouddm.sdk.ui.template.CmdTemplateOption;
import com.clougence.schema.dialect.Dialect;
import com.clougence.utils.StringUtils;

public class SfCmdTemplateSpi extends AbstractCmdTemplateSpi {

    private static final List<CmdExample> EXAMPLES = List.of(new CmdExample(SfDsI18nKeys.SF_EXAMPLE_SESSION_INFO,
        "SELECT CURRENT_VERSION(), CURRENT_USER(), CURRENT_ROLE(), CURRENT_WAREHOUSE(), CURRENT_DATABASE(), CURRENT_SCHEMA();"), new CmdExample(
            SfDsI18nKeys.SF_EXAMPLE_CREATE_TABLE,
            "CREATE TABLE IF NOT EXISTS sample_events (\n    id NUMBER(18,0) AUTOINCREMENT START 1 INCREMENT 1,\n    payload VARIANT,\n    created_at TIMESTAMP_TZ(9) DEFAULT CURRENT_TIMESTAMP(),\n    CONSTRAINT pk_sample_events PRIMARY KEY (id)\n);"), new CmdExample(
                SfDsI18nKeys.SF_EXAMPLE_JSON_FLATTEN,
                "SELECT f.value:id::NUMBER AS id, f.value:name::VARCHAR AS name\nFROM TABLE(FLATTEN(INPUT => PARSE_JSON('[{\"id\":1,\"name\":\"alpha\"},{\"id\":2,\"name\":\"beta\"}]'))) f;"), new CmdExample(
                    SfDsI18nKeys.SF_EXAMPLE_EXPLAIN_JSON,
                    "EXPLAIN USING JSON SELECT CURRENT_DATE();"));

    @Override
    protected Dialect getDialect() { return SfDialect.INSTANCE; }

    @Override
    public List<CmdExample> getExamples() { return EXAMPLES; }

    @Override
    public String getQuickQuery(CmdTemplateOption option) {
        StringBuilder sb = new StringBuilder();
        sb.append("SELECT * FROM ").append(TABLE_PLACEHOLDER);
        if (option.getDefaultLimit() > 0) {
            sb.append(" LIMIT ").append(option.getDefaultLimit());
        }
        sb.append(";");
        return sb.toString();
    }

    @Override
    public String getQuickQueryByTable(CmdTemplateOption option) {
        return getQuickQuery(option);
    }

    @Override
    public String getQuickQueryByView(CmdTemplateOption option) {
        return getQuickQuery(option);
    }

    @Override
    public String getQuickQueryByMaterialized(CmdTemplateOption option) {
        return getQuickQuery(option);
    }

    @Override
    public String getQuickQueryByColumn(CmdTemplateOption option) {
        return "SELECT * FROM " + TABLE_PLACEHOLDER + " WHERE " + COLUMN_PLACEHOLDER + " = ";
    }

    @Override
    public String getQuickQueryBySequence(CmdTemplateOption option) {
        return "SELECT " + TABLE_PLACEHOLDER + ".NEXTVAL;";
    }

    @Override
    public String getQuickQueryByFunction(CmdTemplateOption option) {
        return "SELECT " + TABLE_PLACEHOLDER + ";";
    }

    @Override
    public String getQuickQueryByProcedure(CmdTemplateOption option) {
        return "CALL " + TABLE_PLACEHOLDER + ";";
    }

    @Override
    public List<String> getCreateCatalog(CmdTemplateOption option) {
        return Collections.singletonList("CREATE DATABASE " + fmtName(option, option.getCatalog()) + ";");
    }

    @Override
    public List<String> getDropCatalog(CmdTemplateOption option) {
        StringBuilder sb = new StringBuilder("DROP DATABASE ");
        if (option.isUsingExists()) {
            sb.append("IF EXISTS ");
        }
        sb.append(fmtName(option, option.getCatalog()));
        appendDropBehavior(sb, option);
        sb.append(";");
        return Collections.singletonList(sb.toString());
    }

    @Override
    public List<String> getRenameCatalog(CmdTemplateOption option) {
        return Collections.singletonList("ALTER DATABASE " + fmtName(option, option.getCatalog()) + " RENAME TO " + fmtName(option, option.getTargetNewName()) + ";");
    }

    @Override
    public List<String> getCreateSchema(CmdTemplateOption option) {
        return Collections.singletonList("CREATE SCHEMA " + qualifySchema(option) + ";");
    }

    @Override
    public List<String> getDropSchema(CmdTemplateOption option) {
        StringBuilder sb = new StringBuilder("DROP SCHEMA ");
        if (option.isUsingExists()) {
            sb.append("IF EXISTS ");
        }
        sb.append(qualifySchema(option));
        appendDropBehavior(sb, option);
        sb.append(";");
        return Collections.singletonList(sb.toString());
    }

    @Override
    public List<String> getRenameSchema(CmdTemplateOption option) {
        String targetNew = fmtName(option, option.getTargetNewName());
        if (StringUtils.isNotBlank(option.getCatalog())) {
            targetNew = fmtName(option, option.getCatalog()) + "." + targetNew;
        }
        return Collections.singletonList("ALTER SCHEMA " + qualifySchema(option) + " RENAME TO " + targetNew + ";");
    }

    @Override
    public List<String> getDropTable(CmdTemplateOption option) {
        StringBuilder sb = new StringBuilder("DROP TABLE ");
        if (option.isUsingExists()) {
            sb.append("IF EXISTS ");
        }
        sb.append(qualifyObject(option, option.getTargetName()));
        appendDropBehavior(sb, option);
        sb.append(";");
        return Collections.singletonList(sb.toString());
    }

    @Override
    public List<String> getDeleteTable(CmdTemplateOption option) {
        return Collections.singletonList("DELETE FROM " + qualifyObject(option, option.getTargetName()) + ";");
    }

    @Override
    public List<String> getRenameTable(CmdTemplateOption option) {
        return Collections.singletonList("ALTER TABLE " + qualifyObject(option, option.getTargetName()) + " RENAME TO " + qualifyObject(option, option.getTargetNewName()) + ";");
    }

    @Override
    public List<String> getTruncateTable(CmdTemplateOption option) {
        return Collections.singletonList("TRUNCATE TABLE " + qualifyObject(option, option.getTargetName()) + ";");
    }

    @Override
    public List<String> getDropView(CmdTemplateOption option) {
        StringBuilder sb = new StringBuilder("DROP VIEW ");
        if (option.isUsingExists()) {
            sb.append("IF EXISTS ");
        }
        sb.append(qualifyObject(option, option.getTargetName()));
        sb.append(";");
        return Collections.singletonList(sb.toString());
    }

    @Override
    public List<String> getRenameView(CmdTemplateOption option) {
        return Collections.singletonList("ALTER VIEW " + qualifyObject(option, option.getTargetName()) + " RENAME TO " + qualifyObject(option, option.getTargetNewName()) + ";");
    }

    @Override
    public List<String> getDropMaterialized(CmdTemplateOption option) {
        StringBuilder sb = new StringBuilder("DROP MATERIALIZED VIEW ");
        if (option.isUsingExists()) {
            sb.append("IF EXISTS ");
        }
        sb.append(qualifyObject(option, option.getTargetName()));
        sb.append(";");
        return Collections.singletonList(sb.toString());
    }

    @Override
    public List<String> getDropSequence(CmdTemplateOption option) {
        StringBuilder sb = new StringBuilder("DROP SEQUENCE ");
        if (option.isUsingExists()) {
            sb.append("IF EXISTS ");
        }
        sb.append(qualifyObject(option, option.getTargetName()));
        sb.append(";");
        return Collections.singletonList(sb.toString());
    }

    @Override
    public List<String> getDropFunction(CmdTemplateOption option) {
        return Collections.singletonList(buildDropRoutine("FUNCTION", option));
    }

    @Override
    public List<String> getDropProcedure(CmdTemplateOption option) {
        return Collections.singletonList(buildDropRoutine("PROCEDURE", option));
    }

    private String buildDropRoutine(String kind, CmdTemplateOption option) {
        String[] split = SfMetaProviderUtils.splitRoutineLeafName(option.getTargetName());
        String argTypes = split[1];
        if (StringUtils.isBlank(argTypes)) {
            argTypes = "()";
        }
        StringBuilder sb = new StringBuilder("DROP ").append(kind).append(" ");
        if (option.isUsingExists()) {
            sb.append("IF EXISTS ");
        }
        sb.append(qualifyObject(option, split[0])).append(argTypes).append(";");
        return sb.toString();
    }

    private String qualifySchema(CmdTemplateOption option) {
        if (StringUtils.isNotBlank(option.getCatalog())) {
            return fmtName(option, option.getCatalog()) + "." + fmtName(option, option.getSchema());
        }
        return fmtName(option, option.getSchema());
    }

    private String qualifyObject(CmdTemplateOption option, String objectName) {
        StringBuilder sb = new StringBuilder();
        if (StringUtils.isNotBlank(option.getCatalog())) {
            sb.append(fmtName(option, option.getCatalog())).append(".");
        }
        if (StringUtils.isNotBlank(option.getSchema())) {
            sb.append(fmtName(option, option.getSchema())).append(".");
        }
        sb.append(fmtName(option, objectName));
        return sb.toString();
    }

    private static void appendDropBehavior(StringBuilder sb, CmdTemplateOption option) {
        if (option.isCascade()) {
            sb.append(" CASCADE");
        } else if (option.isRestrict()) {
            sb.append(" RESTRICT");
        }
    }
}
