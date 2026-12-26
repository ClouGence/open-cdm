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
package com.clougence.clouddm.console.web.controller.approval;

import static com.clougence.clouddm.platform.dal.model.monitor.SecurityLevel.HIGH;
import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.RDP_WORKER_ORDER_READ;
import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.RDP_WORKER_ORDER_REQUEST;

import org.springframework.web.bind.annotation.*;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.common.rpc.ResWebData;
import com.clougence.clouddm.api.common.rpc.ResWebDataUtils;
import com.clougence.clouddm.console.web.component.approval.CustomApprovalService;
import com.clougence.clouddm.console.web.component.execute.rollback.DataRollbackConsoleService;
import com.clougence.clouddm.console.web.constants.DmControllerUrlPrefix;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.global.i18n.I18nRdpMsgKeys;
import com.clougence.clouddm.console.web.global.jwtsession.RequestAuth;
import com.clougence.clouddm.console.web.model.fo.ticket.DmListRollbackBackupFO;
import com.clougence.clouddm.console.web.model.fo.ticket.DmQueryTicketDetailFO;
import com.clougence.clouddm.console.web.model.vo.DmPageVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmTicketResultVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmTicketRollbackBackupVO;
import com.clougence.clouddm.console.web.model.vo.ticket.DmTicketRollbackPreviewVO;
import com.clougence.clouddm.console.web.service.auth.RdpUserService;
import com.clougence.clouddm.platform.dal.access.ApprovalDal;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecRollbackBackupDO;
import com.clougence.clouddm.platform.dal.util.PageObj;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

@RestController
@RequestMapping(value = DmControllerUrlPrefix.CONSOLE_PREFIX + "/approval/rollback")
public class DataRollbackController {

    @Resource
    private CustomApprovalService      customApprovalService;

    @Resource
    private ApprovalDal                approvalDal;

    @Resource
    private DataRollbackConsoleService dataRollbackConsoleService;

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/list", method = RequestMethod.POST)
    public ResWebData<DmPageVO<DmTicketRollbackBackupVO>> listRollbackBackups(@Valid @RequestBody DmListRollbackBackupFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        PageObj page = fo.getPage();
        if (StringUtils.isBlank(uid) || page == null || page.getPageNum() < 1) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nRdpMsgKeys.COMM_BAD_ARG_ERROR.name()));
        }

        if (page.getPageSize() < 1 || page.getPageSize() > 100) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nRdpMsgKeys.COMM_BAD_ARG_ERROR.name()));
        }
        return ResWebDataUtils.buildSuccess(dataRollbackConsoleService.listBackups(puid, uid, fo));
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/detail", method = RequestMethod.POST)
    public ResWebData<DmTicketRollbackBackupVO> queryRollbackDetail(@Valid @RequestBody DmQueryTicketDetailFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        DmApprovalDO ticket = requireTicket(puid, fo.getTicketId());
        if (customApprovalService.isCustomApproval(ticket) && !customApprovalService.canRead(ticket, uid)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CUSTOM_APPROVAL_NO_PERMISSION.name()));
        }
        return ResWebDataUtils.buildSuccess(this.dataRollbackConsoleService.queryBackupDetail(ticket));
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/preview", method = RequestMethod.POST)
    public ResWebData<DmTicketRollbackPreviewVO> previewRollbackSql(@Valid @RequestBody DmQueryTicketDetailFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        checkRollbackContentAccess(puid, uid, fo.getTicketId());
        return ResWebDataUtils.buildSuccess(this.dataRollbackConsoleService.previewRollbackSql(fo.getTicketId(), fo.getBackupId()));
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/download", method = RequestMethod.GET)
    public void downloadRollbackSql(@RequestParam("ticketId") Long ticketId, //
                                    @RequestParam("backupId") Long backupId, //
                                    HttpServletRequest request, //
                                    HttpServletResponse response) throws Exception {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        checkRollbackContentAccess(puid, uid, ticketId);
        DmExecRollbackBackupDO backup = this.dataRollbackConsoleService.requireReadyBackup(ticketId, backupId);

        response.setContentType("application/sql;charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=\"rollback-ticket-" + ticketId + ".sql\"");
        this.dataRollbackConsoleService.writeRollbackSqlToStream(backup, response.getOutputStream());
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_REQUEST)
    @RequestMapping(value = "/delete", method = RequestMethod.POST)
    public ResWebData<?> deleteRollbackBackup(@Valid @RequestBody DmQueryTicketDetailFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        if (fo.getTicketId() == null || fo.getBackupId() == null || StringUtils.isBlank(uid)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nRdpMsgKeys.COMM_BAD_ARG_ERROR));
        }

        DmApprovalDO ticket = requireTicket(puid, fo.getTicketId());
        if (!uid.equals(puid) && !uid.equals(ticket.getOwnerUid())) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CUSTOM_APPROVAL_NO_PERMISSION));
        }

        dataRollbackConsoleService.deleteBackup(fo.getTicketId(), fo.getBackupId(), uid);
        return ResWebDataUtils.buildSuccess();
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_REQUEST)
    @RequestMapping(value = "/retryCapture", method = RequestMethod.POST)
    public ResWebData<?> retryRollbackCapture(@Valid @RequestBody DmQueryTicketDetailFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        if (fo.getTicketId() == null || fo.getBackupId() == null || StringUtils.isBlank(uid)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nRdpMsgKeys.COMM_BAD_ARG_ERROR));
        }

        DmApprovalDO ticket = requireTicket(puid, fo.getTicketId());
        if (!uid.equals(puid) && !uid.equals(ticket.getOwnerUid())) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CUSTOM_APPROVAL_NO_PERMISSION));
        }

        dataRollbackConsoleService.retryCapture(fo.getTicketId(), fo.getBackupId(), uid);
        return ResWebDataUtils.buildSuccess();
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_REQUEST)
    @RequestMapping(value = "/createTicket", method = RequestMethod.POST)
    public ResWebData<DmTicketResultVO> createRollbackTicket(@Valid @RequestBody DmQueryTicketDetailFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        checkRollbackContentAccess(puid, uid, fo.getTicketId());
        return ResWebDataUtils.buildSuccess(this.dataRollbackConsoleService.createRollbackTicket(puid, uid, fo.getTicketId(), fo.getBackupId()));
    }

    private DmApprovalDO requireTicket(String puid, long ticketId) {
        DmApprovalDO ticket = approvalDal.approvalMapper().queryById(ticketId);
        if (ticket == null || Boolean.TRUE.equals(ticket.getDeleted()) || !puid.equals(ticket.getPrimaryUid())) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CUSTOM_APPROVAL_NO_PERMISSION.name()));
        }
        return ticket;
    }

    private void checkRollbackContentAccess(String puid, String uid, long ticketId) {
        DmApprovalDO ticket = requireTicket(puid, ticketId);
        if (uid.equals(ticket.getOwnerUid()) || uid.equals(ticket.getPrimaryUid())) {
            return;
        }

        if (!customApprovalService.isCustomApproval(ticket) || !customApprovalService.canRead(ticket, uid)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CUSTOM_APPROVAL_NO_PERMISSION.name()));
        }
    }
}
