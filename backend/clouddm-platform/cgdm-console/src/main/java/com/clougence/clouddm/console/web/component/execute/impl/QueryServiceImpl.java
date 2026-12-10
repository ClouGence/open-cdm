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
package com.clougence.clouddm.console.web.component.execute.impl;

import java.util.*;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.exception.DmErrorCode;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.console.sqlaudit.SqlExecNotifyDTO;
import com.clougence.clouddm.api.console.sqlaudit.SqlStatus;
import com.clougence.clouddm.api.console.sqlaudit.Type;
import com.clougence.clouddm.api.sidecar.session.execute.AsyncWaitResult;
import com.clougence.clouddm.api.sidecar.session.execute.ExecuteRService;
import com.clougence.clouddm.api.sidecar.session.execute.ResultList;
import com.clougence.clouddm.api.sidecar.session.execute.StatusDTO;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.comm.model.RSocketSendDTO;
import com.clougence.clouddm.comm.model.RSocketSendType;
import com.clougence.clouddm.console.web.component.dsconfig.DmDsConfigService;
import com.clougence.clouddm.console.web.component.dsconfig.DmDsService;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsLevels;
import com.clougence.clouddm.console.web.component.execute.QueryService;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.service.security.AuditService;
import com.clougence.clouddm.console.web.util.DmDsUtils;
import com.clougence.clouddm.console.web.util.MessageUtils;
import com.clougence.clouddm.platform.dal.access.ExecutionDal;
import com.clougence.clouddm.platform.dal.access.ObjectQueryDao;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.access.entry.DsEntry;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecSessionDO;
import com.clougence.clouddm.platform.dal.model.execution.DsSessionType;
import com.clougence.clouddm.platform.dal.model.system.DmSysWorkerDO;
import com.clougence.clouddm.sdk.execute.dsconf.DsConfigField;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.SessionContextDTO;
import com.clougence.clouddm.sdk.execute.session.rdb.RdbIsolation;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.JsonUtils;
import com.clougence.utils.StringUtils;
import com.clougence.utils.ThreadUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

/**
 * @author mode 2020-01-20 21:11
 * @since 1.1.3
 */
@Slf4j
@Service
public class QueryServiceImpl implements QueryService {

    @Resource
    private SystemDal         systemDal;
    @Resource
    private ExecutionDal      execDal;
    @Resource
    private ObjectQueryDao    objectQueryDao;
    @Resource
    private DmDsConfigService dsConfigService;
    @Resource
    private ExecuteRService   sessionRService;
    @Resource
    private DmDsService       dsService;
    @Resource
    private AuditService      auditService;

    private RSocketSendDTO buildRSocketSendDTO(long bindClusterId) {
        List<DmSysWorkerDO> workers = this.systemDal.workerMapper().queryConnectedByClusterId(bindClusterId);
        if (workers.isEmpty()) {
            throw new ErrorMessageException(DmErrorCode.CLUSTER_HAVE_NO_WORKS_ERROR.code(), MessageUtils.getClusterHaveNoWorksErrorMessage(bindClusterId));
        }

        DmSysWorkerDO worker = workers.get(new Random(System.currentTimeMillis()).nextInt(workers.size()));

        RSocketSendDTO sendDTO = new RSocketSendDTO();
        sendDTO.setClusterId(worker.getClusterId());
        sendDTO.setWorkerSeqNumber(worker.getWorkerSeqNumber());
        sendDTO.setWorkerIP(worker.getWorkerIp());
        sendDTO.setRSocketSendType(RSocketSendType.SPECIFIED);

        return sendDTO;
    }

    private RSocketSendDTO buildRSocketSendDTO(DmSysWorkerDO worker) {
        RSocketSendDTO sendDTO = new RSocketSendDTO();
        sendDTO.setClusterId(worker.getClusterId());
        sendDTO.setWorkerSeqNumber(worker.getWorkerSeqNumber());
        sendDTO.setWorkerIP(worker.getWorkerIp());
        sendDTO.setUid(worker.getUid());
        sendDTO.setRSocketSendType(RSocketSendType.SPECIFIED);
        return sendDTO;
    }

    private RSocketSendDTO buildRSocketSendDTO(DmExecSessionDO sessionDO) {
        if (DmExecSessionDO.INTERRUPTED_BATCH_ID.equals(sessionDO.getActiveBatchId())) {
            throw new ErrorMessageException(DmErrorCode.QUERY_SESSION_INTERRUPTED.code(), DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_QUERY_RECONNECT_REQUIRED.name()));
        }

        DmSysWorkerDO worker = this.systemDal.workerMapper().queryConnectedByWsn(sessionDO.getWsn());
        if (worker != null) {
            return this.buildRSocketSendDTO(worker);
        } else {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_QUERY_WORKER_STATUS_OFFLINE_ERROR.name(), sessionDO.getWsn()));
        }
    }

    @Override
    public void testSessionWorker(String curUid, String sessionId) {
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null) {
            return;
        }

        DmSysWorkerDO worker = this.systemDal.workerMapper().queryConnectedByWsn(sessionDO.getWsn());
        if (worker == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_QUERY_WORKER_STATUS_OFFLINE_ERROR.name(), sessionDO.getWsn()));
        }
    }

    @Override
    public DmExecSessionDO findActiveSession(String curUid, String sessionId) {
        DmExecSessionDO sessionDO = getSessionInfo(curUid, sessionId);
        if (sessionDO == null) {
            return null;
        }

        RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);
        if (!this.sessionRService.hasSession(sendDTO, sessionId)) {
            return null;
        }
        return sessionDO;
    }

    @Override
    public DmExecSessionDO getSessionInfo(String curUid, String sessionId) {
        return this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
    }

    @Override
    public String createSession(String curUid, DsLevels levels, SessionContextDTO context) {
        DmDsDO dsDO = levels.dsDO();
        String sessionId = context.getSessionId();
        if (StringUtils.isBlank(sessionId)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_QUERY_NEED_SESSION_ID_ERROR.name()));
        }

        // close and remove old data.
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO != null) {
            RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);
            this.sessionRService.closeSession(sendDTO, sessionId);
            this.execDal.sessionMapper().deleteBySessionId(sessionId);
        }

        // gen new session.
        DsEntry dsEntry = this.objectQueryDao.queryByDsId(dsDO.getId());
        RSocketSendDTO sendDTO = this.buildRSocketSendDTO(dsEntry.getClusterId());
        sessionDO = new DmExecSessionDO();
        sessionDO.setUid(curUid);
        sessionDO.setSessionId(sessionId);
        sessionDO.setSessionType(DsSessionType.QUERY);
        sessionDO.setWsn(sendDTO.getWorkerSeqNumber());
        sessionDO.setClusterId(String.valueOf(dsEntry.getClusterId()));
        sessionDO.setDatasourceId(dsDO.getId());
        sessionDO.setDatasourceType(dsDO.getDataSourceType().getShortName());
        sessionDO.setConfig(JsonUtils.toJson(context));
        sessionDO.setGmtCreate(new Date());
        sessionDO.setGmtModified(new Date());

        int insert = this.execDal.sessionMapper().insert(sessionDO);
        if (insert != 1) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_QUERY_STORE_SESSION_DATA_ERROR.name()));
        }

        // create session
        DataSourceConfig dsConfig = this.dsConfigService.fetchDsConfigFromExists(dsDO.getId(), sessionConfigOverrides(context));
        try {
            if (!this.sessionRService.createSession(sendDTO, dsConfig, context)) {
                throw new IllegalStateException("Create datasource session failed.");
            }
            StatusDTO status = this.sessionRService.getStatus(sendDTO, sessionId);
            this.updateSessionCtx(sessionDO, status);
            this.dsService.resetStatus(dsConfig);
        } catch (Exception e) {
            dsService.handleException(dsConfig, e);
            throw e;
        }
        return sessionId;
    }

    private Map<String, String> sessionConfigOverrides(SessionContextDTO context) {
        Map<String, String> configOverrides = new HashMap<>();
        if (context == null) {
            return configOverrides;
        }

        if (StringUtils.isNotBlank(context.getRdbCatalog())) {
            configOverrides.put(DsConfigField.DEFAULT_DATABASE.getConfigName(), context.getRdbCatalog());
        }
        if (StringUtils.isNotBlank(context.getRdbSchema())) {
            configOverrides.put(DsConfigField.DEFAULT_SCHEMA.getConfigName(), context.getRdbSchema());
        }
        return configOverrides;
    }

    @Override
    public void closeSession(String curUid, String sessionId) {
        this.closeSession(curUid, sessionId, false);
    }

    @Override
    public void closeEphemeralSession(String curUid, String sessionId) {
        this.closeSession(curUid, sessionId, true);
    }

    private void closeSession(String curUid, String sessionId, boolean discardRecord) {
        if (StringUtils.isBlank(sessionId)) {
            return;
        }

        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null) {
            return;
        }

        try {
            DmSysWorkerDO worker = this.systemDal.workerMapper().queryConnectedByWsn(sessionDO.getWsn());
            if (worker != null) {
                RSocketSendDTO sendDTO = this.buildRSocketSendDTO(worker);
                this.sessionRService.closeSession(sendDTO, sessionId);
            }
        } catch (RuntimeException e) {
            if (discardRecord) {
                this.execDal.sessionMapper().deleteBySessionId(sessionId);
            }
            throw e;
        }

        this.execDal.sessionMapper().deleteBySessionId(sessionId);
    }

    /**
     * for service API '/query/commit'
     */
    @Override
    public void commitSession(String curUid, final String sessionId) {
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null) {
            return;
        }

        RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);
        this.sessionRService.commitSession(sendDTO, sessionId);
    }

    /**
     * for service API '/query/rollback'
     */
    @Override
    public void rollbackSession(String curUid, final String sessionId) {
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null) {
            return;
        }

        RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);
        this.sessionRService.rollbackSession(sendDTO, sessionId);
    }

    /**
     * for service API '/query/cancel'
     */
    @Override
    public void cancelQuery(final String curUid, final String sessionId) {
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null) {
            return;
        }

        RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);
        this.sessionRService.cancelAllQuery(sendDTO, sessionDO.getSessionId());
    }

    @Override
    public void asyncExecuteQuery(DmExecSessionDO sessionDO, String batchId, List<QueryRequest> queryRequest) {
        this.asyncExecuteQuery(sessionDO, batchId, queryRequest, () -> {
        });
    }

    @Override
    public void asyncExecuteQuery(DmExecSessionDO sessionDO, String batchId, List<QueryRequest> queryRequest, Runnable beforeSubmit) {
        String sessionId = sessionDO.getSessionId();
        RSocketSendDTO sendDTO;
        try {
            DmDsUtils.fillRequestConfig(queryRequest, sessionDO.getDatasourceId());
            sendDTO = buildRSocketSendDTO(sessionDO);
            beforeSubmit.run();
            // Claim result consumption before dispatch; an occupied session cannot execute another batch.
            if (this.execDal.sessionMapper().updateActiveBatchIfBatchNull(sessionDO.getUid(), sessionId, batchId) != 1) {
                throw new ErrorMessageException(DmErrorCode.QUERY_SESSION_INTERRUPTED.code(), DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_QUERY_RECONNECT_REQUIRED.name()));
            }
        } catch (Exception e) {
            // No Worker RPC has started, so only this boundary can safely end prepared audits as errors.
            for (QueryRequest request : queryRequest) {
                try {
                    SqlExecNotifyDTO audit = new SqlExecNotifyDTO();
                    audit.setType(Type.SQL_END);
                    audit.setStatus(SqlStatus.ERROR);
                    audit.setQueryId(request.getQueryId());
                    audit.setSessionId(sessionId);
                    audit.setMessage(e.getMessage());
                    audit.setTime(new Date());
                    this.auditService.recordAudit(audit, null);
                } catch (Exception auditError) {
                    log.error("Complete undispatched query audit failed: sessionId={}, queryId={}", sessionId, request.getQueryId(), auditError);
                }
            }

            throw e;
        }

        // An uncertain dispatch keeps its claim; another Console must never replay it.
        AsyncWaitResult result = this.sessionRService.asyncExecuteQuery(sendDTO, sessionId, batchId, queryRequest);
        if (!result.isSuccess()) {
            throw new ErrorMessageException(result.getMessage());
        }
    }

    @Override
    public ResultList syncExecuteQuery(String curUid, String sessionId, QueryRequest queryRequest) {
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_QUERY_SESSION_NOT_EXIST_ERROR.name()));
        }
        RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);

        // record Statistics
        //this.recordStatistics(sessionDO);

        // exec query
        String batchId = UUID.randomUUID().toString();
        try {
            List<QueryRequest> queryList = Collections.singletonList(queryRequest);

            DmDsUtils.fillRequestConfig(queryList, sessionDO.getDatasourceId());
            if (this.execDal.sessionMapper().updateActiveBatchIfBatchNull(curUid, sessionId, batchId) != 1) {
                throw new ErrorMessageException(DmErrorCode.QUERY_SESSION_INTERRUPTED.code(), DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_QUERY_RECONNECT_REQUIRED.name()));
            }

            AsyncWaitResult result = this.sessionRService.asyncExecuteQuery(sendDTO, sessionId, batchId, queryList);
            if (!result.isSuccess()) {
                throw new ErrorMessageException(result.getMessage());
            }
        } catch (Exception e) {
            throw new ErrorMessageException(ExceptionUtils.getRootCauseMessage(e));
        }

        // wait finish.
        while (this.sessionRService.isExecuting(sendDTO, sessionId)) {
            ThreadUtils.sleep(500);
        }

        ResultList result = this.fetchQueryResult(curUid, sessionId, batchId);
        this.execDal.sessionMapper().clearActiveBatchByBatch(curUid, sessionId, batchId);
        return result;
    }

    @Override
    public boolean isExecuting(String curUid, String sessionId) {
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null) {
            return false;
        }

        RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);
        return this.sessionRService.isExecuting(sendDTO, sessionId);
    }

    @Override
    public boolean hasQueryResult(String curUid, String sessionId) {
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null) {
            return false;
        }

        RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);
        return this.sessionRService.hasMoreQueryResult(sendDTO, sessionId);
    }

    @Override
    public ResultList fetchQueryResult(String curUid, String sessionId, String batchId) {
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null || !Objects.equals(batchId, sessionDO.getActiveBatchId())) {
            throw new ErrorMessageException(DmErrorCode.QUERY_SESSION_INTERRUPTED.code(), DmI18nUtils.getMessage(I18nDmMsgKeys.CONSOLE_QUERY_RECONNECT_REQUIRED.name()));
        }

        RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);
        ResultList result = this.sessionRService.lastResultList(sendDTO, sessionId);
        this.updateSessionCtx(sessionDO, result.getStatus());
        if (result.getResultList().isEmpty() && !result.getStatus().isExecuting() && result.getStatus().getWaitQuerySize() == 0) {
            // Release only this batch after execution and result delivery have both finished.
            this.execDal.sessionMapper().clearActiveBatchByBatch(curUid, sessionId, batchId);
        }
        return result;
    }

    @Override
    public void changeCatalog(String curUid, String sessionId, String catalog) {
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null) {
            return;
        }

        RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);
        this.sessionRService.setCurrentCatalog(sendDTO, sessionId, catalog);
        this.updateSessionCtx(sessionDO, sendDTO);
    }

    @Override
    public void changeSchema(String curUid, String sessionId, String schema) {
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null) {
            return;
        }

        RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);
        this.sessionRService.setCurrentSchema(sendDTO, sessionId, schema);
        this.updateSessionCtx(sessionDO, sendDTO);
    }

    @Override
    public void setAutoCommit(String curUid, String sessionId, boolean autoCommit) {
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null) {
            return;
        }

        RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);
        this.sessionRService.setAutoCommit(sendDTO, sessionId, autoCommit);
        this.updateSessionCtx(sessionDO, sendDTO);
    }

    @Override
    public void setIsolation(String curUid, String sessionId, RdbIsolation isolation) {
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null) {
            return;
        }

        RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);
        this.sessionRService.setIsolation(sendDTO, sessionId, isolation);
        this.updateSessionCtx(sessionDO, sendDTO);
    }

    @Override
    public void setReadOnly(String curUid, String sessionId, boolean readOnly) {
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null) {
            return;
        }

        RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);
        this.sessionRService.setReadOnly(sendDTO, sessionId, readOnly);
        this.updateSessionCtx(sessionDO, sendDTO);
    }

    @Override
    public StatusDTO getAndUpdateStatus(String curUid, String sessionId) {
        DmExecSessionDO sessionDO = this.execDal.sessionMapper().queryBySessionId(curUid, sessionId);
        if (sessionDO == null) {
            return null;
        }

        RSocketSendDTO sendDTO = buildRSocketSendDTO(sessionDO);
        StatusDTO status = this.sessionRService.getStatus(sendDTO, sessionId);
        this.updateSessionCtx(sessionDO, status);
        return status;
    }

    private void updateSessionCtx(DmExecSessionDO sessionDO, RSocketSendDTO sendDTO) {
        StatusDTO status = this.sessionRService.getStatus(sendDTO, sessionDO.getSessionId());
        this.updateSessionCtx(sessionDO, status);
    }

    private void updateSessionCtx(DmExecSessionDO sessionDO, StatusDTO status) {
        if (sessionDO == null || status == null) {
            return;
        }
        SessionContextDTO ctx = sessionDO.toRdbCtx();
        ctx.setRdbCatalog(status.getCurCatalog());
        ctx.setRdbSchema(status.getCurSchema());
        ctx.setRdbAutoCommit(status.isAutoCommit());
        ctx.setRdbTxIsolation(status.getIsolation());
        ctx.setRdbReadOnly(status.isReadOnly());
        ctx.setSqlParameters(status.getSqlParameters());

        sessionDO.setConfig(JsonUtils.toJson(ctx));
        this.execDal.sessionMapper().updateSessionConfig(sessionDO);
    }
}
