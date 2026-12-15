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
package com.clougence.clouddm.console.web.component.approval.handler;

import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.common.exception.SessionLimitException;
import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.console.web.component.approval.PreInitHandler;
import com.clougence.clouddm.console.web.component.approval.model.*;
import com.clougence.clouddm.console.web.component.approval.schedule.ApprovalPreInitService;
import com.clougence.clouddm.console.web.component.config.UserConfigService;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsLevels;
import com.clougence.clouddm.console.web.model.vo.ticket.RdpTicketActivityVO;
import com.clougence.clouddm.console.web.service.ai.tool.AiTicketAnalysisTool;
import com.clougence.clouddm.console.web.util.RdpConvertUtils;
import com.clougence.clouddm.ds.ai.ChatFinishReason;
import com.clougence.clouddm.ds.ai.ChatResponse;
import com.clougence.clouddm.ds.ai.ChatToolCall;
import com.clougence.clouddm.platform.dal.access.ApprovalDal;
import com.clougence.clouddm.platform.dal.mapper.approval.DmApprovalProcessActivityMapper;
import com.clougence.clouddm.platform.dal.mapper.approval.DmApprovalProcessMapper;
import com.clougence.clouddm.platform.dal.model.approval.*;
import com.clougence.clouddm.sdk.execute.explain.ExplainPlan;
import com.clougence.clouddm.sdk.execute.explain.ExplainPlanNode;
import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorAction;
import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorObject;
import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorRelation;
import com.clougence.clouddm.sdk.sql.analysis.behavior.TargetType;
import com.clougence.utils.JsonUtils;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.util.*;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class AiAnalysisPreInitHandlerTest {

    @Test
    public void ticketAnalysisTool_parsesToolCallResponse() {
        String args = """
                {
                  "findings": [
                    {
                      "statementIndex": 1,
                      "statementStartLine": 3,
                      "severity": "HIGH",
                      "category": "PERFORMANCE",
                      "title": "Unindexed UPDATE on orders",
                      "reason": "Updating by unindexed status scans the full table and holds wide locks.",
                      "suggestion": "Add index on status column.",
                      "suggestedSql": "CREATE INDEX idx_orders_status ON shop.orders (status);"
                    }
                  ]
                }
                """;
        ChatToolCall call = new ChatToolCall("call-1", AiTicketAnalysisTool.TOOL_SUBMIT_TICKET_ANALYSIS, args);
        ChatResponse response = new ChatResponse("", null, List.of(call), null, ChatFinishReason.TOOL_CALLS);

        List<AiFindingMO> findings = AiTicketAnalysisTool.parseResponse(response);
        assertEquals(1, findings.size());

        AiFindingMO finding = findings.get(0);
        assertEquals("HIGH", finding.getSeverity());
        assertEquals("PERFORMANCE", finding.getCategory());
        assertEquals(Long.valueOf(1L), finding.getStatementIndex());
        assertEquals(Integer.valueOf(3), finding.getStatementStartLine());
        assertTrue(finding.getReason().contains("full table"));
        assertTrue(finding.getSuggestedSql().contains("CREATE INDEX"));
    }

    @Test
    public void ticketAnalysisTool_buildsStrictFunctionSchema() {
        Map<String, Object> tool = AiTicketAnalysisTool.toolDefinition();
        assertEquals("function", tool.get("type"));

        @SuppressWarnings("unchecked")
        Map<String, Object> fn = (Map<String, Object>) tool.get("function");
        assertEquals(AiTicketAnalysisTool.TOOL_SUBMIT_TICKET_ANALYSIS, fn.get("name"));

        @SuppressWarnings("unchecked")
        Map<String, Object> params = (Map<String, Object>) fn.get("parameters");
        assertEquals("object", params.get("type"));
        assertEquals(Boolean.FALSE, params.get("additionalProperties"));
        assertEquals(List.of("findings"), params.get("required"));
    }

    @Test
    public void ticketAnalysisTool_fallsBackToCodeFenceAndPlainText() {
        String fenced = """
                ```json
                {"findings": []}
                ```
                """;
        ChatResponse fencedResp = new ChatResponse(fenced, null, Collections.emptyList(), null, ChatFinishReason.STOP);
        List<AiFindingMO> fencedFindings = AiTicketAnalysisTool.parseResponse(fencedResp);
        assertTrue(fencedFindings.isEmpty());

        ChatResponse plainResp = new ChatResponse("This query looks slow due to full table scan.", null, Collections.emptyList(), null, ChatFinishReason.STOP);
        List<AiFindingMO> plainFindings = AiTicketAnalysisTool.parseResponse(plainResp);
        assertEquals(1, plainFindings.size());
        assertEquals("This query looks slow due to full table scan.", plainFindings.get(0).getReason());
    }

    @Test
    public void handlerMetadata_isNonBlockingAndDependsOnWaveOne() {
        UserConfigService userConfigService = mock(UserConfigService.class);
        AiAnalysisPreInitHandler handler = new AiAnalysisPreInitHandler();
        ReflectionTestUtils.setField(handler, "userConfigService", userConfigService);

        assertEquals(ApprovalAnalysisStateMO.TYPE_AI_ANALYSIS, handler.taskType());
        assertEquals(4, handler.displayOrder());
        assertFalse(handler.isBlocking());
        assertEquals(//
                Set.of(ApprovalAnalysisStateMO.TYPE_BEHAVIOR_ANALYSIS, ApprovalAnalysisStateMO.TYPE_SECURITY_RULE, ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN), //
                handler.dependsOn());

        DmApprovalDO queryTicket = new DmApprovalDO();
        queryTicket.setApproBiz(ApprovalBiz.DM_QUERY);

        when(userConfigService.approvalAiAnalysisEnabled()).thenReturn(false);
        assertFalse(handler.supports(queryTicket));

        when(userConfigService.approvalAiAnalysisEnabled()).thenReturn(true);
        assertTrue(handler.supports(queryTicket));
    }

    @Test
    public void preInitService_reportsBlockingFlagAndWaitsForDependencies() {
        PreInitHandler wave1 = mock(PreInitHandler.class);
        when(wave1.taskType()).thenReturn(ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN);
        when(wave1.isBlocking()).thenReturn(true);
        when(wave1.dependsOn()).thenReturn(Collections.emptySet());

        PreInitHandler wave2 = mock(PreInitHandler.class);
        when(wave2.taskType()).thenReturn(ApprovalAnalysisStateMO.TYPE_AI_ANALYSIS);
        when(wave2.isBlocking()).thenReturn(false);
        when(wave2.dependsOn()).thenReturn(Set.of(ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN));

        ApprovalPreInitService service = new ApprovalPreInitService(List.of(wave1, wave2));
        assertTrue(service.isBlocking(ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN));
        assertFalse(service.isBlocking(ApprovalAnalysisStateMO.TYPE_AI_ANALYSIS));

        DmApprovalProcessActivityDO dmlRunning = new DmApprovalProcessActivityDO();
        dmlRunning.setActivityId(ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN);
        dmlRunning.setTaskStatus(ApprovalAnalysisStateMO.STATUS_RUNNING);

        Boolean readyWhileRunning = ReflectionTestUtils.invokeMethod(service, "isDependenciesSatisfied", wave2, Map.of(ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN, dmlRunning));
        assertEquals(Boolean.FALSE, readyWhileRunning);

        DmApprovalProcessActivityDO dmlFinished = new DmApprovalProcessActivityDO();
        dmlFinished.setActivityId(ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN);
        dmlFinished.setTaskStatus(ApprovalAnalysisStateMO.STATUS_FINISHED);

        Boolean readyWhenFinished = ReflectionTestUtils.invokeMethod(service, "isDependenciesSatisfied", wave2, Map.of(ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN, dmlFinished));
        assertEquals(Boolean.TRUE, readyWhenFinished);
    }

    @Test
    public void ticketAnalysis_showsSessionLimitInViewerLanguage() {
        LocaleContext previous = LocaleContextHolder.getLocaleContext();
        try {
            ApprovalAnalysisStateMO state = new ApprovalAnalysisStateMO(ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN);
            state.setAnalysisStatus(ApprovalAnalysisStateMO.STATUS_FAILED);
            Exception limit = new SessionLimitException(5);
            state.recordFailure(new IllegalStateException("consume approval SQL file failed, approvalId: 61", new RuntimeException("getSqlParserParameters", limit)));
            ApprovalAnalysisStateMO restored = JsonUtils.toObj(JsonUtils.toJson(state), ApprovalAnalysisStateMO.class);

            LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
            assertEquals("数据源会话数已达上限（5），请稍后重新提交工单。", RdpConvertUtils.convertToAnalysisActivityVO(restored, 61L).getRemark());
            LocaleContextHolder.setLocale(Locale.US);
            assertEquals("All 5 data source sessions are in use. Please resubmit the ticket later.", RdpConvertUtils.convertToAnalysisActivityVO(restored, 61L).getRemark());

            state.recordFailure(new SessionLimitException(10000));
            assertEquals("All 10000 data source sessions are in use. Please resubmit the ticket later.", state.displayErrorMessage(61L));

            state.recordFailure(new IllegalStateException("exceed session max pool size: 5"));
            assertEquals("exceed session max pool size: 5", state.displayErrorMessage(61L));
        } finally {
            LocaleContextHolder.setLocaleContext(previous);
        }
    }

    @Test
    public void ticketAnalysis_preservesSpecificErrorsAndDoesNotGuessMissingCauses() {
        ApprovalAnalysisStateMO state = new ApprovalAnalysisStateMO(ApprovalAnalysisStateMO.TYPE_SECURITY_RULE);
        state.setAnalysisStatus(ApprovalAnalysisStateMO.STATUS_FAILED);
        state.setErrorMessage("consume approval SQL file failed, approvalId: 61");
        String historical = RdpConvertUtils.convertToAnalysisActivityVO(state, 61L).getRemark();
        assertTrue(historical.contains("61"));
        assertFalse(historical.contains("consume approval"));

        state.recordFailure(new IllegalStateException("consume approval SQL file failed, approvalId: 61", new IOException("private file path")));
        assertEquals(historical, state.displayErrorMessage(61L));
        state.recordFailure(new ErrorMessageException("Line 3: invalid syntax"));
        assertEquals("Line 3: invalid syntax", state.displayErrorMessage(61L));
    }

    @Test
    public void preInitContext_claimPassesJavaClockLeaseWindow() {
        DmApprovalDO approval = new DmApprovalDO();
        approval.setId(101L);

        DmApprovalProcessDO process = new DmApprovalProcessDO();
        process.setId(202L);

        ApprovalDal approvalDal = mock(ApprovalDal.class);
        DmApprovalProcessMapper processMapper = mock(DmApprovalProcessMapper.class);
        DmApprovalProcessActivityMapper activityMapper = mock(DmApprovalProcessActivityMapper.class);
        when(approvalDal.processMapper()).thenReturn(processMapper);
        when(approvalDal.activityMapper()).thenReturn(activityMapper);
        when(processMapper.queryByStage(101L, ApprovalStage.EXPLAIN)).thenReturn(process);
        when(activityMapper.claimPreInitTask(eq(202L), eq(ApprovalAnalysisStateMO.TYPE_AI_ANALYSIS), any(Date.class), anyString(), any(Date.class))).thenReturn(1);

        PreInitContext context = new PreInitContext(approval, mock(DataSourceConfig.class), mock(DsLevels.class), ApprovalAnalysisStateMO.TYPE_AI_ANALYSIS, approvalDal);
        assertTrue(context.claim());

        ArgumentCaptor<Date> expiredBeforeCaptor = ArgumentCaptor.forClass(Date.class);
        ArgumentCaptor<Date> gmtModifiedCaptor = ArgumentCaptor.forClass(Date.class);
        verify(activityMapper).claimPreInitTask(eq(202L), eq(ApprovalAnalysisStateMO.TYPE_AI_ANALYSIS), expiredBeforeCaptor.capture(), anyString(), gmtModifiedCaptor.capture());
        assertEquals(PreInitContext.TASK_LEASE_TIMEOUT_MILLIS, gmtModifiedCaptor.getValue().getTime() - expiredBeforeCaptor.getValue().getTime());

        long now = gmtModifiedCaptor.getValue().getTime();
        DmApprovalProcessActivityDO activity = new DmApprovalProcessActivityDO();
        activity.setActivityId(ApprovalAnalysisStateMO.TYPE_AI_ANALYSIS);
        activity.setTaskStatus(ApprovalAnalysisStateMO.STATUS_RUNNING);
        activity.setGmtModified(new Date(now - 5000L));
        assertFalse(PreInitContext.isClaimable(activity, now));

        activity.setGmtModified(new Date(now - PreInitContext.TASK_LEASE_TIMEOUT_MILLIS - 1L));
        assertTrue(PreInitContext.isClaimable(activity, now));
    }

    @Test
    public void enrichFindings_backfillsMissingLineAndStatementTargetsForMixedSql() {
        AiAnalysisPreInitHandler handler = new AiAnalysisPreInitHandler();
        AiStatementCandidate alterStmt = new AiStatementCandidate();
        alterStmt.setIndex(1L);
        alterStmt.setStartLine(1);
        alterStmt.setSql("ALTER TABLE test_orders ADD COLUMN remark VARCHAR(128);");
        alterStmt.setTargets(handler.extractStatementTargets(//
                List.of(this.relation(BehaviorAction.ALTER, this.object("/ai_analysis_qa/test_orders/", TargetType.Table), Collections.emptyList())), //
                List.of("ai_analysis_qa")));

        AiStatementCandidate deleteStmt = new AiStatementCandidate();
        deleteStmt.setIndex(2L);
        deleteStmt.setStartLine(2);
        deleteStmt.setSql("DELETE FROM test_orders WHERE status = 'OLD';");
        deleteStmt.setTargets(handler.extractStatementTargets(//
                List.of(this.relation(BehaviorAction.DELETE, this.object("/ai_analysis_qa/test_orders/", TargetType.Table), Collections.emptyList())), //
                List.of("ai_analysis_qa")));

        AiFindingMO alterFinding = new AiFindingMO();
        alterFinding.setTitle("ALTER TABLE metadata lock risk");
        alterFinding.setReason("DDL change may block reads and writes");

        AiFindingMO deleteFinding = new AiFindingMO();
        deleteFinding.setTitle("DELETE full table scan");
        deleteFinding.setReason("DELETE lacks an index");

        AiFindingMO unmatchedFinding = new AiFindingMO();
        unmatchedFinding.setTitle("Generic advisory");
        unmatchedFinding.setReason("No matching statement hint");

        handler.enrichFindings(//
                List.of(alterFinding, deleteFinding, unmatchedFinding), //
                List.of(alterStmt, deleteStmt));

        assertEquals(Integer.valueOf(1), alterFinding.getStatementStartLine());
        assertEquals("ALTER TABLE test_orders ADD COLUMN remark VARCHAR(128);", alterFinding.getSql());
        assertEquals(1, alterFinding.getTargets().size());
        AiTargetObjectMO alterTarget = alterFinding.getTargets().get(0);
        assertEquals("ai_analysis_qa", alterTarget.getDatabase());
        assertEquals("", alterTarget.getSchema());
        assertEquals("test_orders", alterTarget.getTable());

        assertEquals(Integer.valueOf(2), deleteFinding.getStatementStartLine());
        assertEquals("DELETE FROM test_orders WHERE status = 'OLD';", deleteFinding.getSql());
        assertEquals(1, deleteFinding.getTargets().size());
        assertEquals("test_orders", deleteFinding.getTargets().get(0).getTable());

        assertNull(unmatchedFinding.getStatementIndex());
        assertNull(unmatchedFinding.getSql());
        assertTrue(unmatchedFinding.getTargets() == null || unmatchedFinding.getTargets().isEmpty());
    }

    @Test
    public void extractStatementTargets_includesMultiTableDmlReadAndWriteAndFiltersFunctions() {
        AiAnalysisPreInitHandler handler = new AiAnalysisPreInitHandler();
        String longSql = "INSERT INTO archive_orders SELECT o.id FROM analytics_db.sales_schema.orders o JOIN analytics_db.sales_schema.users u ON o.user_id = u.id " + "/* "
                         + "x".repeat(4500) + " */;";
        List<BehaviorRelation> relations = List.of(//
                this.relation(BehaviorAction.INSERT, this.object("/analytics_db/sales_schema/archive_orders/", TargetType.Table), Collections.emptyList()), //
                this.relation(BehaviorAction.READ, this.object("/analytics_db/sales_schema/orders/", TargetType.Table), List.of(//
                        this.object("/analytics_db/sales_schema/users/", TargetType.Table), //
                        this.object("/analytics_db/sales_schema/COUNT/", TargetType.Function))));

        AiStatementCandidate stmt = new AiStatementCandidate();
        stmt.setIndex(1L);
        stmt.setStartLine(1);
        stmt.setSql(longSql.substring(0, 200));
        stmt.setFullSql(longSql);
        stmt.setTargets(handler.extractStatementTargets(relations, List.of("analytics_db", "public")));

        AiFindingMO finding = new AiFindingMO();
        finding.setStatementIndex(1L);
        finding.setTitle("Full scan");

        handler.enrichFindings(List.of(finding), List.of(stmt));

        assertEquals(longSql, finding.getSql());
        assertEquals(3, finding.getTargets().size());
        assertEquals("archive_orders", finding.getTargets().get(0).getTable());
        assertEquals("orders", finding.getTargets().get(1).getTable());
        assertEquals("users", finding.getTargets().get(2).getTable());
        assertEquals("analytics_db", finding.getTargets().get(1).getDatabase());
        assertEquals("sales_schema", finding.getTargets().get(1).getSchema());
    }

    @Test
    public void extractStatementTargets_keepsBothSameNameTablesAndIsolatesAcrossStatements() {
        AiAnalysisPreInitHandler handler = new AiAnalysisPreInitHandler();
        // Statement 1: mixed qualified + unqualified same-name table join in PostgreSQL (public + sales_test).
        AiStatementCandidate mixedJoin = new AiStatementCandidate();
        mixedJoin.setIndex(1L);
        mixedJoin.setStartLine(1);
        mixedJoin.setSql("SELECT a.id FROM test_orders a JOIN sales_test.test_orders b ON a.id = b.id;");
        mixedJoin.setTargets(handler.extractStatementTargets(//
                List.of(this.relation(BehaviorAction.READ, this.object("/pg_qa/public/test_orders/", TargetType.Table), //
                        List.of(this.object("/pg_qa/sales_test/test_orders/", TargetType.Table)))), //
                List.of("pg_qa", "public")));

        // Statement 2: single-db MySQL query must not inherit another statement's database.
        AiStatementCandidate mysqlOtherDb = new AiStatementCandidate();
        mysqlOtherDb.setIndex(2L);
        mysqlOtherDb.setStartLine(2);
        mysqlOtherDb.setSql("SELECT id FROM db_b.test_orders;");
        mysqlOtherDb.setTargets(handler.extractStatementTargets(//
                List.of(this.relation(BehaviorAction.READ, this.object("/db_b/test_orders/", TargetType.Table), Collections.emptyList())), //
                List.of("db_a")));

        AiStatementCandidate mysqlDefaultDb = new AiStatementCandidate();
        mysqlDefaultDb.setIndex(3L);
        mysqlDefaultDb.setStartLine(3);
        mysqlDefaultDb.setSql("SELECT id FROM test_orders;");
        mysqlDefaultDb.setTargets(handler.extractStatementTargets(//
                List.of(this.relation(BehaviorAction.READ, this.object("/db_a/test_orders/", TargetType.Table), Collections.emptyList())), //
                List.of("db_a")));

        AiFindingMO f1 = new AiFindingMO();
        f1.setStatementIndex(1L);
        AiFindingMO f3 = new AiFindingMO();
        f3.setStatementIndex(3L);

        handler.enrichFindings(List.of(f1, f3), List.of(mixedJoin, mysqlOtherDb, mysqlDefaultDb));

        assertEquals(2, f1.getTargets().size());
        assertEquals("public", f1.getTargets().get(0).getSchema());
        assertEquals("sales_test", f1.getTargets().get(1).getSchema());

        assertEquals(1, f3.getTargets().size());
        assertEquals("db_a", f3.getTargets().get(0).getDatabase());
        assertEquals("test_orders", f3.getTargets().get(0).getTable());
    }

    private BehaviorObject object(String path, TargetType type) {
        BehaviorObject obj = new BehaviorObject();
        obj.setObjectPath(path);
        obj.setObjectType(type);
        return obj;
    }

    private BehaviorRelation relation(BehaviorAction action, BehaviorObject subject, List<BehaviorObject> targets) {
        BehaviorRelation relation = new BehaviorRelation();
        relation.setAction(action);
        relation.setSubject(subject);
        relation.setTarget(targets);
        return relation;
    }

    @Test
    public void splitIntoBatches_coversEveryStatementWithoutSkipping() {
        AiAnalysisPreInitHandler handler = new AiAnalysisPreInitHandler();
        List<AiStatementCandidate> candidates = new ArrayList<>();
        for (int i = 1; i <= 45; i++) {
            AiStatementCandidate candidate = new AiStatementCandidate();
            candidate.setIndex(i);
            candidate.setStartLine(i);
            candidate.setSql("SELECT id FROM test_orders WHERE id = " + i + ";");
            candidates.add(candidate);
        }

        List<List<AiStatementCandidate>> batches = handler.splitIntoBatches(candidates);
        assertEquals(3, batches.size());
        assertEquals(20, batches.get(0).size());
        assertEquals(20, batches.get(1).size());
        assertEquals(5, batches.get(2).size());
    }

    @Test
    public void sqlExplainPreInitHandler_keepsLegacyTaskTypeAndFiltersSelectResultsInVo() {
        SqlExplainPreInitHandler explainHandler = new SqlExplainPreInitHandler();
        assertEquals(ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN, explainHandler.taskType());
        assertEquals(3, explainHandler.displayOrder());

        ExplainPlanNode node = new ExplainPlanNode();
        node.setObjectPath("/shop/orders/");
        node.setLogical("TableScan");
        node.setPhysical("ALL");
        node.setEstimatedRows(12000.0);

        ExplainPlan plan = new ExplainPlan();
        plan.setNodes(List.of(node));

        SqlExplainResultMO selectResult = new SqlExplainResultMO();
        selectResult.setIndex(0L);
        selectResult.setActions(Collections.singleton(BehaviorAction.READ));
        selectResult.setSubjects(List.of("/shop/orders/"));
        selectResult.setStatus(SqlExplainStatus.SUCCESS);
        selectResult.setExplainPlan(plan);

        SqlExplainResultMO updateResult = new SqlExplainResultMO();
        updateResult.setIndex(1L);
        updateResult.setActions(Collections.singleton(BehaviorAction.UPDATE));
        updateResult.setSubjects(List.of("/shop/orders/"));
        updateResult.setEstimatedAffectedRows(5L);
        updateResult.setStatus(SqlExplainStatus.SUCCESS);
        updateResult.setExplainPlan(plan);

        ApprovalAnalysisStateMO state = new ApprovalAnalysisStateMO(ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN, 3);
        state.setAnalysisStatus(ApprovalAnalysisStateMO.STATUS_FINISHED);
        state.setDmlStatementCount(1L);
        state.setExplainResults(List.of(selectResult, updateResult));

        String json = JsonUtils.toJson(state);
        ApprovalAnalysisStateMO restored = JsonUtils.toObj(json, ApprovalAnalysisStateMO.class);

        assertEquals(Long.valueOf(1L), restored.getDmlStatementCount());
        assertEquals(2, restored.getExplainResults().size());
        assertNull(restored.getExplainResults().get(0).getEstimatedAffectedRows());
        assertEquals("ALL", restored.getExplainResults().get(0).getExplainPlan().getNodes().get(0).getPhysical());

        RdpTicketActivityVO vo = RdpConvertUtils.convertToAnalysisActivityVO(restored, 61L);
        assertEquals(Long.valueOf(1L), vo.getDmlStatementCount());
        assertEquals(1, vo.getExplainResults().size());
        assertEquals(1L, vo.getExplainResults().get(0).getIndex());
    }
}
