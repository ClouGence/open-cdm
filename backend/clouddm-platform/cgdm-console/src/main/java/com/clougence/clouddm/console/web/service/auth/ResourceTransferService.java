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
package com.clougence.clouddm.console.web.service.auth;

import static com.clougence.clouddm.console.web.global.i18n.I18nRdpMsgKeys.RESOURCE_TRANSFER_CONFLICT;
import static com.clougence.clouddm.console.web.global.i18n.I18nRdpMsgKeys.RESOURCE_TRANSFER_DELETION_BLOCKED;
import static com.clougence.clouddm.console.web.global.i18n.I18nRdpMsgKeys.RESOURCE_TRANSFER_FLOW_ROLE_MISSING;
import static com.clougence.clouddm.console.web.global.i18n.I18nRdpMsgKeys.RESOURCE_TRANSFER_INVALID_ACCOUNT;
import static com.clougence.clouddm.console.web.global.i18n.I18nRdpMsgKeys.RESOURCE_TRANSFER_TICKET_ROLE_MISSING;
import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.DM_CICD_FLOW_READ;
import static com.clougence.clouddm.sdk.security.auth.def.SecRoleAuthLabel.RDP_WORKER_ORDER_REQUEST;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.console.web.component.auth.DmAuthServiceForBiz;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nRdpMsgKeys;
import com.clougence.clouddm.console.web.model.fo.user.ResourceTransferFO;
import com.clougence.clouddm.console.web.model.fo.user.ResourceTransferItemFO;
import com.clougence.clouddm.console.web.model.vo.ResourceTransferItemVO;
import com.clougence.clouddm.console.web.model.vo.ResourceTransferType;
import com.clougence.clouddm.platform.dal.access.ApprovalDal;
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.access.ChangeFlowDal;
import com.clougence.clouddm.platform.dal.access.ExecutionDal;
import com.clougence.clouddm.platform.dal.model.approval.ApprovalBiz;
import com.clougence.clouddm.platform.dal.model.approval.ApprovalStatus;
import com.clougence.clouddm.platform.dal.model.auth.AccountType;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.cicd.ChangeFlowStatus;
import com.clougence.clouddm.platform.dal.model.cicd.DmChangeFlowDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecSqlScriptDO;

import jakarta.annotation.Resource;

@Service
public class ResourceTransferService {

    private static final int               MAX_SCRIPT_NAME_LENGTH  = 128;

    // Ended tickets keep their original applicant as history.
    private static final List<String>      TICKET_END_STATUSES     = Arrays.stream(ApprovalStatus.values()).filter(ApprovalStatus::isEndStatus).map(Enum::name).toList();

    private static final List<ApprovalBiz> TRANSFERABLE_TICKET_BIZ = List.of(ApprovalBiz.DM_QUERY, ApprovalBiz.DM_CHANGE, ApprovalBiz.DATA_SOURCE_AUTH);

    @Resource
    private AuthDal                        authDal;
    @Resource
    private ExecutionDal                   executionDal;
    @Resource
    private ChangeFlowDal                  changeFlowDal;
    @Resource
    private ApprovalDal                    approvalDal;
    @Resource
    private DmAuthServiceForBiz            authServiceForBiz;

    public List<ResourceTransferItemVO> list(String puid, String sourceUid) {
        checkSubAccount(puid, authDal.userMapper().queryByUid(sourceUid));
        List<ResourceTransferItemVO> items = new ArrayList<>();
        for (DmExecSqlScriptDO script : executionDal.sqlScriptMapper().listReadySummaries(sourceUid)) {
            items.add(new ResourceTransferItemVO(script.getId(), ResourceTransferType.SCRIPT, script.getName(), false));
        }
        for (DmChangeFlowDO flow : changeFlowDal.flowMapper().listByManager(puid, sourceUid)) {
            items.add(new ResourceTransferItemVO(flow.getId(), ResourceTransferType.RELEASE_FLOW, flow.getFlowName(), flow.getFlowStatus() == ChangeFlowStatus.ARCHIVE));
        }
        for (DmApprovalDO ticket : approvalDal.approvalMapper().listUnendedByApplicant(puid, sourceUid, TRANSFERABLE_TICKET_BIZ, TICKET_END_STATUSES)) {
            items.add(new ResourceTransferItemVO(ticket.getId(), ResourceTransferType.TICKET, StringUtils.defaultIfEmpty(ticket.getTicketTitle(), ticket.getBizId()), false));
        }
        return items;
    }

    public void checkBeforeDeletion(String puid, String sourceUid) {
        int remaining = list(puid, sourceUid).size();
        if (remaining != 0) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(RESOURCE_TRANSFER_DELETION_BLOCKED.name(), remaining));
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public List<ResourceTransferItemVO> transfer(String puid, ResourceTransferFO request) {
        String source = request.sourceUid();
        String target = request.targetUid();
        if (source.equals(target)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(RESOURCE_TRANSFER_INVALID_ACCOUNT.name()));
        }
        String first = source.compareTo(target) < 0 ? source : target;
        String second = first.equals(source) ? target : source;
        DmAuthUserDO firstUser = authDal.userMapper().lockByUid(first);
        DmAuthUserDO secondUser = authDal.userMapper().lockByUid(second);
        checkSubAccount(puid, firstUser);
        checkSubAccount(puid, secondUser);
        DmAuthUserDO recipient = first.equals(target) ? firstUser : secondUser;
        if (recipient.isDisable() || new HashSet<>(request.items()).size() != request.items().size()) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(RESOURCE_TRANSFER_INVALID_ACCOUNT.name()));
        }

        List<ResourceTransferItemVO> sourceItems = list(puid, source);
        List<ResourceTransferItemVO> transferred = new ArrayList<>(request.items().size());
        for (ResourceTransferItemFO requested : request.items()) {
            ResourceTransferItemVO item = sourceItems.stream()
                .filter(candidate -> candidate.type() == requested.type() && candidate.id() == requested.id())
                .findFirst()
                .orElseThrow(() -> new ErrorMessageException(DmI18nUtils.getMessage(RESOURCE_TRANSFER_CONFLICT.name())));
            if (item.type() == ResourceTransferType.RELEASE_FLOW) {
                checkRecipientRole(puid, recipient, DM_CICD_FLOW_READ, RESOURCE_TRANSFER_FLOW_ROLE_MISSING);
            }
            if (item.type() == ResourceTransferType.TICKET) {
                checkRecipientRole(puid, recipient, RDP_WORKER_ORDER_REQUEST, RESOURCE_TRANSFER_TICKET_ROLE_MISSING);
            }
            transferred.add(transferItem(puid, source, target, item));
        }
        return transferred;
    }

    private ResourceTransferItemVO transferItem(String puid, String source, String target, ResourceTransferItemVO item) {
        String name = item.name();
        int updated = 0;
        switch (item.type()) {
            case SCRIPT -> {
                name = findScriptName(target, name);
                try {
                    updated = executionDal.sqlScriptMapper().transferOwner(item.id(), source, item.name(), target, name);
                } catch (DuplicateKeyException e) {
                    throw new ErrorMessageException(DmI18nUtils.getMessage(RESOURCE_TRANSFER_CONFLICT.name()));
                }
            }
            // An archived flow can be recovered, so its manager must still be an existing account.
            case RELEASE_FLOW -> updated = changeFlowDal.flowMapper().transferManager(puid, item.id(), source, target);
            // Only the applicant changes; the status, approval progress and analysis results stay untouched.
            case TICKET -> updated = approvalDal.approvalMapper().transferApplicant(puid, item.id(), source, target, TICKET_END_STATUSES);
        }
        if (updated != 1) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(RESOURCE_TRANSFER_CONFLICT.name()));
        }
        return new ResourceTransferItemVO(item.id(), item.type(), name, item.archived());
    }

    private String findScriptName(String target, String original) {
        String candidate = original;
        for (int number = 2; executionDal.sqlScriptMapper().queryIdByOwnerAndName(target, candidate) != null; number++) {
            String suffix = " (" + number + ")";
            int maxPrefix = MAX_SCRIPT_NAME_LENGTH - suffix.length();
            int prefix = Math.min(original.codePointCount(0, original.length()), maxPrefix);
            candidate = original.substring(0, original.offsetByCodePoints(0, prefix)) + suffix;
        }
        return candidate;
    }

    // The recipient must already be able to take over the resource; a handover never moves permissions.
    private void checkRecipientRole(String puid, DmAuthUserDO recipient, String roleLabel, I18nRdpMsgKeys missingRole) {
        if (authServiceForBiz.checkRoleAuthWithoutError(puid, recipient.getUid(), roleLabel)) {
            return;
        }
        String accountName = StringUtils.defaultIfBlank(recipient.getUsername(), recipient.getAccount());
        throw new ErrorMessageException(DmI18nUtils.getMessage(missingRole.name(), accountName));
    }

    private void checkSubAccount(String puid, DmAuthUserDO user) {
        DmAuthUserDO primary = authDal.userMapper().queryByUid(puid);
        if (primary == null || user == null || user.getAccountType() != AccountType.SUB_ACCOUNT || !Objects.equals(primary.getId(), user.getParentId())) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(RESOURCE_TRANSFER_INVALID_ACCOUNT.name()));
        }
    }
}
