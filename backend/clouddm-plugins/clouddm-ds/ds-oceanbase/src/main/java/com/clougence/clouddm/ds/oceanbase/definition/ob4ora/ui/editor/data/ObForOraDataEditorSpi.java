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
package com.clougence.clouddm.ds.oceanbase.definition.ob4ora.ui.editor.data;

import java.sql.JDBCType;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import com.clougence.clouddm.ds.oceanbase.dialect.ob4ora.ObForOracleDialect;
import com.clougence.clouddm.dsfamily.definition.ui.editor.data.DsFamilyDataEditorSpi;
import com.clougence.clouddm.sdk.execute.session.QueryArg;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorColumn;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorSqlType;
import com.clougence.clouddm.sdk.ui.editor.data.reload.EditorResultSet;
import com.clougence.clouddm.sdk.ui.editor.data.reload.Reload;
import com.clougence.clouddm.sdk.ui.editor.data.reload.SqlData;
import com.clougence.schema.dialect.Dialect;
import com.clougence.schema.umi.special.rdb.RdbColumn;
import com.clougence.schema.umi.special.rdb.RdbTable;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.utils.StringUtils;
import com.clougence.utils.i18n.I18nUtils;

public class ObForOraDataEditorSpi extends DsFamilyDataEditorSpi {

    @Override
    protected Dialect getDialect() { return ObForOracleDialect.INSTANCE; }

    @Override
    public String buildSelect(RdbTable tableMeta, String condition, String orderBy, Integer offset, Integer limit) {
        Dialect dialect = this.getDialect();
        String tableName = dialect.fmtTableName(true, tableMeta.getCatalog(), tableMeta.getSchema(), tableMeta.getName());
        StringBuilder colSql = super.buildSelect(dialect, tableMeta);
        boolean includeRowId = tableMeta.getUmiType() == UmiTypes.Table;

        String innerSelectCols = includeRowId ? "ROWID as \"ROWID\", " + colSql : colSql.toString();
        String outerSelectCols = includeRowId ? "\"ROWID\", " + colSql : colSql.toString();

        StringBuilder innerSql = new StringBuilder();
        innerSql.append("select ").append(innerSelectCols).append(" from ").append(tableName);
        if (StringUtils.isNotBlank(condition)) {
            innerSql.append(" where ").append(condition);
        }
        if (StringUtils.isNotBlank(orderBy)) {
            innerSql.append(" order by ").append(orderBy);
        }

        int safeOffset = offset == null || offset < 0 ? 0 : offset;
        int safeLimit = limit == null || limit <= 0 ? 50 : limit;
        if (safeOffset == 0) {
            return "select " + outerSelectCols + " from (" + innerSql + ") where rownum <= " + safeLimit;
        }

        int endRow = safeOffset + safeLimit;
        return "select " + outerSelectCols + " from (select cdm_t.*, rownum as cdm_rn from (" + innerSql + ") cdm_t where rownum <= " + endRow + ") where cdm_rn > " + safeOffset;
    }

    @Override
    protected StringBuilder buildSelect(Dialect dialect, RdbTable tableMeta) {
        StringBuilder sb = super.buildSelect(dialect, tableMeta);
        if (tableMeta.getUmiType() == UmiTypes.Table) {
            sb.insert(0, "ROWID, ");
        }
        return sb;
    }

    @Override
    public String buildUpdate(RdbTable tableMeta, Map<String, String> whereData, Map<String, String> setData) {
        Dialect dialect = this.getDialect();

        StringBuilder setSql = this.buildSet(dialect, tableMeta, setData);
        String tableName = dialect.fmtTableName(true, tableMeta.getCatalog(), tableMeta.getSchema(), tableMeta.getName());
        return String.format("update %s set %s where rowid = '%s'", tableName, setSql, whereData.get("ROWID"));
    }

    @Override
    public String buildDelete(RdbTable tableMeta, Map<String, String> whereData) {
        Dialect dialect = this.getDialect();

        String tableName = dialect.fmtTableName(true, tableMeta.getCatalog(), tableMeta.getSchema(), tableMeta.getName());
        return String.format("delete from %s where rowid = '%s'", tableName, whereData.get("ROWID"));
    }

    @Override
    protected String templateOfSelectCol(Dialect dialect, RdbColumn col) {
        return ObForOraDataEditorUtils.templateOfSelectCol(dialect, col);
    }

    @Override
    protected String templateOfInsert(Dialect dialect, RdbColumn col, String value) {
        return ObForOraDataEditorUtils.templateOfInsert(dialect, col, value);
    }

    @Override
    protected String templateOfSet(Dialect dialect, RdbColumn col, String value) {
        return ObForOraDataEditorUtils.templateOfSet(dialect, col, value);
    }

    @Override
    protected String templateOfWhere(Dialect dialect, RdbColumn col, String value) {
        return ObForOraDataEditorUtils.templateOfWhere(dialect, col, value);
    }

    @Override
    public void configTableHeader(RdbTable rdbTable, List<DataEditorColumn> headerCols, Map<String, RdbColumn> colMap, I18nUtils i18nUtils) {
        for (DataEditorColumn header : headerCols) {
            ObForOraDataEditorUtils.configTableHeader(rdbTable, header, colMap.get(header.getColumn()), i18nUtils);
        }

        if (rdbTable.getUmiType() == UmiTypes.Table) {
            DataEditorColumn idColumn = new DataEditorColumn();
            idColumn.setColumn("ROWID");
            idColumn.setInsertReadOnly(true);
            idColumn.setUpdateReadOnly(true);
            idColumn.setWhereKey(true);
            idColumn.setHide(true);
            headerCols.add(0, idColumn);
        }
    }

    @Override
    public void beforeExecute(RdbTable tableMeta, DataEditorSqlType dmlType, QueryRequest request) {
        if (dmlType.equals(DataEditorSqlType.INSERT)) {
            request.setQueryBody("BEGIN " + request.getQueryBody() + " RETURN ROWID INTO ?; END;");
            request.setUseCallable(true);
            QueryArg inParam = new QueryArg(1, null, JDBCType.VARCHAR.getVendorTypeNumber(), null, false);
            QueryArg outParam = new QueryArg(1, null, 0, null, true);
            request.setQueryArgs(Arrays.asList(inParam, outParam));
        }
    }

    @Override
    public Reload afterExecute(RdbTable tableMeta, QueryRequest request, EditorResultSet result, SqlData sqlData) {
        Map<String, String> outParams = result.getOutParams();
        String rid = outParams != null && outParams.containsKey("1") ? outParams.get("1") : sqlData.getWhereData().get("ROWID");
        Dialect dialect = getDialect();
        StringBuilder builder = new StringBuilder();
        builder.append("select ");
        builder.append(this.buildSelect(dialect, tableMeta));
        builder.append(" from ");
        builder.append(dialect.fmtTableName(true, tableMeta.getCatalog(), tableMeta.getSchema(), tableMeta.getName()));
        builder.append(" where rowid='");
        builder.append(rid);
        builder.append("';");
        return Reload.reload(builder.toString());
    }
}
