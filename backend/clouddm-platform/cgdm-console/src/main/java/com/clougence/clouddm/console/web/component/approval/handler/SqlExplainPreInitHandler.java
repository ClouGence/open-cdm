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

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.sidecar.session.execute.ResultList;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.console.web.component.analysis.AnalysisQueryOptions;
import com.clougence.clouddm.console.web.component.analysis.QueryAnalysisFeature;
import com.clougence.clouddm.console.web.component.analysis.QueryAnalysisService;
import com.clougence.clouddm.console.web.component.approval.ApprovalService;
import com.clougence.clouddm.console.web.component.approval.model.*;
import com.clougence.clouddm.console.web.component.config.RootUserConfig;
import com.clougence.clouddm.console.web.component.config.UserConfigService;
import com.clougence.clouddm.console.web.component.dsconfig.DmDsConfigService;
import com.clougence.clouddm.console.web.component.execute.QueryService;
import com.clougence.clouddm.console.web.util.DmDsUtils;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;
import com.clougence.clouddm.platform.plugin.DsPluginInfo;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.execute.explain.ExplainPlan;
import com.clougence.clouddm.sdk.execute.explain.ExplainPlanNode;
import com.clougence.clouddm.sdk.execute.explain.ExplainPlanSpi;
import com.clougence.clouddm.sdk.execute.resultset.echo.ReceiveMode;
import com.clougence.clouddm.sdk.execute.resultset.echo.Result;
import com.clougence.clouddm.sdk.execute.resultset.echo.ResultMessage;
import com.clougence.clouddm.sdk.execute.session.MessageLevel;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.SessionContextDTO;
import com.clougence.clouddm.sdk.execute.session.SessionSpi;
import com.clougence.clouddm.sdk.execute.session.rdb.RdbSupportLevel;
import com.clougence.clouddm.sdk.execute.session.rdb.RdbSupportSpi;
import com.clougence.clouddm.sdk.service.secrules.Requester;
import com.clougence.clouddm.sdk.sql.SqlEngineSpi;
import com.clougence.clouddm.sdk.sql.SqlParserParameters;
import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorAction;
import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorRelation;
import com.clougence.clouddm.sdk.sql.editor.rewrite.RewriteContext;
import com.clougence.clouddm.sdk.sql.editor.rewrite.RewriteSpi;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;
import com.clougence.clouddm.sdk.sql.parser.SplitScript;
import com.clougence.dslpaser.antlr.AntlerSyntaxException;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.JsonUtils;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class SqlExplainPreInitHandler extends AbstractPreInitHandler {

    private static final int     DEFAULT_MAX_STATEMENT_MEGABYTES = 1;

    private static final long    BYTES_PER_MEGABYTE              = 1024L * 1024L;

    @Resource
    private ApprovalService      approvalService;

    @Resource
    private QueryAnalysisService queryAnalysisService;

    @Resource
    private QueryService         queryService;

    @Resource
    private DmDsConfigService    dmDsConfigService;

    @Resource
    private SystemDal            systemDal;

    @Resource
    private UserConfigService    userConfigService;

    @Override
    protected String analysisType() {
        return ApprovalAnalysisStateMO.TYPE_DML_EXPLAIN;
    }

    @Override
    public int displayOrder() {
        return 3;
    }

    @Override
    protected void doHandle(PreInitContext context) throws IOException {
        SqlExplainStatistics statistics = new SqlExplainStatistics();
        List<SqlExplainResultMO> results = new ArrayList<>();
        context.writeResult(state -> {
            state.setDmlStatementCount(statistics.getDmlCount());
            state.setExecutedExplainCount(statistics.getExecutedCount());
            state.setSkippedBySizeLimit(statistics.getSkippedBySize());
            state.setSkippedByCountLimit(statistics.getSkippedByCount());
            state.setFailedExplainCount(statistics.getFailedCount());
            state.setExplainResults(results);
        });

        File requestCache = this.createRequestCache(context);
        try {
            this.buildRequests(context, requestCache, statistics);
            this.executeRequests(context, requestCache, statistics, results);
        } finally {
            results.sort(Comparator.comparingLong(SqlExplainResultMO::getIndex));
            try {
                Files.deleteIfExists(requestCache.toPath());
            } catch (IOException e) {
                log.warn("delete SQL EXPLAIN request cache failed, path={}", requestCache, e);
            }
        }

        long expectedAffectedRows = 0L;
        for (SqlExplainResultMO item : results) {
            if (item.getEstimatedAffectedRows() != null) {
                expectedAffectedRows += item.getEstimatedAffectedRows();
            }
        }

        context.getApprovalDal().approvalMapper().updateExpectedAffectedRows(context.getApproval().getId(), expectedAffectedRows);
    }

    private ExplainPlanSpi findExplainSpi(DataSourceType dsType) {
        DsPluginInfo dsPlugin = PluginManager.findDsPlugin(dsType);
        List<ExplainPlanSpi> explains = dsPlugin == null ? Collections.emptyList() : dsPlugin.findSpi(ExplainPlanSpi.class);
        return explains.isEmpty() ? null : explains.get(0);
    }

    private File createRequestCache(PreInitContext context) {
        try {
            Path directory = Path.of(GlobalConfUtils.getTempDataHome(), "approval");
            Files.createDirectories(directory);
            return Files.createTempFile(directory, "explain-" + context.getApproval().getId() + "-", ".jsonl").toFile();
        } catch (IOException e) {
            throw new IllegalStateException("create DML EXPLAIN request cache failed", e);
        }
    }

    //
    // buildRequests
    //

    private void buildRequests(PreInitContext context, File requestCache, SqlExplainStatistics statistics) throws IOException {
        context.startPhase(ApprovalAnalysisStateMO.PHASE_PREPARING, null);
        try (BufferedWriter writer = Files.newBufferedWriter(requestCache.toPath(), StandardCharsets.UTF_8)) {
            this.approvalService.consumeSqlFile(context.getApproval().getId(), sql -> {
                try {
                    this.buildRequests4File(context, sql, writer, statistics);
                } catch (AntlerSyntaxException e) {
                    throw this.sqlAnalysisError(e);
                }
                return null;
            });
        }
    }

    private void buildRequests4File(PreInitContext context, Path sql, BufferedWriter writer, SqlExplainStatistics statistics) throws IOException {
        ExplainPlanSpi explainSpi = findExplainSpi(context.getDsConfig().getDataSourceType());
        if (explainSpi == null) {
            return;
        }

        int maxStatements = this.userConfigService.approvalExplainMaxSize();
        int maxStatementMegaBytes = this.systemDal.fetchSystemConf(RootUserConfig.Fields.approvalDmlExplainMaxStatementMegaByte, Integer.class, DEFAULT_MAX_STATEMENT_MEGABYTES);
        long maxStatementBytes = maxStatementMegaBytes * BYTES_PER_MEGABYTE;
        SqlEngineSpi sqlEngine = this.dmDsConfigService.fetchSqlEngineSpi(context.getDsConfig());
        SqlParserParameters parameters = this.dmDsConfigService.fetchSqlParserParameters(context.getDsConfig(), context.getDsLevels().levelsParam());
        RewriteSpi rewriteSpi = sqlEngine.rewriteSpi(parameters);

        DmApprovalDO approval = context.getApproval();
        AnalysisQueryOptions options = AnalysisQueryOptions.builder() //
            .currentUid(approval.getOwnerUid()) //
            .dataSourceId(approval.getBindDsId()) //
            .levels(context.getDsLevels().levelsParam()) //
            .parameters(parameters) //
            .skip(QueryAnalysisFeature.REWRITE, QueryAnalysisFeature.LINEAGE, QueryAnalysisFeature.MASKING) //
            .build();
        SqlExplainPreInitHandlerState buildState = SqlExplainPreInitHandlerState.builder() //
            .context(context) //
            .statistics(statistics) //
            .options(options) //
            .explainSpi(explainSpi) //
            .rewriteSpi(rewriteSpi) //
            .parameters(parameters) //
            .writer(writer) //
            .maxStatements(maxStatements) //
            .maxStatementBytes(maxStatementBytes) //
            .build();
        try (Reader reader = context.openReader(sql)) {
            try (Stream<SplitScript> scripts = this.queryAnalysisService.analysisSplitStream(context.getDsConfig(), reader, Collections.emptyList(), 1, 0)) {
                scripts.forEachOrdered(s -> this.buildRequest4Script(buildState, s));
            }
        }

        buildState.await();
    }

    private void buildRequest4Script(SqlExplainPreInitHandlerState buildState, SplitScript script) {
        try {
            Set<SplitQueryType> queryTypes = script.getType();
            boolean dml = isDml(queryTypes);
            boolean selectOnly = !dml && isSelect(queryTypes);
            if (!dml && !selectOnly) {
                return;
            }

            long statementBytes = script.getScript().getBytes(StandardCharsets.UTF_8).length;
            if (dml) {
                buildState.getStatistics().incrementDmlCount();
                if (statementBytes > buildState.getMaxStatementBytes()) {
                    buildState.getStatistics().incrementSkippedBySize();
                    return;
                }

                if (!buildState.select()) {
                    buildState.getStatistics().incrementSkippedByCount();
                    return;
                }
            } else {
                if (statementBytes > buildState.getMaxStatementBytes() || !buildState.selectQuery()) {
                    return;
                }
            }

            buildState.submit(() -> this.cacheExplainRequest(buildState, script, statementBytes, selectOnly));
        } finally {
            buildState.getContext().itemProcessed(script.getScript());
        }
    }

    private void cacheExplainRequest(SqlExplainPreInitHandlerState buildState, SplitScript script, long statementBytes, boolean selectOnly) {
        SqlExplainRequestMO record;
        try {
            record = this.prepareCachedExplainRequest(//
                    buildState.getContext(), script, buildState.getOptions(), buildState.getExplainSpi(), buildState.getRewriteSpi(), //
                    buildState.getParameters(), statementBytes, selectOnly);
        } catch (AntlerSyntaxException e) {
            throw this.sqlAnalysisError(e);
        }

        if (record == null) {
            return;
        }

        synchronized (buildState.getWriter()) {
            try {
                buildState.getWriter().write(JsonUtils.toJson(record));
                buildState.getWriter().newLine();
                buildState.getStatistics().incrementCachedCount();
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        }
    }

    private SqlExplainRequestMO prepareCachedExplainRequest(PreInitContext context, SplitScript script, AnalysisQueryOptions options, ExplainPlanSpi explainSpi, //
                                                            RewriteSpi rewriteSpi, SqlParserParameters parameters, long statementBytes, boolean selectOnly) {
        try (Stream<QueryRequest> requests = this.queryAnalysisService.analysisRequestsStream(context.getDsConfig(), new StringReader(script.getScript()), script
            .getScriptArgs(), script.getBodyStartCodeLine(), script.getBodyStartCodeColumn(), options)) {
            QueryRequest request = requests.findFirst().orElse(null);
            if (request == null) {
                return null;
            }

            request.setIndex(script.getIndex());
            return this.prepareExplainRequest(context, request, explainSpi, rewriteSpi, parameters, statementBytes, selectOnly);
        }
    }

    private SqlExplainRequestMO prepareExplainRequest(PreInitContext context, QueryRequest analyzed, ExplainPlanSpi explainSpi, RewriteSpi rewriteSpi, //
                                                      SqlParserParameters parameters, long statementBytes, boolean selectOnly) {
        SessionSpi sessionSpi = PluginManager.findSessionSpi(context.getDsConfig().getDataSourceType());
        if (sessionSpi == null) {
            return null;
        }

        QueryRequest request = sessionSpi.createQueryRequest(context.getDsConfig());
        request.setIndex(analyzed.getIndex());
        request.setQueryId(sessionSpi.newQueryId());
        request.setQueryBody(analyzed.getQueryBody());
        request.setQueryArgs(analyzed.getQueryArgs());
        request.setBodyStartCodeLine(analyzed.getBodyStartCodeLine());
        request.setQueryTypes(analyzed.getQueryTypes());
        request.setRelations(analyzed.getRelations());
        request.setDsType(analyzed.getDsType());
        request.setRequester(Requester.TICKET);
        boolean hasStatementEstimate = !selectOnly && hasInsertStatement(request.getRelations());
        boolean supportsNativeExplain = explainSpi.supportByQueryType(request.getQueryTypes());
        if (!hasStatementEstimate && supportsNativeExplain) {
            if (rewriteSpi == null) {
                supportsNativeExplain = false;
            } else {
                RewriteContext rewriteContext = new RewriteContext();
                rewriteContext.setParameters(parameters);
                String explainQuery = rewriteSpi.rewriteToExplain(request.getQueryId(), request.getQueryBody(), rewriteContext);
                if (StringUtils.isBlank(explainQuery)) {
                    supportsNativeExplain = false;
                } else {
                    request.setQueryBody(explainQuery);
                    request.setUseExplain(true);
                }
            }
        }

        if (selectOnly && !supportsNativeExplain) {
            return null;
        }

        request.getResultConf().setCacheResult(false);
        request.getResultConf().setReceiveMode(ReceiveMode.PAGE_FULL);
        request.getResultConf().setRefreshStatus(true);

        SqlExplainRequestMO record = new SqlExplainRequestMO();
        record.setIndex(request.getIndex());
        record.setStatementSizeBytes(statementBytes);
        record.setRequest(request);
        record.setNativeExplainSupported(supportsNativeExplain);
        record.setSelectStatement(selectOnly);
        return record;
    }

    private boolean isDml(Set<SplitQueryType> queryTypes) {
        return queryTypes != null && (queryTypes.contains(SplitQueryType.INSERT) || //
                                      queryTypes.contains(SplitQueryType.UPDATE) || //
                                      queryTypes.contains(SplitQueryType.DELETE) || //
                                      queryTypes.contains(SplitQueryType.MERGE));
    }

    private boolean isSelect(Set<SplitQueryType> queryTypes) {
        return queryTypes != null && queryTypes.contains(SplitQueryType.SELECT);
    }

    private boolean requiresNativeExplain(SqlExplainRequestMO record) {
        return record.isNativeExplainSupported() && !this.hasInsertStatement(record.getRequest().getRelations());
    }

    //
    // execRequests
    //

    private void executeRequests(PreInitContext context, File requestCache, SqlExplainStatistics statistics, List<SqlExplainResultMO> results) {
        context.startPhase(ApprovalAnalysisStateMO.PHASE_ANALYZING, statistics.getCachedCount());
        ExplainPlanSpi explainSpi = findExplainSpi(context.getDsConfig().getDataSourceType());
        if (explainSpi == null) {
            return;
        }

        boolean transactional = this.supportsTransaction(context);
        boolean selectSessionFailed = false;
        String sessionId = null;
        try (BufferedReader reader = Files.newBufferedReader(requestCache.toPath(), StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                SqlExplainRequestMO request = JsonUtils.toObj(line, SqlExplainRequestMO.class);
                if (request.isSelectStatement()) {
                    if (!selectSessionFailed && sessionId == null) {
                        try {
                            sessionId = this.createExplainSession(context, transactional);
                        } catch (RuntimeException e) {
                            selectSessionFailed = true;
                            log.warn("[Ticket Explain] create SELECT EXPLAIN session failed, ticketId={}, reason={}", //
                                    context.getApproval().getId(), ExceptionUtils.getRootCauseMessage(e));
                        }
                    }

                    if (sessionId != null) {
                        SqlExplainResultMO selectResult = this.executeOne4Select(context, sessionId, request, explainSpi);
                        if (selectResult != null) {
                            results.add(selectResult);
                        }
                    }
                } else {
                    if (sessionId == null && requiresNativeExplain(request)) {
                        sessionId = this.createExplainSession(context, transactional);
                    }

                    List<SqlExplainResultMO> requestResults = this.executeOne(context, sessionId, request, explainSpi, statistics);
                    results.addAll(requestResults);
                }

                context.itemProcessed();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            this.closeExplainSession(context, sessionId, transactional);
        }
    }

    private boolean supportsTransaction(PreInitContext context) {
        if (context == null || context.getDsConfig() == null || context.getDsConfig().getDataSourceType() == null) {
            return false;
        }

        try {
            RdbSupportSpi supportSpi = PluginManager.findRdbSupportSpi(context.getDsConfig().getDataSourceType());
            return supportSpi != null && supportSpi.supportChangeAutoCommit(context.getDsConfig()) != RdbSupportLevel.No;
        } catch (UnsupportedOperationException ignored) {
            return false;
        }
    }

    private String createExplainSession(PreInitContext context, boolean transactional) {
        SessionContextDTO sessionContext = DmDsUtils.createSessionCtx(context.getDsConfig(), context.getDsLevels().levelsParam());
        sessionContext.setSessionId(UUID.randomUUID().toString().replace("-", ""));
        // Isolated transaction rolled back before close when supported; keep readOnly=false for engines whose EXPLAIN writes plan tables (e.g. Dameng, HANA).
        if (transactional) {
            sessionContext.setRdbAutoCommit(false);
        }

        sessionContext.setRdbReadOnly(false);
        return this.queryService.createSession(context.getApproval().getOwnerUid(), context.getDsLevels(), sessionContext);
    }

    private void closeExplainSession(PreInitContext context, String sessionId, boolean transactional) {
        if (sessionId == null) {
            return;
        }

        if (transactional) {
            try {
                this.queryService.rollbackSession(context.getApproval().getOwnerUid(), sessionId);
            } catch (RuntimeException e) {
                log.warn("[Ticket Explain] rollback EXPLAIN session failed, ticketId={}, reason={}", //
                        context.getApproval().getId(), ExceptionUtils.getRootCauseMessage(e));
            }
        }

        try {
            this.queryService.closeSession(context.getApproval().getOwnerUid(), sessionId);
        } catch (RuntimeException e) {
            log.warn("[Ticket Explain] close EXPLAIN session failed, ticketId={}", context.getApproval().getId(), e);
        }
    }

    private SqlExplainResultMO executeOne4Select(PreInitContext context, String sessionId, SqlExplainRequestMO record, ExplainPlanSpi explainSpi) {
        QueryRequest request = record.getRequest();
        try {
            request.setUseExplain(true);
            ResultList resultList = this.queryService.syncExecuteQuery(context.getApproval().getOwnerUid(), sessionId, request);
            List<Result> rawResults = resultList == null ? Collections.emptyList() : resultList.getResultList();
            if (findFirstError(rawResults) != null) {
                return null;
            }

            ExplainPlan plan = explainSpi.analyze(rawResults, request.getRelations());
            if (plan == null || CollectionUtils.isEmpty(plan.getNodes())) {
                return null;
            }

            SqlExplainResultMO result = new SqlExplainResultMO();
            result.setIndex(record.getIndex());
            if (request.getBodyStartCodeLine() > 0) {
                result.setStatementStartLine(request.getBodyStartCodeLine());
            }

            result.setStatementSizeBytes(record.getStatementSizeBytes());
            result.setActions(Collections.singleton(BehaviorAction.READ));
            result.setSubjects(collectReadSubjects(request.getRelations()));
            result.setStatus(SqlExplainStatus.SUCCESS);
            result.setExplainPlan(plan);
            return result;
        } catch (RuntimeException e) {
            log.warn("[Ticket Explain] SELECT EXPLAIN failed, ticketId={}, index={}, reason={}", //
                    context.getApproval().getId(), record.getIndex(), ExceptionUtils.getRootCauseMessage(e));
            return null;
        }
    }

    private List<String> collectReadSubjects(List<BehaviorRelation> relations) {
        if (CollectionUtils.isEmpty(relations)) {
            return Collections.emptyList();
        }

        Set<String> subjects = new LinkedHashSet<>();
        for (BehaviorRelation relation : relations) {
            if (relation == null || relation.getAction() != BehaviorAction.READ || relation.getSubject() == null) {
                continue;
            }

            String objectPath = relation.getSubject().getObjectPath();
            if (StringUtils.isNotBlank(objectPath)) {
                subjects.add(objectPath);
            }
        }
        return new ArrayList<>(subjects);
    }

    private List<SqlExplainResultMO> executeOne(PreInitContext context, String sessionId, SqlExplainRequestMO record, ExplainPlanSpi explainSpi, SqlExplainStatistics statistics) {
        QueryRequest request = record.getRequest();
        List<SqlExplainResultMO> results = createResultsByAffectedObjects(request, record.getStatementSizeBytes());

        try {
            if (hasInsertStatement(request.getRelations())) {
                return executeOne4Insert(request, explainSpi, results);
            } else if (!record.isNativeExplainSupported()) {
                return executeOne4Unsupported(results);
            } else {
                return this.executeOne4NativeExplain(context, sessionId, request, explainSpi, statistics, results);
            }
        } catch (RuntimeException e) {
            for (SqlExplainResultMO result : results) {
                result.setStatus(SqlExplainStatus.FAILED);
                result.setMessage(e.getMessage());
            }

            statistics.incrementFailedCount();
            log.warn("DML EXPLAIN failed, ticketId={}, index={}", context.getApproval().getId(), record.getIndex(), e);
            return results;
        }
    }

    private List<SqlExplainResultMO> executeOne4Insert(QueryRequest request, ExplainPlanSpi explainSpi, List<SqlExplainResultMO> results) {
        ExplainPlan plan = explainSpi.analyze(Collections.emptyList(), request.getRelations());
        for (SqlExplainResultMO result : results) {
            result.setExplainPlan(plan);
            result.setEstimatedAffectedRows(this.insertAffectedRows(result.getSubjects(), plan));
            result.setStatus(SqlExplainStatus.SUCCESS);
        }
        return results;
    }

    private List<SqlExplainResultMO> executeOne4Unsupported(List<SqlExplainResultMO> results) {
        for (SqlExplainResultMO result : results) {
            result.setStatus(SqlExplainStatus.UNSUPPORTED);
        }
        return results;
    }

    private List<SqlExplainResultMO> executeOne4NativeExplain(PreInitContext context, String sessionId, QueryRequest request, ExplainPlanSpi explainSpi, //
                                                              SqlExplainStatistics statistics, List<SqlExplainResultMO> results) {
        statistics.incrementExecutedCount();
        request.setUseExplain(true);
        ResultList resultList = this.queryService.syncExecuteQuery(context.getApproval().getOwnerUid(), sessionId, request);
        List<Result> rawResults = resultList == null ? Collections.emptyList() : resultList.getResultList();
        Result failure = findFirstError(rawResults);
        if (failure != null) {
            for (SqlExplainResultMO result : results) {
                result.setStatus(SqlExplainStatus.FAILED);
                result.setMessage(failure.getMessage());
            }

            statistics.incrementFailedCount();
            return results;
        }

        ExplainPlan plan = explainSpi.analyze(rawResults, request.getRelations());
        for (SqlExplainResultMO result : results) {
            result.setExplainPlan(plan);
            result.setEstimatedAffectedRows(insertAffectedRows(result.getSubjects(), plan));
            result.setStatus(SqlExplainStatus.SUCCESS);
        }
        return results;
    }

    private Result findFirstError(List<Result> rawResults) {
        if (rawResults == null) {
            return null;
        }

        for (Result value : rawResults) {
            if (value == null) {
                continue;
            }

            if (!value.isSuccess()) {
                return value;
            }

            if (value instanceof ResultMessage message && message.getLevel() == MessageLevel.Error) {
                return value;
            }
        }
        return null;
    }

    private Long insertAffectedRows(List<String> subjects, ExplainPlan plan) {
        if (subjects == null || subjects.isEmpty() || plan == null || plan.getNodes() == null) {
            return null;
        }
        List<Double> estimates = plan.getNodes()
            .stream()
            .filter(node -> subjects.contains(node.getObjectPath()))
            .map(ExplainPlanNode::getEstimatedRows)
            .filter(Objects::nonNull)
            .toList();
        if (estimates.isEmpty()) {
            return null;
        }
        return Math.round(estimates.stream().mapToDouble(Double::doubleValue).sum());
    }

    private List<SqlExplainResultMO> createResultsByAffectedObjects(QueryRequest request, long statementBytes) {
        Map<String, Set<BehaviorAction>> actionsBySubject = new LinkedHashMap<>();
        if (request.getRelations() != null) {
            for (BehaviorRelation relation : request.getRelations()) {
                if (relation == null || !ExplainPlanSpi.AFFECTED_ROW_ACTIONS.contains(relation.getAction())) {
                    continue;
                }
                String objectPath = relation.getSubject() == null ? null : relation.getSubject().getObjectPath();
                actionsBySubject.computeIfAbsent(objectPath, key -> new LinkedHashSet<>()).add(relation.getAction());
            }
        }

        List<SqlExplainResultMO> results = new ArrayList<>();
        for (Map.Entry<String, Set<BehaviorAction>> entry : actionsBySubject.entrySet()) {
            SqlExplainResultMO result = new SqlExplainResultMO();
            result.setIndex(request.getIndex());
            if (request.getBodyStartCodeLine() > 0) {
                result.setStatementStartLine(request.getBodyStartCodeLine());
            }

            result.setStatementSizeBytes(statementBytes);
            result.setActions(entry.getValue());

            if (entry.getKey() == null) {
                result.setSubjects(Collections.emptyList());
            } else {
                result.setSubjects(Collections.singletonList(entry.getKey()));
            }
            results.add(result);
        }
        return results;
    }

    // Utils

    private boolean hasInsertStatement(List<BehaviorRelation> relations) {
        if (relations == null || relations.isEmpty()) {
            return false;
        }
        List<BehaviorRelation> writes = relations.stream().filter(r -> {
            return r != null && ExplainPlanSpi.AFFECTED_ROW_ACTIONS.contains(r.getAction());
        }).toList();

        return !writes.isEmpty() && writes.stream().allMatch(r -> {
            return r.getInsertRows() != null;
        });
    }

}
