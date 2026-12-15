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
package com.clougence.clouddm.console.web.component.approval.model;

import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.platform.dal.model.approval.ApprovalBehavior;
import com.clougence.utils.ExceptionUtils;
import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Getter
@Setter
public class ApprovalAnalysisStateMO {
    public static final String          TYPE_SQL_RECOGNITION   = "SQL_RECOGNITION";
    public static final String          TYPE_BEHAVIOR_ANALYSIS = "BEHAVIOR_ANALYSIS";
    public static final String          TYPE_SECURITY_RULE     = "SECURITY_RULE";
    public static final String          TYPE_DML_EXPLAIN       = "DML_EXPLAIN";
    public static final String          TYPE_AI_ANALYSIS       = "AI_ANALYSIS";
    public static final String          STATUS_INIT            = "INIT";
    public static final String          STATUS_RUNNING         = "RUNNING";
    public static final String          STATUS_FINISHED        = "FINISHED";
    public static final String          STATUS_FAILED          = "FAILED";
    public static final String          PHASE_PREPARING        = "PREPARING";
    public static final String          PHASE_ANALYZING        = "ANALYZING";

    private static final Pattern        SESSION_LIMIT          = Pattern.compile("(?:^|IllegalStateException: )(exceed session max pool size: (\\d+))$");
    private static final Pattern        SQL_FILE_FAILURE       = Pattern.compile("consume approval SQL file failed, approvalId: (\\d+)");

    private String                      analysisType;
    private String                      runId;
    private Integer                     displayOrder;
    private String                      analysisStatus;
    private String                      analysisPhase;
    private Long                        startTimeUtc;
    private Long                        finishTimeUtc;
    private Long                        processedCount;
    private Long                        processedBytes;
    private Long                        totalBytes;
    private String                      errorMessage;
    private Long                        totalCount;
    // SQL recognition
    private Map<String, Long>           statementTypeCounts;
    // Behavior analysis
    private Long                        behaviorCount;
    private List<ApprovalBehavior>      behaviors;
    // Security rule
    private List<TicketRuleCheckResult> checkedInfo;
    // DML explain
    private Long                        dmlStatementCount;
    private Long                        executedExplainCount;
    private Long                        skippedBySizeLimit;
    private Long                        skippedByCountLimit;
    private Long                        failedExplainCount;
    private List<SqlExplainResultMO>    explainResults;
    // AI analysis
    private Long                        aiAnalyzedStatements;
    private List<AiFindingMO>           aiFindings;

    public void recordFailure(Exception error) {
        // Standalone keeps the cause chain. A remote worker may only return the exception text.
        Throwable cause = ExceptionUtils.getRootCause(error);
        String message = cause.getMessage();
        if (message != null) {
            Matcher limit = SESSION_LIMIT.matcher(message);
            if (limit.find()) {
                this.errorMessage = limit.group(1);
                return;
            }
        }
        this.errorMessage = error.getMessage();
    }

    public String displayErrorMessage() {
        if (this.errorMessage == null) {
            return null;
        }

        Matcher limit = SESSION_LIMIT.matcher(this.errorMessage);
        if (limit.find()) {
            return DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_ANALYSIS_SESSION_LIMIT, limit.group(2));
        }

        Matcher failure = SQL_FILE_FAILURE.matcher(this.errorMessage);
        if (failure.matches()) {
            return DmI18nUtils.getMessage(I18nDmMsgKeys.TICKET_SQL_ANALYSIS_FAILED, failure.group(1));
        }
        return this.errorMessage;
    }

    public ApprovalAnalysisStateMO(){
    }

    public ApprovalAnalysisStateMO(String analysisType){
        this.analysisType = analysisType;
        this.analysisStatus = STATUS_INIT;
    }

    public ApprovalAnalysisStateMO(String analysisType, int displayOrder){
        this(analysisType);
        this.displayOrder = displayOrder;
    }
}
