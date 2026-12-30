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

import static com.clougence.clouddm.console.web.global.jwtsession.RequestAuth.AuthStrategy.Ignore;
import static com.clougence.clouddm.platform.dal.model.monitor.SecurityLevel.HIGH;
import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.async.WebAsyncTask;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.common.rpc.ResWebData;
import com.clougence.clouddm.api.common.rpc.ResWebDataUtils;
import com.clougence.clouddm.console.web.component.approval.ApprovalFlowService;
import com.clougence.clouddm.console.web.component.approval.CustomApprovalService;
import com.clougence.clouddm.console.web.component.approval.model.ApprovalProviderOptionVO;
import com.clougence.clouddm.console.web.component.auth.DmResAuthService;
import com.clougence.clouddm.console.web.component.dsconfig.DmDsConfigService;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsConfig;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsLevels;
import com.clougence.clouddm.console.web.constants.DmControllerUrlPrefix;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.global.i18n.I18nRdpMsgKeys;
import com.clougence.clouddm.console.web.global.jwtsession.RequestAuth;
import com.clougence.clouddm.console.web.model.fo.browse.BrowseLevelsFO;
import com.clougence.clouddm.console.web.model.fo.ticket.*;
import com.clougence.clouddm.console.web.model.vo.DmBizLogVO;
import com.clougence.clouddm.console.web.model.vo.DmPageVO;
import com.clougence.clouddm.console.web.model.vo.RdpApproTemplateVO;
import com.clougence.clouddm.console.web.model.vo.browse.BrowseLevelsVO;
import com.clougence.clouddm.console.web.model.vo.ticket.*;
import com.clougence.clouddm.console.web.service.approval.ApprovalControlService;
import com.clougence.clouddm.console.web.service.approval.TicketExportDownloadService;
import com.clougence.clouddm.console.web.service.auth.RdpUserService;
import com.clougence.clouddm.console.web.service.browse.BrowseService;
import com.clougence.clouddm.platform.dal.access.*;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.execution.AutoExecJobStatus;
import com.clougence.clouddm.platform.dal.model.execution.DmExecAutoJobDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecAutoTaskDO;
import com.clougence.clouddm.platform.dal.model.monitor.DmMonBizLogDO;
import com.clougence.clouddm.platform.dal.model.monitor.LogDependBizType;
import com.clougence.clouddm.platform.dal.model.monitor.Loglevel;
import com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;

/**
 * @author Ekko
 * @date 2024/5/7 16:43
*/
@RestController
@RequestMapping(value = DmControllerUrlPrefix.CONSOLE_PREFIX + "/approval")
@Slf4j
public class ApprovalController {
    @Resource
    private CustomApprovalService       customApprovalService;

    @Resource
    private ApprovalDal                 approvalDal;

    @Resource
    private ApprovalControlService      approvalControlService;

    @Resource
    private TicketExportDownloadService ticketExportDownloadService;

    @Resource
    private ApprovalFlowService         approvalFlowService;

    @Resource
    private BrowseService               browseService;

    @Resource
    private DmResAuthService            dmDsAuthService;

    @Resource
    private DmDsConfigService           dmDsConfigService;

    @Resource
    private ObjectQueryDao              objectQueryDao;

    @Resource
    private AuthDal                     authDal;

    @Resource
    private ExecutionDal                executionDal;

    @Resource
    private MonitorDal                  monitorDal;

    //
    // control
    //

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_REQUEST)
    @RequestMapping(value = "/create", method = RequestMethod.POST)
    public ResWebData<?> createTicket(@Valid @RequestBody DmAddTicketFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);

        checkLevels(fo);
        DmTicketResultVO vo = this.approvalControlService.createSqlTicket(puid, uid, fo, null);
        return ResWebDataUtils.buildSuccess(vo);
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_EXECUTE)
    @RequestMapping(value = "/confirm", method = RequestMethod.POST)
    public ResWebData<?> confirmTicket(@Valid @RequestBody DmConfirmTicketFO fo, HttpServletRequest request) {
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        fo.setConfirmUid(uid);

        String jobBizId = this.approvalControlService.confirmTicket(puid, fo.getTicketId(), fo);
        if (StringUtils.isNotBlank(jobBizId)) {
            DmAuthUserDO user = this.authDal.userMapper().queryByUid(uid);
            String message = DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_JOB_CREATE_MESSAGE.name(), user.getUsername(), user.getUid());
            this.monitorDal.bizLogMapper().insert(new DmMonBizLogDO(Loglevel.INFO, message, LogDependBizType.AUTO_EXEC_JOB, jobBizId));
        }
        return ResWebDataUtils.buildSuccess();
    }

    @RequestAuth(strategy = Ignore)
    @RequestMapping(value = "/createDataSourceAuthApproval", method = RequestMethod.POST)
    public ResWebData<String> createDataSourceAuthTicket(@RequestBody RdpAddAuthTicketFO fo, HttpServletRequest request) {
        String uid = (String) request.getAttribute(RdpUserService.UID);
        String puid = (String) request.getAttribute(RdpUserService.PUID);

        approvalControlService.createAuthTicket(puid, uid, fo);
        return ResWebDataUtils.buildSuccess("ok.");
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_APPROVE)
    @RequestMapping(value = "/approval", method = RequestMethod.POST)
    public ResWebData<?> approvalTicket(@Valid @RequestBody RdpApprovalFO fo, HttpServletRequest request) {
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);

        this.approvalFlowService.approvalTicket(puid, uid, fo);
        return ResWebDataUtils.buildSuccess();
    }

    @RequestAuth(level = HIGH, value = { RDP_WORKER_ORDER_REQUEST, RDP_WORKER_ORDER_APPROVE })
    @RequestMapping(value = "/cancel", method = RequestMethod.POST)
    public ResWebData<?> cancelTicket(@Valid @RequestBody RdpCancelTicketFO fo, HttpServletRequest request) {
        checkCustomClosePermission((String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        String puid = (String) request.getAttribute(RdpUserService.PUID);

        String msg = DmI18nUtils.getMessage(I18nRdpMsgKeys.TICKET_CANCEL_AT_CONSOLE_MESSAGE.name());
        this.approvalFlowService.cancelTicket(puid, fo.getTicketId(), msg);
        return ResWebDataUtils.buildSuccess();
    }

    @RequestAuth(level = HIGH, value = { RDP_WORKER_ORDER_REQUEST, RDP_WORKER_ORDER_APPROVE })
    @RequestMapping(value = "/close", method = RequestMethod.POST)
    public ResWebData<?> closeTicket(@Valid @RequestBody RdpCloseTicketFO fo, HttpServletRequest request) {
        checkCustomClosePermission((String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);

        String msg = DmI18nUtils.getMessage(I18nRdpMsgKeys.TICKET_CLOSE_AT_CONSOLE_MESSAGE.name());
        this.approvalFlowService.closeTicket(fo.getTicketId(), msg, puid, uid);
        return ResWebDataUtils.buildSuccess();
    }

    @RequestAuth(level = HIGH, value = { RDP_WORKER_ORDER_EXECUTE })
    @RequestMapping(value = "/retryAutoExecJob", method = RequestMethod.POST)
    public ResWebData<?> retryAutoExecJob(@Valid @RequestBody DmTicketFO fo, HttpServletRequest request) {
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        DmExecAutoJobDO job = this.queryAutoExecJob(puid, uid, fo.getTicketId());
        this.approvalControlService.retryJob(puid, uid, fo.getTicketId());
        DmAuthUserDO user = this.authDal.userMapper().queryByUid(uid);
        String message = DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_JOB_CONSOLE_RETRY_JOB_MESSAGE.name(), user.getUsername(), user.getUid());
        this.monitorDal.bizLogMapper().insert(new DmMonBizLogDO(Loglevel.INFO, message, LogDependBizType.AUTO_EXEC_JOB, job.getBizId()));
        return ResWebDataUtils.buildSuccess();
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_EXECUTE)
    @RequestMapping(value = "/skipAutoExecTask", method = RequestMethod.POST)
    public ResWebData<?> skipAutoExecTask(@Valid @RequestBody DmQueryAutoExecFO fo, HttpServletRequest request) {
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        DmExecAutoJobDO job = this.queryAutoExecJob(puid, uid, fo.getTicketId());
        DmExecAutoTaskDO task = this.executionDal.autoTaskMapper().selectById(fo.getTaskId());

        this.approvalControlService.skipTask(puid, uid, fo);
        DmAuthUserDO user = this.authDal.userMapper().queryByUid(uid);
        String message = DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_TASK_CONSOLE_SKIP.name(), user.getUsername(), user.getUid(), task.getExecOrder());
        this.monitorDal.bizLogMapper().insert(new DmMonBizLogDO(Loglevel.INFO, message, LogDependBizType.AUTO_EXEC_TASK, task.getBizId()));
        DmExecAutoJobDO currentJob = this.executionDal.autoJobMapper().selectById(job.getId());
        if (currentJob.getStatus() == AutoExecJobStatus.FINISH) {
            String finishMessage = DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_JOB_FINISH_MESSAGE.name());
            this.monitorDal.bizLogMapper().insert(new DmMonBizLogDO(Loglevel.INFO, finishMessage, LogDependBizType.AUTO_EXEC_JOB, job.getBizId()));
        }
        return ResWebDataUtils.buildSuccess();
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_EXECUTE)
    @RequestMapping(value = "/continueAutoExecTask", method = RequestMethod.POST)
    public ResWebData<?> continueAutoExecTask(@Valid @RequestBody DmQueryAutoExecFO fo, HttpServletRequest request) {
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        DmExecAutoTaskDO task = this.executionDal.autoTaskMapper().selectById(fo.getTaskId());

        this.approvalControlService.canceledSkipTask(puid, uid, fo);
        DmAuthUserDO user = this.authDal.userMapper().queryByUid(uid);
        String message = DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_TASK_CONSOLE_CONTINUE.name(), user.getUsername(), user.getUid(), task.getExecOrder());
        this.monitorDal.bizLogMapper().insert(new DmMonBizLogDO(Loglevel.INFO, message, LogDependBizType.AUTO_EXEC_TASK, task.getBizId()));
        return ResWebDataUtils.buildSuccess();
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_EXECUTE)
    @RequestMapping(value = "/endAutoExecJob", method = RequestMethod.POST)
    public ResWebData<?> endAutoExecJob(@Valid @RequestBody DmTicketFO fo, HttpServletRequest request) {
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        DmExecAutoJobDO job = this.queryAutoExecJob(puid, uid, fo.getTicketId());

        this.approvalControlService.endAutoExecJob(puid, uid, fo.getTicketId());
        DmAuthUserDO user = this.authDal.userMapper().queryByUid(uid);
        String message = DmI18nUtils.getMessage(I18nDmMsgKeys.AUTO_EXEC_JOB_CONSOLE_TERMINATION_MESSAGE.name(), user.getUsername(), user.getUid());
        this.monitorDal.bizLogMapper().insert(new DmMonBizLogDO(Loglevel.INFO, message, LogDependBizType.AUTO_EXEC_JOB, job.getBizId()));
        return ResWebDataUtils.buildSuccess();
    }

    //
    // query
    //

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/listBasic", method = RequestMethod.POST)
    public ResWebData<?> listTicketsBasic(@Valid @RequestBody RdpListTicketFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        fo.setUid(uid);

        DmPageVO<RdpTicketBasicVO> result = this.approvalControlService.queryTicketListByPage(puid, fo);
        return ResWebDataUtils.buildSuccess(result);
    }

    @RequestAuth(RDP_WORKER_ORDER_REQUEST)
    @RequestMapping(value = "/listDsInsLevels", method = RequestMethod.POST)
    public ResWebData<?> listLevels(HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);

        // ds list, filtered by the resource scope of the role; a sub-account sees the data sources of its role only
        List<BrowseLevelsVO> levels = this.browseService.listDsIncludeAllEnv(puid, uid);
        levels = this.dmDsAuthService.filterDsByRoleRes(this.dmDsAuthService.getRoleResScope(uid), levels);
        return ResWebDataUtils.buildSuccess(levels);
    }

    @RequestAuth(RDP_WORKER_ORDER_REQUEST)
    @RequestMapping(value = "/listImportTables", method = RequestMethod.POST)
    public ResWebData<List<String>> listImportTables(@Valid @RequestBody BrowseLevelsFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        DsLevels levels = this.dmDsConfigService.parseLevels(fo.getLevels());
        List<BrowseLevelsVO> tables = browseService.listVisibleLeaves(puid, uid, levels, List.of(UmiTypes.Table), null, fo.isRefreshCache());
        List<String> names = new ArrayList<>(tables.size());
        for (BrowseLevelsVO table : tables) {
            names.add(table.getObjName());
        }
        return ResWebDataUtils.buildSuccess(names);
    }

    @RequestAuth(RDP_WORKER_ORDER_REQUEST)
    @RequestMapping(value = "/listDbLevels", method = RequestMethod.POST)
    public ResWebData<?> listDbLevels(@Valid @RequestBody BrowseLevelsFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);

        // ds object list
        DsLevels levels = this.dmDsConfigService.parseLevels(fo.getLevels());
        this.objectQueryDao.ownDataSource(puid, levels.dsDO().getId());
        List<BrowseLevelsVO> vos = this.browseService.listLevels(puid, uid, levels, fo.isRefreshCache());
        vos = this.dmDsAuthService.filterLevelsByRoleRes(this.dmDsAuthService.getRoleResScope(uid), levels, vos);
        List<BrowseLevelsVO> databases = new ArrayList<>();
        for (BrowseLevelsVO vo : vos) {
            if (!UmiTypes.ExternalCatalog.getTypeName().equals(vo.getObjType())) {
                databases.add(vo);
            }
        }
        return ResWebDataUtils.buildSuccess(databases);

    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/queryApprovalBaseInfo", method = RequestMethod.POST)
    public ResWebData<RdpTicketBaseInfoVO> queryTicketBaseInfo(@RequestBody RdpQueryTicketDetailFO fo, HttpServletRequest request) {
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        String uid = (String) request.getAttribute(RdpUserService.UID);
        String puid = (String) request.getAttribute(RdpUserService.PUID);

        RdpTicketBaseInfoVO vo = approvalControlService.queryTicketBaseInfo(puid, uid, fo);
        return ResWebDataUtils.buildSuccess(vo);
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/queryQueryApprovalDetail", method = RequestMethod.POST)
    public ResWebData<?> queryQueryTicketDetail(@Valid @RequestBody DmQueryTicketDetailFO fo, HttpServletRequest request) {
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        fo.setUid(uid);

        DmQueryTicketVO vo = this.approvalControlService.queryTicketDetail(puid, fo);
        return ResWebDataUtils.buildSuccess(vo);
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/downloadSqlFile", method = RequestMethod.POST)
    public void downloadSqlFile(@Valid @RequestBody DmApprovalSqlPreviewFO fo, HttpServletRequest request, HttpServletResponse response) throws IOException {
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
        this.approvalControlService.downloadImportSql(fo.getTicketId(), response.getOutputStream());
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/previewSqlFile", method = RequestMethod.POST)
    public ResWebData<?> previewApprovalSql(@Valid @RequestBody DmApprovalSqlPreviewFO fo, HttpServletRequest request) {
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        if (fo.getStartLine() < 1 || fo.getLineCount() < 1 || fo.getLineCount() > 1000) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_SQL_PREVIEW_RANGE_INVALID_ERROR.name()));
        }

        return ResWebDataUtils.buildSuccess(this.approvalControlService.previewSqlFile(fo.getTicketId(), fo.getStartLine(), fo.getLineCount()));
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/queryDataSourceAuthApprovalDetail", method = RequestMethod.POST)
    public ResWebData<RdpAuthTicketDetailVO> queryAuthTicketDetail(@RequestBody RdpQueryTicketDetailFO fo, HttpServletRequest request) {
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        String uid = (String) request.getAttribute(RdpUserService.UID);
        String puid = (String) request.getAttribute(RdpUserService.PUID);

        RdpAuthTicketDetailVO vo = approvalControlService.queryAuthTicketDetail(puid, uid, fo.getTicketId());
        return ResWebDataUtils.buildSuccess(vo);
    }

    @RequestAuth(RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/queryAutoExecJobInfo", method = RequestMethod.POST)
    public ResWebData<?> queryAutoExecJobInfo(@Valid @RequestBody DmTicketFO fo, HttpServletRequest request) {
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        DmAutoExecJobVO vo = this.approvalControlService.queryExecJobInfo(puid, uid, fo.getTicketId());
        return ResWebDataUtils.buildSuccess(vo);
    }

    @RequestAuth(RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/queryAutoExecProgress", method = RequestMethod.POST)
    public ResWebData<?> queryAutoExecProgress(@Valid @RequestBody DmTicketFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        checkTicketAccess(puid, uid, fo.getTicketId());
        DmAutoExecProgressVO vo = this.approvalControlService.queryExecProgress(puid, uid, fo.getTicketId());
        return ResWebDataUtils.buildSuccess(vo);
    }

    @RequestAuth(RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/queryAutoExecExportFiles", method = RequestMethod.POST)
    public ResWebData<?> queryAutoExecExportFiles(@Valid @RequestBody DmTicketFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        checkTicketAccess(puid, uid, fo.getTicketId());
        DmAutoExecExportFileListVO vo = this.approvalControlService.queryExecExportFiles(puid, uid, fo.getTicketId());
        return ResWebDataUtils.buildSuccess(vo);
    }

    @RequestAuth(level = HIGH, value = RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/downloadAutoExecExportFile", method = RequestMethod.GET)
    public WebAsyncTask<Void> downloadAutoExecExportFile(@RequestParam("fileId") long fileId, @RequestParam(value = "ticketId", required = false) Long ticketId,
                                                         HttpServletRequest request, HttpServletResponse response) {
        return this.ticketExportDownloadService.download(ticketId, fileId, request, response);
    }

    @RequestAuth(RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/queryAutoExecTaskList", method = RequestMethod.POST)
    public ResWebData<?> queryAutoExecTaskList(@Valid @RequestBody DmQueryTaskListFO fo, HttpServletRequest request) {
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        DmPageVO<DmAutoExecTaskVO> result = this.approvalControlService.queryExecTaskList(puid, uid, fo);
        return ResWebDataUtils.buildSuccess(result);
    }

    @RequestAuth(RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/queryAutoExecTaskSql", method = RequestMethod.POST)
    public ResWebData<?> queryAutoExecTaskSql(@Valid @RequestBody DmQueryAutoExecFO fo, HttpServletRequest request) {
        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), fo.getTicketId());
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);
        return ResWebDataUtils.buildSuccess(this.approvalControlService.queryExecTaskSql(puid, uid, fo));
    }

    @RequestAuth(RDP_WORKER_ORDER_READ)
    @RequestMapping(value = "/autoExecLog", method = RequestMethod.POST)
    public ResWebData<?> queryExecLog(@Valid @RequestBody DmQueryExecLogFO fo, HttpServletRequest request) {
        DmExecAutoJobDO job = executionDal.autoJobMapper().selectById(fo.getJobId());
        DmApprovalDO ticket = null;
        if (job != null) {
            ticket = approvalDal.approvalMapper().queryByBizId(job.getDependOnBizId());
        }

        if (ticket == null) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CUSTOM_APPROVAL_NO_PERMISSION.name()));
        }

        checkTicketAccess((String) request.getAttribute(RdpUserService.PUID), (String) request.getAttribute(RdpUserService.UID), ticket.getId());
        if (fo.getTaskId() != null) {
            DmExecAutoTaskDO task = executionDal.autoTaskMapper().selectById(fo.getTaskId());
            if (task == null || !job.getId().equals(task.getAutoExecJobId())) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CUSTOM_APPROVAL_NO_PERMISSION.name()));
            }
        }

        List<DmBizLogVO> result = this.approvalControlService.queryExecLog(fo);
        return ResWebDataUtils.buildSuccess(result);
    }

    @RequestAuth(SecRoleAuthLabel.RDP_ENV_READ)
    @RequestMapping(value = "listTemplates", method = RequestMethod.POST)
    public ResWebData<?> listTemplates(@Valid @RequestBody RdpListApproTemplateFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        String uid = (String) request.getAttribute(RdpUserService.UID);

        List<RdpApproTemplateVO> vos = this.approvalControlService.listTemplates(puid, fo.getApprovalType());
        return ResWebDataUtils.buildSuccess(vos);
    }

    @RequestAuth(SecRoleAuthLabel.RDP_ENV_READ)
    @RequestMapping(value = "approvalType", method = RequestMethod.POST)
    public ResWebData<?> ticketType(HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        List<ApprovalProviderOptionVO> result = this.approvalControlService.listApprovalProviders(puid);
        return ResWebDataUtils.buildSuccess(result);
    }

    //
    // assistant
    //

    @RequestAuth(SecRoleAuthLabel.RDP_ENV_MANAGE)
    @RequestMapping(value = "refreshTemplates", method = RequestMethod.POST)
    public ResWebData<?> refreshTemplates(@Valid @RequestBody RdpListApproTemplateFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);

        List<RdpApproTemplateVO> vos = this.approvalControlService.refreshTemplates(puid, fo.getApprovalType());
        return ResWebDataUtils.buildSuccess(vos);
    }

    @RequestAuth(SecRoleAuthLabel.RDP_ENV_MANAGE)
    @RequestMapping(value = "addTemplate", method = RequestMethod.POST)
    public ResWebData<?> addTemplate(@Valid @RequestBody RdpAddTemplateFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        if (fo.getApprovalType() == null || StringUtils.isBlank(fo.getTemplateUrl())) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nRdpMsgKeys.COMM_BAD_ARG_ERROR.name()));
        }

        this.approvalControlService.addTemplateByUrl(puid, fo.getApprovalType(), fo.getTemplateUrl());
        return ResWebDataUtils.buildSuccess("ok.");
    }

    @RequestAuth(SecRoleAuthLabel.RDP_ENV_MANAGE)
    @RequestMapping(value = "removeTemplate", method = RequestMethod.POST)
    public ResWebData<?> removeTemplate(@Valid @RequestBody RdpRemoveTemplateFO fo, HttpServletRequest request) {
        String puid = (String) request.getAttribute(RdpUserService.PUID);
        if (fo.getApprovalType() == null || StringUtils.isBlank(fo.getTemplateId())) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nRdpMsgKeys.COMM_BAD_ARG_ERROR.name()));
        }

        this.approvalControlService.removeTemplateById(puid, fo.getApprovalType(), fo.getTemplateId());
        return ResWebDataUtils.buildSuccess("ok.");
    }

    private void checkCustomClosePermission(String uid, long ticketId) {
        DmApprovalDO ticket = approvalDal.approvalMapper().queryById(ticketId);
        if (ticket != null && customApprovalService.isCustomApproval(ticket) && !uid.equals(ticket.getOwnerUid()) && !uid.equals(ticket.getPrimaryUid())) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CUSTOM_APPROVAL_NO_PERMISSION.name()));
        }
    }

    private void checkTicketAccess(String puid, String uid, long ticketId) {
        DmApprovalDO ticket = approvalDal.approvalMapper().queryById(ticketId);
        if (ticket == null || ticket.getDeleted() || !puid.equals(ticket.getPrimaryUid())
            || (customApprovalService.isCustomApproval(ticket) && !customApprovalService.canRead(ticket, uid))) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.CUSTOM_APPROVAL_NO_PERMISSION.name()));
        }
    }

    private DmExecAutoJobDO queryAutoExecJob(String puid, String uid, long ticketId) {
        DmAutoExecJobVO job = this.approvalControlService.queryExecJobInfo(puid, uid, ticketId);
        return this.executionDal.autoJobMapper().selectById(job.getId());
    }

    private void checkLevels(DmAddTicketFO fo) {
        DsLevels dsLevels = this.dmDsConfigService.parseLevels(fo.getDbLevels());
        DsConfig dsConfig = this.dmDsConfigService.dsConstantSettings(dsLevels.dsDO().getDataSourceType());
        List<String> group = dsConfig.getCategories().getLevels();
        if (group.contains(UmiTypes.Catalog.getTypeName())) {
            if (fo.getDbLevels().size() < 4) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_CATALOG_OR_SCHEMA_NULL_ERROR.name()));
            }
        } else if (group.contains(UmiTypes.Schema.getTypeName())) {
            if (fo.getDbLevels().size() < 3) {
                throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_SCHEMA_NULL_ERROR.name()));
            }
        }
        // Env + Instance only (e.g. Etcd/Kafka): parseLevels already requires size >= 2
    }
}
