'use strict';

const {setTimeout: sleep} = require('node:timers/promises');

const API = '/api/entry/approval/';
const POLL = 1000;
const TOTAL = 8 * 60000;
const GRACE = 20000;
const LIMITS = {
  PRE_INIT_WAIT: 120000, PRE_INIT_RUN: 120000, WAIT_APPROVAL: 60000, WAIT_CONFIRM: 60000,
  WAIT_EXEC: 240000, RUNNING: 240000, FINISHED: 60000
};
const FAILED = new Set(['EXEC_FAIL', 'EXEC_PAUSE', 'REJECTED', 'CLOSED', 'FAILED', 'CANCELED']);
const JOB_ACTIVE = new Set(['PREPARING', 'INIT', 'PACKAGING', 'WAIT_EXEC', 'EXECUTING']);

class Refused extends Error {}

function clean(text, sql) {
  let value = String(text ?? '').replace(/\x1b\[[0-9;]*m/g, '').replace(/\s+/g, ' ');
  if (sql && sql.trim()) value = value.split(sql.trim()).join('[sql]');
  return value
    .replace(/\b[a-z][\w+.-]*:\/\/[^\s'"]+/gi, '[url]')
    .replace(/\b(?:\d{1,3}\.){3}\d{1,3}(?::\d+)?\b/g, '[host]')
    .replace(/\b[\w-]+(?:\.[\w-]+)+:\d{2,5}\b/g, '[host]')
    .replace(/\b(password|passwd|pwd|secret|token|access[_ ]?key|secret[_ ]?key)\b\s*[:=]\s*\S+/gi, '$1=[redacted]')
    .replace(/\b[\w.+-]+@[\w-]+(?:\.[\w-]+)+\b/g, '[email]')
    .trim().slice(0, 240);
}

function pick(options, names) {
  for (const name of names.filter(Boolean)) {
    const exact = options.find(option => option.objName === name);
    if (exact) return exact.objName;
    const folded = options.filter(option => String(option.objName).toLowerCase() === String(name).toLowerCase());
    if (folded.length === 1) return folded[0].objName;
  }
  if (!names.some(Boolean) && options.length === 1) return options[0].objName;
  return undefined;
}

async function runTicket(ctx) {
  const {page, open, record, requireState, id, runId, type, instanceName, database, schema, sql} = ctx;
  const note = (phase, details = {}) => record('live-ticket', {id, phase, ...details});
  const block = reason => requireState(false, clean(reason, sql));
  await requireState(typeof sql === 'string' && sql.trim().length > 0, '缺少工单夹具 SQL');

  let stage = '打开工单列表';
  let ticketId;
  let origin;

  async function call(endpoint, data) {
    const response = await page.request.post(origin + API + endpoint, {
      data, timeout: 20000, failOnStatusCode: false,
      headers: {Accept: 'application/json', 'Accept-Language': 'zh-CN'}
    });
    const status = response.status();
    if (status === 401) throw new Refused('登录已失效：' + endpoint);
    if (status === 403 || status === 406) throw new Refused('当前账号缺少 ' + endpoint + ' 权限');
    const body = await response.json().catch(() => null);
    if (!body) throw Error(endpoint + ' 返回非 JSON 响应，HTTP ' + status);
    if (body.permission === false) throw new Refused('当前账号缺少 ' + endpoint + ' 权限');
    if (!response.ok() || !body.success) {
      const error = Error(endpoint + ' 失败' + (body.code ? ' [' + body.code + ']' : '') + '：' + clean(body.msg, sql));
      error.code = body.code;
      throw error;
    }
    return body.data;
  }

  const jobInfo = () => call('queryAutoExecJobInfo', {ticketId}).catch(() => null);

  try {
    await open('/ticket');
    origin = new URL(page.url()).origin;
    stage = '定位本轮实例';
    const instances = await call('listDsInsLevels', {});
    const names = ds => [ds.objName, ds.objAttr?.dsInstance, ds.objAttr?.dsInstanceDesc];
    const matches = (instances || []).filter(ds => (ctx.dsId != null ? ds.objId === String(ctx.dsId)
      : instanceName && names(ds).includes(instanceName)));
    await requireState(matches.length === 1, '工单未列出本轮实例 ' + (instanceName || ctx.dsId || ''));
    const [ds] = matches;
    if (instanceName) await requireState(names(ds).includes(instanceName), '实例编号与本轮实例名称不一致');
    if (type) await requireState(ds.objAttr?.dsType === type, '本轮实例类型与 ' + type + ' 不一致');
    const dsId = ds.objId;

    stage = '选择目标库';
    const levels = [String(ds.objAttr?.dsEnvId), dsId];
    for (let depth = 0; depth < 2; depth++) {
      const options = ((await call('listDbLevels', {levels, refreshCache: true})) || [])
        .filter(option => ['CATALOG', 'SCHEMA'].includes(option.objType));
      if (!options.length) break;
      const kind = options[0].objType;
      const wanted = kind === 'CATALOG' ? [database, schema] : levels.length > 2 ? [schema] : [schema, database];
      const chosen = pick(options, wanted);
      await requireState(chosen !== undefined, '工单无法选择本轮' + (kind === 'CATALOG' ? '数据库' : ' schema'));
      levels.push(chosen);
      if (kind === 'SCHEMA') break;
    }
    await requireState(levels.length === ctx.levels.length &&
      levels.every((value, i) => String(value).toLowerCase() === String(ctx.levels[i]).toLowerCase()),
      '工单目标与工作台选中的环境、实例或库不一致');
    note('target', {dsId, depth: levels.length - 2});

    stage = '提交工单';
    const title = ('codex_live_' + runId + '_' + id).replace(/[^\w-]/g, '_').slice(0, 120);
    let created;
    try {
      created = await call('create', {
        dbLevels: levels, contentType: 'INLINE', rawSql: sql, ticketTitle: title,
        description: 'CloudDM live ticket ' + (type || id), force: false
      });
    } catch (error) {
      if (error.code === '20001') await block('工单需强制提交，按约定不强制提交。' + error.message);
      throw error;
    }
    if (created?.failure || created?.confirm) {
      const rules = (created.checkedVOS || []).map(rule => rule.name).filter(Boolean).slice(0, 5).join('、');
      await block('规则校验未通过，按约定不强制提交' + (rules ? '：' + rules : ''));
    }
    ticketId = Number(created?.ticketId);
    if (!Number.isSafeInteger(ticketId) || ticketId < 1) throw Error('创建工单未返回工单号');
    note('created', {ticketId});

    const info = async () => {
      const data = await call('queryApprovalBaseInfo', {ticketId, refreshCache: false});
      if (String(data?.id) !== String(ticketId) || data.ticketTitle !== title || String(data.dataSourceId) !== dsId) {
        throw Error('工单 ' + ticketId + ' 与本轮创建的工单不一致');
      }
      if (!['DM_QUERY', 'DM_CHANGE'].includes(data.approBiz)) throw Error('工单 ' + ticketId + ' 不是 SQL 工单');
      return data;
    };

    const approved = new Set();
    const started = Date.now();
    let confirmed = false;
    let confirmedHere = false;
    let status;
    let since = started;
    let current;
    for (;;) {
      stage = '轮询工单状态';
      current = await info();
      if (current.ticketStatus !== status) {
        status = current.ticketStatus;
        since = Date.now();
        note('status', {ticketId, status});
      }
      const waited = Date.now() - since;
      if (FAILED.has(status)) {
        const job = confirmed ? await jobInfo() : null;
        throw Error('工单 ' + ticketId + ' 进入 ' + status + (job?.status ? '（任务 ' + job.status + '）' : '') +
          '：' + clean(current.statusMessage, sql));
      }
      if (status === 'FINISHED') {
        const job = await jobInfo();
        if (job?.status === 'FINISH') break;
        if (!job) throw Error('工单 ' + ticketId + ' 未创建执行任务即结束');
        if (!JOB_ACTIVE.has(job.status)) throw Error('工单 ' + ticketId + ' 已结束但执行任务为 ' + job.status);
      } else if (status === 'WAIT_APPROVAL') {
        const node = current.currentApprovalActivityId ?? 'internal';
        if (current.canApproval && !approved.has(node)) {
          stage = '审批工单';
          approved.add(node);
          await call('approval', {
            ticketId, processActivityId: current.currentApprovalActivityId ?? null, rejected: false,
            comment: 'codex live approve ' + runId
          });
          note('approved', {ticketId, nodes: approved.size});
          continue;
        }
        if (current.approType !== 'Internal') await block('工单使用外部审批 ' + current.approType + '，无法在本地完成');
        if (!current.canApproval && waited > GRACE) await block('工单 ' + ticketId + ' 需要其他审批人处理');
      } else if (status === 'WAIT_CONFIRM') {
        if (confirmed) throw Error('工单 ' + ticketId + ' 执行准备失败：' + clean(current.statusMessage, sql));
        if (current.canExecute) {
          stage = '确认立即执行';
          await call('confirm', {
            ticketId, confirmActionType: 'CONFIRM', requestId: ('codex_' + runId + '_' + ticketId).slice(0, 64),
            comment: 'codex live execute ' + runId,
            autoExecConfig: {
              autoExecType: 'IMMEDIATE', enableTransactional: false, errorStrategy: 'NONE',
              retryWaitTime: 0, retryCount: 0, execTime: null, enableRollbackBackup: false
            }
          });
          confirmed = true;
          confirmedHere = true;
          note('confirmed', {ticketId, mode: 'IMMEDIATE'});
          continue;
        }
        if (waited > GRACE) await block('当前账号无权执行工单 ' + ticketId);
      } else if (status === 'WAIT_EXEC' || status === 'RUNNING') {
        confirmed = true;
      } else if (!(status in LIMITS)) {
        throw Error('工单 ' + ticketId + ' 处于未知状态 ' + clean(status));
      }
      if (waited > (LIMITS[status] ?? GRACE) || Date.now() - started > TOTAL) {
        const job = confirmed ? await jobInfo() : null;
        const detail = job ? '，任务 ' + job.status + (job.workerStatus ? '/' + job.workerStatus : '') +
          (job.normal === false ? '：' + clean(job.message, sql) : '') : '';
        throw Error('工单 ' + ticketId + ' 在 ' + status + ' 等待超时' + detail);
      }
      await sleep(POLL);
    }

    await requireState(approved.size > 0 && confirmedHere, '未完成本轮内置审批和立即执行确认');
    stage = '核对执行语句';
    let tasks = [];
    let total;
    for (let pageNum = 1; pageNum <= 20; pageNum++) {
      const batch = await call('queryAutoExecTaskList', {ticketId, page: {pageNum, pageSize: 100}});
      total = Number(batch?.total);
      tasks = tasks.concat(batch?.records || []);
      if (!batch?.records?.length || tasks.length >= (batch.total || 0)) break;
    }
    if (!tasks.length) throw Error('工单 ' + ticketId + ' 没有执行语句记录');
    if (tasks.length !== total) throw Error('工单执行语句记录不完整');
    const unfinished = tasks.filter(task => task.status !== 'FINISH');
    if (unfinished.length) {
      throw Error('工单 ' + ticketId + ' 有 ' + unfinished.length + ' 条语句未完成：' +
        [...new Set(unfinished.map(task => task.status))].join('、'));
    }
    note('executed', {ticketId, status: 'FINISHED', job: 'FINISH', statements: tasks.length});

    stage = '页面回读工单';
    await open('/ticket/' + ticketId);
    const detail = page.locator('.ticket-detail-page');
    await detail.locator('.ticket-info-section__title').filter({hasText: title}).waitFor({timeout: 15000});
    await detail.locator('.ticket-meta-item__ticket-id').getByText(current.bizId || '#' + ticketId, {exact: true})
      .waitFor({timeout: 15000});
    if (typeof ctx.capture === 'function') await ctx.capture('ticket-finished');
    note('done', {ticketId, status: 'FINISHED'});
    return ticketId;
  } catch (error) {
    if (error?.constructor?.name === 'Blocked') {
      note('blocked', {ticketId, stage});
      throw error;
    }
    if (error instanceof Refused) {
      note('blocked', {ticketId, stage});
      await block(error.message);
    }
    note('failed', {ticketId, stage});
    if (error?.name === 'TimeoutError') throw Error((ticketId ? '工单 ' + ticketId + ' ' : '') + stage + '超时');
    throw Error(stage + '失败：' + clean(error?.message, sql));
  }
}

module.exports = {runTicket};
