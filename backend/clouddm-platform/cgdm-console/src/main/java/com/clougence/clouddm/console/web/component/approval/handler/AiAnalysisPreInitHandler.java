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

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.DmTime;
import com.clougence.clouddm.console.web.component.analysis.*;
import com.clougence.clouddm.console.web.component.approval.ApprovalService;
import com.clougence.clouddm.console.web.component.approval.model.*;
import com.clougence.clouddm.console.web.component.config.UserConfigService;
import com.clougence.clouddm.console.web.component.dsconfig.DmDsConfigService;
import com.clougence.clouddm.console.web.component.schema.DsSchemaService;
import com.clougence.clouddm.console.web.model.ai.AiSqlConstants;
import com.clougence.clouddm.console.web.model.vo.ai.AiEngineConfigVO;
import com.clougence.clouddm.console.web.service.ai.*;
import com.clougence.clouddm.console.web.service.ai.tool.AiTicketAnalysisTool;
import com.clougence.clouddm.console.web.util.DmDsUtils;
import com.clougence.clouddm.ds.ai.ChatResponse;
import com.clougence.clouddm.platform.dal.model.approval.*;
import com.clougence.clouddm.sdk.execute.explain.ExplainPlan;
import com.clougence.clouddm.sdk.execute.explain.ExplainPlanNode;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorObject;
import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorRelation;
import com.clougence.clouddm.sdk.sql.analysis.behavior.TargetType;
import com.clougence.schema.umi.special.rdb.RdbColumn;
import com.clougence.schema.umi.special.rdb.RdbIndex;
import com.clougence.schema.umi.special.rdb.RdbTable;
import com.clougence.schema.umi.special.rdb.RdbUniqueKey;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.schema.umi.struts.Value;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.JsonUtils;
import com.clougence.utils.StringUtils;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class AiAnalysisPreInitHandler extends AbstractPreInitHandler {

    private static final int         MAX_SCHEMA_TABLES     = 10;

    private static final long        SCHEMA_BUDGET_MILLIS  = 5000L;

    private static final int         MAX_OUTPUT_TOKENS     = 4096;

    private static final int         MAX_BATCH_STATEMENTS  = 20;

    private static final int         MAX_BATCH_BYTES       = 32768;

    private static final int         MAX_SINGLE_SQL_CHARS  = 8000;

    private static final int         MAX_DISPLAY_SQL_CHARS = 65536;

    private static final Set<String> DEPENDENCIES          = Set.of(//
            ApprovalAnalysisStateMO.TYPE_BEHAVIOR_ANALYSIS,            //
            ApprovalAnalysisStateMO.TYPE_SECURITY_RULE,                //
            ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN);

    @Resource
    private ApprovalService          approvalService;

    @Resource
    private QueryAnalysisService     queryAnalysisService;

    @Resource
    private DmDsConfigService        dmDsConfigService;

    @Resource
    private DsSchemaService          dsSchemaService;

    @Resource
    private UserConfigService        userConfigService;

    @Resource
    private AiEngineService          aiEngineService;

    @Resource
    private AiModelClient            aiModelClient;

    @Resource
    private AiCapacity               aiCapacity;

    @Resource
    private AiExecutors              aiExecutors;

    private String                   systemPromptTemplate;

    @PostConstruct
    public void init() throws IOException {
        this.systemPromptTemplate = new ClassPathResource("ai/prompt/ticket-analysis-system.txt").getContentAsString(StandardCharsets.UTF_8);
    }

    @Override
    protected String analysisType() {
        return ApprovalAnalysisStateMO.TYPE_AI_ANALYSIS;
    }

    @Override
    public int displayOrder() {
        return 4;
    }

    @Override
    public Set<String> dependsOn() {
        return DEPENDENCIES;
    }

    @Override
    public boolean isBlocking() { return false; }

    @Override
    public boolean supports(DmApprovalDO approval) {
        return super.supports(approval) && this.userConfigService.approvalAiAnalysisEnabled();
    }

    @Override
    protected void doHandle(PreInitContext context) throws IOException {
        String preferredEngineId = this.userConfigService.approvalAiAnalysisEngineId();
        if (StringUtils.isBlank(preferredEngineId)) {
            throw new IllegalStateException("AI engine model is not configured for ticket analysis");
        }

        AiEngineConfigVO engine = this.aiEngineService.find(preferredEngineId);
        if (engine == null) {
            throw new IllegalStateException("Configured AI engine is unavailable for ticket analysis: " + preferredEngineId);
        }

        context.startPhase(ApprovalAnalysisStateMO.PHASE_PREPARING, null);
        Map<String, ApprovalAnalysisStateMO> siblingStates = this.loadSiblingStates(context);
        ApprovalAnalysisStateMO behaviorState = siblingStates.get(ApprovalAnalysisStateMO.TYPE_BEHAVIOR_ANALYSIS);
        ApprovalAnalysisStateMO ruleState = siblingStates.get(ApprovalAnalysisStateMO.TYPE_SECURITY_RULE);
        ApprovalAnalysisStateMO explainState = siblingStates.get(ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN);

        Map<Long, List<SqlExplainResultMO>> explainByIndex = this.indexExplainResults(explainState);
        List<AiStatementCandidate> candidates = this.loadAllStatements(context);
        if (candidates.isEmpty()) {
            context.writeResult(state -> {
                state.setAiAnalyzedStatements(0L);
                state.setAiFindings(Collections.emptyList());
            });
            return;
        }

        List<Map<String, Object>> tableSchemas = this.loadTableSchemas(context, behaviorState, explainState);
        String systemPrompt = this.buildSystemPrompt();
        List<List<AiStatementCandidate>> batches = this.splitIntoBatches(candidates);

        context.startPhase(ApprovalAnalysisStateMO.PHASE_ANALYZING, (long) candidates.size());
        List<AiFindingMO> allFindings = new ArrayList<>();
        for (List<AiStatementCandidate> batch : batches) {
            String userPrompt = this.buildUserPrompt(context, batch, candidates.size(), behaviorState, ruleState, explainByIndex, tableSchemas);
            ChatResponse response = this.invokeAiModel(context, engine, systemPrompt, userPrompt);
            List<AiFindingMO> findings = AiTicketAnalysisTool.parseResponse(response);
            this.enrichFindings(findings, batch);
            allFindings.addAll(findings);
            for (int i = 0; i < batch.size(); i++) {
                context.itemProcessed();
            }
        }

        context.writeResult(state -> {
            state.setAiAnalyzedStatements((long) candidates.size());
            state.setAiFindings(allFindings);
        });
    }

    private Map<String, ApprovalAnalysisStateMO> loadSiblingStates(PreInitContext context) {
        DmApprovalProcessDO processDO = context.getApprovalDal().processMapper().queryByStage(context.getApproval().getId(), ApprovalStage.EXPLAIN);
        if (processDO == null) {
            return Collections.emptyMap();
        }

        List<DmApprovalProcessActivityDO> activities = context.getApprovalDal().activityMapper().queryByTicketId(context.getApproval().getId());
        Map<String, ApprovalAnalysisStateMO> result = new HashMap<>();
        for (DmApprovalProcessActivityDO activity : activities) {
            if (!processDO.getId().equals(activity.getProcessId()) || StringUtils.isBlank(activity.getContext())) {
                continue;
            }

            if (DEPENDENCIES.contains(activity.getActivityId())) {
                result.put(activity.getActivityId(), JsonUtils.toObj(activity.getContext(), ApprovalAnalysisStateMO.class));
            }
        }
        return result;
    }

    private List<AiStatementCandidate> loadAllStatements(PreInitContext context) throws IOException {
        List<AiStatementCandidate> candidates = new ArrayList<>();
        this.approvalService.consumeSqlFile(context.getApproval().getId(), sql -> {
            this.collectCandidates(context, sql, candidates);
            return null;
        });

        candidates.sort(Comparator.comparingLong(AiStatementCandidate::getIndex));
        return candidates;
    }

    List<List<AiStatementCandidate>> splitIntoBatches(List<AiStatementCandidate> candidates) {
        if (CollectionUtils.isEmpty(candidates)) {
            return Collections.emptyList();
        }

        List<List<AiStatementCandidate>> batches = new ArrayList<>();
        List<AiStatementCandidate> currentBatch = new ArrayList<>();
        int currentBytes = 0;
        for (AiStatementCandidate candidate : candidates) {
            int candidateBytes = candidate.getSql() == null ? 0 : candidate.getSql().getBytes(StandardCharsets.UTF_8).length;
            if (!currentBatch.isEmpty() && (currentBatch.size() >= MAX_BATCH_STATEMENTS || currentBytes + candidateBytes > MAX_BATCH_BYTES)) {
                batches.add(currentBatch);
                currentBatch = new ArrayList<>();
                currentBytes = 0;
            }

            currentBatch.add(candidate);
            currentBytes += candidateBytes;
        }

        if (!currentBatch.isEmpty()) {
            batches.add(currentBatch);
        }
        return batches;
    }

    private void collectCandidates(PreInitContext context, Path sqlFile, List<AiStatementCandidate> candidates) throws IOException {
        DmApprovalDO approvalDO = context.getApproval();
        AnalysisQueryOptions options = AnalysisQueryOptions.builder()//
            .currentUid(approvalDO.getOwnerUid())//
            .dataSourceId(approvalDO.getBindDsId())//
            .levels(context.getDsLevels().levelsParam())//
            .parameters(this.dmDsConfigService.fetchSqlParserParameters(context.getDsConfig(), context.getDsLevels().levelsParam()))//
            .skip(QueryAnalysisFeature.REWRITE, QueryAnalysisFeature.LINEAGE, QueryAnalysisFeature.MASKING)//
            .build();
        List<String> dbLevels = context.getDsLevels().dbLevels();
        try (Reader reader = context.openReader(sqlFile);
                Stream<QueryRequest> requests = this.queryAnalysisService.analysisRequestsStream(context.getDsConfig(), reader, Collections.emptyList(), 1, 0, options)) {
            requests.forEachOrdered(request -> {
                String sql = request.getQueryBody();
                context.itemProcessed(sql);
                if (StringUtils.isBlank(sql)) {
                    return;
                }

                String rawTrimmed = sql.trim();
                String promptSql = rawTrimmed;
                if (promptSql.length() > MAX_SINGLE_SQL_CHARS) {
                    promptSql = promptSql.substring(0, MAX_SINGLE_SQL_CHARS) + "\n/* ... truncated ... */";
                }

                AiStatementCandidate candidate = new AiStatementCandidate();
                candidate.setIndex(request.getIndex());
                candidate.setStartLine(Math.max(1, request.getBodyStartCodeLine()));
                candidate.setSql(promptSql);
                candidate.setFullSql(rawTrimmed);
                candidate.setTargets(this.extractStatementTargets(request.getRelations(), dbLevels));
                candidates.add(candidate);
            });
        }
    }

    private List<Map<String, Object>> loadTableSchemas(PreInitContext context, ApprovalAnalysisStateMO behaviorState, ApprovalAnalysisStateMO explainState) {
        Set<String> tableNames = new LinkedHashSet<>();
        if (behaviorState != null && CollectionUtils.isNotEmpty(behaviorState.getBehaviors())) {
            for (ApprovalBehavior behavior : behaviorState.getBehaviors()) {
                if (!isTableLikeBehavior(behavior)) {
                    continue;
                }

                AiTargetObjectMO target = parseTargetObject(behavior.getResourcePath(), "", "");
                if (target != null && StringUtils.isNotBlank(target.getTable())) {
                    tableNames.add(target.getTable());
                }

                if (tableNames.size() >= MAX_SCHEMA_TABLES) {
                    break;
                }
            }
        }

        if (tableNames.size() < MAX_SCHEMA_TABLES && explainState != null && CollectionUtils.isNotEmpty(explainState.getExplainResults())) {
            for (SqlExplainResultMO explainResult : explainState.getExplainResults()) {
                if (explainResult == null || CollectionUtils.isEmpty(explainResult.getSubjects())) {
                    continue;
                }

                for (String subject : explainResult.getSubjects()) {
                    AiTargetObjectMO target = parseTargetObject(subject, "", "");
                    if (target != null && StringUtils.isNotBlank(target.getTable())) {
                        tableNames.add(target.getTable());
                    }

                    if (tableNames.size() >= MAX_SCHEMA_TABLES) {
                        break;
                    }
                }
            }
        }

        if (tableNames.isEmpty() || context.getDsLevels().dsDO() == null) {
            return Collections.emptyList();
        }

        List<Map<String, Object>> schemas = new ArrayList<>();
        long deadline = DmTime.millis() + SCHEMA_BUDGET_MILLIS;
        for (String tableName : tableNames) {
            if (DmTime.millis() > deadline) {
                break;
            }

            try {
                Value value = this.dsSchemaService.detailLeaf(//
                        context.getDsLevels().dsDO(), context.getDsLevels().levelsParam(), UmiTypes.Table, tableName, false);
                if (value instanceof RdbTable table && table.getColumns() != null && !table.getColumns().isEmpty()) {
                    schemas.add(toCompactTableSchema(table));
                }
            } catch (RuntimeException e) {
                log.debug("[Ticket AI Analysis] skip table schema fetch, ticketId={}, table={}, reason={}", //
                        context.getApproval().getId(), tableName, ExceptionUtils.getRootCauseMessage(e));
            }
        }
        return schemas;
    }

    private String buildSystemPrompt() {
        String language = this.userConfigService.defaultLanguage();
        String outputLang = "en_US".equalsIgnoreCase(language) ? "English" : "Simplified Chinese (简体中文)";
        return this.systemPromptTemplate + "\nOutput language: " + outputLang + "\n";
    }

    private String buildUserPrompt(PreInitContext context, List<AiStatementCandidate> batch, int totalStatements, ApprovalAnalysisStateMO behaviorState, //
                                   ApprovalAnalysisStateMO ruleState, Map<Long, List<SqlExplainResultMO>> explainByIndex, List<Map<String, Object>> tableSchemas) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ticketType", context.getApproval().getApproBiz() == null ? "" : context.getApproval().getApproBiz().name());
        payload.put("dataSourceType", context.getDsConfig().getDataSourceType().name());
        payload.put("targetNamespace", context.getDsLevels().dbLevels());
        payload.put("totalStatementCount", totalStatements);
        payload.put("batchStatementCount", batch.size());

        if (behaviorState != null && CollectionUtils.isNotEmpty(behaviorState.getBehaviors())) {
            payload.put("behaviors", behaviorState.getBehaviors());
        }

        if (ruleState != null && CollectionUtils.isNotEmpty(ruleState.getCheckedInfo())) {
            payload.put("securityRuleFindings", ruleState.getCheckedInfo());
        }

        if (CollectionUtils.isNotEmpty(tableSchemas)) {
            payload.put("tableSchemas", tableSchemas);
        }

        List<Map<String, Object>> statements = new ArrayList<>();
        for (AiStatementCandidate candidate : batch) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("statementIndex", candidate.getIndex());
            item.put("startLine", candidate.getStartLine());
            item.put("sql", candidate.getSql());

            List<SqlExplainResultMO> explains = explainByIndex.get(candidate.getIndex());
            if (CollectionUtils.isNotEmpty(explains)) {
                item.put("explain", this.toCompactExplains(explains));
            }

            statements.add(item);
        }

        payload.put("statements", statements);
        return "Analyze the following SQL ticket context and call submit_ticket_analysis with the structured review result:\n" + JsonUtils.toJson(payload);
    }

    private ChatResponse invokeAiModel(PreInitContext context, AiEngineConfigVO engine, String systemPrompt, String userPrompt) {
        int timeoutSec = this.userConfigService.approvalAiAnalysisTimeoutSec();
        AiRunHandle handle = new AiRunHandle(Duration.ofSeconds(timeoutSec));
        List<Map<String, Object>> messages = new ArrayList<>();
        Map<String, Object> sysMsg = new LinkedHashMap<>();
        sysMsg.put(AiSqlConstants.FIELD_ROLE, AiSqlConstants.ROLE_SYSTEM);
        sysMsg.put(AiSqlConstants.FIELD_CONTENT, systemPrompt);
        messages.add(sysMsg);

        Map<String, Object> userMsg = new LinkedHashMap<>();
        userMsg.put(AiSqlConstants.FIELD_ROLE, AiSqlConstants.ROLE_USER);
        userMsg.put(AiSqlConstants.FIELD_CONTENT, userPrompt);
        messages.add(userMsg);

        List<Map<String, Object>> tools = List.of(AiTicketAnalysisTool.toolDefinition());
        String permitOwner = "ticket:" + context.getApproval().getId();
        AiPermit permit = this.aiCapacity.acquire(permitOwner, engine.getId(), false);
        ScheduledFuture<?> timeoutTask = null;
        try (permit) {
            timeoutTask = this.aiExecutors.getTimer().schedule(handle::cancel, handle.remainingMillis(), TimeUnit.MILLISECONDS);
            return this.aiModelClient.stream(engine, messages, tools, MAX_OUTPUT_TOKENS, handle, delta -> {
            });
        } finally {
            if (timeoutTask != null) {
                timeoutTask.cancel(false);
            }
        }
    }

    List<AiTargetObjectMO> extractStatementTargets(List<BehaviorRelation> relations, List<String> dbLevels) {
        if (CollectionUtils.isEmpty(relations)) {
            return Collections.emptyList();
        }

        String defaultDb = "";
        String defaultSchema = "";
        if (dbLevels != null && dbLevels.size() == 1) {
            defaultDb = dbLevels.get(0);
        } else if (dbLevels != null && dbLevels.size() >= 2) {
            defaultDb = dbLevels.get(0);
            defaultSchema = dbLevels.get(1);
        }

        Map<String, AiTargetObjectMO> dedup = new LinkedHashMap<>();
        for (BehaviorRequest behaviorRequest : BehaviorRelations.flattenResourceIgnoringPermission(relations)) {
            BehaviorObject resource = behaviorRequest.resource();
            if (resource == null || StringUtils.isBlank(resource.getObjectPath()) || !isTableLikeType(resource.getObjectType())) {
                continue;
            }

            String normalizedPath = DmDsUtils.normalizeResourcePath(resource.getObjectPath());
            putTarget(dedup, parseTargetObject(normalizedPath, defaultDb, defaultSchema));
        }
        return new ArrayList<>(dedup.values());
    }

    void enrichFindings(List<AiFindingMO> findings, List<AiStatementCandidate> selected) {
        if (CollectionUtils.isEmpty(findings) || CollectionUtils.isEmpty(selected)) {
            return;
        }

        Map<Long, AiStatementCandidate> byIndex = new LinkedHashMap<>();
        Map<Integer, AiStatementCandidate> byStartLine = new LinkedHashMap<>();
        for (AiStatementCandidate candidate : selected) {
            byIndex.put(candidate.getIndex(), candidate);
            byStartLine.putIfAbsent(candidate.getStartLine(), candidate);
        }

        for (AiFindingMO finding : findings) {
            if (finding == null) {
                continue;
            }

            AiStatementCandidate matched = this.resolveMatchedStatement(finding, selected, byIndex, byStartLine);
            if (matched == null) {
                continue;
            }

            if (finding.getStatementIndex() == null) {
                finding.setStatementIndex(matched.getIndex());
            }

            if (finding.getStatementStartLine() == null) {
                finding.setStatementStartLine(matched.getStartLine());
            }

            if (StringUtils.isBlank(finding.getSql())) {
                String displaySource = StringUtils.isNotBlank(matched.getFullSql()) ? matched.getFullSql() : matched.getSql();
                finding.setSql(trimDisplaySql(displaySource));
            }

            if (CollectionUtils.isEmpty(finding.getTargets()) && CollectionUtils.isNotEmpty(matched.getTargets())) {
                finding.setTargets(new ArrayList<>(matched.getTargets()));
            }
        }
    }

    private String trimDisplaySql(String sql) {
        if (StringUtils.isBlank(sql)) {
            return "";
        }

        String trimmed = sql.trim();
        if (trimmed.length() > MAX_DISPLAY_SQL_CHARS) {
            return trimmed.substring(0, MAX_DISPLAY_SQL_CHARS) + "...";
        }
        return trimmed;
    }

    private void putTarget(Map<String, AiTargetObjectMO> dedup, AiTargetObjectMO target) {
        if (target == null || StringUtils.isBlank(target.getTable())) {
            return;
        }

        String key = target.getDatabase() + "|" + target.getSchema() + "|" + target.getTable();
        dedup.putIfAbsent(key, target);
    }

    private AiTargetObjectMO parseTargetObject(String rawPath, String defaultDb, String defaultSchema) {
        if (StringUtils.isBlank(rawPath)) {
            return null;
        }

        String cleaned = rawPath.trim().replace("`", "").replace("\"", "");
        String[] rawSegments = cleaned.contains("/") ? cleaned.split("/") : cleaned.split("\\.");
        List<String> segments = new ArrayList<>();
        for (String seg : rawSegments) {
            if (StringUtils.isNotBlank(seg)) {
                segments.add(seg.trim());
            }
        }

        if (segments.isEmpty()) {
            return null;
        }

        if (segments.size() == 1) {
            return new AiTargetObjectMO(defaultDb, defaultSchema, segments.get(0));
        }

        if (segments.size() == 2) {
            if (StringUtils.isNotBlank(defaultDb) && StringUtils.isNotBlank(defaultSchema) && segments.get(0).equalsIgnoreCase(defaultSchema)) {
                return new AiTargetObjectMO(defaultDb, segments.get(0), segments.get(1));
            }
            return new AiTargetObjectMO(segments.get(0), "", segments.get(1));
        }
        return new AiTargetObjectMO(segments.get(0), segments.get(1), segments.get(segments.size() - 1));
    }

    private AiStatementCandidate resolveMatchedStatement(AiFindingMO finding, List<AiStatementCandidate> selected, Map<Long, AiStatementCandidate> byIndex,
                                                         Map<Integer, AiStatementCandidate> byStartLine) {
        if (finding.getStatementIndex() != null && byIndex.containsKey(finding.getStatementIndex())) {
            return byIndex.get(finding.getStatementIndex());
        }

        if (finding.getStatementStartLine() != null && byStartLine.containsKey(finding.getStatementStartLine())) {
            return byStartLine.get(finding.getStatementStartLine());
        }

        if (selected.size() == 1) {
            return selected.get(0);
        }

        String text = ((finding.getTitle() == null ? "" : finding.getTitle()) + " " + (finding.getReason() == null ? "" : finding.getReason())).toUpperCase(Locale.ROOT);
        List<String> verbs = List.of("ALTER", "DELETE", "UPDATE", "INSERT", "SELECT", "DROP", "CREATE");
        for (AiStatementCandidate candidate : selected) {
            String sqlUpper = candidate.getSql() == null ? "" : candidate.getSql().toUpperCase(Locale.ROOT);
            for (String verb : verbs) {
                if (sqlUpper.startsWith(verb + " ") && (text.contains(verb) || ("ALTER".equals(verb) && text.contains("DDL")))) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private boolean isTableLikeBehavior(ApprovalBehavior behavior) {
        return behavior != null && StringUtils.isNotBlank(behavior.getResourcePath()) && this.isTableLikeType(behavior.getResourceType());
    }

    private boolean isTableLikeType(TargetType type) {
        return type == null || type == TargetType.Table || type == TargetType.View || type == TargetType.Materialized;
    }

    private Map<Long, List<SqlExplainResultMO>> indexExplainResults(ApprovalAnalysisStateMO explainState) {
        if (explainState == null || CollectionUtils.isEmpty(explainState.getExplainResults())) {
            return Collections.emptyMap();
        }

        Map<Long, List<SqlExplainResultMO>> map = new LinkedHashMap<>();
        for (SqlExplainResultMO item : explainState.getExplainResults()) {
            if (item == null) {
                continue;
            }

            map.computeIfAbsent(item.getIndex(), k -> new ArrayList<>()).add(item);
        }
        return map;
    }

    private Map<String, Object> toCompactTableSchema(RdbTable table) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("table", table.getName());
        List<String> columns = new ArrayList<>();
        for (RdbColumn col : table.getColumns().values()) {
            String type = col.getSqlType() == null ? "" : col.getSqlType().name();
            columns.add(StringUtils.isBlank(type) ? col.getName() : col.getName() + " " + type);
        }

        map.put("columns", columns);
        if (table.getPrimaryKey() != null && CollectionUtils.isNotEmpty(table.getPrimaryKey().getColumnList())) {
            map.put("primaryKey", table.getPrimaryKey().getColumnList());
        }

        List<Map<String, Object>> indexes = new ArrayList<>();
        if (CollectionUtils.isNotEmpty(table.getUniqueKeys())) {
            for (RdbUniqueKey uk : table.getUniqueKeys()) {
                Map<String, Object> idx = new LinkedHashMap<>();
                idx.put("name", uk.getName());
                idx.put("unique", true);
                idx.put("columns", uk.getColumnList());
                indexes.add(idx);
            }
        }

        if (CollectionUtils.isNotEmpty(table.getIndices())) {
            for (RdbIndex index : table.getIndices()) {
                Map<String, Object> idx = new LinkedHashMap<>();
                idx.put("name", index.getName());
                idx.put("type", index.getType() == null ? "" : index.getType().name());
                idx.put("columns", index.getColumnList());
                indexes.add(idx);
            }
        }

        if (!indexes.isEmpty()) {
            map.put("indexes", indexes);
        }
        return map;
    }

    private List<Map<String, Object>> toCompactExplains(List<SqlExplainResultMO> explains) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (SqlExplainResultMO explain : explains) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("status", explain.getStatus() == null ? "" : explain.getStatus().name());
            if (CollectionUtils.isNotEmpty(explain.getSubjects())) {
                item.put("subjects", explain.getSubjects());
            }

            if (explain.getEstimatedAffectedRows() != null) {
                item.put("estimatedAffectedRows", explain.getEstimatedAffectedRows());
            }

            if (explain.getExplainPlan() != null) {
                item.put("plan", toCompactExplainPlan(explain.getExplainPlan()));
            }

            list.add(item);
        }
        return list;
    }

    private Map<String, Object> toCompactExplainPlan(ExplainPlan plan) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("source", plan.getSource() == null ? "" : plan.getSource().name());
        List<Map<String, Object>> nodes = new ArrayList<>();
        if (CollectionUtils.isNotEmpty(plan.getNodes())) {
            for (ExplainPlanNode node : plan.getNodes()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("object", node.getObjectPath());
                item.put("logical", node.getLogical());
                item.put("physical", node.getPhysical());
                item.put("estimatedRows", node.getEstimatedRows());
                if (node.getEstimatedSubtreeCost() != null) {
                    item.put("estimatedSubtreeCost", node.getEstimatedSubtreeCost());
                }

                if (node.getProperties() != null && !node.getProperties().isEmpty()) {
                    item.put("properties", node.getProperties());
                }

                nodes.add(item);
            }
        }

        map.put("nodes", nodes);
        return map;
    }
}
