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
package com.clougence.clouddm.console.web.component.detectrule.impl;

import java.io.StringReader;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import lombok.extern.slf4j.Slf4j;

import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.console.web.component.detectrule.SecRulesCheckContext;
import com.clougence.clouddm.console.web.component.detectrule.SecRulesCheckResult;
import com.clougence.clouddm.console.web.component.detectrule.SecRulesCheckSession;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.util.DmConvertUtils;
import com.clougence.clouddm.platform.dal.access.entry.DsEntry;
import com.clougence.clouddm.platform.dal.access.entry.EnvEntry;
import com.clougence.clouddm.platform.dal.access.entry.UserEntry;
import com.clougence.clouddm.platform.dal.model.secrule.WarnLevel;
import com.clougence.clouddm.sdk.service.secrules.*;
import com.clougence.clouddm.sdk.sql.analysis.behavior.TargetType;
import com.clougence.clouddm.sdk.sql.analysis.security.ContextInfo;
import com.clougence.clouddm.sdk.sql.analysis.security.SecDomainResolveSpi;
import com.clougence.clouddm.sdk.sql.parser.SplitQueryType;
import com.clougence.clouddm.sdk.sql.parser.SplitScript;
import com.clougence.clouddm.sdk.ui.browser.DsBrowseSpi;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.StringUtils;

@Slf4j
final class SecRulesCheckSession4Batch implements SecRulesCheckSession {

    private static final String  RULE_ID_MAX_STATEMENTS = "rule_ticket_001";
    private static final String  RULE_ID_MIXED_DML_DDL  = "rule_ticket_002";
    private static final String  PARAM_MAX_STATEMENTS   = "maxStatements";
    private static final String  PARAM_ALLOW_MIXED      = "allowMixed";
    private static final int     DEFAULT_MAX_STATEMENTS = 100;
    private static final boolean DEFAULT_ALLOW_MIXED    = false;

    private static final Set<SplitQueryType> DML_TYPES = Collections.unmodifiableSet(EnumSet.of(//
            SplitQueryType.INSERT, SplitQueryType.UPDATE, SplitQueryType.DELETE, SplitQueryType.MERGE));

    // 归类标准：隐式提交或影响整个事务块的结构、权限变更；SWITCH_*、TRANSACTION、DATA_IMPORT 等不影响事务块的语句不在其中。
    private static final Set<SplitQueryType> DDL_TYPES = Collections.unmodifiableSet(EnumSet.of(//
            SplitQueryType.CREATE_CATALOG, SplitQueryType.ALTER_CATALOG, SplitQueryType.DROP_CATALOG, SplitQueryType.RENAME_CATALOG, SplitQueryType.COMMENT_CATALOG, //
            SplitQueryType.CREATE_SCHEMA, SplitQueryType.ALTER_SCHEMA, SplitQueryType.DROP_SCHEMA, SplitQueryType.RENAME_SCHEMA, SplitQueryType.COMMENT_SCHEMA, //
            SplitQueryType.CREATE_TABLESPACE, SplitQueryType.ALTER_TABLESPACE, SplitQueryType.DROP_TABLESPACE, SplitQueryType.RENAME_TABLESPACE, SplitQueryType.COMMENT_TABLESPACE, //
            SplitQueryType.CREATE_TABLE, SplitQueryType.ALTER_TABLE, SplitQueryType.DROP_TABLE, SplitQueryType.RENAME_TABLE, SplitQueryType.COMMENT_TABLE, //
            SplitQueryType.TRUNCATE_TABLE, SplitQueryType.ADMIN_TABLE, //
            SplitQueryType.CREATE_TIMESERIES, SplitQueryType.DROP_TIMESERIES, //
            SplitQueryType.ADD_COLUMN, SplitQueryType.ALTER_COLUMN, SplitQueryType.DROP_COLUMN, SplitQueryType.RENAME_COLUMN, SplitQueryType.COMMENT_COLUMN, SplitQueryType.TRUNCATE_COLUMN, //
            SplitQueryType.ADD_CONSTRAINT, SplitQueryType.ALTER_CONSTRAINT, SplitQueryType.DROP_CONSTRAINT, SplitQueryType.RENAME_CONSTRAINT, SplitQueryType.COMMENT_CONSTRAINT, //
            SplitQueryType.ADD_INDEX, SplitQueryType.ALTER_INDEX, SplitQueryType.DROP_INDEX, SplitQueryType.RENAME_INDEX, SplitQueryType.COMMENT_INDEX, //
            SplitQueryType.ADD_PARTITION, SplitQueryType.DROP_PARTITION, SplitQueryType.ALTER_PARTITION, SplitQueryType.TRUNCATE_PARTITION, SplitQueryType.ADMIN_PARTITION, SplitQueryType.COMMENT_PARTITION, //
            SplitQueryType.CREATE_VIEW, SplitQueryType.ALTER_VIEW, SplitQueryType.DROP_VIEW, SplitQueryType.RENAME_VIEW, SplitQueryType.COMMENT_VIEW, SplitQueryType.COMMENT_MATERIALIZED_VIEW, //
            SplitQueryType.CREATE_SEQUENCE, SplitQueryType.ALTER_SEQUENCE, SplitQueryType.DROP_SEQUENCE, SplitQueryType.RENAME_SEQUENCE, SplitQueryType.COMMENT_SEQUENCE, //
            SplitQueryType.CREATE_TYPE, SplitQueryType.ALTER_TYPE, SplitQueryType.DROP_TYPE, SplitQueryType.RENAME_TYPE, SplitQueryType.COMMENT_TYPE, SplitQueryType.COMMENT_DOMAIN, //
            SplitQueryType.COMMENT_CLASS, SplitQueryType.ADMIN_TYPE, //
            SplitQueryType.CREATE_SYNONYM, SplitQueryType.ALTER_SYNONYM, SplitQueryType.DROP_SYNONYM, SplitQueryType.RENAME_SYNONYM, SplitQueryType.COMMENT_SYNONYM, //
            SplitQueryType.CREATE_PROG_OBJ, SplitQueryType.ALTER_PROG_OBJ, SplitQueryType.DROP_PROG_OBJ, SplitQueryType.RENAME_PROG_OBJ, SplitQueryType.COMMENT_PROG_OBJ, //
            SplitQueryType.COMMENT_FUNCTION, SplitQueryType.COMMENT_PROCEDURE, SplitQueryType.COMMENT_PACKAGE, SplitQueryType.COMMENT_OPERATOR, SplitQueryType.ADMIN_PROG_OBJ, //
            SplitQueryType.CREATE_TRIGGER, SplitQueryType.ALTER_TRIGGER, SplitQueryType.DROP_TRIGGER, SplitQueryType.RENAME_TRIGGER, SplitQueryType.COMMENT_TRIGGER, //
            SplitQueryType.CREATE_EVENT, SplitQueryType.ALTER_EVENT, SplitQueryType.DROP_EVENT, SplitQueryType.RENAME_EVENT, SplitQueryType.COMMENT_EVENT, //
            SplitQueryType.CREATE_JOB, SplitQueryType.ALTER_JOB, SplitQueryType.DROP_JOB, SplitQueryType.RENAME_JOB, SplitQueryType.COMMENT_JOB, SplitQueryType.ADMIN_JOB, //
            SplitQueryType.CREATE_RESOURCE_GROUP, SplitQueryType.ALTER_RESOURCE_GROUP, SplitQueryType.DROP_RESOURCE_GROUP, SplitQueryType.ADMIN_RESOURCE_GROUP, //
            SplitQueryType.CREATE_LIBRARY, SplitQueryType.ALTER_LIBRARY, SplitQueryType.DROP_LIBRARY, SplitQueryType.COMMENT_LIBRARY, //
            SplitQueryType.COMMENT_CONTEXT, SplitQueryType.COMMENT_DIRECTORY, SplitQueryType.COMMENT_LINK, //
            SplitQueryType.CREATE_REPLICATION, SplitQueryType.ALTER_REPLICATION, SplitQueryType.DROP_REPLICATION, SplitQueryType.ADMIN_REPLICATION, //
            SplitQueryType.CREATE_PUB_SUB, SplitQueryType.ALTER_PUB_SUB, SplitQueryType.DROP_PUB_SUB, SplitQueryType.ADMIN_PUB_SUB, //
            SplitQueryType.CREATE_LOG, SplitQueryType.ALTER_LOG, SplitQueryType.DROP_LOG, SplitQueryType.ADMIN_LOG, SplitQueryType.MAINTAIN_LOG, //
            SplitQueryType.CREATE_POLICY, SplitQueryType.ALTER_POLICY, SplitQueryType.DROP_POLICY, //
            SplitQueryType.CREATE_USER, SplitQueryType.ALTER_USER, SplitQueryType.DROP_USER, SplitQueryType.RENAME_USER, SplitQueryType.COMMENT_USER, //
            SplitQueryType.CREATE_ROLE, SplitQueryType.ALTER_ROLE, SplitQueryType.DROP_ROLE, SplitQueryType.RENAME_ROLE, SplitQueryType.COMMENT_ROLE, SplitQueryType.COMMENT_PROFILE, //
            SplitQueryType.GRANT, SplitQueryType.REVOKE, SplitQueryType.TRANSFER_PRIVILEGE));

    private final DataSourceType                      dsType;
    private final String                              specName;
    private final SecDomainResolveSpi                 resolveSpi;
    private final ContextInfo                         contextInfo;
    private final DsEntry                             dsEntry;
    private final UserEntry                           userEntry;
    private final EnvEntry                            envEntry;
    private final DsBrowseSpi                         browseSpi;
    private final SecRulesCheckerService              checkerSpi;
    private final String                              currentCatalog;
    private final String                              currentSchema;
    private final Requester                           requester;
    private final WarnLevel                           unsupportedLevel;
    private final List<PreparedRule>                  genericRules;
    private final Map<TargetType, List<PreparedRule>> rulesByTarget;
    private final List<CheckerRule>                   ticketRules;

    private long                                      statementCount;
    private boolean                                   hasDml;
    private boolean                                   hasDdl;

    SecRulesCheckSession4Batch(DataSourceType dsType, String specName, SecDomainResolveSpi resolveSpi, ContextInfo contextInfo, DsEntry dsEntry, UserEntry userEntry,
                               EnvEntry envEntry, DsBrowseSpi browseSpi, SecRulesCheckerService checkerSpi, SecRulesCheckContext context, List<PreparedRule> genericRules,
                               Map<TargetType, List<PreparedRule>> rulesByTarget, List<CheckerRule> ticketRules){
        this.dsType = dsType;
        this.specName = specName;
        this.resolveSpi = resolveSpi;
        this.contextInfo = contextInfo;
        this.dsEntry = dsEntry;
        this.userEntry = userEntry;
        this.envEntry = envEntry;
        this.browseSpi = browseSpi;
        this.checkerSpi = checkerSpi;
        this.currentCatalog = context.getCurrentCatalog();
        this.currentSchema = context.getCurrentSchema();
        this.requester = context.getRequester();
        this.unsupportedLevel = context.getUnsupportedLevel();
        this.genericRules = genericRules;
        this.rulesByTarget = rulesByTarget;
        this.ticketRules = ticketRules == null ? Collections.emptyList() : ticketRules;
    }

    @Override
    public boolean isEnabled() { return true; }

    @Override
    public SecRulesCheckResult applyCheck(String querySql, int baseCodeLine, int baseCodeColumn) {
        List<RuleDomain> domainList;
        try {
            try (StringReader reader = new StringReader(querySql); Stream<RuleDomain> stream = this.resolveSpi.resolveDomainStream(//
                    this.dsType, reader, baseCodeLine, baseCodeColumn, this.contextInfo)) {
                domainList = stream.toList();
            }
            if (CollectionUtils.isEmpty(domainList)) {
                return this.resultUnsupported();
            }
        } catch (UnsupportedOperationException e) {
            return this.resultUnsupported();
        }

        SecRulesCheckResult result = new SecRulesCheckResult();
        result.setSpecName(this.specName);
        for (RuleDomain ruleDomain : domainList) {
            List<PreparedRule> checkerRules = ruleDomain.getSqlTarget() == null ? this.genericRules : this.rulesByTarget.get(ruleDomain.getSqlTarget());
            if (CollectionUtils.isEmpty(checkerRules)) {
                continue;
            }

            CheckerData checkerDomain = new CheckerData(querySql, ruleDomain);
            checkerDomain.setDsLevelsDef(this.browseSpi.getLevels());
            checkerDomain.setCurrentCatalog(this.currentCatalog);
            checkerDomain.setCurrentSchema(this.currentSchema);
            checkerDomain.setStartLine(ruleDomain.getSplitScript().getBodyStartCodeLine());
            checkerDomain.setStartColumn(ruleDomain.getSplitScript().getBodyStartCodeColumn());
            checkerDomain.getDomain().setEnvId(this.dsEntry.getEnvId());
            checkerDomain.getDomain().setEnvName(this.envEntry.getEnvName());
            checkerDomain.getDomain().setDsId(this.dsEntry.getDsNumId());
            checkerDomain.getDomain().setDsName(this.dsEntry.getDsInstId());
            checkerDomain.getDomain().setDsType(this.dsEntry.getDsType());
            checkerDomain.getDomain().setUserName(this.userEntry.getUserName());
            checkerDomain.getDomain().setUserRole(this.userEntry.getRoleName());
            checkerDomain.getDomain().setPrimaryUid(this.userEntry.getParentUid());

            this.doCheckDomain(checkerDomain, checkerRules, result);
        }
        return result;
    }

    @Override
    public void applyTicketCheck(SplitScript script) {
        if (this.ticketRules.isEmpty() || script == null || !hasSqlContent(script.getScript())) {
            return;
        }

        this.statementCount++;
        Set<SplitQueryType> types = script.getType();
        if (types == null || types.isEmpty()) {
            return;
        }
        for (SplitQueryType type : types) {
            if (DML_TYPES.contains(type)) {
                this.hasDml = true;
            } else if (DDL_TYPES.contains(type)) {
                this.hasDdl = true;
            }
        }
    }

    @Override
    public SecRulesCheckResult toCheckResult() {
        SecRulesCheckResult result = new SecRulesCheckResult();
        result.setSpecName(this.specName);
        for (CheckerRule rule : this.ticketRules) {
            String ruleId = rule.getRuleId();
            String ruleName = DmConvertUtils.tryRuleI18nMessage(rule.getRuleName());
            Map<String, String> params = rule.getParameters() == null ? Collections.emptyMap() : rule.getParameters();

            if (RULE_ID_MAX_STATEMENTS.equals(ruleId)) {
                int maxStatements = parseMaxStatements(params.get(PARAM_MAX_STATEMENTS));
                if (this.statementCount > maxStatements) {
                    Map<String, Object> detail = new LinkedHashMap<>();
                    detail.put("code", "MAX_STATEMENTS");
                    detail.put("statementCount", this.statementCount);
                    detail.put("maxStatements", maxStatements);
                    detail.put("hasDml", this.hasDml);
                    detail.put("hasDdl", this.hasDdl);
                    String message = DmI18nUtils.getMessage("RULE_M_TICKET_MAX_STATEMENTS", this.statementCount, maxStatements);
                    result.addResult(ruleName, rule.getLevel(), detail, message);
                }
            } else if (RULE_ID_MIXED_DML_DDL.equals(ruleId)) {
                boolean allowMixed = parseAllowMixed(params.get(PARAM_ALLOW_MIXED));
                if (!allowMixed && this.hasDml && this.hasDdl) {
                    Map<String, Object> detail = new LinkedHashMap<>();
                    detail.put("code", "MIXED_DML_DDL");
                    detail.put("statementCount", this.statementCount);
                    detail.put("hasDml", this.hasDml);
                    detail.put("hasDdl", this.hasDdl);
                    String message = DmI18nUtils.getMessage("RULE_M_TICKET_MIXED_DML_DDL");
                    result.addResult(ruleName, rule.getLevel(), detail, message);
                }
            }
        }
        return result;
    }

    private void doCheckDomain(CheckerData checkerDomain, List<PreparedRule> rules, SecRulesCheckResult result) {
        CheckerOptions options = new CheckerOptions();
        options.setDsType(checkerDomain.getDomain().getDsType());
        options.setRequester(this.requester);

        for (PreparedRule preparedRule : rules) {
            CheckerRule checker = preparedRule.checkerRule();
            options.setParameters(checker.getParameters());

            SecResult res = this.checkerSpi.doChecker(checker, checkerDomain, options);
            result.addLogger(checker.getRuleName(), res.getLogger());
            if (!res.isSuccessful()) {
                Map<String, String> messageParams = new HashMap<>();
                messageParams.putAll(options.getParameters());
                messageParams.putAll(res.getOutParams());
                String message = DmConvertUtils.resolveMessageArgs(preparedRule.description(), messageParams);
                result.addResult(preparedRule.name(), checker.getLevel(), res.getResult(), message, checkerDomain.getDomain().getSplitScript());
            }
        }
    }

    private SecRulesCheckResult resultUnsupported() {
        if (this.unsupportedLevel == WarnLevel.PASS) {
            return SecRulesCheckResult.EMPTY;
        }

        String unsupportedName = DmI18nUtils.getMessage(I18nDmMsgKeys.CHECKRULES_RULE_UNSUPPORTED_NAME_MESSAGE.name());
        String unsupportedMsg = DmI18nUtils.getMessage(I18nDmMsgKeys.CHECKRULES_RULE_UNSUPPORTED_MSG_MESSAGE.name());
        SecRulesCheckResult result = new SecRulesCheckResult();
        result.addResult(unsupportedName, this.unsupportedLevel.getRuleLevel(), null, unsupportedMsg);
        return result;
    }

    private static int parseMaxStatements(String value) {
        if (StringUtils.isNotBlank(value)) {
            try {
                int parsed = Integer.parseInt(value.trim());
                if (parsed > 0) {
                    return parsed;
                }
            } catch (NumberFormatException e) {
                // ignore and fall back to default
            }
            log.warn("invalid maxStatements value '" + value + "' for ticket rule, fall back to default " + DEFAULT_MAX_STATEMENTS);
        }
        return DEFAULT_MAX_STATEMENTS;
    }

    private static boolean parseAllowMixed(String value) {
        if (StringUtils.isBlank(value)) {
            return DEFAULT_ALLOW_MIXED;
        }
        return StringUtils.equalsIgnoreCase(value.trim(), "true");
    }

    private static boolean hasSqlContent(String sql) {
        return StringUtils.isNotBlank(stripSqlComments(sql));
    }

    private static String stripSqlComments(String sql) {
        if (StringUtils.isBlank(sql)) {
            return "";
        }

        StringBuilder out = new StringBuilder(sql.length());
        int len = sql.length();
        int i = 0;
        char quote = 0;
        while (i < len) {
            char c = sql.charAt(i);
            if (quote != 0) {
                out.append(c);
                if (c == '\\' && i + 1 < len) {
                    out.append(sql.charAt(i + 1));
                    i += 2;
                    continue;
                }
                if (c == quote) {
                    if (i + 1 < len && sql.charAt(i + 1) == quote) {
                        out.append(sql.charAt(i + 1));
                        i += 2;
                        continue;
                    }
                    quote = 0;
                }
                i++;
                continue;
            }

            if (c == '\'' || c == '"' || c == '`') {
                quote = c;
                out.append(c);
                i++;
                continue;
            }
            if (c == '-' && i + 1 < len && sql.charAt(i + 1) == '-') {
                i += 2;
                while (i < len && sql.charAt(i) != '\n' && sql.charAt(i) != '\r') {
                    i++;
                }
                continue;
            }
            if (c == '#') {
                i++;
                while (i < len && sql.charAt(i) != '\n' && sql.charAt(i) != '\r') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < len && sql.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < len && !(sql.charAt(i) == '*' && sql.charAt(i + 1) == '/')) {
                    i++;
                }
                i = i + 1 < len ? i + 2 : len;
                continue;
            }

            out.append(c);
            i++;
        }
        return out.toString();
    }

    record PreparedRule(CheckerRule checkerRule, String name, String description) {
    }
}
