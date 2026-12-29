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
package com.clougence.clouddm.console.web.service.security;

import java.text.SimpleDateFormat;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.annotation.Resource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.clougence.clouddm.api.common.boot.UnifiedPostConstruct;
import com.clougence.clouddm.api.console.sqlaudit.SqlExecNotifyDTO;
import com.clougence.clouddm.api.console.sqlaudit.SqlStatus;
import com.clougence.clouddm.api.console.sqlaudit.Type;
import com.clougence.clouddm.console.web.component.analysis.BehaviorRelations;
import com.clougence.clouddm.console.web.component.config.RootUserConfig;
import com.clougence.clouddm.console.web.component.config.SqlAuditExportPluginConfigService;
import com.clougence.clouddm.console.web.global.notify.DmWorkerRegisterNotify;
import com.clougence.clouddm.console.web.service.audit.SqlAuditReportService;
import com.clougence.clouddm.console.web.service.auth.RdpUserService;
import com.clougence.clouddm.console.web.service.sdk.SqlAuditOutboxStore;
import com.clougence.clouddm.console.web.util.DmDsUtils;
import com.clougence.clouddm.console.web.util.RdpHostUtil;
import com.clougence.clouddm.console.web.util.SqlAuditText;
import com.clougence.clouddm.platform.dal.access.DataSourceDal;
import com.clougence.clouddm.platform.dal.access.ExecutionDal;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.mapper.execution.DmExecSqlAuditMapper;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecSqlAuditDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysUserConfDO;
import com.clougence.clouddm.sdk.audit.SqlAuditFinalEvent;
import com.clougence.clouddm.sdk.audit.SqlAuditFinalStatus;
import com.clougence.clouddm.sdk.audit.SqlAuditObject;
import com.clougence.clouddm.sdk.audit.SqlAuditPrepareEvent;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.service.secrules.Requester;
import com.clougence.clouddm.sdk.sql.analysis.behavior.TargetType;
import com.clougence.utils.StringUtils;
import com.clougence.utils.ThreadUtils;

import lombok.Setter;

/**
 * @author mode 2020-01-20 21:04
 * @since 1.1.3
 */
@Service
public class AuditServiceImpl implements AuditService, DmWorkerRegisterNotify, UnifiedPostConstruct {

    private static final int                  AUDIT_TEXT_MAX_BYTES    = 65_535;
    private static final int                  FINAL_UPDATE_BATCH_SIZE = 500;

    private final Logger                      logger                  = LoggerFactory.getLogger("sql-audit");
    private ScheduledThreadPoolExecutor       scheduledThreadPoolExecutor;
    private final AtomicBoolean               inited                  = new AtomicBoolean();
    @Resource
    private SystemDal                         systemDal;
    @Resource
    private ExecutionDal                      execDal;
    @Resource
    private DataSourceDal                     dsDal;
    @Resource
    private RdpUserService                    userService;
    @Resource
    private SqlAuditExportPluginConfigService sqlAuditExportPluginConfigService;
    @Resource
    private SqlAuditOutboxStore               sqlAuditOutboxStore;
    @Resource
    private SqlAuditReportService             sqlAuditReportService;

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void prepareAudit(Long dsId, String auditUid, QueryRequest request) {
        if (request == null) {
            return;
        }
        DmExecSqlAuditDO exists = this.execDal.sqlAuditMapper().queryByQueryId(request.getQueryId());
        if (exists != null && request.getRequester() != null && request.getRequester().isOnline()) {
            throw new IllegalStateException("Duplicate SQL audit ACK: " + request.getQueryId());
        }
        if (exists != null) {
            return;
        }
        DmAuthUserDO user = this.userService.getUserByUid(auditUid);
        String userName = auditUid;
        if (user != null) {
            if (StringUtils.isNotBlank(user.getUsername())) {
                userName = user.getUsername();
            } else if (StringUtils.isNotBlank(user.getAccount())) {
                userName = user.getAccount();
            } else if (StringUtils.isNotBlank(user.getBindAccount())) {
                userName = user.getBindAccount();
            }
        }
        DmDsDO dsDO = this.dsDal.dsMapper().queryDsIdentityById(dsId);

        DmExecSqlAuditDO auditDO = new DmExecSqlAuditDO();
        auditDO.setQueryId(request.getQueryId());
        auditDO.setBehaviors(request.getRelations());
        auditDO.setExecSql(SqlAuditText.truncateUtf8(request.getQueryBody(), AUDIT_TEXT_MAX_BYTES));
        auditDO.setOriginalSql(request.isHasRewrite() ? SqlAuditText.truncateUtf8(request.getOriginalBody(), AUDIT_TEXT_MAX_BYTES) : null);
        auditDO.setDsId(dsId);
        auditDO.setEnvId(dsDO.getDsEnvId());
        auditDO.setUid(auditUid);
        auditDO.setUserName(userName);
        auditDO.setLogIp(RdpHostUtil.getHostIp());
        auditDO.setRequester(request.getRequester());
        auditDO.setDataSourceType(dsDO.getDataSourceType());
        auditDO.setDsDesc(dsDO.getInstanceId() + "(" + dsDO.getInstanceDesc() + ")");
        auditDO.setStatus(SqlStatus.PENDING);
        this.execDal.sqlAuditMapper().insert(auditDO);

        enqueuePrepareEvent(auditDO, user, request.getQueryBody());
    }

    private void enqueuePrepareEvent(DmExecSqlAuditDO audit, DmAuthUserDO user, String sql) {
        if (!this.sqlAuditExportPluginConfigService.isPluginAvailable()) {
            return;
        }

        String primaryUid = findEnabledExportPrimaryUid(user).orElse(null);
        if (primaryUid == null) {
            return;
        }

        List<SqlAuditObject> objects = BehaviorRelations.flattenResourceIgnoringPermission(audit.getBehaviors())
            .stream()
            .map(behavior -> new SqlAuditObject(behavior.action(),
                Objects.requireNonNullElse(behavior.resource().getObjectType(), TargetType.Unknown),
                DmDsUtils.normalizeResourcePath(behavior.resource().getObjectPath())))
            .distinct()
            .toList();

        SqlAuditPrepareEvent event = new SqlAuditPrepareEvent(UUID.randomUUID().toString(),
            audit.getQueryId(),
            primaryUid,
            audit.getUid(),
            audit.getUserName(),
            audit.getDsId(),
            audit.getDataSourceType(),
            audit.getDsDesc(),
            audit.getRequester(),
            Instant.now(),
            sql,
            objects,
            false);
        this.sqlAuditOutboxStore.enqueue(event);
    }

    private Optional<String> findEnabledExportPrimaryUid(DmAuthUserDO user) {
        if (user == null) {
            return Optional.empty();
        }

        DmAuthUserDO primaryUser = user;
        Long parentId = user.getParentId();
        if (parentId != null && parentId > 0) {
            primaryUser = this.userService.getUserById(parentId);
        }

        if (primaryUser == null || !Boolean.TRUE.equals(primaryUser.getAuditExportValid())) {
            return Optional.empty();
        }

        return Optional.of(primaryUser.getUid());
    }

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void recordAudit(SqlExecNotifyDTO audit, String wsn) {
        LogInfo logInfo = recodeSql(audit, wsn);
        if (logInfo != null) {
            logger.info(logInfo.toString());
        }
    }

    private LogInfo recodeSql(SqlExecNotifyDTO dto, String wsn) {
        DmExecSqlAuditMapper auditMapper = this.execDal.sqlAuditMapper();
        if (dto.getType() == Type.COMMIT) {
            finalizeLockedAudits(auditMapper.lockWaitConfirmBySessionId(dto.getSessionId(), dto.getTime()), SqlAuditFinalStatus.SUCCESS);
            return LogInfo.getCommitLogInfo(dto);
        } else if (dto.getType() == Type.ROLLBACK) {
            finalizeLockedAudits(auditMapper.lockWaitConfirmBySessionId(dto.getSessionId(), dto.getTime()), SqlAuditFinalStatus.ROLLBACK);
            return LogInfo.getRollbackLogInfo(dto);
        } else if (dto.getType() == Type.START_TRANSACTION) {
            return LogInfo.getStartTransaction(dto);
        } else if (dto.getType() == Type.SQL_START) {
            if (StringUtils.isBlank(dto.getQueryId())) {
                return null;
            }
            DmExecSqlAuditDO auditDO = this.startPreparedAudit(dto, wsn);
            if (auditDO != null) {
                return LogInfo.getStartLogInfo(auditDO, dto);
            }
            return null;
        }

        String message = SqlAuditText.truncateUtf8(dto.getMessage(), AUDIT_TEXT_MAX_BYTES);
        if (StringUtils.isBlank(dto.getQueryId())) {
            return null;
        }

        String queryId = dto.getQueryId();
        String sessionId = dto.getSessionId();
        String status = dto.getStatus().name();
        int updated = auditMapper.completeByQueryId(queryId, sessionId, status, dto.getAffectLine(), dto.getQueryCount(), message, dto.getTime(), wsn);
        if (updated == 0) {
            return null;
        }

        DmExecSqlAuditDO auditDO = auditMapper.queryByQueryId(dto.getQueryId());
        SqlAuditFinalStatus finalStatus = switch (auditDO.getStatus()) {
            case SUCCESS, FAILURE, ERROR, ROLLBACK -> SqlAuditFinalStatus.valueOf(auditDO.getStatus().name());
            case PENDING, RUNNING, WAIT_CONFIRM -> null;
        };
        if (finalStatus != null) {
            enqueueFinalEvents(List.of(auditDO), finalStatus);
        }
        return LogInfo.getEndLogInfo(dto, auditDO);
    }

    private void finalizeLockedAudits(List<DmExecSqlAuditDO> audits, SqlAuditFinalStatus status) {
        if (audits.isEmpty()) {
            return;
        }

        DmExecSqlAuditMapper auditMapper = this.execDal.sqlAuditMapper();
        List<Long> ids = audits.stream().map(DmExecSqlAuditDO::getId).toList();
        for (int start = 0; start < ids.size(); start += FINAL_UPDATE_BATCH_SIZE) {
            int end = Math.min(start + FINAL_UPDATE_BATCH_SIZE, ids.size());
            auditMapper.finalizeByIds(ids.subList(start, end), status.name());
        }
        enqueueFinalEvents(audits, status);
    }

    private void enqueueFinalEvents(List<DmExecSqlAuditDO> audits, SqlAuditFinalStatus status) {
        if (!this.sqlAuditExportPluginConfigService.isPluginAvailable()) {
            return;
        }

        Instant finalizedAt = Instant.now();
        Map<String, Optional<String>> primaryUids = new HashMap<>();
        for (DmExecSqlAuditDO audit : audits) {
            if (StringUtils.isBlank(audit.getQueryId())) {
                continue;
            }

            Optional<String> primaryUid = primaryUids.computeIfAbsent(audit.getUid(), uid -> findEnabledExportPrimaryUid(this.userService.getUserByUid(uid)));
            if (primaryUid.isEmpty()) {
                continue;
            }

            Instant operateTime = audit.getOperateTime() == null ? null : audit.getOperateTime().toInstant();
            Instant endTime = audit.getEndTime() == null ? null : audit.getEndTime().toInstant();
            Long durationMs = null;
            if (operateTime != null && endTime != null && !endTime.isBefore(operateTime)) {
                durationMs = Duration.between(operateTime, endTime).toMillis();
            }

            SqlAuditFinalEvent event = new SqlAuditFinalEvent(UUID.randomUUID().toString(),
                audit.getQueryId(),
                primaryUid.get(),
                audit.getUid(),
                audit.getUserName(),
                audit.getDsId(),
                audit.getDataSourceType(),
                audit.getDsDesc(),
                audit.getRequester(),
                audit.getExecSql(),
                audit.getExecutionAttempt(),
                status,
                audit.getAffectLine(),
                audit.getQueryCount(),
                operateTime,
                endTime,
                finalizedAt,
                durationMs);
            this.sqlAuditOutboxStore.enqueue(event);
        }
    }

    private DmExecSqlAuditDO startPreparedAudit(SqlExecNotifyDTO dto, String wsn) {
        DmExecSqlAuditDO auditDO = this.execDal.sqlAuditMapper().queryByQueryId(dto.getQueryId());
        if (auditDO == null) {
            return null;
        }

        auditDO.setSessionId(dto.getSessionId());
        auditDO.setClientIp(dto.getClientIp());
        auditDO.setWorkSeqNumber(wsn);
        auditDO.setOperateTime(dto.getTime());
        auditDO.setStatus(SqlStatus.RUNNING);
        auditDO.setAffectLine(0);
        auditDO.setQueryCount(0);
        auditDO.setEndTime(null);
        auditDO.setMessage(null);
        int updated = this.execDal.sqlAuditMapper().markRunningByQueryId(auditDO);
        return updated == 0 ? null : auditDO;
    }

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void notifyRegister(String wsn) {
        finalizeLockedAudits(this.execDal.sqlAuditMapper().lockUnfinishedByWorker(wsn), SqlAuditFinalStatus.ERROR);
    }

    @Override
    public void init() throws Exception {
        if (!this.inited.compareAndSet(false, true)) {
            return;
        }
        this.scheduledThreadPoolExecutor = new ScheduledThreadPoolExecutor(1, ThreadUtils.daemonThreadFactory(this.getClass().getClassLoader(), "Sql-audit-delete-%s"));
        this.scheduledThreadPoolExecutor.scheduleWithFixedDelay(this::deleteTimeoutLog, 1, 30, TimeUnit.MINUTES);
        this.scheduledThreadPoolExecutor.scheduleWithFixedDelay(this::cleanupSentOutbox, 1, 30, TimeUnit.MINUTES);
    }

    @Override
    public void stop() {
        if (this.scheduledThreadPoolExecutor != null) {
            this.scheduledThreadPoolExecutor.shutdownNow();
        }
    }

    private void cleanupSentOutbox() {
        try {
            this.sqlAuditOutboxStore.deleteExpiredSent();
        } catch (RuntimeException e) {
            logger.error("Failed to clean expired sent SQL audit outbox events.", e);
        }
    }

    private void deleteTimeoutLog() {
        for (DmAuthUserDO rdpUserDO : userService.listPrimaryUser()) {
            Date now = new Date();
            DmSysUserConfDO configDO = systemDal.userConfMapper().queryByUidAndConfigName(rdpUserDO.getUid(), RootUserConfig.Fields.sqlAuditRetentionDays);
            int day = 30;
            String configValue = configDO.getConfigValue();
            if (StringUtils.isNotEmpty(configValue) && StringUtils.isNumeric(configValue)) {
                try {
                    day = Integer.parseInt(configValue);
                    if (day > 60) {
                        day = 60;
                    } else if (day < 1) {
                        day = 1;
                    }
                } catch (Exception e) {
                    logger.error(e.getMessage());
                }
            }

            Date archivedUntil = this.sqlAuditReportService.queryArchivedUntil(rdpUserDO.getUid());
            if (archivedUntil == null) {
                continue;
            }

            long retentionMillis = TimeUnit.DAYS.toMillis(day);
            Date date = new Date(now.getTime() - retentionMillis);

            int deleteCount;

            do {
                deleteCount = execDal.sqlAuditMapper().deleteAuditBeforeDate(rdpUserDO.getUid(), date, archivedUntil);
            } while (deleteCount > 0);
        }
    }

    @Setter
    private static class LogInfo {

        // all
        private Type      type;

        private String    sql;
        private String    uid;
        private String    username;
        private String    clientIp;
        private String    sessionId;
        private Requester requester;
        private Long      dsId;
        private String    wsn;

        private String    message;
        private Date      time;

        private long      affectLine;

        private SqlStatus sqlStatus;

        public static LogInfo getStartLogInfo(DmExecSqlAuditDO auditDO, SqlExecNotifyDTO dto) {
            LogInfo logInfo = new LogInfo();
            logInfo.setType(Type.SQL_START);
            logInfo.setSql(auditDO.getExecSql());
            logInfo.setUid(auditDO.getUid());
            logInfo.setDsId(auditDO.getDsId());
            logInfo.setUsername(auditDO.getUserName());
            logInfo.setClientIp(auditDO.getClientIp());
            logInfo.setSessionId(auditDO.getSessionId());
            logInfo.setRequester(auditDO.getRequester());
            logInfo.setMessage(auditDO.getMessage());
            logInfo.setWsn(auditDO.getWorkSeqNumber());
            logInfo.setTime(dto.getTime());
            return logInfo;
        }

        public static LogInfo getEndLogInfo(SqlExecNotifyDTO dto, DmExecSqlAuditDO auditDO) {
            LogInfo logInfo = new LogInfo();
            logInfo.setType(Type.SQL_END);
            logInfo.setSql(auditDO.getExecSql());
            logInfo.setAffectLine(dto.getAffectLine());
            logInfo.setMessage(dto.getMessage());
            logInfo.setTime(dto.getTime());
            logInfo.setSessionId(dto.getSessionId());
            logInfo.setSqlStatus(dto.getStatus());
            logInfo.setAffectLine(dto.getAffectLine());
            return logInfo;
        }

        public static LogInfo getCommitLogInfo(SqlExecNotifyDTO dto) {
            LogInfo logInfo = new LogInfo();
            logInfo.setType(Type.COMMIT);
            logInfo.setTime(dto.getTime());
            logInfo.setSessionId(dto.getSessionId());
            return logInfo;
        }

        public static LogInfo getRollbackLogInfo(SqlExecNotifyDTO dto) {
            LogInfo logInfo = new LogInfo();
            logInfo.setType(Type.ROLLBACK);
            logInfo.setTime(dto.getTime());
            logInfo.setSessionId(dto.getSessionId());
            return logInfo;
        }

        public static LogInfo getStartTransaction(SqlExecNotifyDTO dto) {
            LogInfo logInfo = new LogInfo();
            logInfo.setType(Type.START_TRANSACTION);
            logInfo.setTime(dto.getTime());
            logInfo.setSessionId(dto.getSessionId());
            return logInfo;
        }

        @Override
        public String toString() {
            String result = "";
            String formatTime = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS").format(this.time);
            if (type == Type.SQL_START) {
                String pattern = "%s sessionId: %s, [START] uid: %s, username:%s, clientIp: %s, wsn: %s, requester: %s, dsId: %3s, sql: %s";
                result = String.format(pattern, formatTime, this.sessionId, this.uid, this.username, this.clientIp, this.wsn, this.requester, this.dsId, this.sql);
            } else if (type == Type.SQL_END) {
                String pattern = "%s sessionId: %s, [%s] affectLine: %d, sql: %s, message: %s";
                result = String.format(pattern, formatTime, this.sessionId, this.sqlStatus, this.affectLine, this.sql, this.message);
            } else if (type == Type.COMMIT) {
                result = String.format("%s sessionId: %s, [COMMIT]", formatTime, this.sessionId);
            } else if (type == Type.ROLLBACK) {
                result = String.format("%s sessionId: %s, [ROLLBACK]", formatTime, this.sessionId);
            } else if (type == Type.START_TRANSACTION) {
                result = String.format("%s sessionId: %s, [START_TRANSACTION]", formatTime, this.sessionId);
            }

            return result;
        }

    }
}
