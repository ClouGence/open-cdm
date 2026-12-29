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
package com.clougence.clouddm.console.web.service.editor;

import java.util.*;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.sidecar.session.execute.ResultList;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.console.web.component.auth.DmAuthServiceForBiz;
import com.clougence.clouddm.console.web.component.dsconfig.DmDsConfigService;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsLevels;
import com.clougence.clouddm.console.web.component.execute.QueryService;
import com.clougence.clouddm.console.web.component.schema.DsSchemaService;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.model.fo.editor.data.*;
import com.clougence.clouddm.console.web.model.vo.editor.data.DataEditorResultVO;
import com.clougence.clouddm.console.web.service.editor.model.DataEditorChangeDTO;
import com.clougence.clouddm.console.web.service.editor.model.DataEditorExecuteResultDTO;
import com.clougence.clouddm.console.web.service.editor.model.DataEditorResultDTO;
import com.clougence.clouddm.console.web.service.editor.model.DataEditorUpdateDTO;
import com.clougence.clouddm.console.web.service.security.AuditService;
import com.clougence.clouddm.console.web.util.DmConvertUtils;
import com.clougence.clouddm.console.web.util.DmDsUtils;
import com.clougence.clouddm.dsfamily.definition.TypeMapUtils;
import com.clougence.clouddm.platform.dal.access.ExecutionDal;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecFileDO;
import com.clougence.clouddm.platform.dal.model.execution.FileStatus;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.execute.resultset.echo.*;
import com.clougence.clouddm.sdk.execute.session.MessageLevel;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.SessionContextDTO;
import com.clougence.clouddm.sdk.model.exception.ThirdPartyApiException;
import com.clougence.clouddm.sdk.security.auth.AuthKind;
import com.clougence.clouddm.sdk.security.auth.def.SecDataAuthLabel;
import com.clougence.clouddm.sdk.service.secrules.Requester;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorColumn;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorSpi;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorSqlType;
import com.clougence.clouddm.sdk.ui.editor.data.DataEditorUiStyle;
import com.clougence.clouddm.sdk.ui.editor.data.reload.DataEditorReloadSpi;
import com.clougence.clouddm.sdk.ui.editor.data.reload.EditorResultSet;
import com.clougence.clouddm.sdk.ui.editor.data.reload.Reload;
import com.clougence.clouddm.sdk.ui.editor.data.reload.SqlData;
import com.clougence.schema.metadata.FieldType;
import com.clougence.schema.umi.special.rdb.RdbColumn;
import com.clougence.schema.umi.special.rdb.RdbTable;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.StringUtils;
import com.clougence.utils.i18n.I18nUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class DsDataEditorServiceImpl implements DsDataEditorService {

    @Resource
    private DmDsConfigService   dmDsConfigService;
    @Resource
    private DsSchemaService     dsSchemaService;
    @Resource
    private QueryService        queryService;
    @Resource
    private DmAuthServiceForBiz authCheckService;
    @Resource
    private ExecutionDal        executionDal;
    @Resource
    private AuditService        auditService;

    /** for service API '/editor/data/fetchData' */
    @Override
    public DataEditorResultVO fetchData(String puid, String uid, String clientIp, DsLevels levels, SelectDataFO selectFO) {
        DmDsDO dsDO = levels.dsDO();
        Map<UmiTypes, Object> levelsParam = levels.levelsParam();
        String catalog = StringUtils.toString(levelsParam.get(UmiTypes.Catalog));
        String schema = StringUtils.toString(levelsParam.get(UmiTypes.Schema));
        String table = selectFO.getTargetName();
        UmiTypes targetType = UmiTypes.valueOfCode(selectFO.getTargetType());

        // enforce onlineMaxRecordCount limit on pageSize
        int maxPageSize = DmDsUtils.fetchOnlineMaxRecordCount();
        if (maxPageSize > 0 && (selectFO.getPageSize() == null || selectFO.getPageSize() > maxPageSize)) {
            selectFO.setPageSize(maxPageSize);
        }

        // create session/request
        String sessionId = null;
        try {
            DataSourceConfig dsConfig = this.dmDsConfigService.fetchDsConfigFromExists(dsDO.getId());
            SessionContextDTO sessionCtx = DmDsUtils.createSessionCtx(dsConfig, levelsParam);
            sessionId = this.queryService.createSession(uid, levels, sessionCtx);

            //to last page
            boolean toLast = false;
            if (selectFO.getOffset() < 0) {

                String countSql = selectCount(dsDO, catalog, schema, table, targetType, selectFO.getCondition());
                EditorResultSet result = doFetchCount(dsDO.getId(), sessionId, uid, dsConfig, countSql, table);
                if (!result.isSuccess()) {
                    throw new ErrorMessageException(result.getMessage());
                }

                ResultSetValue dto = result.getRowSet().get(0).getData().get(0);
                selectFO.setOffset(Math.max(Integer.parseInt(dto.getValue()) - selectFO.getPageSize(), 0));
                toLast = true;
            }

            // column metadata
            RdbTable rdbTable = (RdbTable) this.dsSchemaService.detailLeaf(dsDO, levelsParam, targetType, table, true);
            if (rdbTable == null) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_DATA_EDITOR_TABLE_NOT_EXIST_ERROR.name(), table));
            }

            // execute select
            DataEditorSpi spi = requireDataEditorSpi(dsDO.getDataSourceType());
            String selectSQL;
            try {
                selectSQL = spi.buildSelect(rdbTable, selectFO.getCondition(), selectFO.getOrderBy(), selectFO.getOffset(), selectFO.getPageSize());
            } catch (ThirdPartyApiException e) {
                throw new ErrorMessageException(PluginManager.findDsI18nUtil(dsDO.getDataSourceType()).getMessage(e.getMessageKey(), e.getMessageArgs()));
            }

            EditorResultSet dmlResult = doFetchData(puid, uid, clientIp, sessionId, levels, dsConfig, sessionCtx, selectSQL, table, true);
            if (!dmlResult.isSuccess()) {
                throw new ErrorMessageException(dmlResult.getMessage());
            }

            List<RdbColumn> columns = spi.resolveColumns(rdbTable, dmlResult);
            DataEditorResultDTO result = EditorConvertUtils.convertToDataEditorResultDTO(dmlResult);
            result.setEditorMode(spi.editorMode());

            // improve result
            calculatePage(rdbTable, selectFO, result, toLast);
            EditorConvertUtils.convertDataEditorResultDto(columns, result, rdbTable);
            fillUiType(result, dsDO.getDataSourceType());

            // config Table Header
            I18nUtils i18nUtils = PluginManager.findDsI18nUtil(dsDO.getDataSourceType());
            Map<String, RdbColumn> columnAttr = columns.stream().collect(Collectors.toMap(RdbColumn::getName, c -> c, (a, b) -> a));
            spi.configTableHeader(rdbTable, result.getColumnList(), columnAttr, i18nUtils);

            // convert
            DataEditorResultVO resultVO = EditorConvertUtils.convertResultDTO2VO(result);
            boolean readOnly = UmiTypes.View == targetType || UmiTypes.Materialized == targetType || spi.isReadOnly(rdbTable);
            if (spi.requiresServerMetadata()) {
                for (DataEditorColumn column : result.getColumnList()) {
                    if (!Boolean.TRUE.equals(column.getWhereKey())) {
                        continue;
                    }
                    int index = dmlResult.getColumnList().indexOf(column.getColumn());
                    if (index < 0) {
                        continue;
                    }

                    boolean incompleteKey = dmlResult.getRowSet().stream().anyMatch(row -> {
                        ResultSetValue value = row.getData().get(index);
                        // Scalar previews can be clipped without reporting moreSize.
                        boolean atDisplayLimit = dmlResult.getDisplayChars() > 0 && value.getValue() != null && value.getValue().length() >= dmlResult.getDisplayChars();
                        return value.isMask() || value.isError() || !value.isComplete() || value.getMoreSize() > 0 || atDisplayLimit;
                    });
                    readOnly |= incompleteKey;
                }
            }
            resultVO.setReadOnly(readOnly);
            resultVO.setMaxPageSize(maxPageSize > 0 ? maxPageSize : null);
            resultVO.setResultId(dmlResult.getResultId());
            return resultVO;
        } finally {
            this.queryService.closeSession(uid, sessionId);
        }
    }

    /** for service API '/editor/data/fetchCount' */
    @Override
    public long fetchCount(String puid, String uid, DsLevels levels, SelectCountFO selectFO, String clientIp) {
        DmDsDO dsDO = levels.dsDO();
        Map<UmiTypes, Object> levelsParam = levels.levelsParam();
        String catalog = StringUtils.toString(levelsParam.get(UmiTypes.Catalog));
        String schema = StringUtils.toString(levelsParam.get(UmiTypes.Schema));
        String table = selectFO.getTargetName();
        UmiTypes targetType = UmiTypes.valueOfCode(selectFO.getTargetType());

        // create session/request
        String sessionId = null;
        try {
            DataSourceConfig dsConfig = this.dmDsConfigService.fetchDsConfigFromExists(dsDO.getId());
            SessionContextDTO sessionCtx = DmDsUtils.createSessionCtx(dsConfig, levelsParam);
            sessionId = this.queryService.createSession(uid, levels, sessionCtx);

            // build select count query
            String countSql = selectCount(dsDO, catalog, schema, table, targetType, selectFO.getCondition());

            // fetch count
            EditorResultSet result = doFetchCount(dsDO.getId(), sessionId, uid, dsConfig, countSql, table);

            // result
            if (result.isSuccess()) {
                return Long.parseLong(result.getRowSet().get(0).getData().get(0).getValue());
            } else {
                throw new ErrorMessageException(result.getMessage());
            }
        } finally {
            this.queryService.closeSession(uid, sessionId);
        }
    }

    /** for service API '/editor/data/generateDml' */
    @Override
    public List<DataEditorChangeDTO> generateDml(String puid, String uid, DsLevels levels, GenerateDataFO changeFO) {
        DmDsDO dsDO = levels.dsDO();
        Map<UmiTypes, Object> levelsParam = levels.levelsParam();
        String catalog = StringUtils.toString(levelsParam.get(UmiTypes.Catalog));
        String schema = StringUtils.toString(levelsParam.get(UmiTypes.Schema));
        String table = changeFO.getTargetName();
        UmiTypes targetType = UmiTypes.valueOfCode(changeFO.getTargetType());

        //
        List<DataEditorUpdateDTO> dtoList;
        if (changeFO.getChangeRows() == null) {
            dtoList = Collections.emptyList();
        } else {
            dtoList = changeFO.getChangeRows().stream().map(EditorConvertUtils::convertRenewDataFO2DTO).collect(Collectors.toList());
        }

        RdbTable tableMeta;
        if (requireDataEditorSpi(dsDO.getDataSourceType()).requiresServerMetadata()) {
            tableMeta = (RdbTable) this.dsSchemaService.detailLeaf(dsDO, levelsParam, targetType, table, true);
            if (tableMeta == null) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_DATA_EDITOR_TABLE_NOT_EXIST_ERROR.name(), table));
            }
        } else {
            tableMeta = EditorConvertUtils.convertColumnVO2DTO(dsDO.getDataSourceType(), catalog, schema, table, targetType, changeFO.getColumnList());
        }

        return buildDML(dsDO, tableMeta, dtoList, true);
    }

    /** for service API '/editor/data/saveData' */
    @Override
    public DataEditorExecuteResultDTO saveData(String puid, String uid, DsLevels levels, ExecuteSqlFO execFO, String clientIp) {
        DmDsDO dsDO = levels.dsDO();
        Map<UmiTypes, Object> levelsParam = levels.levelsParam();
        String catalog = StringUtils.toString(levelsParam.get(UmiTypes.Catalog));
        String schema = StringUtils.toString(levelsParam.get(UmiTypes.Schema));
        String table = execFO.getTargetName();
        UmiTypes targetType = UmiTypes.valueOfCode(execFO.getTargetType());

        // rebuild sql
        ChangeRowFO data = execFO.getChangeRow();
        DataEditorUpdateDTO updateData = EditorConvertUtils.convertRenewDataFO2DTO(data);

        RdbTable tableMeta;
        if (requireDataEditorSpi(dsDO.getDataSourceType()).requiresServerMetadata()) {
            tableMeta = (RdbTable) this.dsSchemaService.detailLeaf(dsDO, levelsParam, targetType, table, true);
            if (tableMeta == null) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_DATA_EDITOR_TABLE_NOT_EXIST_ERROR.name(), table));
            }
        } else {
            tableMeta = EditorConvertUtils.convertColumnVO2DTO(dsDO.getDataSourceType(), catalog, schema, table, targetType, execFO.getColumnList());
        }

        List<DataEditorChangeDTO> buildResult = buildDML(dsDO, tableMeta, Collections.singletonList(updateData), false);
        if (CollectionUtils.isEmpty(buildResult)) {
            DataEditorExecuteResultDTO dto = new DataEditorExecuteResultDTO();
            dto.setSuccess(false);
            dto.setMessage(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_DATA_EDITOR_EMPTY_DML_ERROR.name()));
            return dto;
        }

        // executeSQL
        DataEditorChangeDTO changeDTO = buildResult.get(0);

        // create session/request
        String sessionId = null;
        try {
            DataSourceConfig dsConfig = this.dmDsConfigService.fetchDsConfigFromExists(dsDO.getId());
            SessionContextDTO sessionCtx = DmDsUtils.createSessionCtx(dsConfig, levelsParam);
            sessionId = this.queryService.createSession(uid, levels, sessionCtx);

            Reload reload = doExecuteDml(puid, uid, clientIp, sessionId, levels, dsConfig, sessionCtx, changeDTO, tableMeta, updateData);
            if (!reload.isEnable() && !reload.getResult().isSuccess()) {
                DataEditorExecuteResultDTO dto = new DataEditorExecuteResultDTO();
                dto.setSuccess(false);
                dto.setMessage(reload.getResult().getMessage());
                return dto;
            }

            // process reload
            EditorResultSet result = reload.getResult();
            Map<String, Object> refreshData = new HashMap<>();
            boolean refresh = checkAndFillRefresh(updateData.getUpdateData(), tableMeta, refreshData, updateData.getDmlType());
            DataEditorSpi dataEditorSpi = requireDataEditorSpi(dsDO.getDataSourceType());
            if (reload.isEnable() && (!refresh || dataEditorSpi.requiresServerMetadata())) {
                result = doFetchData(puid, uid, clientIp, sessionId, levels, dsConfig, sessionCtx, reload.getReloadSql(), table, false);
            }

            DataEditorResultDTO resultDTO = EditorConvertUtils.convertToDataEditorResultDTO(result);
            DataEditorExecuteResultDTO dto = new DataEditorExecuteResultDTO();
            dto.setSuccess(true);
            dto.setMessage(result.getMessage());
            dto.setSequence(changeDTO.getSequence());
            dto.setResultSet(resultDTO.getResultSet());
            dto.setResultSetMore(resultDTO.getResultSetMore());
            //resultSet is null ,frontend refresh
            if (StringUtils.isNotBlank(result.getMessage()) || CollectionUtils.isEmpty(resultDTO.getResultSet())) {
                dto.setResultSet(Collections.singletonList(refreshData));
                dto.setRefresh(true);
            }
            return dto;
        } finally {
            this.queryService.closeSession(uid, sessionId);
        }
    }

    //
    // Utils Method
    //

    private void prepareDataEditorAudit(Long dsId, String uid, QueryRequest request) {
        if (StringUtils.isBlank(request.getQueryId())) {
            request.setQueryId(UUID.randomUUID().toString());
        }

        this.auditService.prepareAudit(dsId, uid, request);
    }

    private EditorResultSet doFetchCount(Long dsId, String sessionId, String uid, DataSourceConfig dsConfig, String countSql, String table) {

        // create session/request
        QueryRequest request = DmDsUtils.createRequestCtx(dsConfig);
        request.setQueryBody(countSql);
        request.setQueryArgs(Collections.emptyList());
        request.setQueryTypes(Set.of(SplitQueryType.SELECT));
        request.setRequester(Requester.CONSOLE);

        // execute sql
        try {
            prepareDataEditorAudit(dsId, uid, request);
            ResultList result = this.queryService.syncExecuteQuery(uid, sessionId, request);
            return extractEditorResultSet(result, null);
        } catch (Exception e) {
            EditorResultSet resultDTO = new EditorResultSet();
            resultDTO.setSuccess(false);
            resultDTO.setMessage(e.getMessage());
            return resultDTO;
        }
    }

    private EditorResultSet doFetchData(String puid, String uid, String clientIp, String sessionId, DsLevels levels, DataSourceConfig dsConfig, SessionContextDTO sessionCtx,
                                        String fetchSql, String table, boolean cacheResult) {
        Map<UmiTypes, Object> levelsParam = levels.levelsParam();

        // create session/request
        QueryRequest request = DmDsUtils.createRequestCtx(dsConfig);
        request.setQueryBody(fetchSql);
        request.setQueryArgs(Collections.emptyList());
        request.setQueryTypes(Set.of(SplitQueryType.SELECT));
        request.setRequester(Requester.CONSOLE);
        request.getResultConf().setReceiveMode(ReceiveMode.PAGE_FULL);

        if (cacheResult) {
            request.getResultConf().setCacheResult(true);
        }

        request.setUsingValueProcess(!this.authCheckService
            .checkResPathWithoutError(puid, uid, levels.dsDO().getId(), AuthKind.DataSource, levels.asResPath(), SecDataAuthLabel.DM_DAUTH_SENSITIVE));

        // execute sql
        try {
            prepareDataEditorAudit(levels.dsDO().getId(), uid, request);
            ResultList result = this.queryService.syncExecuteQuery(uid, sessionId, request);
            EditorResultSet editorResult = extractEditorResultSet(result, request.getResultConf().getDisplayChars());
            if (cacheResult && editorResult.isSuccess()) {
                registerCacheFileIfPresent(puid, uid, result);
            }
            return editorResult;
        } catch (Exception e) {
            EditorResultSet resultDTO = new EditorResultSet();
            resultDTO.setSuccess(false);
            resultDTO.setMessage(e.getMessage());
            return resultDTO;
        }
    }

    private void registerCacheFileIfPresent(String puid, String uid, ResultList result) {
        if (result == null || result.getResultList() == null) {
            return;
        }

        for (Result r : result.getResultList()) {
            if (r.getResultType() == ResultType.ResultSetMeta) {
                ResultSetMeta rm = (ResultSetMeta) r;
                if (StringUtils.isNotBlank(rm.getCacheFileUri()) && StringUtils.isNotBlank(rm.getResultId())) {
                    DmExecFileDO fileDO = new DmExecFileDO();
                    fileDO.setFileUri(rm.getCacheFileUri());
                    fileDO.setFileFormat(rm.getCacheFileFormat() != null ? rm.getCacheFileFormat().name() : null);
                    fileDO.setInnerFormat(true);
                    fileDO.setOwnerUid(puid);
                    fileDO.setUserId(uid);
                    fileDO.setStatus(FileStatus.Ready);
                    fileDO.setQueryId(rm.getQueryId());
                    fileDO.setUniqueId(rm.getResultId());
                    fileDO.setHeartbeat(new Date());
                    this.executionDal.fileMapper().insert(fileDO);
                }

                break;
            }
        }
    }

    private EditorResultSet extractEditorResultSet(ResultList result, Integer displayChars) {
        ResultSetMeta meta = null;
        List<ResultSet> resultSets = new ArrayList<>();
        if (result != null && result.getResultList() != null) {
            for (Result r : result.getResultList()) {
                if (r.getResultType() == ResultType.ResultSetMeta) {
                    meta = (ResultSetMeta) r;
                } else if (r.getResultType() == ResultType.ResultSet) {
                    resultSets.add((ResultSet) r);
                } else if (r.getResultType() == ResultType.Message) {
                    ResultMessage resultMessage = (ResultMessage) r;
                    if (resultMessage.getLevel() == MessageLevel.Error) {
                        EditorResultSet resultDTO = new EditorResultSet();
                        resultDTO.setSuccess(false);
                        resultDTO.setMessage(resultMessage.getMessage());
                        return resultDTO;
                    }
                }
            }
        }

        if (meta != null || !resultSets.isEmpty()) {
            EditorResultSet editorResult = EditorConvertUtils.convertToEditorResultSet(meta, resultSets);
            if (displayChars != null) {
                editorResult.setDisplayChars(displayChars);
            }
            return editorResult;
        }

        EditorResultSet resultDTO = new EditorResultSet();
        resultDTO.setSuccess(false);
        resultDTO.setMessage(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_DATA_EDITOR_QUERY_MISSING_RESULT_ERROR.name()));
        return resultDTO;
    }

    private Reload doExecuteDml(String puid, String uid, String clientIp, String sessionId, DsLevels levels,//
                                DataSourceConfig dsConfig, SessionContextDTO sessionCtx, DataEditorChangeDTO dmlChange, RdbTable tableMeta, DataEditorUpdateDTO updateData) {
        Map<UmiTypes, Object> levelsParam = levels.levelsParam();
        DmDsDO dsDO = levels.dsDO();

        // create session/request
        QueryRequest request = DmDsUtils.createRequestCtx(dsConfig);
        request.setQueryBody(dmlChange.getSql());
        request.setQueryArgs(Collections.emptyList());
        request.setQueryTypes(Set.of(DmConvertUtils.convertToSecQueryType(dmlChange.getSqlType())));
        request.setRequester(Requester.CONSOLE);

        // ReloadSpi  request
        DataEditorReloadSpi extSpi = PluginManager.findDataEditorExtSpi(dsDO.getDataSourceType());
        if (extSpi != null) {
            extSpi.beforeExecute(tableMeta, updateData.getDmlType(), request);
        }

        // execute sql
        try {
            prepareDataEditorAudit(dsDO.getId(), uid, request);
            ResultCount rc;
            ResultOut ro;
            ResultList list = this.queryService.syncExecuteQuery(uid, sessionId, request);
            List<Result> collect = list.getResultList().stream().filter(r -> r.getResultType() == ResultType.ResultCount).collect(Collectors.toList());
            List<Result> resultOutList = list.getResultList().stream().filter(r -> r.getResultType() == ResultType.ResultOut).collect(Collectors.toList());

            if (collect.isEmpty()) {
                // pg  result is result set
                collect = list.getResultList().stream().filter(r -> r.getResultType() == ResultType.ResultSet).collect(Collectors.toList());
                if (collect.isEmpty()) {
                    List<Result> messageResults = list.getResultList().stream().filter(r -> r.getResultType() == ResultType.Message).collect(Collectors.toList());
                    ResultMessage resultMessage = (ResultMessage) messageResults.get(0);
                    throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_QUERY_EXEC_ERROR.name(), resultMessage.getMessage()));
                }
                rc = new ResultCount();
                rc.setUpdateCount(((ResultSet) collect.get(0)).getRowSet().size());
                rc.setSuccess(true);
            } else {
                rc = (ResultCount) collect.get(0);
            }

            if (resultOutList.isEmpty()) {
                ro = new ResultOut();
            } else {
                ro = (ResultOut) resultOutList.get(0);
            }

            EditorResultSet result = EditorConvertUtils.convertToEditorResultSet(rc, ro);
            if (!result.isSuccess()) {
                return Reload.failed(result.getMessage());
            }

            requireDataEditorSpi(levels.dsDO().getDataSourceType()).validateUpdateCount(result.getUpdateCount());
            if (DataEditorSqlType.DELETE.equals(updateData.getDmlType())) {
                return Reload.success(result);
            }

            if (extSpi != null) {
                SqlData sqlData = EditorConvertUtils.convertDTO2SqlData(updateData);
                return extSpi.afterExecute(tableMeta, request, result, sqlData);
            } else {
                return Reload.success(result);
            }
        } catch (ThirdPartyApiException e) {
            return Reload.failed(PluginManager.findDsI18nUtil(dsDO.getDataSourceType()).getMessage(e.getMessageKey(), e.getMessageArgs()));
        } catch (Exception e) {
            return Reload.failed(e.getMessage());
        }
    }

    private static void fillUiType(DataEditorResultDTO resultDto, DataSourceType dsType) {
        resultDto.getColumnList().forEach(item -> {
            FieldType fieldType = TypeMapUtils.findColumnTypes(dsType, item.getColumnType());
            if (fieldType == null) {
                item.setUiType(DataEditorUiStyle.INPUT);
                return;
            }

            if (fieldType.hasDate() && fieldType.hasTime()) {
                item.setUiType(DataEditorUiStyle.DATE_TIME_PICKER);
            } else if (fieldType.hasDate()) {
                item.setUiType(DataEditorUiStyle.DATEPICKER);
            } else if (fieldType.hasTime()) {
                item.setUiType(DataEditorUiStyle.TIMEPICKER);
            } else {
                switch (fieldType.getCodeKey()) {
                    case "ENUM":
                        item.setUiType(DataEditorUiStyle.SELECT);
                        break;
                    case "SET":
                        item.setUiType(DataEditorUiStyle.MULTI_SELECT);
                        break;
                    case "BOOLEAN":
                        item.setUiType(DataEditorUiStyle.CHECKBOX);
                        break;
                    default:
                        item.setUiType(DataEditorUiStyle.INPUT);
                        break;
                }
            }
        });
    }

    private static void calculatePage(RdbTable tableMeta, SelectDataFO selectDataFo, DataEditorResultDTO resultDto, boolean toLast) {
        resultDto.setCatalog(tableMeta.getCatalog());
        resultDto.setSchema(tableMeta.getSchema());
        resultDto.setTable(tableMeta.getName());
        resultDto.setPageSize(selectDataFo.getPageSize());
        resultDto.setOffset(selectDataFo.getOffset());
        resultDto.setIsFirst(selectDataFo.getOffset() == 0);
        if (toLast) {
            resultDto.setHasNext(false);
        } else {
            resultDto.setHasNext(resultDto.getResultSet().size() == selectDataFo.getPageSize());
        }
    }

    private static DataEditorSpi requireDataEditorSpi(DataSourceType dsType) {
        DataEditorSpi spi = PluginManager.findDataEditorSpi(dsType);
        if (spi == null) {
            throw new ErrorMessageException("Data editor is not supported for datasource type: " + (dsType == null ? "null" : dsType.getTypeName()));
        }
        return spi;
    }

    private static String selectCount(DmDsDO dsDO, String catalog, String schema, String table, UmiTypes targetType, String condition) {
        DataEditorSpi spi = requireDataEditorSpi(dsDO.getDataSourceType());

        RdbTable tableMeta = new RdbTable();
        tableMeta.setCatalog(catalog);
        tableMeta.setSchema(schema);
        tableMeta.setName(table);
        tableMeta.setUmiType(targetType);
        return spi.buildSelectCount(tableMeta, condition);
    }

    private static List<DataEditorChangeDTO> buildDML(DmDsDO dsDO, RdbTable tableMeta, List<DataEditorUpdateDTO> dataSet, boolean sem) {
        DataEditorSpi spi = requireDataEditorSpi(dsDO.getDataSourceType());
        Map<DataEditorSqlType, List<DataEditorUpdateDTO>> groupMap = dataSet.stream().collect(Collectors.groupingBy(DataEditorUpdateDTO::getDmlType));
        List<DataEditorChangeDTO> sqlScript = new ArrayList<>();
        try {
            if (groupMap.containsKey(DataEditorSqlType.DELETE)) {
                for (DataEditorUpdateDTO data : groupMap.get(DataEditorSqlType.DELETE)) {
                    DataEditorChangeDTO dto = new DataEditorChangeDTO();
                    String deleteSql = spi.buildDelete(tableMeta, data.getWhereData());
                    dto.setSql(deleteSql + (sem ? ";" : ""));
                    dto.setSqlType(DataEditorSqlType.DELETE);
                    dto.setSequence(data.getSequence());
                    sqlScript.add(dto);
                }
            }
            if (groupMap.containsKey(DataEditorSqlType.UPDATE)) {
                for (DataEditorUpdateDTO data : groupMap.get(DataEditorSqlType.UPDATE)) {
                    DataEditorChangeDTO dto = new DataEditorChangeDTO();
                    String updateSql = spi.buildUpdate(tableMeta, data.getWhereData(), data.getUpdateData(), data.getUnsetFields());
                    dto.setSql(updateSql + (sem ? ";" : ""));
                    dto.setSqlType(DataEditorSqlType.UPDATE);
                    dto.setSequence(data.getSequence());
                    sqlScript.add(dto);
                }
            }
            if (groupMap.containsKey(DataEditorSqlType.INSERT)) {
                for (DataEditorUpdateDTO data : groupMap.get(DataEditorSqlType.INSERT)) {
                    DataEditorChangeDTO dto = new DataEditorChangeDTO();
                    String insertSql = spi.buildInsert(tableMeta, data.getUpdateData());
                    dto.setSql(insertSql + (sem ? ";" : ""));
                    dto.setSqlType(DataEditorSqlType.INSERT);
                    dto.setSequence(data.getSequence());
                    sqlScript.add(dto);
                }
            }
        } catch (ThirdPartyApiException e) {
            throw new ErrorMessageException(PluginManager.findDsI18nUtil(dsDO.getDataSourceType()).getMessage(e.getMessageKey(), e.getMessageArgs()));
        }
        return sqlScript;
    }

    private static boolean checkAndFillRefresh(Map<String, String> recordData, RdbTable tableMeta, Map<String, Object> refreshData, DataEditorSqlType dmlSql) {
        if (!DataEditorSqlType.INSERT.equals(dmlSql)) {
            return false;
        }

        if (tableMeta == null || tableMeta.getColumns() == null || tableMeta.getColumns().isEmpty()) {
            return true;
        }

        boolean refresh = false;
        for (RdbColumn colDef : tableMeta.getColumns().values()) {
            String colValue = recordData.get(colDef.getName());
            if (!recordData.containsKey(colDef.getName())) {
                refresh = true;
            }
            refreshData.put(colDef.getName(), colValue);
        }
        return refresh;
    }
}
