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
package com.clougence.clouddm.platform.dal.mapper.approval;

import java.util.Collection;
import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.clougence.clouddm.platform.dal.model.approval.ApprovalBiz;
import com.clougence.clouddm.platform.dal.model.approval.ApprovalStatus;
import com.clougence.clouddm.platform.dal.model.approval.ArgApprovalQueryObj;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;

/**
 * @author Ekko
 * @date 2024/5/13 14:43
*/
public interface DmApprovalMapper extends BaseMapper<DmApprovalDO> {

    void updateStatusByEnum(@Param("ticketId") long ticketId, @Param("ticketStatus") ApprovalStatus ticketStatus, @Param("statusMessage") String statusMessage);

    IPage<DmApprovalDO> listTicketByConditionAndPage(Page page, @Param("ticketQuery") ArgApprovalQueryObj ticketQueryObject, @Param("puid") String puid);

    IPage<DmApprovalDO> listConfirmTicketByConditionAndPage(Page page, @Param("ticketQuery") ArgApprovalQueryObj ticketQueryObject);

    IPage<DmApprovalDO> listAuthTicketByConditionAndPage(Page page, @Param("ticketQuery") ArgApprovalQueryObj ticketQueryObject);

    DmApprovalDO queryByBizId(@Param("bizId") String bizId);

    DmApprovalDO queryByBizIdWithoutRawSql(@Param("bizId") String bizId);

    List<DmApprovalDO> listBackupTickets(@Param("primaryUid") String primaryUid, @Param("ownerUid") String ownerUid, @Param("keyword") String keyword);

    List<DmApprovalDO> queryTicketInfoByIds(@Param("ids") Collection<Long> ids);

    DmApprovalDO queryById(@Param("id") Long id);

    DmApprovalDO queryByApproIdentity(@Param("approIdentity") String approIdentity, @Param("type") String type, @Param("puid") String puid);

    long queryScheduleUpperId();

    List<Long> listScheduleTicketIds(@Param("afterId") long afterId, @Param("upperId") long upperId, @Param("idle") boolean idle, @Param("limit") int limit);

    DmApprovalDO queryScheduleInfo(@Param("id") long id);

    DmApprovalDO selectByIdForUpdate(@Param("ticketId") Long ticketId);

    void updateThirdApprovalInfo(@Param("ticketId") Long ticketId, @Param("approvalIdentity") String approvalIdentity, @Param("url") String url);

    void updateComment(@Param("ticketId") Long ticketId, @Param("comment") String comment);

    void updateTicketInfo(@Param("ticketId") Long ticketId, @Param("ticketInfo") String ticketInfo);

    void updateExpectedAffectedRows(@Param("ticketId") Long ticketId, @Param("expectedAffectedRows") Long expectedAffectedRows);

    long countActiveByTemplate(@Param("primaryUid") String primaryUid, @Param("identity") String identity, @Param("approvalType") String approvalType,
                               @Param("terminalStatuses") List<String> terminalStatuses);

    boolean existsActiveByDataSource(@Param("primaryUid") String primaryUid, @Param("dataSourceId") long dataSourceId, @Param("terminalStatuses") List<String> terminalStatuses);

    List<DmApprovalDO> listCustomTickets(@Param("primaryUid") String primaryUid, @Param("pendingOnly") boolean pendingOnly);

    List<DmApprovalDO> listPendingByBizIds(@Param("primaryUid") String primaryUid, @Param("bizIds") List<String> bizIds);

    List<DmApprovalDO> listUnendedByApplicant(@Param("primaryUid") String primaryUid, @Param("ownerUid") String ownerUid, @Param("bizList") List<ApprovalBiz> bizList,
                                              @Param("terminalStatuses") List<String> terminalStatuses);

    int transferApplicant(@Param("primaryUid") String primaryUid, @Param("ticketId") long ticketId, @Param("sourceUid") String sourceUid, @Param("targetUid") String targetUid,
                          @Param("terminalStatuses") List<String> terminalStatuses);
}
