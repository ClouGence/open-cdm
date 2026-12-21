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

import java.io.File;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.console.sqlaudit.SqlExecNotifyDTO;
import com.clougence.clouddm.api.console.sqlaudit.SqlStatus;
import com.clougence.clouddm.api.console.sqlaudit.Type;
import com.clougence.clouddm.api.sidecar.session.execute.QueryExportRService;
import com.clougence.clouddm.api.sidecar.session.execute.QueryExportTaskDTO;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.comm.constants.worker.WorkerConnStatus;
import com.clougence.clouddm.comm.model.RSocketSendDTO;
import com.clougence.clouddm.console.web.component.dsconfig.DmDsConfigService;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsLevels;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.model.fo.editor.query.ExportResultFO;
import com.clougence.clouddm.console.web.service.editor.model.FileSaveAsDTO;
import com.clougence.clouddm.console.web.service.editor.model.QueryExportPrepareDTO;
import com.clougence.clouddm.console.web.service.editor.query.ConsoleQueryService;
import com.clougence.clouddm.console.web.service.security.AuditService;
import com.clougence.clouddm.console.web.util.CallUtils;
import com.clougence.clouddm.console.web.util.DmConvertUtils;
import com.clougence.clouddm.platform.dal.access.ExecutionDal;
import com.clougence.clouddm.platform.dal.access.ObjectQueryDao;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.model.execution.DmExecFileDO;
import com.clougence.clouddm.platform.dal.model.execution.FileStatus;
import com.clougence.clouddm.platform.dal.model.system.DmSysWorkerDO;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.execute.resultset.file.FileFormatConvert;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.JsonUtils;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class QueryStreamExportService {

    @Resource
    private ExecutionDal           executionDal;
    @Resource
    private SystemDal              systemDal;
    @Resource
    private ObjectQueryDao         objectQueryDao;
    @Resource
    private DmDsConfigService      dmDsConfigService;
    @Resource
    private ConsoleQueryService    consoleQueryService;
    @Resource
    private QueryExportRService    queryExportRService;
    @Resource
    private AuditService           auditService;

    public FileSaveAsDTO exportAllQuery(String puid, String uid, ExportResultFO fo) {
        if (StringUtils.isBlank(fo.getQuerySql()) || CollectionUtils.isEmpty(fo.getLevels())) {
            return null;
        }

        DsLevels levels = this.dmDsConfigService.parseLevels(fo.getLevels());
        if (levels.dsDO().getDataSourceType() != DataSourceType.MySQL) {
            return null;
        }

        FileFormatConvert convert = PluginManager.findSpi(FileFormatConvert.class, fo.getDstFormatName());
        if (convert == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.FILE_FS_EXPORT_DST_FORMAT_UNSUPPORT_ERROR.name(), fo.getDstFormatName()));
        }
        if (!convert.supportsStreaming()) {
            return null;
        }

        long dsId = levels.dsDO().getId();
        this.objectQueryDao.ownDataSource(puid, dsId);
        DmExecFileDO srcFileDO = this.executionDal.fileMapper().queryFileByUniqueId(fo.getResultId());
        if (srcFileDO == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_QUERY_RESULT_FILE_NOT_EXIST_ERROR.name()));
        }
        URI srcUri = DmConvertUtils.createFileUri(srcFileDO.getFileUri());
        String fsName = srcUri.getScheme().toLowerCase();
        if (!StringUtils.equalsIgnoreCase(fsName, "wsn")) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.FILE_FS_UNSUPPORT_ERROR.name(), fsName));
        }

        String wsn = srcUri.getHost();
        DmSysWorkerDO worker = this.systemDal.workerMapper().queryConnectedByWsn(wsn);
        if (worker == null || worker.getConnStatus() != WorkerConnStatus.CONNECTED) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.WORKER_STATUS_OFFLINE_ERROR.name(), wsn));
        }

        QueryExportPrepareDTO prepared = this.consoleQueryService.prepareStreamExportQuery(puid, uid, levels, fo.getSessionId(), fo.getQuerySql());
        if (prepared == null) {
            return null;
        }

        String resultKey = fo.getResultId().length() > 2 ? fo.getResultId().substring(2) : fo.getResultId();
        String exportId = ("e_" + resultKey + "_" + StringUtils.leftPad(Long.toString(System.currentTimeMillis(), 16), 11, '0')).toLowerCase();
        String exportFile = "export" + File.separator + exportId + "." + convert.extension();
        String exportFileUri = "wsn://" + wsn + "/" + URLEncoder.encode(exportFile, StandardCharsets.UTF_8);

        QueryExportTaskDTO task = buildTask(puid, uid, fo, prepared, exportId, exportFile);
        this.auditService.prepareAudit(dsId, uid, prepared.getQueryRequest());
        insertExportFile(puid, uid, fo.getDstFormatName(), prepared, exportId, exportFileUri);

        try {
            RSocketSendDTO sendDTO = CallUtils.buildSendDTO(wsn);
            String returnedUri = this.queryExportRService.exportQuery(sendDTO, task);
            if (StringUtils.isBlank(returnedUri)) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_QUERY_EXPORT_TASK_REJECTED.name()));
            }
        } catch (Exception e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            this.executionDal.fileMapper().updateStatusByUniqueId(exportId, FileStatus.Failed, message);
            completeFailedAudit(prepared, wsn, message);
            if (e instanceof ErrorMessageException) {
                throw (ErrorMessageException) e;
            }
            throw new ErrorMessageException(message);
        }

        FileSaveAsDTO saveAs = new FileSaveAsDTO();
        saveAs.setTrackId(exportId);
        saveAs.setNewFile(exportFileUri);
        saveAs.setNewFormat(fo.getDstFormatName());
        return saveAs;
    }

    private QueryExportTaskDTO buildTask(String puid, String uid, ExportResultFO fo, QueryExportPrepareDTO prepared, String exportId, String exportFile) {
        QueryExportTaskDTO task = new QueryExportTaskDTO();
        task.setPuid(puid);
        task.setUserId(uid);
        task.setSrcFileId(fo.getResultId());
        task.setExportId(exportId);
        task.setDstFile(exportFile);
        task.setFormatName(fo.getDstFormatName());
        Map<String, Object> option = fo.getOption() == null ? null : new HashMap<>(fo.getOption());
        if (option != null) {
            option.put("offset", 0);
            option.put("limit", -1);
        }
        task.setOption(option == null ? null : JsonUtils.toJson(option));
        task.setDsId(prepared.getDsId());
        task.setDsConfig(prepared.getDsConfig());
        task.setContextDTO(prepared.getContextDTO());
        task.setQueryRequest(prepared.getQueryRequest());
        return task;
    }

    private void insertExportFile(String puid, String uid, String formatName, QueryExportPrepareDTO prepared, String exportId, String exportFileUri) {
        DmExecFileDO exportFileDO = new DmExecFileDO();
        exportFileDO.setFileUri(exportFileUri);
        exportFileDO.setFileFormat(formatName);
        exportFileDO.setInnerFormat(false);
        exportFileDO.setOwnerUid(puid);
        exportFileDO.setUserId(uid);
        exportFileDO.setStatus(FileStatus.Pending);
        exportFileDO.setQueryId(prepared.getQueryRequest().getQueryId());
        exportFileDO.setUniqueId(exportId);
        exportFileDO.setHeartbeat(new Date());
        this.executionDal.fileMapper().insert(exportFileDO);
    }

    private void completeFailedAudit(QueryExportPrepareDTO prepared, String wsn, String message) {
        SqlExecNotifyDTO audit = new SqlExecNotifyDTO();
        audit.setSessionId(prepared.getContextDTO().getSessionId());
        audit.setQueryId(prepared.getQueryRequest().getQueryId());
        audit.setType(Type.SQL_END);
        audit.setStatus(SqlStatus.FAILURE);
        audit.setMessage(message);
        audit.setTime(new Date());
        try {
            this.auditService.recordAudit(audit, wsn);
        } catch (Exception e) {
            log.error("Complete failed export audit failed, queryId=" + audit.getQueryId(), e);
        }
    }
}
