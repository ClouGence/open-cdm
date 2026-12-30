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
package com.clougence.clouddm.console.web.model.vo.ticket;

import java.util.List;

import com.clougence.clouddm.api.console.autoexec.ExportFormat;
import com.clougence.clouddm.api.console.autoexec.SqlTicketPurpose;
import com.clougence.clouddm.component.dataimport.reader.ImportFormat;
import com.clougence.clouddm.console.web.component.approval.model.TicketRuleCheckResult;
import com.clougence.clouddm.platform.dal.model.approval.ApprovalBehavior;
import com.clougence.clouddm.platform.dal.model.approval.SqlContentType;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class DmQueryTicketVO {
    private ImportFormat                importFormat;

    private Long                        id;

    private String                      bizId;

    private String                      gmtCreate;

    private String                      gmtModified;

    private Long                        dataSourceId;

    private SqlContentType              contentType;

    private Long                        attachmentId;

    private String                      attachmentFileName;

    private Long                        attachmentFileSize;

    private List<ApprovalBehavior>      behaviors;

    private Long                        totalCount;

    private String                      description;

    private String                      statusMessage;

    private Long                        expectedAffectedRows;

    private Boolean                     immediately;

    private String                      ticketMessage;

    private boolean                     autoExec;

    private List<TicketRuleCheckResult> checkedList;

    private SqlTicketPurpose            purpose;

    private ExportFormat                exportFormat;
}
