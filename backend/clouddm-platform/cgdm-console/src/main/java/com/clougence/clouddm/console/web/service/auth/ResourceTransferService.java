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
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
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
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.model.auth.AccountType;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;

import jakarta.annotation.Resource;

@Service
public class ResourceTransferService {

    private static final int    MAX_SCRIPT_NAME_LENGTH = 128;

    // Same set as ApprovalStatus.isEndStatus(); ended tickets keep their original applicant as history.
    private static final String TICKET_NOT_ENDED       = "ticket_status NOT IN ('REJECTED', 'FINISHED', 'CLOSED', 'CANCELED', 'FAILED')";

    @Resource
    private AuthDal             authDal;
    @Resource
    private JdbcTemplate        jdbcTemplate;
    @Resource
    private DmAuthServiceForBiz authServiceForBiz;

    public List<ResourceTransferItemVO> list(String puid, String sourceUid) {
        checkSubAccount(puid, authDal.userMapper().queryByUid(sourceUid));
        List<ResourceTransferItemVO> items = new ArrayList<>();
        items.addAll(listItems(ResourceTransferType.SCRIPT, """
                SELECT id, name
                FROM dm_exec_sql_script
                WHERE owner_uid = ? AND status = 'Ready'
                ORDER BY id
                """, sourceUid));
        items.addAll(jdbcTemplate.query("""
                SELECT id, flow_name AS name, flow_status = 'ARCHIVE' AS archived
                FROM dm_change_flow
                WHERE owner_uid = ? AND flow_manager_uid = ? AND flow_status IN ('NORMAL', 'ARCHIVE')
                ORDER BY id
                """, (rs,
                      row) -> new ResourceTransferItemVO(rs.getLong("id"), ResourceTransferType.RELEASE_FLOW, rs.getString("name"), rs.getBoolean("archived")), puid, sourceUid));
        items.addAll(listItems(ResourceTransferType.TICKET, """
                SELECT id, COALESCE(NULLIF(ticket_title, ''), biz_id) AS name
                FROM dm_approval
                WHERE primary_uid = ? AND owner_uid = ? AND deleted = false
                  AND appro_biz IN ('DM_QUERY', 'DM_CHANGE', 'DATA_SOURCE_AUTH')
                  AND %s
                ORDER BY id
                """.formatted(TICKET_NOT_ENDED), puid, sourceUid));
        return items;
    }

    public void checkBeforeDeletion(String puid, String sourceUid) {
        int remaining = list(puid, sourceUid).size();
        if (remaining != 0) {
            throw failure(RESOURCE_TRANSFER_DELETION_BLOCKED, remaining);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public List<ResourceTransferItemVO> transfer(String puid, ResourceTransferFO request) {
        String source = request.sourceUid();
        String target = request.targetUid();
        if (source.equals(target)) {
            throw failure(RESOURCE_TRANSFER_INVALID_ACCOUNT);
        }
        String first = source.compareTo(target) < 0 ? source : target;
        String second = first.equals(source) ? target : source;
        DmAuthUserDO firstUser = authDal.userMapper().lockByUid(first);
        DmAuthUserDO secondUser = authDal.userMapper().lockByUid(second);
        checkSubAccount(puid, firstUser);
        checkSubAccount(puid, secondUser);
        DmAuthUserDO recipient = first.equals(target) ? firstUser : secondUser;
        if (recipient.isDisable() || new HashSet<>(request.items()).size() != request.items().size()) {
            throw failure(RESOURCE_TRANSFER_INVALID_ACCOUNT);
        }

        List<ResourceTransferItemVO> sourceItems = list(puid, source);
        List<ResourceTransferItemVO> transferred = new ArrayList<>(request.items().size());
        for (ResourceTransferItemFO requested : request.items()) {
            ResourceTransferItemVO item = sourceItems.stream()
                .filter(candidate -> candidate.type() == requested.type() && candidate.id() == requested.id())
                .findFirst()
                .orElseThrow(() -> failure(RESOURCE_TRANSFER_CONFLICT));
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
                    updated = jdbcTemplate.update("""
                            UPDATE dm_exec_sql_script
                            SET owner_uid = ?, name = ?, version = version + 1, gmt_modified = CURRENT_TIMESTAMP
                            WHERE id = ? AND owner_uid = ? AND name = ? AND status = 'Ready'
                            """, target, name, item.id(), source, item.name());
                } catch (DuplicateKeyException e) {
                    throw failure(RESOURCE_TRANSFER_CONFLICT);
                }
            }
            // An archived flow can be recovered, so its manager must still be an existing account.
            case RELEASE_FLOW -> updated = jdbcTemplate.update("""
                    UPDATE dm_change_flow
                    SET flow_manager_uid = ?, gmt_modified = CURRENT_TIMESTAMP
                    WHERE id = ? AND owner_uid = ? AND flow_manager_uid = ? AND flow_status IN ('NORMAL', 'ARCHIVE')
                    """, target, item.id(), puid, source);
            // Only the applicant changes; the status, approval progress and analysis results stay untouched.
            case TICKET -> updated = jdbcTemplate.update("""
                    UPDATE dm_approval
                    SET owner_uid = ?, gmt_modified = CURRENT_TIMESTAMP
                    WHERE id = ? AND primary_uid = ? AND owner_uid = ? AND deleted = false
                      AND %s
                    """.formatted(TICKET_NOT_ENDED), target, item.id(), puid, source);
        }
        if (updated != 1) {
            throw failure(RESOURCE_TRANSFER_CONFLICT);
        }
        return new ResourceTransferItemVO(item.id(), item.type(), name, item.archived());
    }

    private String findScriptName(String target, String original) {
        String candidate = original;
        for (int number = 2; scriptNameExists(target, candidate); number++) {
            String suffix = " (" + number + ")";
            int maxPrefix = MAX_SCRIPT_NAME_LENGTH - suffix.length();
            int prefix = Math.min(original.codePointCount(0, original.length()), maxPrefix);
            candidate = original.substring(0, original.offsetByCodePoints(0, prefix)) + suffix;
        }
        return candidate;
    }

    private boolean scriptNameExists(String target, String name) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM dm_exec_sql_script WHERE owner_uid = ? AND name = ?)
                """, Boolean.class, target, name));
    }

    private List<ResourceTransferItemVO> listItems(ResourceTransferType type, String sql, Object... params) {
        return jdbcTemplate.query(sql, (rs, row) -> new ResourceTransferItemVO(rs.getLong("id"), type, rs.getString("name"), false), params);
    }

    // The recipient must already be able to take over the resource; a handover never moves permissions.
    private void checkRecipientRole(String puid, DmAuthUserDO recipient, String roleLabel, I18nRdpMsgKeys missingRole) {
        if (authServiceForBiz.checkRoleAuthWithoutError(puid, recipient.getUid(), roleLabel)) {
            return;
        }
        String accountName = StringUtils.defaultIfBlank(recipient.getUsername(), recipient.getAccount());
        throw failure(missingRole, accountName);
    }

    private void checkSubAccount(String puid, DmAuthUserDO user) {
        DmAuthUserDO primary = authDal.userMapper().queryByUid(puid);
        if (primary == null || user == null || user.getAccountType() != AccountType.SUB_ACCOUNT || !Objects.equals(primary.getId(), user.getParentId())) {
            throw failure(RESOURCE_TRANSFER_INVALID_ACCOUNT);
        }
    }

    private ErrorMessageException failure(I18nRdpMsgKeys key, Object... params) {
        return new ErrorMessageException(DmI18nUtils.getMessage(key.name(), params));
    }
}
