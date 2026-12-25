<template>
  <div class="sql-audit-report">
    <div class="table-list-layout">
      <div class="table-list">
        <div class="content">
          <div class="option border-radius-card">
            <div class="left" style="align-items: center">
              <RadioGroup v-model="quickRange" type="button" class="report-quick-range" @on-change="handleQuickRangeChange">
                <Radio :label="'yesterday'">{{ $t('audit-report-yesterday') }}</Radio>
                <Radio :label="'thisMonth'">{{ $t('audit-report-this-month') }}</Radio>
                <Radio :label="'lastMonth'">{{ $t('audit-report-last-month') }}</Radio>
              </RadioGroup>
              <a-range-picker
                v-model:value="dateRange"
                class="report-date-range"
                format="YYYY-MM-DD"
                value-format="YYYY-MM-DD"
                :allow-clear="false"
                :disabled-date="disableUnavailableDate"
                :placeholder="[$t('kai-shi-shi-jian'), $t('jie-shu-shi-jian')]"
                @change="handleDateRangeChange"
              />
            </div>
          </div>

          <div v-if="loading" class="report-empty" role="status"><Spin /></div>
          <Alert v-else-if="loadFailed" type="error" show-icon>
            {{ $t('audit-report-load-failed') }}
            <Button type="text" @click="fetchReport">{{ $t('zhong-shi') }}</Button>
          </Alert>
          <div v-show="!loading && !loadFailed" class="report-body">
            <div class="report-content">
              <div class="report-note">{{ $t('audit-report-note') }}</div>

              <div class="report-panel">
                <div class="report-metrics">
                  <div class="report-metric">
                    <div class="report-metric__label">{{ $t('audit-report-user-count') }}</div>
                    <div class="report-metric__value">{{ formatNumber(report.userCount) }}</div>
                    <div class="report-metric__note">{{ $t('audit-report-sql-users', [formatNumber(report.sqlUserCount)]) }}</div>
                  </div>
                  <div class="report-metric">
                    <div class="report-metric__label">{{ $t('audit-report-sql-count') }}</div>
                    <div class="report-metric__value">{{ formatNumber(report.sqlCount) }}</div>
                  </div>
                  <div class="report-metric">
                    <div class="report-metric__label">{{ $t('audit-report-change-count') }}</div>
                    <div class="report-metric__value">{{ formatNumber(report.changeCount) }}</div>
                    <div class="report-metric__note">{{ $t('audit-report-affect-rows', [formatNumber(report.affectRows)]) }}</div>
                  </div>
                  <div class="report-metric">
                    <div class="report-metric__label">{{ $t('audit-report-query-rows') }}</div>
                    <div class="report-metric__value">{{ formatNumber(report.queryRows) }}</div>
                  </div>
                </div>

                <div class="report-charts">
                  <section class="report-chart">
                    <div class="report-chart__head">
                      <span class="report-chart__title">{{ $t(chartTitleKey) }}</span>
                      <span v-if="peakText" class="report-chart__caption">{{ peakText }}</span>
                    </div>
                    <div class="report-switch" role="group" :aria-label="$t(chartTitleKey)">
                      <button
                        v-for="metric in metrics"
                        :key="metric.field"
                        type="button"
                        class="report-switch__item"
                        :class="['report-switch__item--' + metric.field, { 'report-switch__item--active': selectedMetric === metric.field }]"
                        :aria-pressed="selectedMetric === metric.field"
                        @click="selectMetric(metric.field)"
                      >
                        <i class="report-switch__dot"></i>
                        {{ $t(metric.nameKey) }}
                      </button>
                    </div>
                    <div ref="chartRef" class="report-chart__canvas"></div>
                  </section>
                  <section ref="rankPanel" class="report-chart">
                    <div class="report-chart__head">
                      <span class="report-chart__title">{{ $t('audit-report-top-data-sources') }}</span>
                      <span class="report-chart__caption">{{ $t('audit-report-top-caption') }}</span>
                    </div>
                    <ol v-if="topDataSources.length" class="report-rank">
                      <li v-for="(ds, index) in topDataSources" :key="ds.dsId" class="report-rank__row">
                        <span class="report-rank__no">{{ index + 1 }}</span>
                        <Poptip class="report-rank__pop" transfer popper-class="description-popup" placement="top" :disabled="!showDsTip(ds)">
                          <template #content>
                            <div v-if="isNameCut(ds)">{{ ds.dsName }}</div>
                            <div v-if="ds.dsRemark">{{ $t('bei-zhu') }}: {{ ds.dsRemark }}</div>
                          </template>
                          <span class="report-rank__name">
                            <CustomIcon v-if="ds.dsType" :type="ds.dsType" />
                            <span ref="dsName" class="report-rank__text" :data-ds-id="ds.dsId">{{ ds.dsName }}</span>
                          </span>
                        </Poptip>
                        <span class="report-rank__bar"><i :style="{ width: rankWidth(ds.sqlCount) }"></i></span>
                        <span class="report-rank__count">{{ formatNumber(ds.sqlCount) }}</span>
                      </li>
                    </ol>
                    <div v-else class="report-rank__empty">{{ $t('zan-wu-shu-ju') }}</div>
                  </section>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script>
import { mapState } from 'vuex';
import dayjs from '@/utils/dayjsSetup';

const DATE_FORMAT = 'YYYY-MM-DD';
const DAY_LABEL_FORMAT = 'MM-DD';
const MAX_RANGE_DAYS = 366;
const EMPTY_REPORT = {
  userCount: 0,
  sqlUserCount: 0,
  sqlCount: 0,
  changeCount: 0,
  affectRows: 0,
  queryRows: 0,
  daily: false,
  trends: [],
  topDataSources: []
};

// The four numbers on top are also the switch of the trend: the line shows the metric that is selected.
const METRICS = [
  { field: 'userCount', nameKey: 'audit-report-user-count', unitKey: 'audit-report-unit-users' },
  { field: 'sqlCount', nameKey: 'audit-report-sql-count', unitKey: 'audit-report-unit-sql' },
  { field: 'changeCount', nameKey: 'audit-report-change-count', unitKey: 'audit-report-unit-change' },
  { field: 'queryRows', nameKey: 'audit-report-query-rows', unitKey: 'audit-report-unit-rows' }
];
// The line of the execution count is what the report was asked for, so it is the one that is shown first.
const DEFAULT_METRIC = 'sqlCount';

// A day is archived the night after it ends, so every range ends yesterday and today is never reported.
const yesterdayOf = () => dayjs().subtract(1, 'day');

const quickRangeOf = (quickRange) => {
  const yesterday = yesterdayOf();
  if (quickRange === 'yesterday') {
    return [yesterday, yesterday];
  }
  if (quickRange === 'lastMonth') {
    // Based on today, not on yesterday: on the first day of a month yesterday still belongs to the month before.
    const firstDay = dayjs().startOf('month').subtract(1, 'month');
    return [firstDay, firstDay.endOf('month')];
  }
  const firstDay = dayjs().startOf('month');
  // "This month" on the first day of a month has no archived day, the range stays on that day and shows zeros.
  if (firstDay.isAfter(yesterday)) {
    return [firstDay, firstDay];
  }
  return [firstDay, yesterday];
};

// On the first day of a month nothing of this month is archived yet, so the report opens on the month before.
const defaultQuickRange = () => {
  if (dayjs().date() === 1) {
    return 'lastMonth';
  }
  return 'thisMonth';
};

export default {
  name: 'SqlAuditReport',
  data() {
    const quickRange = defaultQuickRange();
    return {
      quickRange,
      dateRange: quickRangeOf(quickRange).map((item) => item.format(DATE_FORMAT)),
      report: EMPTY_REPORT,
      metrics: METRICS,
      selectedMetric: DEFAULT_METRIC,
      requestSeq: 0,
      loading: false,
      loadFailed: false,
      echartsModule: null,
      chart: null,
      chartResizeObserver: null,
      cutNameDsIds: []
    };
  },
  computed: {
    ...mapState(['theme']),
    topDataSources() {
      return this.report.topDataSources || [];
    },
    // One day is shown by hour, a longer range by day.
    isByDay() {
      return this.report.daily;
    },
    chartPoints() {
      return this.report.trends || [];
    },
    chartTitleKey() {
      if (this.isByDay) {
        return 'audit-report-daily';
      }
      return 'audit-report-hourly';
    },
    activeMetric() {
      return METRICS.find((metric) => metric.field === this.selectedMetric);
    },
    peakText() {
      const field = this.selectedMetric;
      let peak = { [field]: 0 };
      this.chartPoints.forEach((item) => {
        if (item[field] > peak[field]) {
          peak = item;
        }
      });
      if (!peak[field]) {
        return '';
      }
      return this.$t('audit-report-peak', [this.pointLabel(peak), this.formatNumber(peak[field]), this.$t(this.activeMetric.unitKey)]);
    }
  },
  watch: {
    selectedMetric() {
      this.renderCharts();
    },
    theme() {
      this.renderCharts();
    },
    '$i18n.locale'() {
      this.renderCharts();
    }
  },
  mounted() {
    // A narrower or wider panel changes both the chart and which instance names are cut.
    this.chartResizeObserver = new ResizeObserver(() => {
      this.resizeCharts();
      this.updateCutNames();
    });
    this.chartResizeObserver.observe(this.$refs.chartRef);
    this.chartResizeObserver.observe(this.$refs.rankPanel);
    this.fetchReport();
  },
  beforeUnmount() {
    this.requestSeq++;
    this.chartResizeObserver.disconnect();
    if (this.chart) {
      this.chart.dispose();
    }
  },
  methods: {
    // The report ends yesterday and takes at most 366 days.
    disableUnavailableDate(current) {
      const earliest = yesterdayOf().subtract(MAX_RANGE_DAYS - 1, 'day');
      return !current.isBefore(dayjs(), 'day') || current.isBefore(earliest, 'day');
    },

    formatNumber(value) {
      return Number(value || 0).toLocaleString();
    },

    selectMetric(field) {
      if (field !== this.selectedMetric) {
        this.selectedMetric = field;
      }
    },

    // The label of one point of the chart: a day of a longer range, or an hour of a single day.
    pointLabel(point) {
      if (this.isByDay) {
        return dayjs(point.statTime).format(DAY_LABEL_FORMAT);
      }
      return this.$t('audit-report-hour-label', [dayjs(point.statTime).hour()]);
    },

    // The tip only shows what the row itself does not show: the remark, or the full name of a cut name.
    showDsTip(ds) {
      return !!ds.dsRemark || this.cutNameDsIds.includes(ds.dsId);
    },

    isNameCut(ds) {
      return this.cutNameDsIds.includes(ds.dsId);
    },

    updateCutNames() {
      const nameElements = this.$refs.dsName || [];
      this.cutNameDsIds = nameElements.filter((element) => element.scrollWidth > element.clientWidth).map((element) => Number(element.dataset.dsId));
    },

    // Bars are relative to the first instance; very small values keep a visible stub.
    rankWidth(sqlCount) {
      const max = this.topDataSources[0].sqlCount;
      if (!sqlCount || !max) {
        return '0%';
      }
      return `${Math.max(3, Math.round((sqlCount / max) * 100))}%`;
    },

    handleQuickRangeChange() {
      this.dateRange = quickRangeOf(this.quickRange).map((item) => item.format(DATE_FORMAT));
      this.fetchReport();
    },

    handleDateRangeChange(value) {
      this.dateRange = value;
      // No quick range button is selected once a custom range is picked.
      this.quickRange = 'custom';
      this.fetchReport();
    },

    async fetchReport() {
      const seq = ++this.requestSeq;
      this.loading = true;
      this.loadFailed = false;
      try {
        const res = await this.$services.dmAuditSqlAuditReportQuery({
          data: {
            startDate: dayjs(this.dateRange[0]).startOf('day').valueOf(),
            endDate: dayjs(this.dateRange[1]).startOf('day').valueOf()
          }
        });
        // A response that arrives after a newer request must not overwrite the newer result.
        if (seq !== this.requestSeq) {
          return;
        }
        if (res.code !== '1' || !res.data) {
          this.loadFailed = true;
          return;
        }
        this.report = res.data;
      } catch (error) {
        if (seq === this.requestSeq) {
          this.loadFailed = true;
        }
        return;
      } finally {
        if (seq === this.requestSeq) {
          this.loading = false;
        }
      }
      await this.$nextTick();
      if (seq === this.requestSeq) {
        this.updateCutNames();
        await this.renderCharts();
      }
    },

    async loadEcharts() {
      if (!this.echartsModule) {
        // ECharts is only used by this page, so it is loaded on demand and split by chart type.
        const [core, charts, components, renderers] = await Promise.all([
          import('echarts/core'),
          import('echarts/charts'),
          import('echarts/components'),
          import('echarts/renderers')
        ]);
        core.use([charts.LineChart, components.GridComponent, components.TooltipComponent, renderers.CanvasRenderer]);
        this.echartsModule = core;
      }
      return this.echartsModule;
    },

    async renderCharts() {
      const echarts = await this.loadEcharts();
      if (!this.$refs.chartRef) {
        return;
      }
      if (!this.chart) {
        this.chart = echarts.init(this.$refs.chartRef);
      }
      // The whole option is replaced, so the axis follows the metric that was picked.
      this.chart.setOption(this.chartOption(this.chartColors(this.$el)), true);
    },

    resizeCharts() {
      if (this.chart) {
        this.chart.resize();
      }
    },

    // Colours follow the page theme, so the chart is redrawn when the theme changes.
    chartColors(element) {
      const style = getComputedStyle(element);
      const token = (name) => style.getPropertyValue(name).trim();
      return {
        text: token('--text-primary'),
        muted: token('--text-secondary'),
        grid: token('--border-light'),
        hairline: token('--border-primary'),
        // The brand colour is kept for the ranking, the metrics take the other colours of the theme.
        sqlCount: token('--text-primary'),
        userCount: token('--info-color'),
        changeCount: token('--error-color'),
        queryRows: token('--warning-color'),
        card: token('--bg-card')
      };
    },

    // One line of the selected metric: by hour for a single day, by day for a longer range.
    chartOption(colors) {
      const byDay = this.isByDay;
      const field = this.selectedMetric;
      const metricName = this.$t(this.activeMetric.nameKey);
      const hourLabel = (hour) => this.$t('audit-report-hour-label', [hour]);
      const axisLabel = (value) => {
        if (byDay) {
          return dayjs(value).format(DAY_LABEL_FORMAT);
        }
        return hourLabel(value);
      };
      // The tip shows the whole date, because a long range can cover two years with the same month and day.
      const tipLabel = (value) => {
        if (byDay) {
          return dayjs(value).format(DATE_FORMAT);
        }
        return hourLabel(value);
      };
      return {
        grid: { left: 8, right: 16, top: 32, bottom: 8, containLabel: true },
        tooltip: {
          trigger: 'axis',
          axisPointer: { type: 'line', lineStyle: { color: colors.hairline }, label: { show: false } },
          backgroundColor: colors.card,
          borderColor: colors.hairline,
          borderWidth: 1,
          padding: [8, 12],
          // Same border radius and shadow as the cards of the design system.
          extraCssText: 'box-shadow:0 4px 12px rgba(0,0,0,.08);border-radius:6px;',
          textStyle: { color: colors.text, fontSize: 12 },
          formatter: (params) => {
            const item = params[0];
            return `${tipLabel(item.name)} · ${metricName} ${this.formatNumber(item.value)}`;
          }
        },
        xAxis: {
          type: 'category',
          boundaryGap: false,
          data: this.chartPoints.map((point) => {
            if (byDay) {
              return dayjs(point.statTime).format(DATE_FORMAT);
            }
            return dayjs(point.statTime).hour();
          }),
          axisTick: { show: false },
          axisLine: { show: false },
          // Hours are labelled every third one, days are labelled as often as they fit.
          axisLabel: { color: colors.muted, fontSize: 12, interval: byDay ? 'auto' : 2, formatter: axisLabel }
        },
        yAxis: {
          type: 'value',
          minInterval: 1,
          splitNumber: 4,
          // Axis labels are shortened, for example 12K or 1.2万, so that large counts still fit.
          axisLabel: { color: colors.muted, fontSize: 12, formatter: new Intl.NumberFormat(undefined, { notation: 'compact' }).format },
          splitLine: { lineStyle: { color: colors.grid } }
        },
        series: [
          {
            type: 'line',
            name: metricName,
            data: this.chartPoints.map((point) => point[field]),
            showSymbol: false,
            symbolSize: 6,
            lineStyle: { color: colors[field], width: 1.5 },
            itemStyle: { color: colors[field] },
            areaStyle: { color: colors[field], opacity: 0.06 }
          }
        ]
      };
    }
  }
};
</script>

<style scoped lang="less">
.sql-audit-report {
  height: 100%;

  .table-list {
    padding-bottom: 20px;
  }

  .report-quick-range {
    margin-right: 10px;
  }

  .report-date-range {
    width: 260px;
  }

  :deep(.report-date-range.ant-picker) {
    height: 32px;
    border-radius: 6px;
  }

  // Loading state: centred, same height as the panel it replaces.
  .report-empty {
    flex: 1;
    min-height: 420px;
    display: flex;
    align-items: center;
    justify-content: center;
    font-size: 13px;
    color: var(--text-secondary);
  }

  .report-body {
    flex: 1;
    min-height: 0;
    overflow: auto;
    display: flex;
    flex-direction: column;
  }

  .report-content {
    flex: 1 0 auto;
    min-width: 0;
    display: flex;
    flex-direction: column;
    gap: 16px;
  }

  .report-note {
    font-size: 12px;
    color: var(--text-secondary);
    text-align: right;
  }

  // One bordered container like the table container of the other audit tabs.
  .report-panel {
    flex: 1 0 auto;
    display: flex;
    flex-direction: column;
    border: 1px solid var(--border-light);
    border-radius: 8px;
    background: var(--bg-card);
    overflow: hidden;
  }

  .report-metrics {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    border-bottom: 1px solid var(--border-light);
  }

  .report-metric {
    padding: 20px 24px;
    border-left: 1px solid var(--border-light);

    &:first-child {
      border-left: 0;
    }
  }

  .report-metric__label {
    font-size: 13px;
    color: var(--text-secondary);
  }

  .report-metric__value {
    margin-top: 4px;
    font-size: 32px;
    font-weight: 500;
    line-height: 1.2;
    letter-spacing: -0.4px;
    color: var(--text-primary);
    font-variant-numeric: tabular-nums;
  }

  .report-metric__note {
    margin-top: 4px;
    font-size: 12px;
    color: var(--text-secondary);
  }

  .report-charts {
    flex: 1;
    min-height: 380px;
    display: grid;
    grid-template-columns: minmax(0, 3fr) minmax(0, 2fr);
  }

  .report-chart {
    display: flex;
    flex-direction: column;
    min-width: 0;
    padding: 20px 24px 12px;

    + .report-chart {
      border-left: 1px solid var(--border-light);
    }
  }

  .report-chart__head {
    display: flex;
    align-items: baseline;
    justify-content: space-between;
    gap: 12px;
    margin-bottom: 8px;
  }

  // The metric of the line is picked under the title, one metric at a time. Each item is a dot and a name, like a legend.
  .report-switch {
    display: flex;
    flex-wrap: wrap;
    gap: 2px;
    margin-bottom: 8px;
    margin-left: -8px;
  }

  .report-switch__item {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    padding: 4px 8px;
    border: 0;
    border-radius: 6px;
    background: none;
    font: inherit;
    font-size: 12px;
    color: var(--text-secondary);
    cursor: pointer;
    transition:
      color 0.12s ease,
      background-color 0.12s ease;

    &:hover,
    &:focus-visible {
      background: var(--bg-hover);
    }

    &:focus-visible {
      outline: 1px solid var(--primary-color);
      outline-offset: -1px;
    }
  }

  .report-switch__item--active {
    color: var(--text-primary);
    font-weight: 500;
  }

  .report-switch__dot {
    width: 8px;
    height: 8px;
    border-radius: 50%;
    background: var(--text-secondary);
  }

  .report-switch__item--sqlCount .report-switch__dot {
    background: var(--text-primary);
  }

  .report-switch__item--userCount .report-switch__dot {
    background: var(--info-color);
  }

  .report-switch__item--changeCount .report-switch__dot {
    background: var(--error-color);
  }

  .report-switch__item--queryRows .report-switch__dot {
    background: var(--warning-color);
  }

  .report-chart__title {
    font-size: 14px;
    font-weight: 500;
    color: var(--text-primary);
  }

  .report-chart__caption {
    font-size: 12px;
    color: var(--text-secondary);
    font-variant-numeric: tabular-nums;
  }

  .report-chart__canvas {
    flex: 1;
    min-height: 220px;
  }

  .report-rank {
    flex: 1;
    margin: 0;
    padding: 0;
    list-style: none;
    display: flex;
    flex-direction: column;
    justify-content: center;
    gap: 2px;
  }

  .report-rank__row {
    display: grid;
    grid-template-columns: 18px minmax(0, 1fr) 72px 56px;
    align-items: center;
    gap: 12px;
    height: 38px;
    padding: 0 8px;
    border-radius: 6px;

    &:hover {
      background: var(--bg-hover);
    }
  }

  .report-rank__no {
    font-family: Menlo, Monaco, 'Courier New', monospace;
    font-size: 12px;
    color: var(--text-tertiary);
    text-align: right;
  }

  .report-rank__pop {
    min-width: 0;

    :deep(.ivu-poptip-rel) {
      display: block;
      min-width: 0;
    }
  }

  .report-rank__name {
    display: flex;
    align-items: center;
    gap: 8px;
    min-width: 0;
    font-size: 14px;
    color: var(--text-primary);
  }

  .report-rank__text {
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .report-rank__bar {
    height: 4px;
    border-radius: 2px;
    background: var(--border-secondary);
    overflow: hidden;

    i {
      display: block;
      height: 100%;
      border-radius: 2px;
      background: var(--text-primary);
      opacity: 0.8;
    }
  }

  // The brand colour is used once only: for the most used instance.
  .report-rank__row:first-child .report-rank__bar i {
    background: var(--primary-color);
    opacity: 1;
  }

  .report-rank__empty {
    padding: 24px 0;
    font-size: 13px;
    color: var(--text-secondary);
    text-align: center;
  }

  .report-rank__count {
    font-size: 14px;
    color: var(--text-primary);
    text-align: right;
    font-variant-numeric: tabular-nums;
  }

  // Same breakpoint at which the toolbar of the other audit tabs starts wrapping.
  @media (max-width: 1199px) {
    .report-content {
      .report-metrics {
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }

      .report-metric {
        border-top: 1px solid var(--border-light);

        &:nth-child(1),
        &:nth-child(2) {
          border-top: 0;
        }

        &:nth-child(odd) {
          border-left: 0;
        }
      }

      .report-charts {
        grid-template-columns: minmax(0, 1fr);
        min-height: 0;
      }

      .report-chart {
        min-height: 320px;

        + .report-chart {
          border-left: 0;
          border-top: 1px solid var(--border-light);
        }
      }
    }
  }
}
</style>
