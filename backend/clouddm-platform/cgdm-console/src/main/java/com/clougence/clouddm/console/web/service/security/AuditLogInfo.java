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
import java.util.Date;

import com.clougence.clouddm.api.console.sqlaudit.SqlExecNotifyDTO;
import com.clougence.clouddm.api.console.sqlaudit.SqlStatus;
import com.clougence.clouddm.api.console.sqlaudit.Type;
import com.clougence.clouddm.platform.dal.model.execution.DmExecSqlAuditDO;
import com.clougence.clouddm.sdk.service.secrules.Requester;

import lombok.Setter;

@Setter
public class AuditLogInfo {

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

    public static AuditLogInfo getStartLogInfo(DmExecSqlAuditDO auditDO, SqlExecNotifyDTO dto) {
        AuditLogInfo logInfo = new AuditLogInfo();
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

    public static AuditLogInfo getEndLogInfo(SqlExecNotifyDTO dto, DmExecSqlAuditDO auditDO) {
        AuditLogInfo logInfo = new AuditLogInfo();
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

    public static AuditLogInfo getCommitLogInfo(SqlExecNotifyDTO dto) {
        AuditLogInfo logInfo = new AuditLogInfo();
        logInfo.setType(Type.COMMIT);
        logInfo.setTime(dto.getTime());
        logInfo.setSessionId(dto.getSessionId());
        return logInfo;
    }

    public static AuditLogInfo getRollbackLogInfo(SqlExecNotifyDTO dto) {
        AuditLogInfo logInfo = new AuditLogInfo();
        logInfo.setType(Type.ROLLBACK);
        logInfo.setTime(dto.getTime());
        logInfo.setSessionId(dto.getSessionId());
        return logInfo;
    }

    public static AuditLogInfo getStartTransaction(SqlExecNotifyDTO dto) {
        AuditLogInfo logInfo = new AuditLogInfo();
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
            result = String.format( //
                    "%s sessionId: %s, [START] uid: %s, username:%s, clientIp: %s, wsn: %s, requester: %s, dsId: %3s, sql: %s", //
                    formatTime, //
                    this.sessionId, //
                    this.uid, //
                    this.username, //
                    this.clientIp, //
                    this.wsn, //
                    this.requester, //
                    this.dsId, //
                    this.sql //
            );
        } else if (type == Type.SQL_END) {
            result = String.format( //
                    "%s sessionId: %s, [%s] affectLine: %d, sql: %s, message: %s", //
                    formatTime, //
                    this.sessionId, //
                    this.sqlStatus, //
                    this.affectLine, //
                    this.sql, //
                    this.message //
            );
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
