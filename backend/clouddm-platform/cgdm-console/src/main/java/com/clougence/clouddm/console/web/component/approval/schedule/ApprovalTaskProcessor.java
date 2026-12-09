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
package com.clougence.clouddm.console.web.component.approval.schedule;

import java.util.*;
import java.util.concurrent.TimeUnit;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.clougence.clouddm.console.web.component.approval.*;
import com.clougence.clouddm.console.web.component.approval.impl.ApprovalProviderServiceImpl;
import com.clougence.clouddm.console.web.component.approval.model.ApprovalAnalysisStateMO;
import com.clougence.clouddm.console.web.component.approval.model.ApprovalStageMO;
import com.clougence.clouddm.console.web.component.cicd.ImSenderService;
import com.clougence.clouddm.console.web.component.config.RootUserConfig;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.global.i18n.I18nRdpMsgKeys;
import com.clougence.clouddm.console.web.model.vo.PrimaryUserVO;
import com.clougence.clouddm.platform.dal.access.ApprovalDal;
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.model.approval.*;
import com.clougence.clouddm.platform.dal.model.auth.AccountType;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthRoleDO;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.auth.RsAuthPersonObj;
import com.clougence.clouddm.platform.dal.model.system.DmSysUserConfDO;
import com.clougence.clouddm.sdk.security.auth.def.SecDataAuthLabel;
import com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.JsonUtils;
import com.clougence.utils.NumberUtils;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

/**
 *    // PRE_INIT_WAIT  -> PRE_INIT_RUN -> WAIT_APPROVAL
 *    // WAIT_APPROVAL  -> [WAIT_APPROVAL \ WAIT_CONFIRM \ REJECTED]
 *    // WAIT_CONFIRM   -> [WAIT_EXEC \ REJECTED \ FINISHED]
 *    //  -- TicketService.confirmTicket
 *
 *    // WAIT_EXEC      -> RUNNING
 *    // RUNNING        -> [EXEC_FAIL \ FINISHED]
 *    // EXEC_FAIL      -> [WAIT_EXEC \ CLOSED \ CANCELED]
 *    //  -- TicketService.retryTicket    WAIT_EXEC
 *    //  -- TicketService.deleteTicket   CLOSED and delete
 *    //  -- TicketService.closeTicket    CLOSED
 *    //  -- TicketService.cancelTicket   CANCELED
 *
 * @author Ekko
 * @date 2024/5/7 14:25
*/
@Slf4j
@Service
public class ApprovalTaskProcessor {

    @Resource
    private SystemDal                               systemDal;
    @Resource
    private AuthDal                                 authDal;
    @Resource
    private ApprovalDal                             approvalDal;
    @Resource
    private ApprovalProviderServiceImpl             approvalProviderService;
    @Resource
    private ImSenderService                         imSenderService;
    @Resource
    private ApprovalPreInitService                  preInitService;
    @Resource
    private ApprovalFlowService                     approvalFlowService;
    @Resource
    private ApprovalStateService                    approvalStateService;
    @Resource
    private ApprovalPersonService                   approvalPersonService;
    @Resource
    private CustomApprovalService                   customApprovalService;
    @Resource
    private PlatformTransactionManager              txManager;
    private final Map<ApprovalBiz, ApprovalHandler> approvalHandlers;

    public ApprovalTaskProcessor(List<ApprovalHandler> handlers){
        this.approvalHandlers = new EnumMap<>(ApprovalBiz.class);
        for (ApprovalHandler approvalHandler : handlers) {
            ApprovalBiz type = approvalHandler.handleType();
            if (this.approvalHandlers.putIfAbsent(type, approvalHandler) != null) {
                throw new IllegalStateException("ApprovalHandler about " + type + " already exists");
            }
        }
    }

    // PRE_INIT_WAIT -> PRE_INIT_RUN
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public boolean preparePreInit(long ticketId) {
        DmApprovalDO approvalDO = this.approvalDal.approvalMapper().selectByIdForUpdate(ticketId);
        if (approvalDO == null || approvalDO.getTicketStatus() != ApprovalStatus.PRE_INIT_WAIT) {
            return false;
        }

        DmApprovalProcessDO processDO = this.approvalDal.processMapper().queryByStage(ticketId, ApprovalStage.EXPLAIN);
        if (!approvalDO.hasFeature(ApprovalFeature.PRE_INIT)) {
            if (processDO != null) {
                this.approvalStateService.updateProcessStatus(ticketId, ApprovalStage.EXPLAIN, ApprovalProcessStatus.FINISH, null);
            }

            this.approvalStateService.updateApprovalStatus(ticketId, ApprovalStatus.WAIT_APPROVAL, DmI18nUtils.getMessage(I18nRdpMsgKeys.TICKET_STATUS_WAIT_APPROVAL.name()));
            this.customApprovalService.startApproval(ticketId);
            return false;
        }

        if (processDO == null) {
            throw new IllegalStateException("EXPLAIN process not found, ticketId=" + ticketId);
        }

        this.approvalStateService.initializeAnalysisActivities(ticketId, this.preInitService.initialStates(approvalDO));

        this.approvalStateService.updateApprovalStatus(ticketId, ApprovalStatus.PRE_INIT_RUN, DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_STATUS_WAIT_EXPLAIN.name()));
        return true;
    }

    public void submitPreInitChildren(DmApprovalDO approvalDO, ApprovalTaskSubmitter taskSubmitter) {
        this.preInitService.process(approvalDO, taskSubmitter, this::processPreInitRun);
    }

    //

    // Direct callback from a completed child, also used as a low-frequency scheduler fallback.
    public void processPreInitRun(long ticketId) {
        TransactionTemplate transaction = new TransactionTemplate(this.txManager);
        transaction.executeWithoutResult(status -> {
            DmApprovalDO approvalDO = this.approvalDal.approvalMapper().selectByIdForUpdate(ticketId);
            if (approvalDO == null || approvalDO.getTicketStatus() != ApprovalStatus.PRE_INIT_RUN) {
                return;
            }

            DmApprovalProcessDO processDO = this.approvalDal.processMapper().queryByStage(ticketId, ApprovalStage.EXPLAIN);
            if (processDO == null) {
                throw new IllegalStateException("EXPLAIN process not found, ticketId=" + ticketId);
            }

            List<DmApprovalProcessActivityDO> activities = this.approvalDal.activityMapper().queryByTicketId(ticketId);
            boolean hasAnalysis = false;
            boolean hasInit = false;
            boolean failed = false;
            String failureMessage = null;
            for (DmApprovalProcessActivityDO activity : activities) {
                if (!processDO.getId().equals(activity.getProcessId()) || activity.getTaskStatus() == null
                    || ApprovalAnalysisStateMO.TYPE_SQL_RECOGNITION.equals(activity.getActivityId())) {
                    continue;
                }

                hasAnalysis = true;
                if (ApprovalAnalysisStateMO.STATUS_INIT.equals(activity.getTaskStatus())) {
                    hasInit = true;
                    continue;
                }

                if (!ApprovalAnalysisStateMO.STATUS_FINISHED.equals(activity.getTaskStatus()) && !ApprovalAnalysisStateMO.STATUS_FAILED.equals(activity.getTaskStatus())) {
                    return;
                }

                if (ApprovalAnalysisStateMO.STATUS_FAILED.equals(activity.getTaskStatus()) && this.preInitService.isBlocking(activity.getActivityId())) {
                    failed = true;
                    if (StringUtils.isBlank(failureMessage) && StringUtils.isNotBlank(activity.getContext())) {
                        ApprovalAnalysisStateMO analysis = JsonUtils.toObj(activity.getContext(), ApprovalAnalysisStateMO.class);
                        failureMessage = analysis.getErrorMessage();
                    }
                }
            }

            if (!hasAnalysis) {
                return;
            }

            if (failed) {
                if (StringUtils.isBlank(failureMessage)) {
                    failureMessage = DmI18nUtils.getMessage(I18nRdpMsgKeys.TICKET_STATUS_EXPLAIN_FAILED_MESSAGE.name());
                }

                this.approvalFlowService.failTicket(ticketId, failureMessage, approvalDO.getPrimaryUid());
                return;
            }

            if (hasInit) {
                return;
            }

            this.approvalStateService.updateProcessStatus(ticketId, ApprovalStage.EXPLAIN, ApprovalProcessStatus.FINISH, null);
            this.approvalStateService.updateApprovalStatus(ticketId, ApprovalStatus.WAIT_APPROVAL, DmI18nUtils.getMessage(I18nRdpMsgKeys.TICKET_STATUS_WAIT_APPROVAL.name()));
            this.customApprovalService.startApproval(ticketId);
        });
    }

    // WAIT_APPROVAL -> [WAIT_APPROVAL \ WAIT_CONFIRM \ REJECTED]
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void processWaitApproval(DmApprovalDO approvalDO) {
        long ticketId = approvalDO.getId();
        DmApprovalProcessDO processDO = this.approvalDal.processMapper().queryByStage(ticketId, ApprovalStage.APPROVAL);
        if (approvalDO.getApproType() != ApprovalType.Internal) {
            if (StringUtils.isEmpty(approvalDO.getApproIdentity())) {
                // avoid create multiple approval processes in multiple consoles
                DmApprovalDO ticketDO = approvalDal.approvalMapper().selectByIdForUpdate(approvalDO.getId());
                if (StringUtils.isEmpty(ticketDO.getApproIdentity())) {
                    approvalHandler(approvalDO.getApproBiz()).createApproval(ticketDO.getId(), imSenderService);
                }
            }

            getLastInfoIfNecessary(processDO, approvalDO);
        }

    }

    private void getLastInfoIfNecessary(DmApprovalProcessDO processDO, DmApprovalDO ticketDO) {
        long last = processDO.getGmtModified().getTime();
        long now = new Date().getTime();
        long timeInterval = now - last;
        long diff = TimeUnit.SECONDS.convert(timeInterval, TimeUnit.MILLISECONDS);
        long intervalTime;
        DmSysUserConfDO configDO = systemDal.userConfMapper().queryByUidAndConfigName(ticketDO.getPrimaryUid(), RootUserConfig.Fields.updateApprovalStatusIntervalTime);
        if (configDO == null || !NumberUtils.isNumber(configDO.getConfigValue())) {
            // one day
            intervalTime = 60 * 60 * 24;
        } else {
            intervalTime = Long.parseLong(configDO.getConfigValue());
            // if intervalTime <=0 not actively get last info
            if (intervalTime <= 0) {
                return;
            }
        }

        if (diff > intervalTime) {
            approvalProviderService.refreshApprovalStatus(ticketDO.getId());
        }
    }

    // WAIT_CONFIRM -> [WAIT_EXEC \ REJECTED \ FINISHED]
    //  -- TicketService.confirmTicket
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void processWaitConfirm(DmApprovalDO approvalDO) {
        DmApprovalDO ticketDO = approvalDal.approvalMapper().selectByIdForUpdate(approvalDO.getId());
        if (ticketDO == null || ticketDO.getTicketStatus() != ApprovalStatus.WAIT_CONFIRM) {
            return;
        }

        if (customApprovalService.isCustomApproval(ticketDO)) {
            return;
        }

        List<PrimaryUserVO> primaryUserVOS = queryOrderExecPerson(ticketDO);
        updatePerson(primaryUserVOS, ticketDO, ApprovalStage.CONFIRM);
    }

    private List<PrimaryUserVO> queryOrderExecPerson(DmApprovalDO ticketDO) {
        List<PrimaryUserVO> userVOS = new ArrayList<>();

        // add primary account
        DmAuthUserDO parentUserDO = this.authDal.userMapper().queryByUid(ticketDO.getPrimaryUid());
        PrimaryUserVO primaryUserVO = new PrimaryUserVO();
        primaryUserVO.setUid(ticketDO.getPrimaryUid());
        primaryUserVO.setUsername(parentUserDO.getUsername());
        userVOS.add(primaryUserVO);

        // user self
        DmAuthUserDO rdpUserDO = this.authDal.userMapper().queryByUid(ticketDO.getOwnerUid());
        if (rdpUserDO != null) {
            DmAuthRoleDO rdpRoleDO = authDal.roleMapper().selectById(rdpUserDO.getRoleId());
            if (rdpRoleDO.getRoleAuthLabels().contains(SecRoleAuthLabel.RDP_WORKER_ORDER_EXECUTE)) {
                PrimaryUserVO vo = new PrimaryUserVO();
                vo.setUid(rdpUserDO.getUid());
                vo.setUsername(rdpUserDO.getUsername());
                userVOS.add(vo);
            }
        }

        // add sub account who have auth to approval ticket and manger datasource
        List<RsAuthPersonObj> personDOS = this.authDal.userMapper().queryAuthApproPerson(AccountType.SUB_ACCOUNT, parentUserDO.getId());

        for (RsAuthPersonObj personDO : personDOS) {
            List<String> roleAuthLabels = personDO.getRoleAuthLabels();
            List<String> resAuthLabel = personDO.getResAuthLabel();
            if (CollectionUtils.isNotEmpty(roleAuthLabels) //
                && CollectionUtils.isNotEmpty(resAuthLabel) //
                && roleAuthLabels.contains(SecRoleAuthLabel.RDP_WORKER_ORDER_EXECUTE) //
                && resAuthLabel.contains(SecDataAuthLabel.DM_DAUTH_TICKET) && personDO.getResId().equals(ticketDO.getBindDsId())) //
            {
                PrimaryUserVO primaryUserVO2 = new PrimaryUserVO();
                primaryUserVO2.setUid(personDO.getUid());
                primaryUserVO2.setUsername(personDO.getUsername());
                userVOS.add(primaryUserVO2);
            }
        }

        return new ArrayList<>(new LinkedHashSet<>(userVOS));
    }

    // WAIT_EXEC -> [RUNNING \ FINISHED]
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void processWaitExec(DmApprovalDO approvalDO) {
        approvalHandler(approvalDO.getApproBiz()).executeTicket(approvalDO.getId(), approvalDO.getApproBiz(), imSenderService);
    }

    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void processReject(DmApprovalDO approvalDO) {
        long ticketId = approvalDO.getId();
        if (approvalDO.getTicketStatus() == ApprovalStatus.REJECTED) {
            this.approvalStateService.updateProcessStatus(ticketId, ApprovalStage.CONFIRM, ApprovalProcessStatus.REJECT, null);
            this.approvalStateService.updateProcessStatus(ticketId, ApprovalStage.EXECUTION, ApprovalProcessStatus.REJECT, null);
        }
    }

    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void processFailed(DmApprovalDO approvalDO) {
        long ticketId = approvalDO.getId();
        if (approvalDO.getTicketStatus() == ApprovalStatus.WAIT_APPROVAL) {
            this.approvalStateService.updateProcessStatus(ticketId, ApprovalStage.CONFIRM, ApprovalProcessStatus.FAIL, null);
            this.approvalStateService.updateProcessStatus(ticketId, ApprovalStage.EXECUTION, ApprovalProcessStatus.FAIL, null);
            this.approvalStateService.updateProcessStatus(ticketId, ApprovalStage.APPROVAL, ApprovalProcessStatus.FAIL, null);
        }
    }

    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void processCanceled(DmApprovalDO approvalDO) {
        long ticketId = approvalDO.getId();
        if (approvalDO.getTicketStatus() == ApprovalStatus.CANCELED) {
            this.approvalStateService.updateProcessStatus(ticketId, ApprovalStage.CONFIRM, ApprovalProcessStatus.CLOSED, null);
            this.approvalStateService.updateProcessStatus(ticketId, ApprovalStage.EXECUTION, ApprovalProcessStatus.CLOSED, null);
        }
    }

    // RUNNING -> [RUNNING \ EXEC_FAIL \ FINISHED]
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public void processRunningCheck(DmApprovalDO approvalDO) {
        //List<PrimaryUserVO> primaryUserVOS = queryOrderExecPerson(approvalDO);
        //updatePerson(primaryUserVOS, approvalDO, ApprovalStage.CONFIRM);
        approvalHandler(approvalDO.getApproBiz()).runningCheck(approvalDO.getId(), approvalDO.getApproBiz(), imSenderService);
    }

    private ApprovalHandler approvalHandler(ApprovalBiz approvalBiz) {
        ApprovalHandler approvalHandler = this.approvalHandlers.get(approvalBiz);
        if (approvalHandler == null) {
            throw new IllegalStateException("ApprovalHandler about " + approvalBiz + " does not exist");
        }
        return approvalHandler;
    }

    private void updatePerson(List<PrimaryUserVO> primaryUserVOS, DmApprovalDO ticketDO, ApprovalStage rdpTicketStage) {
        List<String> personName = this.approvalPersonService.replacePersons(ticketDO, primaryUserVOS);

        DmApprovalProcessDO processDO = this.approvalDal.processMapper().queryByStage(ticketDO.getId(), rdpTicketStage);
        ApprovalStageMO mo = new ApprovalStageMO();
        if (StringUtils.isNotBlank(processDO.getStageContext())) {
            mo = JsonUtils.toObj(processDO.getStageContext(), ApprovalStageMO.class);
        }

        if (mo.getExecUserName() != null && new HashSet<>(mo.getExecUserName()).equals(new HashSet<>(personName))) {
            return;
        }

        mo.setExecUserName(personName);
        this.approvalDal.processMapper().updateContextById(processDO.getId(), JsonUtils.toJson(mo));
    }
}
