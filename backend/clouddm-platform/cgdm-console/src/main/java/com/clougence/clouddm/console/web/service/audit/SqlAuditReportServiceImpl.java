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
package com.clougence.clouddm.console.web.service.audit;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.clougence.clouddm.api.common.boot.UnifiedPostConstruct;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.console.sqlaudit.SqlStatus;
import com.clougence.clouddm.console.web.component.cluster.ConsoleClusterService;
import com.clougence.clouddm.console.web.component.config.RootUserConfig;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.model.vo.audit.SqlAuditReportDayVO;
import com.clougence.clouddm.console.web.model.vo.audit.SqlAuditReportDsVO;
import com.clougence.clouddm.console.web.model.vo.audit.SqlAuditReportHourVO;
import com.clougence.clouddm.console.web.model.vo.audit.SqlAuditReportVO;
import com.clougence.clouddm.console.web.service.auth.RdpUserService;
import com.clougence.clouddm.platform.dal.access.DataSourceDal;
import com.clougence.clouddm.platform.dal.access.ExecutionDal;
import com.clougence.clouddm.platform.dal.access.MonitorDal;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.mapper.execution.DmExecSqlAuditStatMapper;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecSqlAuditDO;
import com.clougence.clouddm.platform.dal.model.execution.DmExecSqlAuditStatDO;
import com.clougence.clouddm.platform.dal.model.monitor.DmMonOpAuditDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysUserConfDO;
import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorAction;
import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorRelation;
import com.clougence.utils.NumberUtils;
import com.clougence.utils.ThreadUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

/**
 * SQL audit details are deleted after the retention days, so every day is summarized into
 * {@code dm_exec_sql_audit_stat} once a day and kept there forever. The report only reads that table,
 * so it never shows today. The cleanup never deletes details of a day that is not summarized yet.
 */
@Slf4j
@Service
public class SqlAuditReportServiceImpl implements SqlAuditReportService, UnifiedPostConstruct {

    private static final LocalTime        ARCHIVE_TIME            = LocalTime.of(1, 0);
    private static final int             AUDIT_BATCH_SIZE        = 2000;
    private static final int             STAT_INSERT_BATCH_SIZE  = 500;
    private static final int             MAX_REPORT_DAYS         = 366;
    private static final int             HOUR_COUNT              = 24;
    private static final int             TOP_DATA_SOURCE_COUNT   = 10;
    private static final int             DEFAULT_RETENTION_DAYS  = 30;
    private static final int             MIN_RETENTION_DAYS      = 1;
    private static final int             MAX_RETENTION_DAYS      = 60;
    // A day is archived again when one of its details changed after the last run without failures.
    // The first scan has to reach back further than one day: the application may be restarted between two daily runs.
    private static final long            CHANGED_SCAN_OVERLAP_MS = Duration.ofMinutes(5).toMillis();
    private static final long            FIRST_CHANGED_SCAN_MS   = Duration.ofHours(48).toMillis();
    private static final long            MAX_CHANGED_LOOKBACK_MS = Duration.ofDays(7).toMillis();
    private static final Set<SqlStatus>  EXECUTED_STATUSES       = EnumSet.of(SqlStatus.SUCCESS, SqlStatus.FAILURE, SqlStatus.ERROR, SqlStatus.ROLLBACK);

    @Resource
    private DataSourceDal               dsDal;
    @Resource
    private ExecutionDal                execDal;
    @Resource
    private MonitorDal                  monitorDal;
    @Resource
    private SystemDal                   systemDal;
    @Resource
    private RdpUserService              userService;
    @Resource
    private ConsoleClusterService       cluster;
    @Resource
    private PlatformTransactionManager  txManager;

    private final AtomicBoolean         inited                  = new AtomicBoolean();
    private ScheduledThreadPoolExecutor scheduledThreadPoolExecutor;
    private long                        lastCleanRunTime;

    @Override
    public SqlAuditReportVO queryReport(String puid, String startDate, String endDate) {
        LocalDate start = parseDate(startDate);
        LocalDate end = parseDate(endDate);
        checkDateRange(start, end);

        // Today is archived the next night, so the report ends yesterday.
        LocalDate reportEnd = end;
        if (!end.isBefore(LocalDate.now())) {
            reportEnd = LocalDate.now().minusDays(1);
        }

        // The statistics and the operation audit are read up to the same day, so the user count matches the other numbers.
        List<DmExecSqlAuditStatDO> stats = new ArrayList<>();
        // The users of the report are the accounts in the SQL audit together with the accounts in the operation audit.
        List<DmMonOpAuditDO> operationAudit = new ArrayList<>();
        if (!reportEnd.isBefore(start)) {
            stats = this.execDal.sqlAuditStatMapper().listStatByTimeRange(puid, toDayStart(start), toDayStart(reportEnd.plusDays(1)));
            operationAudit = this.monitorDal.opAuditMapper().listActiveUidsByHour(puid, toDayStart(start), toDayStart(reportEnd.plusDays(1)));
        }

        return buildReport(stats, operationAudit, start, reportEnd);
    }

    private LocalDate parseDate(String date) {
        try {
            return LocalDate.parse(date);
        } catch (DateTimeParseException e) {
            String msg = "Parse SQL audit report date failed, date: " + date;
            log.error(msg, e);
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.SQL_AUDIT_REPORT_DATE_INVALID.name()));
        }
    }

    private void checkDateRange(LocalDate start, LocalDate end) {
        if (start.isAfter(end) || end.isAfter(LocalDate.now())) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.SQL_AUDIT_REPORT_DATE_INVALID.name()));
        }
        if (ChronoUnit.DAYS.between(start, end) >= MAX_REPORT_DAYS) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.SQL_AUDIT_REPORT_RANGE_TOO_LONG.name()));
        }
    }

    private SqlAuditReportVO buildReport(List<DmExecSqlAuditStatDO> stats, List<DmMonOpAuditDO> operationAudit, LocalDate start, LocalDate reportEnd) {
        SqlAuditReportVO report = new SqlAuditReportVO();
        buildTrend(stats, operationAudit, start, reportEnd, report);

        Map<Long, SqlAuditReportDsVO> dataSources = new HashMap<>();
        long sqlCount = 0;
        long changeCount = 0;
        long affectRows = 0;
        long queryRows = 0;

        for (DmExecSqlAuditStatDO stat : stats) {
            sqlCount += stat.getSqlCount();
            changeCount += stat.getChangeCount();
            affectRows += stat.getAffectRows();
            queryRows += stat.getQueryRows();

            SqlAuditReportDsVO dataSource = dataSources.get(stat.getDsId());
            if (dataSource == null) {
                dataSource = new SqlAuditReportDsVO();
                dataSource.setDsId(stat.getDsId());
                // Kept for a data source that is deleted later, the list below replaces it with the current name.
                dataSource.setDsName(stat.getDsDesc());
                dataSource.setSqlCount(0);
                dataSources.put(stat.getDsId(), dataSource);
            }
            dataSource.setSqlCount(dataSource.getSqlCount() + stat.getSqlCount());
        }

        List<SqlAuditReportDsVO> topDataSources = new ArrayList<>(dataSources.values());
        topDataSources.sort(Comparator.comparingLong(SqlAuditReportDsVO::getSqlCount).reversed().thenComparing(SqlAuditReportDsVO::getDsId));
        if (topDataSources.size() > TOP_DATA_SOURCE_COUNT) {
            topDataSources = topDataSources.subList(0, TOP_DATA_SOURCE_COUNT);
        }

        // The list shows the same instance name, type and remark as the SQL audit list. A deleted data source
        // only has its row marked as DELETED, so it is shown the same way; the stored name is only used when the row is gone.
        for (SqlAuditReportDsVO dataSource : topDataSources) {
            DmDsDO dsDO = this.dsDal.dsMapper().selectById(dataSource.getDsId());
            if (dsDO != null) {
                dataSource.setDsName(dsDO.getInstanceId());
                dataSource.setDsType(dsDO.getDataSourceType());
                dataSource.setDsRemark(dsDO.getInstanceDesc());
            }
        }

        report.setSqlCount(sqlCount);
        report.setChangeCount(changeCount);
        report.setAffectRows(affectRows);
        report.setQueryRows(queryRows);
        report.setTopDataSources(topDataSources);
        return report;
    }

    /**
     * Fills the trend of the report and its user counts.
     * One day is shown by hour, a longer range by day. Every hour or day of the range gets a point, so the lines have no gaps.
     * A range without an archived day is shown by hour as well, for example "this month" on the first day of a month.
     * The users of a point are the accounts in the SQL audit of that hour or day together with the accounts in the operation
     * audit of it. They are counted per point, so the points do not add up to the user count of the whole range.
     */
    private void buildTrend(List<DmExecSqlAuditStatDO> stats, List<DmMonOpAuditDO> operationAudit, LocalDate start, LocalDate reportEnd, SqlAuditReportVO report) {
        boolean byDay = !reportEnd.isBefore(start) && !start.equals(reportEnd);
        int pointCount = HOUR_COUNT;
        if (byDay) {
            pointCount = (int) ChronoUnit.DAYS.between(start, reportEnd) + 1;
        }

        long[] sqlCounts = new long[pointCount];
        long[] changeCounts = new long[pointCount];
        long[] queryRowCounts = new long[pointCount];
        List<Set<String>> pointUsers = new ArrayList<>(pointCount);
        for (int point = 0; point < pointCount; point++) {
            pointUsers.add(new HashSet<>());
        }

        Set<String> sqlUsers = new HashSet<>();
        for (DmExecSqlAuditStatDO stat : stats) {
            sqlUsers.add(stat.getUid());
            int point = pointOf(toLocalDateTime(stat.getStatTime()), byDay, start);
            sqlCounts[point] += stat.getSqlCount();
            changeCounts[point] += stat.getChangeCount();
            queryRowCounts[point] += stat.getQueryRows();
            pointUsers.get(point).add(stat.getUid());
        }
        // A row of the operation audit stands for the hour of the earliest operation of that account.
        for (DmMonOpAuditDO audit : operationAudit) {
            pointUsers.get(pointOf(toLocalDateTime(audit.getOperateDate()), byDay, start)).add(audit.getUid());
        }

        List<SqlAuditReportHourVO> hours = new ArrayList<>();
        List<SqlAuditReportDayVO> days = new ArrayList<>();
        for (int point = 0; point < pointCount; point++) {
            if (byDay) {
                SqlAuditReportDayVO day = new SqlAuditReportDayVO(start.plusDays(point).toString());
                day.setUserCount(pointUsers.get(point).size());
                day.setSqlCount(sqlCounts[point]);
                day.setChangeCount(changeCounts[point]);
                day.setQueryRows(queryRowCounts[point]);
                days.add(day);
            } else {
                SqlAuditReportHourVO hour = new SqlAuditReportHourVO(point);
                hour.setUserCount(pointUsers.get(point).size());
                hour.setSqlCount(sqlCounts[point]);
                hour.setChangeCount(changeCounts[point]);
                hour.setQueryRows(queryRowCounts[point]);
                hours.add(hour);
            }
        }

        // The users of the whole range, the same accounts as the ones of the points.
        Set<String> users = new HashSet<>(sqlUsers);
        for (Set<String> usersOfPoint : pointUsers) {
            users.addAll(usersOfPoint);
        }

        report.setUserCount(users.size());
        report.setSqlUserCount(sqlUsers.size());
        report.setHours(hours);
        report.setDays(days);
    }

    /** The index of the point of a time: the day counted from the start of the range, or the hour of the day. */
    private int pointOf(LocalDateTime time, boolean byDay, LocalDate start) {
        if (byDay) {
            return (int) ChronoUnit.DAYS.between(start, time.toLocalDate());
        }
        return time.getHour();
    }

    /**
     * Summarizes the executed audit details created in [startTime, endTime).
     * The puid is left empty, the caller decides whether and where the result is stored.
     */
    private List<DmExecSqlAuditStatDO> summarize(String puid, Date startTime, Date endTime) {
        Map<String, DmExecSqlAuditStatDO> stats = new LinkedHashMap<>();
        Date cursorTime = startTime;
        long cursorId = 0;

        while (true) {
            List<DmExecSqlAuditDO> audits = this.execDal.sqlAuditMapper().listForStat(puid, startTime, endTime, cursorTime, cursorId, AUDIT_BATCH_SIZE);
            accumulate(audits, stats);
            if (audits.size() < AUDIT_BATCH_SIZE) {
                return new ArrayList<>(stats.values());
            }

            DmExecSqlAuditDO last = audits.get(audits.size() - 1);
            cursorTime = last.getGmtCreate();
            cursorId = last.getId();
        }
    }

    private void accumulate(List<DmExecSqlAuditDO> audits, Map<String, DmExecSqlAuditStatDO> stats) {
        for (DmExecSqlAuditDO audit : audits) {
            if (!EXECUTED_STATUSES.contains(audit.getStatus())) {
                continue;
            }

            LocalDateTime createTime = toLocalDateTime(audit.getGmtCreate());
            int hour = createTime.getHour();
            // The details are always summarized one day at a time, so the hour tells the bucket.
            String key = audit.getUid() + "#" + audit.getDsId() + "#" + hour;
            DmExecSqlAuditStatDO stat = stats.get(key);
            if (stat == null) {
                stat = new DmExecSqlAuditStatDO();
                stat.setUid(audit.getUid());
                stat.setDsId(audit.getDsId());
                stat.setStatTime(Date.from(createTime.toLocalDate().atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant()));
                stats.put(key, stat);
            }

            // The data source can be renamed during the day, the latest name is kept.
            stat.setDsDesc(audit.getDsDesc());
            stat.setSqlCount(stat.getSqlCount() + 1);
            stat.setQueryRows(stat.getQueryRows() + audit.getQueryCount());
            stat.setAffectRows(stat.getAffectRows() + audit.getAffectLine());
            if (isChange(audit.getBehaviors())) {
                stat.setChangeCount(stat.getChangeCount() + 1);
            }
        }
    }

    /**
     * A statement is a change when it does anything beyond reading, for example data changes, structure changes or calls.
     */
    private boolean isChange(List<BehaviorRelation> behaviors) {
        if (behaviors == null) {
            return false;
        }
        for (BehaviorRelation behavior : behaviors) {
            if (behavior.getAction() != null && behavior.getAction() != BehaviorAction.READ) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void init() throws Exception {
        if (!this.inited.compareAndSet(false, true)) {
            return;
        }
        this.scheduledThreadPoolExecutor = new ScheduledThreadPoolExecutor(1, ThreadUtils.daemonThreadFactory(this.getClass().getClassLoader(), "Sql-audit-report-%s"));
        // The run after the start covers the daily run that was missed while the application was down.
        this.scheduledThreadPoolExecutor.schedule(this::archiveAndScheduleNext, 1, TimeUnit.MINUTES);
    }

    /**
     * Runs the archive and schedules the next run.
     * The next run time is read from the clock after each run, so a long run does not move the runs of the following days.
     */
    private void archiveAndScheduleNext() {
        try {
            archive();
        } finally {
            // Refused while the application is stopping, which ends the chain as intended.
            this.scheduledThreadPoolExecutor.schedule(this::archiveAndScheduleNext, millisUntilArchiveTime(), TimeUnit.MILLISECONDS);
        }
    }

    private long millisUntilArchiveTime() {
        ZonedDateTime now = ZonedDateTime.now();
        ZonedDateTime next = now.toLocalDate().atTime(ARCHIVE_TIME).atZone(now.getZone());
        if (!next.isAfter(now)) {
            next = next.plusDays(1);
        }
        return Duration.between(now, next).toMillis();
    }

    @Override
    public void stop() {
        if (this.scheduledThreadPoolExecutor != null) {
            this.scheduledThreadPoolExecutor.shutdownNow();
        }
    }

    /**
     * Archives ended days into the stat table. Today is never written, it is archived the next night.
     */
    private void archive() {
        if (!this.cluster.isSchedulerLeader()) {
            return;
        }

        long now = System.currentTimeMillis();
        // Days that changed since the last run without failures are archived again, so a failed day is caught up later.
        long changedSince = now - FIRST_CHANGED_SCAN_MS;
        if (this.lastCleanRunTime > 0) {
            changedSince = this.lastCleanRunTime - CHANGED_SCAN_OVERLAP_MS;
        }
        changedSince = Math.max(changedSince, now - MAX_CHANGED_LOOKBACK_MS);

        boolean succeeded;
        try {
            succeeded = archiveTeams(new Date(changedSince));
        } catch (Exception e) {
            // An exception that escapes would stop every later run.
            log.error("Archive SQL audit report stat failed.", e);
            succeeded = false;
        }
        if (succeeded) {
            this.lastCleanRunTime = now;
        }
    }

    private boolean archiveTeams(Date changedSince) {
        Date todayStart = toDayStart(LocalDate.now());
        boolean succeeded = true;
        for (DmAuthUserDO primaryUser : this.userService.listPrimaryUser()) {
            try {
                boolean teamSucceeded = archiveTeam(primaryUser.getUid(), todayStart, changedSince);
                succeeded = succeeded && teamSucceeded;
            } catch (RuntimeException e) {
                // One team must not stop the others from being archived.
                String msg = "Archive SQL audit report stat failed, puid: " + primaryUser.getUid();
                log.error(msg, e);
                succeeded = false;
            }
        }
        return succeeded;
    }

    /** @return false when a day failed and has to be archived by a later run. */
    private boolean archiveTeam(String puid, Date todayStart, Date changedSince) {
        DmExecSqlAuditStatMapper statMapper = this.execDal.sqlAuditStatMapper();
        Date lastStatTime = statMapper.queryLastStatTime(puid);

        // The latest day that has statistics is the archive progress: days are archived from old to new and a failed
        // day stops the days after it. Details created before this instant are archived, null means none of them is.
        Date archivedUntil = null;
        if (lastStatTime != null) {
            archivedUntil = toDayStart(toLocalDate(lastStatTime).plusDays(1));
        }

        if (!archivePendingDays(puid, archivedUntil, todayStart)) {
            return false;
        }
        if (archivedUntil == null) {
            return true;
        }
        return rearchiveChangedDays(puid, changedSince, archivedUntil);
    }

    /**
     * Archives the days after the progress that have details.
     * @return false when a day failed; the days after it wait for a later run.
     */
    private boolean archivePendingDays(String puid, Date archivedUntil, Date todayStart) {
        for (LocalDate date : this.execDal.sqlAuditMapper().listStatDetailDates(puid, archivedUntil, todayStart)) {
            try {
                writeDay(puid, date, summarizeDay(puid, date));
            } catch (RuntimeException e) {
                // No day after this one is archived, so the progress stays here and no detail is cleaned until it succeeds.
                log.error("Archive SQL audit report stat failed, puid: {}, date: {}", puid, date, e);
                return false;
            }
        }
        return true;
    }

    /** @return false when a day failed; the next run looks back to the last run without failures. */
    private boolean rearchiveChangedDays(String puid, Date changedSince, Date archivedUntil) {
        boolean succeeded = true;
        long retentionMillis = TimeUnit.DAYS.toMillis(retentionDays(puid));
        for (LocalDate changedDate : this.execDal.sqlAuditMapper().listStatChangedDates(puid, changedSince, archivedUntil)) {
            try {
                List<DmExecSqlAuditStatDO> stats = summarizeDay(puid, changedDate);
                // Checked after the details were read. The cleanup deletes a detail once its end time is retention days ago,
                // and that instant only moves forward, so a day still before it now was complete during the whole read.
                long detailsCompleteUntil = System.currentTimeMillis() - retentionMillis;
                if (toDayStart(changedDate).getTime() > detailsCompleteUntil) {
                    writeDay(puid, changedDate, stats);
                }
            } catch (RuntimeException e) {
                log.error("Re-archive SQL audit report failed, puid: {}, date: {}", puid, changedDate, e);
                succeeded = false;
            }
        }
        return succeeded;
    }

    /** Summarizes one day from the details. */
    private List<DmExecSqlAuditStatDO> summarizeDay(String puid, LocalDate date) {
        List<DmExecSqlAuditStatDO> stats = summarize(puid, toDayStart(date), toDayStart(date.plusDays(1)));
        for (DmExecSqlAuditStatDO stat : stats) {
            stat.setPuid(puid);
        }
        return stats;
    }

    /**
     * Replaces the statistics of one day, in one transaction.
     * The old rows are deleted and the new ones are written together, so the saved numbers are kept when the write fails.
     */
    private void writeDay(String puid, LocalDate date, List<DmExecSqlAuditStatDO> stats) {
        DmExecSqlAuditStatMapper statMapper = this.execDal.sqlAuditStatMapper();
        TransactionTemplate transaction = new TransactionTemplate(this.txManager);
        transaction.execute(status -> {
            statMapper.deleteStatByTimeRange(puid, toDayStart(date), toDayStart(date.plusDays(1)));
            for (int from = 0; from < stats.size(); from += STAT_INSERT_BATCH_SIZE) {
                int to = Math.min(from + STAT_INSERT_BATCH_SIZE, stats.size());
                statMapper.insertBatch(stats.subList(from, to));
            }
            return null;
        });
    }

    private int retentionDays(String puid) {
        // The setting is only stored once it is changed, the default is used until then.
        DmSysUserConfDO config = this.systemDal.userConfMapper().queryByUidAndConfigName(puid, RootUserConfig.Fields.sqlAuditRetentionDays);
        if (config == null) {
            return DEFAULT_RETENTION_DAYS;
        }
        int retentionDays = NumberUtils.stringToInt(config.getConfigValue(), DEFAULT_RETENTION_DAYS);
        return NumberUtils.between(retentionDays, MIN_RETENTION_DAYS, MAX_RETENTION_DAYS);
    }

    private Date toDayStart(LocalDate date) {
        return Date.from(date.atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    private LocalDate toLocalDate(Date date) {
        return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private LocalDateTime toLocalDateTime(Date date) {
        return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime();
    }
}
