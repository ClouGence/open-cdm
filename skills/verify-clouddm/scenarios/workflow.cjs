'use strict';

const assert = require('node:assert/strict');

function button(scope, name) {
  return scope.getByRole('button', {name: new RegExp('^' + name.split('').join('\\s*') + '$')});
}

async function scrollToSqlEnd(page, editor) {
  await editor.click();
  await page.keyboard.press(process.platform === 'darwin' ? 'Meta+ArrowDown' : 'Control+End');
}

async function successfulAction(page, endpoint, action) {
  const [response] = await Promise.all([
    page.waitForResponse(r => new URL(r.url()).pathname === '/api/entry/' + endpoint),
    action()
  ]);
  assert(response.ok() && (await response.json()).success, '操作失败 ' + endpoint);
}

async function ticketList({page, open, requireState}) {
  await open('/ticket');
  const list = page.locator('.ticket-container');
  await requireState(list, '需要可查看工单的账号');
  const all = list.getByRole('tab', {name: '全部', exact: true});
  await successfulAction(page, 'approval/listBasic', () => all.click());
  assert.equal(await all.getAttribute('aria-selected'), 'true');
  return list;
}

async function createFixtureTicket(ctx, name) {
  const {page, capture, requireState} = ctx;
  await ticketEditor(ctx);
  await page.getByRole('textbox', {name: /标题$/}).fill(name);
  await page.getByRole('textbox', {name: /需求描述$/}).fill('CloudDM SELECT 1');
  const target = page.locator('.ticket-ds-select');
  await target.getByPlaceholder('请选择数据源实例').click();
  const instance = page.locator('.ticket-ds-select__option').filter({hasText: 'codex_mysql'});
  await requireState(instance, '工单未列出本轮 codex_mysql 实例');
  await instance.click();
  const db = target.locator('.ivu-select-selection').last();
  await requireState(target.locator('.ivu-select-selection').nth(1), 'codex_mysql 未启用工单或没有可选数据库');
  await db.click();
  const option = page.getByText('codex_lab', {exact: true}).filter({visible: true});
  await requireState(option, '工单无法选择本轮数据库 codex_lab');
  await option.click();
  await page.locator('.sql-editor-content .view-lines').click();
  await page.keyboard.insertText('SELECT 1;');
  await page.locator('.sql-editor-content .view-lines').filter({hasText:/SELECT\s+1;/}).waitFor();
  const purpose = page.locator('.ticket-purpose-radio-group');
  await purpose.getByText('数据导出', {exact: true}).click();
  await page.locator('.ticket-export-format').waitFor();
  await purpose.getByText('执行变更', {exact: true}).click();
  await page.locator('.ticket-export-format').waitFor({state: 'hidden'});
  await capture('fixture');
  const [res] = await Promise.all([
    page.waitForResponse('**/api/entry/approval/create'),
    button(page.locator('.create-ticket-form-btn'), '校验并提交').click()
  ]);
  const payload = res.request().postDataJSON();
  assert.equal(payload.purpose, 'EXECUTE');
  assert.equal(payload.exportFormat, undefined);
  const result = await res.json();
  await requireState(result.success && !!result.data?.ticketId && !result.data.failure && !result.data.confirm,
    '本轮只读工单未获准提交，不强制提交。' + (result.msg || '检查环境审批和规则校验'));
  await page.waitForURL('**/#/ticket/' + result.data.ticketId);
  await page.locator('.ticket-info-section__title').filter({hasText: name}).waitFor();
  await capture('created');
}

async function openFixtureTicket(ctx) {
  const name = 'codex_ticket_' + ctx.runId;
  const list = await ticketList(ctx);
  const row = list.getByRole('row').filter({hasText: name});
  if (!await row.isVisible()) {
    await createFixtureTicket(ctx, name);
    await ticketList(ctx);
  }
  await row.waitFor();
  const link = row.getByRole('link', {name: /^ticket\w+$/});
  const number = (await link.innerText()).trim();
  await link.click();
  const detail = ctx.page.locator('.ticket-detail-page');
  await detail.locator('.ticket-meta-item__ticket-id').getByText(number, {exact: true}).waitFor();
  await detail.locator('.ticket-info-section__title').filter({hasText: name}).waitFor();
  await ctx.capture('detail');
  return detail;
}

async function verifyAiPagination({page, capture}, detail) {
  const endpoint = '**/api/entry/approval/queryApprovalBaseInfo*';
  const findings = Array.from({length: 183}, (_, i) => ({
    statementIndex: i, sql: 'SELECT ' + (i + 1) + ';', severity: 'LOW', title: '建议 ' + (i + 1)
  }));
  findings.push({...findings[10], title: '同一条 SQL 的另一项建议'});
  const withAiResults = async route => {
    const response = await route.fetch();
    const body = await response.json();
    const stage = body.data.ticketProcessVOList.find(item => item.ticketStage === 'EXPLAIN');
    stage.activityList = stage.activityList.filter(item => item.activityTitle !== 'AI_ANALYSIS');
    stage.activityList.push({
      activityTitle: 'AI_ANALYSIS', activityStatus: 'COMPLETED', aiAnalyzedStatements: 196, aiFindings: findings
    });
    await route.fulfill({response, json: body});
  };
  const refresh = () => successfulAction(page, 'approval/queryApprovalBaseInfo', () => button(detail, '刷新').click());
  const summary = detail.locator('[aria-controls="analysis-result-AI_ANALYSIS"]');
  const result = detail.locator('#analysis-result-AI_ANALYSIS');
  const sql = result.locator('.ai-table-sql-preview');
  const pager = result.locator('.ant-pagination');
  const viewport = page.viewportSize();
  await page.route(endpoint, withAiResults);
  try {
    await detail.locator('.ticket-progress-step').filter({hasText: '分析'}).click();
    await refresh();
    await summary.filter({hasText: /184 项建议.*196 条 SQL/}).waitFor();
    if (await summary.getAttribute('aria-expanded') !== 'true') await summary.click();
    await sql.first().waitFor();
    assert.equal(await sql.count(), 10);
    assert.equal(await sql.first().innerText(), 'SELECT 1;');
    await pager.locator('.ant-pagination-item-2').click();
    await sql.first().filter({hasText: 'SELECT 11;'}).waitFor();
    await capture('ai-page-2');
    await result.locator('.ai-table-detail-btn').first().click();
    const dialog = page.getByRole('dialog').filter({hasText: '同一条 SQL 的另一项建议'});
    await dialog.getByText('建议 11', {exact: true}).waitFor();
    await button(dialog, '关闭').last().click();
    await refresh();
    await detail.locator('[aria-busy="true"]').waitFor({state: 'hidden'});
    assert.equal(await sql.first().innerText(), 'SELECT 11;');
    await pager.locator('.ant-pagination-item-19').click();
    await sql.last().filter({hasText: 'SELECT 183;'}).waitFor();
    assert.equal(await sql.count(), 3);
    assert.match(await summary.innerText(), /184 项建议.*196 条 SQL/);
    await page.setViewportSize({width: 390, height: 844});
    await pager.locator('.ant-pagination-simple-pager').waitFor();
    await pager.locator('.ant-pagination-prev').click();
    await sql.first().filter({hasText: 'SELECT 171;'}).waitFor();
    await capture('ai-page-narrow');
    findings.length = 10;
    await refresh();
    await pager.waitFor({state: 'detached'});
    assert.equal(await sql.count(), 10);
    assert.equal(await sql.first().innerText(), 'SELECT 1;');
  } finally {
    await page.unroute(endpoint, withAiResults);
    await page.setViewportSize(viewport);
  }
}

async function verifyExecutionStages({page, capture}, detail) {
  const endpoint = '**/api/entry/approval/queryApprovalBaseInfo*';
  const withStages = async route => {
    const response = await route.fetch();
    const body = await response.json();
    const stage = body.data.ticketProcessVOList.find(item => item.ticketStage === 'EXECUTION');
    stage.activityList = [
      {activityTitle: 'EXECUTION_PREPARATION', activityStatus: 'RUNNING', processedCount: 0, statementCount: 196, startTimeUtc: Date.now() - 12000},
      {activityTitle: 'EXECUTION_DISPATCH', activityStatus: 'INIT'},
      {activityTitle: 'EXECUTION_RUNNING', activityStatus: 'INIT'}
    ];
    await route.fulfill({response, json: body});
  };
  const viewport = page.viewportSize();
  await page.route(endpoint, withStages);
  try {
    await successfulAction(page, 'approval/queryApprovalBaseInfo', () => button(detail, '刷新').click());
    await detail.locator('.ticket-progress-step').filter({hasText: '执行'}).click();
    const rows = detail.locator('.ticket-execution-stage-row');
    await rows.first().getByText('已准备 0 / 196 条（0%）').waitFor();
    assert.equal(await rows.count(), 3);
    for (const width of [1440, 1120, 1024, 390]) {
      await page.setViewportSize({width, height: 900});
      await detail.locator('.ticket-execution-stage-list').scrollIntoViewIfNeeded();
      const fits = await rows.evaluateAll(items => items.every(row => {
        const title = row.querySelector('strong');
        const range = document.createRange();
        range.selectNodeContents(title);
        return range.getClientRects().length === 1 && row.scrollWidth <= row.clientWidth &&
          [...row.children].every(cell => cell.scrollWidth <= cell.clientWidth + 1);
      }));
      assert(fits, '执行阶段标题换行或进度被截断，视口宽度 ' + width);
      await capture('execution-stages-' + width);
    }
  } finally {
    await page.unroute(endpoint, withStages);
    await page.setViewportSize(viewport);
  }
}

async function checkApprovalFrames({page, capture}, detail) {
  const steps = detail.locator('.ticket-progress-step');
  const viewport = page.viewportSize();
  try {
    await steps.filter({hasText: '分析'}).click();
    const first = detail.locator('.analysis-summary-row').first();
    if (await first.getAttribute('aria-expanded') === 'true') await first.click();
    for (const width of [1440, 1120, 1024, 390]) {
      await page.setViewportSize({width, height: 900});
      for (const name of ['审批', '分析']) {
        const frames = await steps.filter({hasText: name}).evaluate(async step => {
          const root = step.closest('.ticket-progress-card').querySelector('.ticket-step-detail');
          const measure = () => {
            const range = document.createRange();
            range.selectNodeContents(root.querySelector('.ticket-step-name'));
            const label = range.getBoundingClientRect();
            const row = root.querySelector('.analysis-summary-row');
            const offsets = {gap: row.parentElement.getBoundingClientRect().top - label.bottom};
            for (const [key, selector] of [['arrow', '.analysis-summary-row__expand'], ['icon', '.analysis-summary-row__icon'], ['title', 'strong'], ['status', '.analysis-item-status']]) {
              const rect = row.querySelector(selector).getBoundingClientRect();
              const rightAligned = key === 'status' && window.innerWidth < 1080;
              offsets[key + 'X'] = (rightAligned ? rect.right : rect.left) - label.left;
              offsets[key + 'Y'] = rect.top - label.bottom;
            }
            return offsets;
          };
          const samples = [measure()];
          const start = performance.now();
          step.click();
          do {
            await new Promise(resolve => requestAnimationFrame(resolve));
            samples.push(measure());
          } while (performance.now() - start < 400);
          return samples;
        });
        assert.equal(await detail.locator('.ticket-step-name').innerText(), name);
        const [before] = frames;
        for (const [index, frame] of frames.entries()) {
          for (const key of Object.keys(before)) {
            assert(Math.abs(frame[key] - before[key]) <= 1,
              width + 'px 切到' + name + '第 ' + index + ' 帧 ' + key + ' 偏移 ' + (frame[key] - before[key]) + 'px');
          }
        }
        await capture('step-detail-' + width + '-' + name);
      }
    }
  } finally {
    await page.setViewportSize(viewport);
  }
}

async function verifyExecutionCard({page, capture}, detail) {
  const endpoint = /\/approval\/query(QueryApprovalDetail|AutoExecJobInfo|AutoExecProgress|AutoExecTaskList)$/;
  const responses = {
    queryQueryApprovalDetail: {autoExec: true, purpose: 'EXECUTE'},
    queryAutoExecJobInfo: {status: 'FINISH', normal: true, execTime: '2026-12-30 13:19:31'},
    queryAutoExecProgress: {finishedTaskCount: 196, totalTaskCount: 196},
    queryAutoExecTaskList: {
      current: 1, size: 10, total: 196,
      records: Array.from({length: 10}, (_, i) => ({
        taskId: i + 1, executeOrder: i + 1, status: 'FINISH', execCount: 1, affectLine: 512, execSql: 'INSERT INTO demo VALUES (' + (i + 1) + ');'
      }))
    }
  };
  const withJob = route => route.fulfill({json: {success: true, data: responses[route.request().url().split('/').pop()]}});
  const viewport = page.viewportSize();
  await page.route(endpoint, withJob);
  try {
    await successfulAction(page, 'approval/queryApprovalBaseInfo', () => button(detail, '刷新').click());
    const card = detail.locator('.ticket-execution-card');
    const header = card.locator('.ticket-execution-summary-row');
    await card.getByText('已完成 196 / 196 条').waitFor();
    for (const width of [1440, 1120, 1024, 390]) {
      await page.setViewportSize({width, height: 900});
      await header.scrollIntoViewIfNeeded();
      const layout = await header.evaluate(row => {
        const range = document.createRange();
        range.selectNodeContents(row.querySelector('strong'));
        const title = range.getBoundingClientRect();
        const status = row.querySelector('.ticket-execution-status').getBoundingClientRect();
        const buttons = row.querySelector('.ticket-execution-actions').getBoundingClientRect();
        return {
          fits: row.scrollWidth <= row.clientWidth && [...row.children].every(cell => cell.scrollWidth <= cell.clientWidth + 1),
          gap: status.left - title.right,
          sameLine: buttons.top < title.bottom && buttons.bottom > title.top
        };
      });
      assert(layout.fits, '任务执行卡片内容溢出，视口宽度 ' + width);
      if (width >= 1080) assert(layout.sameLine && layout.gap >= 0 && layout.gap <= 17, '任务执行状态或操作列错位');
      await capture('execution-card-' + width);
    }
    await successfulAction(page, 'approval/queryAutoExecJobInfo', () => header.getByRole('button', {name: /刷新$/}).click());
    assert.equal(await header.locator('button[aria-expanded]').getAttribute('aria-expanded'), 'true');
  } finally {
    await page.unroute(endpoint, withJob);
    await page.setViewportSize(viewport);
  }
}

async function ticketEditor({page, open, requireState}) {
  await open('/ticket');
  const submit = button(page.locator('.ticket-container .option'), '提交工单');
  await requireState(submit, '需要工单申请权限');
  await submit.click();
  const dialog = page.getByRole('dialog').filter({hasText: 'SQL 工单'});
  await dialog.getByText('SQL 工单', {exact: true}).click();
  await button(dialog, '提交工单').click();
  await page.waitForURL('**/#/ticket_create');
  await page.locator('.ticket-create-container .sql-editor-content .monaco-editor').waitFor();
}

async function checkInstanceScroll({page, capture}) {
  const input = page.getByPlaceholder('请选择数据源实例');
  const list = page.locator('.ticket-ds-select__instance .ivu-select-dropdown-list');
  await input.click();
  await list.getByText('scroll_demo_30', {exact: true}).waitFor();
  await list.hover();
  await page.mouse.wheel(0, 300);
  const element = await list.elementHandle();
  await page.waitForFunction(el => el.scrollTop > 0, element);
  await capture('instance-scroll');
  const bounds = await list.boundingBox();
  const {scrollTop, scrollHeight, clientHeight, gutter} = await list.evaluate(el => ({
    scrollTop: el.scrollTop, scrollHeight: el.scrollHeight, clientHeight: el.clientHeight, gutter: el.offsetWidth - el.clientWidth
  }));
  assert(gutter > 0, '长列表应显示滚动条');
  const x = bounds.x + bounds.width - gutter / 2;
  const y = bounds.y + (scrollTop + clientHeight / 2) * clientHeight / scrollHeight;
  await page.mouse.move(x, y);
  await page.mouse.down();
  await page.mouse.move(x, y + 50, {steps: 5});
  await page.mouse.up();
  await page.waitForFunction(({el, start}) => el.scrollTop > start, {el: element, start: scrollTop});
  await page.keyboard.press('Escape');
  await list.waitFor({state: 'hidden'});
  const stale = await page.locator('.cc-gsb-track-v:visible').evaluateAll((tracks, box) => tracks.some(track => {
    const rect = track.getBoundingClientRect();
    return Math.abs(rect.right - box.x - box.width) < 2 && rect.top < box.y + box.height && rect.bottom > box.y;
  }), bounds);
  assert(!stale, '实例菜单关闭后仍有滚动条残留');
}

async function flowList({page, open, requireState}) {
  await open('/cicd');
  const list = page.locator('.flow-account');
  await requireState(list.getByPlaceholder('请输入发布流名称查询'), '需要 CI/CD 发布流查看权限');
  return list;
}

async function createFlow(ctx, mode, label) {
  const list = await flowList(ctx);
  const create = button(list, '新建发布流');
  await ctx.requireState(create, '需要 DM_CICD_FLOW_MANAGE 权限');
  await create.click();
  const option = ctx.page.locator('.flow-create-type__option').filter({has: ctx.page.getByText(label, {exact: true})});
  await option.click();
  await ctx.capture('mode');
  await button(ctx.page.locator('.flow-create-type__footer'), '确定').click();
  await ctx.page.waitForURL('**/#/cicd/create?mode=' + mode);
}

async function createFixtureFlow(ctx, name) {
  const {page, capture, requireState} = ctx;
  await createFlow(ctx, 'single', '单一发布流');
  await page.getByPlaceholder('请输入发布流名称', {exact: true}).fill(name);
  const builtIn = page.locator('.source-type-card:has(img[alt=CloudDM])');
  await builtIn.click();
  assert.equal(await builtIn.getAttribute('aria-pressed'), 'true');
  const target = page.locator('.release-target-form');
  await requireState(target.getByPlaceholder('请选择数据库实例'), '需要可用于发布的 MySQL 实例');
  await target.getByPlaceholder('请选择数据库实例').click();
  const instance = page.locator('.release-flow-instance-option').filter({hasText: 'codex_mysql'});
  await requireState(instance, '发布流未列出隔离实例 codex_mysql');
  await instance.click();
  await target.locator('.schema-form-item .ivu-select-selection').click();
  const schema = page.locator('.release-flow-select-dropdown:visible').getByText('codex_lab', {exact:true});
  await requireState(schema, '发布流未列出隔离库 codex_lab');
  await schema.click();
  const next = page.locator('.release-flow-page .primary-action');
  await next.click();
  await page.locator('.flow-notice-section .channel-card.active').filter({hasText: '禁用'}).waitFor();
  await page.locator('.flow-notice-section .ivu-select-disabled').waitFor();
  for (const value of [name, '内置发布流', 'codex_mysql', 'codex_lab']) {
    await page.locator('.release-flow-summary').getByText(value, {exact:true}).waitFor();
  }
  await capture('fixture');
  await successfulAction(page, 'cicd/flow/create', () => next.click());
}

async function triggerFixtureChange(ctx) {
  const {page, capture, requireState} = ctx;
  const trigger = page.locator('.detail-toolbar .detail-trigger-btn');
  await requireState(trigger, '需要触发内置发布流的权限');
  await page.locator('.flow-summary-target').filter({hasText:'MySQL'}).filter({hasText:'codex_lab'}).waitFor();
  await trigger.click();
  const editor = page.locator('.manual-sql-editor .view-lines');
  await editor.click();
  await page.keyboard.insertText('SELECT 1;');
  await editor.filter({hasText:/SELECT\s+1;/}).waitFor();
  await capture('sql');
  await successfulAction(page, 'cicd/flow/triggerChange', () => button(page.locator('.manual-sql-footer'), '触发变更').click());
}

async function integration(ctx, type, selector, alias) {
  const {page, open, requireState} = ctx;
  const path = '/integrations/' + type;
  const list = page.locator('.integration-list-page.' + selector);
  if (alias) {
    await open('/system/' + alias);
    await requireState(list, '需要访问集成 ' + type + ' 的权限');
    assert.equal(new URL(page.url()).hash, '#' + path);
    await ctx.capture('redirect');
  }
  await open(path);
  await requireState(list, '需要访问集成 ' + type + ' 的权限');
  const add = button(list, '新增');
  await requireState(add, '需要 ' + type + ' 的配置写权限');
  await requireState(await add.isEnabled(), '需要尚未配置的 ' + type + ' 提供者');
  await add.click();
  await page.waitForURL('**/#' + path + '/create');
  return list;
}

async function cancelIntegration(ctx, list, scope) {
  await button(scope, '取消').click();
  await list.getByPlaceholder('输入名称查找').waitFor();
  await ctx.capture('cancelled');
}

async function providerDraft(ctx, type, selector, card) {
  const list = await integration(ctx, type, selector, selector);
  const form = ctx.page.locator('.' + selector + '-form-page');
  await ctx.requireState(form.locator(card + '.is-selected'), '未加载可用的 ' + type + ' 提供者');
  const name = form.locator('.ivu-form-item').filter({has: ctx.page.getByText('名称', {exact: true})}).locator('input');
  const draft = 'codex_' + type + '_' + ctx.runId;
  await name.fill(draft);
  await ctx.capture('draft');
  await cancelIntegration(ctx, list, form);
  await list.getByPlaceholder('输入名称查找').fill(draft);
  await button(list, '查询').click();
  await list.getByText('暂无数据', {exact: true}).first().waitFor();
  assert.equal(await list.getByText(draft, {exact: true}).count(), 0);
  await ctx.capture('absent');
}

async function switchProviders(ctx, type, fields) {
  const form = ctx.page.locator('.' + type + '-form-page');
  for (const [name, label] of fields) {
    const card = form.locator('.' + type + '-type-card').filter({has: ctx.page.getByText(name, {exact: true})});
    await card.click();
    assert.match(await card.getAttribute('class'), /\bis-selected\b/);
    await form.locator('.' + type + '-form-grid').getByText(label, {exact: true}).waitFor();
    await form.locator('input[type=password]').first().waitFor();
    if (type === 'approval') await button(form, '测试连接').waitFor();
    await ctx.capture(name);
  }
}

module.exports = {
  'ticket-list': {
    routes: ['/ticket'],
    async run(ctx) {
      const list = await ticketList(ctx);
      await ctx.capture('all');
      const input = list.getByPlaceholder('请输入工单号查询');
      await input.fill('codex_absent_' + ctx.runId);
      await successfulAction(ctx.page, 'approval/listBasic', () => list.locator('.ticket-search-btn').click());
      assert.equal(await list.locator('a[href*="#/ticket/"]').count(), 0);
      await ctx.capture('empty');
      await input.clear();
      for (const name of ['我发起的', '待办']) {
        const tab = list.getByRole('tab', {name, exact: true});
        await successfulAction(ctx.page, 'approval/listBasic', () => tab.click());
        assert.equal(await tab.getAttribute('aria-selected'), 'true');
        await ctx.capture(name);
      }
    }
  },
  'ticket-import': {
    routes: ['/ticket_create','/ticket/:id'],
    mysql: true,
    async run(ctx) {
      const {page, capture, mysqlExec, runId, record} = ctx;
      const XLSX = require(require.resolve('xlsx', {paths: [ctx.frontend]}));
      const book = XLSX.utils.book_new();
      const sheet = XLSX.utils.aoa_to_sheet([['Report'],['id','label'],[],['6','00123'],[304,45292],[305,0.125]]);
      sheet.B4.c = [{a:'QA', t:'ignored comment'}];
      sheet.B5.z = 'yyyy-mm-dd';
      sheet.B6.z = '0.0%';
      XLSX.utils.book_append_sheet(book, sheet, 'ResultSet');
      const firstId = 1000;
      const count = 512;
      const repeated = Array.from({length:count}, (_, i) => (i + firstId) + ',before\n').join('') + firstId + ',conflict\n';
      const cases = [
        ['sql', "INSERT INTO probe VALUES(301,CONCAT('par','ent'));\nINSERT INTO probe_other(id,owner_id) VALUES(301,301);\nINSERT INTO probe(id) VALUES(302);", 'multi'],
        ['sql', "INSERT INTO probe(id,label) VALUES(303,'rollback'); INSERT INTO probe_other(id,owner_id) VALUES(301,303);", null],
        ['csv', 'id,label\r\n2,"a,b"\r\n3,""\r\n', '2\ta,b\n3\t'],
        ['json', '[{"caption":{"key":"json"},"id":4,"unused":"ignore"}]', '4\t{"key":"json"}'],
        ['sql', "INSERT INTO codex_lab.probe(id,label) VALUES (5,'quoted;value') /* " + 'x'.repeat(70000) + '\npreview'.repeat(2000) + ' end */;\r\n', '5\tquoted;value'],
        ['xlsx', XLSX.write(book, {type: 'buffer', bookType: 'xlsx'}), '6\t00123\n304\t2024-01-01\n305\t0.125'],
        ['csv', 'id,label\n' + repeated, null],
        ['csv', 'id,label\n7,drift\n8,drift\n', 'drift']
      ];
      async function action(endpoint, trigger) {
        const [response] = await Promise.all([page.waitForResponse('**/api/entry/' + endpoint, {timeout:30000}), trigger?.()]);
        const result = await response.json();
        assert(result.success, endpoint + ' ' + (result.msg || response.status()));
        return result.data;
      }
      const detail = page.locator('.ticket-detail-page');
      const panel = page.locator('.import-panel');
      const submitButton = button(page.locator('.create-ticket-form-btn'), '校验并提交');
      const unexpected = [];
      page.on('request', request => {
        if (/\/previewImport$/.test(new URL(request.url()).pathname)) unexpected.push(request.url());
      });
      function checkChunk(chunk, text) {
        const normalized = text.replace(/\r\n?/g, '\n');
        assert(normalized.startsWith(chunk.content), 'SQL 预览与下载内容不一致');
        if (chunk.eof) assert(normalized === chunk.content || normalized === chunk.content + '\n', 'SQL 预览尾行缺失');
      }
      function sqlAction(scope, name) {
        // Some icon fonts include a glyph before the accessible label.
        return scope.getByRole('button', {name:new RegExp(name.split('').join('\\s*') + '$')});
      }
      async function downloadSql(scope) {
        const [response, download] = await Promise.all([
          page.waitForResponse('**/api/entry/approval/downloadSqlFile'),
          page.waitForEvent('download', {timeout:15000}),
          sqlAction(scope, '下载').click()
        ]);
        assert.equal(response.status(), 200);
        assert.equal(response.headers()['content-type'], 'application/octet-stream');
        assert.equal(response.headers()['cache-control'], 'no-store');
        assert.equal(download.suggestedFilename(), 'sample.sql');
        return require('node:fs').readFileSync(await download.path());
      }
      async function checkCopy(scope, text) {
        // Capture the exact text passed to the clipboard without changing the host clipboard.
        await page.evaluate(() => {
          navigator.clipboard.writeText = async value => { window.copiedSql = value; };
        });
        try {
          await sqlAction(scope, '复制').click();
          await page.waitForFunction(() => typeof window.copiedSql === 'string', null, {timeout:10000});
          assert.equal(await page.evaluate(() => window.copiedSql), text);
        } finally {
          await page.evaluate(() => {
            delete navigator.clipboard.writeText;
            delete window.copiedSql;
          });
        }
      }
      async function checkMobileSql(scope, label) {
        const desktop = page.viewportSize();
        try {
          await page.setViewportSize({width:390, height:844});
          await scope.scrollIntoViewIfNeeded();
          const box = await scope.boundingBox();
          assert(box && box.x >= 0 && box.x + box.width <= 391, 'SQL 文件区超出窄屏');
          if (label.endsWith('-sql')) {
            const controls = scope.locator('.ticket-sql-toolbar button, .ticket-sql-file');
            assert.equal(await controls.count(), 4, '附件及查看、复制、下载操作均应显示');
            const editor = await scope.locator('.read-only-editor-wrapper').boundingBox();
            for (const control of await controls.all()) {
              const item = await control.boundingBox();
              assert(item && item.width > 0 && item.x >= box.x && item.x + item.width <= box.x + box.width + 1, '窄屏附件或操作超出工单内容区');
              assert(editor && item.y + item.height <= editor.y + 1, '窄屏附件或操作被编辑器遮挡');
            }
          }
          await capture(label + '-mobile');
        } finally {
          await page.setViewportSize(desktop);
        }
      }
      async function verifySqlFile({ticketId, format, draft, info, detailChunk}) {
        const section = detail.locator('.ticket-sql-section');
        await section.locator('.view-lines').filter({hasText:'INSERT'}).first().waitFor({timeout:15000});
        await section.locator('.ticket-sql-file__name').filter({hasText:'sample.sql'}).waitFor();
        assert.equal(await detail.locator('.import-summary,.ticket-sql-unavailable').count(), 0);
        const origin = section.locator('.ticket-sql-file__origin');
        if (format !== 'sql') {
          assert((await origin.innerText()).includes(format.toUpperCase()));
          assert(!(await section.innerText()).includes('SHA-256'));
        } else {
          assert.equal(await origin.count(), 0);
          await detail.getByText('数据导入 · SQL', {exact:true}).waitFor();
        }
        const bytes = await downloadSql(section.locator('.ticket-sql-toolbar__actions'));
        checkChunk(detailChunk, bytes.toString('utf8'));
        const hash = require('node:crypto').createHash('sha256').update(bytes).digest('hex');
        const confirmed = mysqlExec("SELECT id,file_size,LOWER(file_hash) FROM cdmgr.dm_sys_attachment " +
          "WHERE attachment_type='SQL_FILE' AND attachment_status='CONFIRMED' AND approval_id=" + ticketId);
        assert.equal(confirmed, [info.attachmentId, bytes.length, hash].join('\t'));
        assert.equal(bytes.length, Number(info.attachmentFileSize));
        if (format !== 'sql') {
          assert.notEqual(info.attachmentId, draft.attachmentId);
          assert.equal(mysqlExec('SELECT COUNT(*) FROM cdmgr.dm_sys_attachment WHERE id=' + draft.attachmentId), '0');
        } else {
          assert.equal(info.attachmentId, draft.attachmentId);
        }
        record('import-sql-file', {ticketId, format, bytes:bytes.length, sha256:hash});
        return bytes;
      }
      async function waitStep(step, control, ticketId) {
        const deadline = Date.now() + 40000;
        const tab = detail.locator('.ticket-progress-step').filter({hasText: step}).first();
        while (Date.now() < deadline) {
          if (await control.isVisible()) return;
          if (await tab.isVisible()) await tab.click().catch(() => {});
          if (await control.isVisible()) return;
          const state = mysqlExec('SELECT ticket_status FROM cdmgr.dm_approval WHERE id=' + ticketId);
          assert(!['FAILED','REJECTED','EXEC_FAIL'].includes(state), step + ' ' + state);
          await page.waitForTimeout(700);
          await button(detail, '刷新').click().catch(() => {});
        }
        throw Error('导入工单未到达 ' + step);
      }
      async function checkMappingPages() {
        const input = panel.locator('input[type=file]');
        const endpoint = '**/api/entry/resource/importFile/upload';
        const select = buffer => input.setInputFiles({name:'columns.csv', mimeType:'text/csv', buffer});
        for (const [bytes, reason] of [
          [Buffer.from([0x69, 0x64, 10, 0xff]), /UTF-8/],
          [Buffer.from('id,id\n1,2\n'), /列名重复/]
        ]) {
          const [response] = await Promise.all([page.waitForResponse(endpoint), select(bytes)]);
          const error = await response.json();
          assert.equal(error.success, false);
          assert.match(error.msg, reason);
          await panel.getByText('上传失败', {exact:true}).waitFor();
          assert(await submitButton.isDisabled());
        }
        const names = Array.from({length:11}, (_, i) => 'field_' + i);
        const csv = Buffer.from(names.join(',') + '\n' + names.map((_, i) => i).join(',') + '\n');
        // Fail the first request only. Retry must send the original file to the real server.
        await page.route(endpoint, route => route.fulfill({json:{success:false, msg:'Temporary failure'}}), {times:1});
        await Promise.all([page.waitForResponse(endpoint), select(csv)]);
        await action('resource/importFile/upload', () => button(panel, '重试').click());
        const mapping = panel.locator('.import-mapping');
        await mapping.waitFor();
        assert.equal(await mapping.locator('input').count(), 10);
        const first = mapping.getByLabel('field_0 的目标列', {exact:true});
        const last = mapping.getByLabel('field_10 的目标列', {exact:true});
        await first.fill('id');
        await panel.locator('.ant-pagination-item-2').click();
        await last.clear();
        assert.equal(await mapping.locator('input').count(), 1);
        await panel.locator('.ant-pagination-item-1').click();
        assert.equal(await first.inputValue(), 'id');
        await panel.locator('.ant-pagination-item-2').click();
        assert.equal(await last.inputValue(), '');
        assert.equal(await button(panel, '重试').count(), 0);
        await capture('mapping-page-2');
        await button(panel, '移除').click();
        await panel.locator('.import-file__drop').waitFor();
        record('import-retry-and-pagination', {columns:names.length, pageSize:10});
      }
      async function checkUploadControls(drop, targetTable) {
        await panel.getByText('drag.csv', {exact:true}).waitFor();
        await panel.locator('.import-mapping').waitFor();
        assert.deepEqual(await panel.locator('.import-mapping thead th').allInnerTexts(), ['源列', '目标列']);
        const desktop = page.viewportSize();
        try {
          for (const size of [desktop, {width:1024, height:768}, {width:390, height:844}]) {
            await page.setViewportSize(size);
            const centers = await panel.locator('.import-file [role=button], .import-file button').evaluateAll(buttons => buttons.map(item => {
              const range = document.createRange();
              range.selectNodeContents(item.querySelector('span') || item);
              const rect = range.getBoundingClientRect();
              return rect.y + rect.height / 2;
            }));
            assert.equal(centers.length, 2);
            assert.equal(centers.length, 2);
            record('import-file-actions', {width:size.width, centers});
            assert(Math.abs(centers[0] - centers[1]) <= 0.5, '更换和移除文字未对齐');
          }
        } finally {
          await page.setViewportSize(desktop);
        }
        const [chooser] = await Promise.all([page.waitForEvent('filechooser'), button(panel, '更换').click()]);
        await action('resource/importFile/upload', () => chooser.setFiles({
          name:'replacement.json', mimeType:'application/json', buffer:Buffer.from('[{"id":3,"label":"sample"}]')
        }));
        await panel.getByText('replacement.json', {exact:true}).waitFor();
        await panel.locator('.import-mapping').waitFor();
        assert.equal(await targetTable.inputValue(), 'probe_other');
        await button(panel, '移除').click();
        await drop.waitFor();
        assert.equal(await targetTable.inputValue(), 'probe_other');
        assert.equal(await panel.locator('.import-mapping').count(), 0);
        assert(await submitButton.isDisabled());
        await checkMappingPages();
        await capture('drop');
        try {
          for (const [width, height] of [[1024, 768], [390, 844]]) {
            await page.setViewportSize({width, height});
            for (const locator of [targetTable, drop]) {
              const box = await locator.boundingBox();
              assert(box && box.x >= 0 && box.x + box.width <= width + 1);
            }
            await capture('drop-' + width);
          }
        } finally {
          await page.setViewportSize(desktop);
        }
      }
      async function startTicket(label, importing = false) {
        await ticketEditor(ctx);
        await page.getByRole('textbox', {name: /标题$/}).fill('transfer_' + runId + '_' + label);
        await page.getByRole('textbox', {name: /需求描述$/}).fill('CloudDM import ' + label);
        const target = page.locator('.ticket-ds-select');
        if (importing) await page.locator('.ticket-purpose-radio-group').getByText('数据导入').click();
        if (importing && index === 1) {
          const dataTransfer = await page.evaluateHandle(() => {
            const data = new DataTransfer();
            data.items.add(new File(['id,label\n3,sample\n'], 'drag.csv', {type: 'text/csv'}));
            return data;
          });
          await action('resource/importFile/upload', () => panel.locator('.import-file__drop').dispatchEvent('drop', {dataTransfer}));
          await dataTransfer.dispose();
          await panel.getByText('请选择目标表', {exact:true}).waitFor();
          assert.equal(await panel.locator('.import-mapping').count(), 0);
          assert(await submitButton.isDisabled());
        }
        await target.getByPlaceholder('请选择数据源实例').click();
        await page.locator('.ticket-ds-select__option').filter({hasText: 'codex_mysql'}).click();
        await target.locator('.ivu-select-selection').nth(1).click();
        if (importing) {
          assert(await panel.isVisible());
          assert.equal(await target.locator('.ticket-ds-select__table').count(), 0);
        }
        await page.getByText('codex_lab', {exact: true}).filter({visible:true}).click();
      }
      async function approveTicket(ticketId, kind) {
        const approve = detail.locator('.ticket-approval-action').first();
        await waitStep('审批', approve, ticketId);
        await approve.click();
        await action('approval/approval', () => button(page.getByRole('dialog').filter({hasText:'审批'}), '提交').click());
        const execForm = detail.locator('.ticket-execute-form');
        await waitStep('确认', execForm, ticketId);
        await execForm.locator('.ivu-radio-wrapper').filter({hasText:'立即执行'}).click();
        assert.equal(await execForm.getByText('Online DDL', {exact:true}).count(), 0);
        assert.equal(await execForm.getByText('已手动完成').count(), kind === 'export' ? 0 : 1);
        if (kind === 'sql') {
          const transaction = execForm.locator('.ivu-form-item').filter({has:page.locator('.ticket-transaction-label')});
          await transaction.getByText('开启', {exact:true}).click();
        }
        const confirm = () => button(detail.locator('.ticket-execute-config__actions'), '确认').click();
        return confirm;
      }
      async function waitExecution(ticketId, label) {
        const deadline = Date.now() + 65000;
        let state;
        while (Date.now() < deadline) {
          state = mysqlExec("SELECT a.ticket_status,IFNULL(j.status,'-') FROM cdmgr.dm_approval a LEFT JOIN cdmgr.dm_exec_auto_job j ON a.biz_id=j.depend_on_biz_id WHERE a.id=" + ticketId);
          if (/FINISHED|FAILED|EXEC_FAIL|WAIT_CONFIRM/.test(state)) break;
          await page.waitForTimeout(750);
        }
        assert.equal(await button(detail, '暂停').count(), 0);
        record('transfer-outcome', {label, ticketId, state});
        await button(detail, '刷新').click();
        await detail.locator('.ticket-progress-step').filter({hasText:'执行'}).last().click();
        return state;
      }
      async function exportOriginal(format, query = 'SELECT * FROM codex_lab.transfer_values ORDER BY id;') {
        await startTicket('export_' + format);
        await page.locator('.ticket-purpose-radio-group').getByText('数据导出', {exact:true}).click();
        const selection = page.locator('.ticket-export-format .ant-select-selector');
        if (format !== 'csv') {
          await selection.click();
          const text = {sql:'SQL (INSERT)', json:'JSON', xlsx:'Excel (.xlsx)'}[format];
          await page.locator('.ant-select-item-option-content').filter({hasText:text}).first().click();
        }
        await page.locator('.sql-editor-content .view-lines').click();
        await page.keyboard.insertText(query);
        const created = await action('approval/create', () => button(page.locator('.create-ticket-form-btn'), '校验并提交').click());
        const id = Number(created.ticketId);
        await page.waitForURL('**/#/ticket/' + id);
        await action('approval/confirm', await approveTicket(id, 'export'));
        assert.equal(await waitExecution(id, 'export_' + format), 'FINISHED\tFINISH');
        const [download] = await Promise.all([page.waitForEvent('download'), detail.locator('.ticket-export-download-link').first().click()]);
        const bytes = require('node:fs').readFileSync(await download.path());
        assert(bytes.length > 0);
        const sha256 = require('node:crypto').createHash('sha256').update(bytes).digest('hex');
        record('export-original', {format, id, sha256, bytes:bytes.length});
        return {bytes, sha256};
      }
      mysqlExec('CREATE TABLE IF NOT EXISTS probe_other (id INT PRIMARY KEY, owner_id INT NOT NULL, FOREIGN KEY(owner_id) REFERENCES probe(id))');
      let index = 0;
      mysqlExec("CREATE TABLE transfer_bits (id INT PRIMARY KEY, flags BIT(64), label VARCHAR(64)); " +
        "INSERT INTO transfer_bits VALUES (1,5,'101'),(2,18446744073709551615,'1'),(3,NULL,NULL),(4,0,'0')");
      const bitQuery = 'SELECT id,HEX(flags),label FROM transfer_bits ORDER BY id';
      const bitValues = mysqlExec(bitQuery);
      const bitExport = await exportOriginal('sql', 'SELECT id,flags,label FROM codex_lab.transfer_bits ORDER BY id;');
      const bitSql = bitExport.bytes.toString('utf8');
      assert.match(bitSql, /b'101'/);
      assert.match(bitSql, /b'1{64}'/);
      mysqlExec('DELETE FROM transfer_bits;\n' + bitSql);
      assert.equal(mysqlExec(bitQuery), bitValues);
      record('mysql-bit-roundtrip', {rows:4});
      mysqlExec('CREATE TABLE transfer_values (id INT UNSIGNED PRIMARY KEY, label VARCHAR(128), payload VARBINARY(32), amount DECIMAL(28,6), seq BIGINT)');
      const seed = "INSERT INTO transfer_values VALUES (4294967295,'_x0041_',X'00010FFF',12345678901234567890.012300,9007199254740993),(2,'',X'',0,1),(3,NULL,NULL,NULL,NULL),(4,CONCAT('雪,😀',CHAR(13,10),'a''b',CHAR(92),'x;end'),X'20',-1.123456,2)";
      const readBack = "SELECT id,IFNULL(HEX(label),'NULL'),IFNULL(HEX(payload),'NULL'),amount,seq FROM transfer_values ORDER BY id";
      for (const format of ['xlsx','sql','csv','json']) cases.push([format, null, 'roundtrip']);
      for (const [format, sample, expected] of cases) {
        const roundtrip = expected === 'roundtrip';
        const tableName = roundtrip ? 'transfer_values' : 'probe';
        let original, before;
        if (roundtrip) {
          mysqlExec('DELETE FROM transfer_values; ' + seed);
          before = mysqlExec(readBack);
          original = await exportOriginal(format);
          mysqlExec('DELETE FROM transfer_values');
        }
        const content = roundtrip ? original.bytes : sample;
        const label = format + (++index);
        await startTicket(label, true);
        const target = page.locator('.ticket-ds-select');
        const targetTable = target.locator('.ticket-ds-select__table .ivu-select-input');
        async function chooseTable(name) {
          await targetTable.click();
          await targetTable.fill(name);
          await page.getByText(name, {exact:true}).filter({visible:true}).click();
          assert.equal(await targetTable.inputValue(), name);
        }
        await targetTable.waitFor();
        const labels = await target.locator('.ticket-ds-select__label').allTextContents();
        assert.deepEqual(labels.map(text => text.replace(/[\s*]/g, '')), ['实例', '数据库', '表']);
        const drop = panel.locator('.import-file__drop');
        if (index !== 1) {
          await drop.waitFor();
          assert.match(await drop.innerText(), /拖放文件/);
        }
        const sql = format === 'sql';
        const multi = sql && content.includes('probe_other');
        await chooseTable(sql ? 'probe_other' : tableName);
        const upload = () => panel.locator('input[type=file]').setInputFiles({
          name: 'sample.' + format, mimeType: 'application/octet-stream', buffer: Buffer.from(content)
        });
        if (index === 1) await checkUploadControls(drop, targetTable);
        const sqlPreview = sql ? action('resource/sqlfile/preview') : null;
        let draft = await action(sql ? 'resource/sqlfile/upload' : 'resource/importFile/upload', upload);
        await button(panel, '更换').waitFor();
        await panel.getByText('sample.' + format, {exact:true}).waitFor();
        assert(!await drop.isVisible());
        if (sql) {
          await targetTable.waitFor({state:'hidden'});
          assert.equal(await panel.locator('.import-mapping').count(), 0);
          checkChunk(await sqlPreview, Buffer.from(content).toString('utf8'));
          await panel.locator('.view-lines').filter({hasText: 'INSERT'}).waitFor();
          assert.equal(await sqlAction(panel, '预览').count(), 0);
        }
        if (format === 'xlsx') {
          if (roundtrip) {
            assert.equal(draft.report.rowCount, 4);
            assert.equal(await panel.locator('.import-sheet input:not([type=checkbox])').inputValue(), '1');
          } else {
            assert.equal(draft.report.rowCount, 0);
            await panel.locator('.import-sheet input:not([type=checkbox])').fill('2');
            await panel.locator('.import-sheet input:not([type=checkbox])').blur();
            draft = await action('resource/importFile/inspect?**', () => button(panel, '应用工作表设置').click());
          }
        }
        if (!sql) {
          assert.equal(Object.hasOwn(draft, 'fileName'), false);
          assert.equal(Object.hasOwn(draft, 'fileSize'), false);
        }
        if (format === 'json' && !roundtrip) {
          await panel.getByLabel('caption 的目标列').fill('label');
          const unused = panel.getByLabel('unused 的目标列');
          await unused.clear();
          await panel.locator('.import-mapping del').filter({hasText:'unused'}).waitFor();
          await unused.fill('unused');
          assert.equal(await panel.locator('.import-mapping del').count(), 0);
          await unused.clear();
        }
        if (!sql) {
          const normalRows = {csv:2, json:1, xlsx:3};
          const rows = expected === null ? count + 1 : normalRows[format];
          assert.equal(draft.report.rowCount, roundtrip ? 4 : rows);
          await panel.getByText('字段映射', {exact:true}).waitFor();
          await panel.locator('.import-mapping').waitFor();
          if (format === 'csv' && expected?.startsWith('2')) {
            await chooseTable('probe_other');
            await chooseTable('probe');
            await panel.getByLabel('label 的目标列').fill('changed');
            await panel.getByLabel('label 的目标列').fill('label');
            await checkMobileSql(panel.locator('.import-mapping'), label + '-mapping');
          }
        }
        assert.deepEqual(unexpected, []);
        assert.equal(await panel.locator('.import-check,.page-aside').count(), 0);
        if (!sql) assert.equal(await panel.locator('.monaco-editor').count(), 0);
        await target.locator('.ivu-select-dropdown:visible').first().waitFor({state:'hidden'});
        assert(!/预检|SQL 预览|已核对/.test(await panel.innerText()));
        await page.locator('.create-ticket-form-btn button:enabled').first().waitFor();
        await capture(label + '-create');
        const submit = () => submitButton.click();
        let payload;
        page.on('request', inspectCreate);
        function inspectCreate(request) {
          if (request.url().endsWith('/api/entry/approval/create')) payload = request.postDataJSON();
        }
        const [created, info, detailChunk] = await Promise.all([
          action('approval/create', submit), action('approval/queryQueryApprovalDetail'), action('approval/previewSqlFile')
        ]);
        assert.equal(info.importPreview, undefined);
        assert.equal(info.importFormat, format.toUpperCase());
        assert.equal(detailChunk.startLine, 1);
        assert.match(detailChunk.content, /INSERT INTO/i);
        page.off('request', inspectCreate);
        assert.equal(payload.purpose, 'IMPORT');
        assert.equal(payload.contentType, 'ATTACHMENT');
        assert.equal(payload.attachmentId, draft.attachmentId);
        if (sql) assert.equal(payload.importSpec, undefined);
        else {
          assert.deepEqual(Object.keys(payload.importSpec).sort(), ['mapping','options','table']);
          assert.equal(payload.importSpec.table, tableName);
          assert.deepEqual(Object.keys(payload.importSpec.mapping), draft.report.columns);
          if (roundtrip) assert.equal(draft.fileHash.toLowerCase(), original.sha256);
        }
        const ticketId = Number(created.ticketId);
        assert(Number.isSafeInteger(ticketId) && ticketId > 0);
        await page.waitForURL('**/#/ticket/' + ticketId);
        const bytes = await verifySqlFile({ticketId, format, draft, info, detailChunk});
        const text = bytes.toString('utf8');
        if (sql) {
          assert(bytes.equals(Buffer.from(content)), '原始 SQL 下载字节发生变化');
        } else {
          assert.match(text, /INSERT INTO[\s\S]+VALUES/i);
          assert(!text.includes('?'), '生成的 SQL 文件仍带参数占位符');
          if (roundtrip) {
            assert(text.includes('9007199254740993') && text.includes('12345678901234567890.012300'));
          } else if (format === 'csv') {
            assert(text.includes(expected === null ? "'conflict'" : expected === 'drift' ? "'drift'" : "'a,b'"));
          } else if (format === 'json') {
            assert(text.includes(`'{"key":"json"}'`) && text.includes('label') && !/caption|unused|ignore/.test(text));
          } else {
            assert(text.includes("'00123'"));
          }
        }
        await detail.locator('.ticket-sql-section').scrollIntoViewIfNeeded();
        await capture(label + '-sql');
        if (sql && text.length > 70000) {
          const scrollSql = async (scope, startLine) => {
            assert.equal(await sqlAction(scope, '加载更多').count(), 0);
            const editor = scope.locator('.read-only-editor');
            const chunk = await action('approval/previewSqlFile', () => scrollToSqlEnd(page, editor));
            assert.equal(chunk.startLine, startLine);
          };
          await scrollSql(detail.locator('.ticket-sql-section'), 1001);
          await sqlAction(detail.locator('.ticket-sql-toolbar'), '查看内容').click();
          const modal = page.locator('.responsive-sql-modal:visible');
          await modal.locator('.view-lines').first().waitFor();
          await scrollSql(modal, 2001);
          await scrollToSqlEnd(page, modal.locator('.read-only-editor'));
          await modal.locator('.view-line').filter({hasText: 'end'}).waitFor();
          await capture(label + '-sql-modal');
          await checkCopy(modal, text);
          await button(modal, '关闭').click();
        }
        if (format === 'csv' && expected?.startsWith('2')) {
          const section = detail.locator('.ticket-sql-section');
          assert.equal(await sqlAction(section, '自动换行').count(), 0);
          await checkMobileSql(section, label + '-sql');
        }
        assert.equal(await detail.getByText('创建相似工单', {exact:true}).count(), 0);
        const confirm = await approveTicket(ticketId, 'sql');
        const analysis = mysqlExec("SELECT activity_id,task_status FROM cdmgr.dm_approval_process_activity WHERE ticket_id=" +
          ticketId + " AND activity_id IN ('DML_EXPLAIN','AI_ANALYSIS') ORDER BY activity_id");
        assert.equal(analysis, 'DML_EXPLAIN\tFINISHED', '隔离环境默认关闭 AI，数据分析必须完成');
        record('import-analysis', {ticketId, format, analysis});
        const drift = expected === 'drift';
        if (drift) mysqlExec('ALTER TABLE probe ADD COLUMN changed_after_approval INT');
        let state;
        try {
          await action('approval/confirm', confirm);
          state = await waitExecution(ticketId, label);
        } finally {
          if (drift) mysqlExec('ALTER TABLE probe DROP COLUMN changed_after_approval');
        }
        assert.equal(state, expected === null ? 'EXEC_FAIL\tFAILED' : 'FINISHED\tFINISH');
        const grid = detail.locator('.ticket-execution-table');
        await grid.getByText(/INSERT INTO/i).first().waitFor({timeout:15000});
        if (expected === 'multi') assert.equal(await grid.locator('tbody tr').count(), 3);
        const config = mysqlExec("SELECT JSON_UNQUOTE(JSON_EXTRACT(j.config, '$.enableTransactional')), " +
          "JSON_CONTAINS_PATH(j.config, 'one', '$.importPlanJson'), JSON_CONTAINS_PATH(a.ticket_info, 'one', '$.importPreview'), " +
          "JSON_UNQUOTE(JSON_EXTRACT(a.ticket_info, '$.importFormat')) " +
          "FROM cdmgr.dm_exec_auto_job j JOIN cdmgr.dm_approval a ON a.biz_id=j.depend_on_biz_id WHERE a.id=" + ticketId);
        assert.equal(config, 'true\t0\t0\t' + format.toUpperCase());
        if (!sql) {
          const tasks = mysqlExec("SELECT t.status, HEX(t.exec_sql) FROM cdmgr.dm_exec_auto_task t " +
            "JOIN cdmgr.dm_exec_auto_job j ON j.id=t.auto_exec_job_id JOIN cdmgr.dm_approval a ON a.biz_id=j.depend_on_biz_id " +
            "WHERE a.id=" + ticketId + " ORDER BY t.exec_order").split('\n').map(line => line.split('\t'));
          const statuses = tasks.map(([status]) => status);
          assert.deepEqual(statuses, expected === null ? ['ROLLBACK','FAILED'] : ['FINISH']);
          const statements = tasks.map(([,hex]) => Buffer.from(hex,'hex').toString('utf8').trim().replace(/;$/, ''));
          assert.equal(statements.join(';\n') + ';\n', text, '任务 SQL 必须与审批附件逐句一致');
          if (expected === null) {
            const batchRows = statements.map(stmt => stmt.split('\n').length - 1);
            assert.deepEqual(batchRows, [512, 1]);
            record('import-row-batches', {ticketId, batchRows});
          }
          record('import-sql-tasks', {ticketId, statuses});
          if (drift) {
            assert.equal(mysqlExec('SELECT COUNT(*) FROM probe WHERE id IN (7,8) AND label=\'drift\''), '2');
            record('import-compatible-change', {ticketId});
          }
        }
        await capture(label + '-result');
        if (roundtrip) {
          assert.equal(mysqlExec(readBack), before);
          record('roundtrip-equal', {format, ticketId, sha256:original.sha256, rows:4});
          continue;
        }
        if (drift) continue;
        if (sql && expected === null) {
          assert.equal(mysqlExec('SELECT COUNT(*) FROM probe WHERE id=303'), '0');
        } else if (multi) {
          assert.equal(mysqlExec('SELECT id,label FROM probe WHERE id>=301 ORDER BY id'), '301\tparent\n302\tNULL');
          assert.equal(mysqlExec('SELECT id,owner_id FROM probe_other ORDER BY id'), '301\t301');
        } else if (expected === null) {
          assert.equal(mysqlExec('SELECT COUNT(*) FROM probe WHERE id >= ' + firstId), '0');
        } else {
          const ids = expected.split('\n').map(row => Number(row.split('\t')[0]));
          assert.equal(mysqlExec('SELECT id,label FROM probe WHERE id IN (' + ids + ') ORDER BY id'),expected.trim());
        }
      }
      const joined = await exportOriginal('sql', 'SELECT p.label, o.owner_id FROM probe p JOIN probe_other o ON p.id = o.owner_id;');
      assert.match(joined.bytes.toString('utf8'), /INSERT INTO .?table_name\b/i);
      const longText = await exportOriginal('xlsx', "SELECT REPEAT('x', 32768) AS long_text;");
      const workbook = XLSX.read(longText.bytes, {type:'buffer'});
      const cell = workbook.Sheets[workbook.SheetNames[0]].A2;
      assert.equal(cell.v, 'x'.repeat(32767));
      assert(cell.c?.length);
    }
  },
  'ticket-create': {
    routes: ['/ticket_create'],
    async run(ctx) {
      const {page, capture} = ctx;
      const data = Array.from({length: 32}, (_, i) => ({
        objId: String(i + 1), objName: 'scroll_demo_' + i, objAttr: {dsType: 'MySQL', dsEnvId: 1}
      }));
      await page.route('**/api/entry/approval/listDsInsLevels*', route => route.fulfill({json: {success: true, data}}));
      await ticketEditor(ctx);
      await checkInstanceScroll(ctx);
      const purpose = page.locator('.ticket-purpose-radio-group');
      const source = page.locator('.create-ticket-editor-toolbar .page-section__title');
      const heading = page.locator('.ticket-sql-heading');
      const help = heading.getByRole('img', {name: '说明'});
      const hint = page.getByText('仅支持只读 SELECT，每条语句生成一个文件。', {exact: true});
      const format = heading.locator('.ticket-export-format');
      const selection = format.locator('.ant-select-selection-item');
      assert.equal(await source.innerText(), '目标');
      assert.equal(await heading.innerText(), 'SQL');
      assert.equal(await help.count(), 0);
      assert.equal(await format.count(), 0);
      await purpose.getByText('数据导出', {exact: true}).click();
      await format.waitFor();
      assert.equal(await source.innerText(), '目标');
      assert.equal(await heading.locator('.page-section__title').innerText(), 'SQL');
      assert.equal(await hint.isVisible(), false);
      await help.hover();
      await hint.waitFor();
      await capture('export-hint');
      await source.hover();
      await hint.waitFor({state: 'hidden'});
      assert.equal((await selection.innerText()).trim(), 'CSV');
      await capture('export-format');
      await format.locator('.ant-select-selector').click();
      await page.locator('.ant-select-item-option-content').filter({hasText: /^JSON$/}).click();
      await purpose.getByText('执行变更', {exact: true}).click();
      await format.waitFor({state: 'hidden'});
      assert.equal(await heading.innerText(), 'SQL');
      assert.equal(await help.count(), 0);
      await purpose.getByText('数据导出', {exact: true}).click();
      assert.equal((await selection.innerText()).trim(), 'JSON');
      await purpose.getByText('执行变更', {exact: true}).click();
      const name = 'codex_ticket_' + ctx.runId;
      const title = page.getByRole('textbox', {name: /标题$/});
      const description = page.getByRole('textbox', {name: /需求描述$/});
      await title.fill(name);
      await description.fill('SELECT 1');
      await capture('draft');
      await button(page.locator('.create-ticket-form-btn'), '校验并提交').click();
      await page.locator('.ticket-ds-select__instance.is-error').waitFor();
      assert.equal(await title.inputValue(), name);
      assert.equal(await description.inputValue(), 'SELECT 1');
      await capture('required');
    }
  },
  'ticket-upload': {
    routes: ['/ticket_create'],
    async run(ctx) {
      const {page, capture} = ctx;
      await ticketEditor(ctx);
      const form = page.locator('.ticket-create-container');
      const purpose = form.locator('.ticket-purpose-radio-group');
      const editor = form.locator('.sql-editor-content .view-lines');
      const file = form.locator('.import-panel input[type=file]');
      const submit = button(form.locator('.create-ticket-form-btn'), '校验并提交');
      const title = form.getByRole('textbox', {name: /标题$/});
      const titlePosition = await title.boundingBox();
      async function checkActions() {
        await submit.waitFor();
        await purpose.evaluate(group => Promise.all(group.getAnimations({subtree: true}).map(animation => animation.finished)));
        assert.deepEqual(await title.boundingBox(), titlePosition, '切换工单用途时标题输入框不应移动');
        for (const name of ['在线编辑', '文件上传', '重新上传']) {
          assert.equal(await button(form, name).count(), 0);
        }
      }
      const draft = editor.filter({hasText: 'codex_inline_check'});
      const instance = form.locator('.ticket-ds-select__instance');
      const sqlBox = form.locator('.sql-editor-content');
      const format = form.locator('.ticket-export-format');
      async function checkWidths(label, controls) {
        const desktop = page.viewportSize();
        try {
          for (const [width, height] of [[1024, 768], [390, 844]]) {
            await page.setViewportSize({width, height});
            for (const control of controls) {
              const box = await control.boundingBox();
              assert(box && box.width > 0 && box.height > 0 && box.x >= 0 && box.x + box.width <= width + 1);
            }
            if (label !== 'target') {
              await draft.waitFor();
              const box = await sqlBox.boundingBox();
              assert(box.height >= 200, 'SQL 编辑器应保留可用高度');
            }
            await capture(label + '-' + width);
          }
        } finally {
          await page.setViewportSize(desktop);
        }
      }
      await editor.click();
      await page.keyboard.insertText('SELECT 1 AS codex_inline_check;');
      await draft.waitFor();
      await checkActions();
      assert.equal(await file.count(), 0);
      await capture('inline');
      await purpose.getByText('数据导出', {exact: true}).click();
      await format.waitFor();
      await draft.waitFor();
      await checkActions();
      assert.equal(await file.count(), 0);
      await capture('export');
      await checkWidths('export', [instance, format, sqlBox]);
      await purpose.getByText('数据导入', {exact: true}).click();
      await form.getByText('目标', {exact:true}).waitFor();
      await editor.waitFor({state: 'hidden'});
      await checkActions();
      assert(await submit.isDisabled());
      assert.equal(await form.locator('.ticket-ds-select__field').count(), 1);
      await form.getByText('数据文件', {exact:true}).waitFor();
      const drop = form.locator('.import-panel .import-file__drop');
      assert.match(await drop.innerText(), /拖放文件/);
      assert.equal(await format.count(), 0);
      await capture('import');
      await checkWidths('target', [instance, drop]);
      const panel = form.locator('.import-panel');
      const preview = panel.locator('.read-only-editor');
      const uploadSql = content => file.setInputFiles({
        name: 'preview.sql', mimeType: 'application/sql', buffer: Buffer.from(content)
      });
      await uploadSql('SELECT 1;');
      await preview.locator('.view-lines').filter({hasText: 'SELECT'}).waitFor();
      const height = (await preview.boundingBox()).height;
      await uploadSql(Array.from({length: 210}, (_, i) => 'SELECT ' + (i + 1) + ' AS preview_row;').join('\n'));
      await preview.locator('.view-lines').filter({hasText: 'preview_row'}).waitFor();
      assert.equal((await preview.boundingBox()).height, height);
      assert.equal(await button(panel, '加载更多').count(), 0);
      assert.equal(await panel.evaluate(el => el.scrollHeight - el.clientHeight), 0, 'SQL 预览不应产生外层滚动条');
      await successfulAction(page, 'resource/sqlfile/preview', () => scrollToSqlEnd(page, preview));
      await scrollToSqlEnd(page, preview);
      await preview.locator('.view-line').filter({hasText: '210'}).waitFor();
      assert.equal((await preview.boundingBox()).height, height);
      await capture('sql-scroll');
      await purpose.getByText('执行变更', {exact: true}).click();
      await draft.waitFor();
      assert.equal(await file.count(), 0);
      await capture('restored');
      await checkWidths('editor', [instance, sqlBox]);
    }
  },
  'ticket-detail': {
    mysql: true,
    routes: ['/ticket/:id'],
    async run(ctx) {
      const detail = await openFixtureTicket(ctx);
      const steps = detail.locator('.ticket-progress-step');
      await steps.first().waitFor();
      assert((await steps.count()) >= 2, '工单缺少可切换的进度节点');
      for (const step of await steps.all()) {
        const title = await step.locator('strong').innerText();
        await step.click();
        assert.equal(await step.getAttribute('aria-pressed'), 'true');
        assert.equal(await detail.locator('.ticket-step-name').innerText(), title);
        await ctx.capture('step-' + title);
      }
      await successfulAction(ctx.page, 'approval/queryApprovalBaseInfo', () => button(detail, '刷新').click());
      await detail.locator('.ticket-info-section__title').filter({hasText: 'codex_ticket_' + ctx.runId}).waitFor();
      await ctx.capture('refreshed');
      await verifyAiPagination(ctx, detail);
      await verifyExecutionStages(ctx, detail);
      await verifyExecutionCard(ctx, detail);
      await checkApprovalFrames(ctx, detail);
    }
  },
  'ticket-similar': {
    mysql: true,
    routes: ['/ticket/:id', '/ticket_create'],
    async run(ctx) {
      const detail = await openFixtureTicket(ctx);
      const title = await detail.locator('.ticket-info-section__title').innerText();
      const create = button(detail, '创建相似工单');
      await ctx.requireState(create, '需要可复制的在线 SQL 工单和提交权限');
      const source = new URL(ctx.page.url()).hash.split('/').pop();
      await create.click();
      await ctx.page.waitForURL('**/#/ticket_create?sourceTicketId=' + source);
      await ctx.page.locator('.create-content-container:not([inert]) .view-lines').filter({hasText: /SELECT\s+1;/i}).waitFor();
      assert.equal(await ctx.page.getByRole('textbox', {name: /标题$/}).inputValue(), title);
      await ctx.capture('prefill');
    }
  },
  'rollback-backups': {
    routes: ['/data-access/backups'],
    async run(ctx) {
      const {page, open, requireState, capture, runId, rollbackPlugin, mysqlExec, record} = ctx;
      let listRequests = 0;
      page.on('request', request => {
        if (new URL(request.url()).pathname === '/api/entry/approval/rollback/list') listRequests++;
      });
      await open('/data-access/backups');
      const list = page.locator('.backup-management');
      const search = list.getByPlaceholder('工单号、标题或数据源');
      const missing = list.getByText('当前控制台未加载数据回滚插件', {exact:true});
      await missing.or(search).waitFor();
      if (await missing.isVisible()) {
        const menu = page.getByRole('navigation');
        const deployments = menu.getByRole('link', {name:'部署管理'});
        if (!await deployments.isVisible()) await button(menu, '数据访问').click();
        await deployments.waitFor();
        assert.equal(await menu.getByRole('link', {name:'备份管理'}).count(), 0);
        await capture('unavailable');
        assert.equal(listRequests, 0, '未加载回滚插件时不应请求备份列表');
        await requireState(false, '已确认无插件提示、菜单隐藏且未请求列表。备份预览需要数据回滚插件');
      }
      await requireState(search, '需要数据回滚插件和工单读取权限');
      await search.fill('codex_absent_' + runId);
      await successfulAction(page, 'approval/rollback/list', () => search.press('Enter'));
      await list.getByText('没有符合筛选条件的备份').waitFor();
      await capture('empty');
      if (!rollbackPlugin || !mysqlExec) {
        await search.fill('codex_ticket_');
        await successfulAction(page, 'approval/rollback/list', () => search.press('Enter'));
        const preview = button(list, '预览').first();
        await requireState(preview, '缺少 codex_ticket_ 开头、已提交且未过期的隔离备份');
        await successfulAction(page, 'approval/rollback/preview', () => preview.click());
        await page.locator('.preview-meta').filter({hasText: '备份编号'}).waitFor();
        await capture('preview');
        await button(page.getByRole('dialog'), '关闭').click();
        await page.locator('.preview-meta').waitFor({state: 'hidden'});
        return;
      }

      // 1. Enable data rollback in Preferences -> Approval and verify 3-state status + dependent inputs.
      await open('/settings/preferences?tab=approval');
      const rollbackSection = page.locator('.preference-section').filter({hasText: '数据回滚'});
      await rollbackSection.waitFor();
      const statusBanner = rollbackSection.locator('.preference-section-status');
      const maxPayloadInput = rollbackSection.locator('#dataRollbackMaxPayloadMb');
      const ttlInput = rollbackSection.locator('#dataRollbackTtlHours');
      if ((await statusBanner.innerText()).includes('未生效')) {
        assert(await maxPayloadInput.isDisabled(), '回滚未启用时大小上限应禁用');
        assert(await ttlInput.isDisabled(), '回滚未启用时保留时长应禁用');
        await rollbackSection.getByRole('switch').click();
        assert(await maxPayloadInput.isEnabled(), '启用回滚后大小上限应解锁');
        assert(await ttlInput.isEnabled(), '启用回滚后保留时长应解锁');
        await successfulAction(page, 'user/config/upsertUserConfigs', () => button(page.locator('.preference-page'), '保存').click());
      }
      await statusBanner.filter({hasText: '当前配置已生效。'}).waitFor();
      await capture('pref-enabled');

      // 2. Seed exact 3-row baseline in isolated codex_lab.demo_rollback_orders.
      const readOrders = () => mysqlExec(
        'SELECT id, amount, IFNULL(remark, "<NULL>") FROM demo_rollback_orders ORDER BY id;'
      );
      mysqlExec([
        'DROP TABLE IF EXISTS demo_rollback_orders;',
        'CREATE TABLE demo_rollback_orders (id BIGINT PRIMARY KEY, amount DECIMAL(10, 2) NOT NULL, remark VARCHAR(50)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;',
        "INSERT INTO demo_rollback_orders (id, amount, remark) VALUES (101, 100.00, NULL), (102, 200.00, '原始订单'), (103, 300.00, '对照订单');"
      ].join('\n'));
      const baseline = readOrders();
      assert.equal(baseline, '101\t100.00\t<NULL>\n102\t200.00\t原始订单\n103\t300.00\t对照订单');

      async function createDmlTicket(title, sql) {
        await open('/ticket');
        const submit = button(page.locator('.ticket-container .option'), '提交工单');
        await submit.click();
        const dialog = page.getByRole('dialog').filter({hasText: '选择工单类型'});
        await dialog.locator('.ticket-type-card.is-disabled').filter({hasText: '权限工单'}).waitFor();
        const sqlCard = dialog.locator('.ticket-type-card').filter({hasText: 'SQL 工单'});
        await sqlCard.click();
        assert.match(await sqlCard.getAttribute('class'), /\bis-selected\b/);
        await button(dialog, '提交工单').click();
        await page.waitForURL('**/#/ticket_create');
        await page.locator('.ticket-create-container .sql-editor-content .monaco-editor').waitFor();
        await page.getByRole('textbox', {name: /标题$/}).fill(title);
        await page.getByRole('textbox', {name: /需求描述$/}).fill('CloudDM rollback e2e ' + runId);
        const target = page.locator('.ticket-ds-select');
        await target.getByPlaceholder('请选择数据源实例').click();
        await page.locator('.ticket-ds-select__option').filter({hasText: 'codex_mysql'}).click();
        const db = target.locator('.ivu-select-selection').nth(1);
        await db.waitFor();
        await db.click();
        await page.getByText('codex_lab', {exact: true}).filter({visible: true}).click();
        await page.locator('.sql-editor-content .view-lines').click();
        await page.keyboard.insertText(sql);
        const [res] = await Promise.all([
          page.waitForResponse('**/api/entry/approval/create'),
          button(page.locator('.create-ticket-form-btn'), '校验并提交').click()
        ]);
        const result = await res.json();
        assert(result.success && result.data?.ticketId && !result.data.failure && !result.data.confirm,
          '创建回滚测试工单失败：' + JSON.stringify(result));
        await page.waitForURL('**/#/ticket/' + result.data.ticketId);
        return result.data.ticketId;
      }

      async function approveAndExecute(ticketId, {enableRollback}) {
        await open('/ticket/' + ticketId);
        const detail = page.locator('.ticket-detail-page');
        const bizIdEl = detail.locator('.ticket-meta-item__ticket-id strong').filter({hasText: /^ticket\w+$/});
        await bizIdEl.waitFor({timeout: 15000});
        const bizId = (await bizIdEl.innerText()).trim();
        const approveStep = detail.locator('.ticket-progress-step').filter({hasText: '审批'});
        const approveBtn = detail.locator('.ticket-approval-action').first();
        // Wait for analysis to finish and approval button to appear.
        const deadline = Date.now() + 90000;
        while (Date.now() < deadline) {
          if (await approveBtn.isVisible()) break;
          if (await approveStep.isVisible()) await approveStep.click().catch(() => {});
          await page.waitForTimeout(1000);
          await button(detail, '刷新').click().catch(() => {});
        }
        await approveBtn.waitFor({timeout: 5000});
        await approveBtn.click();
        const approvalDialog = page.getByRole('dialog').filter({hasText: '审批'});
        await successfulAction(page, 'approval/approval', () => button(approvalDialog, '提交').click());

        // Wait for confirm step to activate, select it (in case manual approval pinned the previous step), and confirm execution.
        const confirmStep = detail.locator('.ticket-progress-step').filter({hasText: '确认'});
        const execForm = detail.locator('.ticket-execute-form');
        const confirmDeadline = Date.now() + 30000;
        while (Date.now() < confirmDeadline) {
          if (await execForm.isVisible()) break;
          if (await confirmStep.isVisible()) await confirmStep.click().catch(() => {});
          if (await execForm.isVisible()) break;
          await page.waitForTimeout(1000);
          await button(detail, '刷新').click().catch(() => {});
        }
        await execForm.waitFor({timeout: 5000});
        await execForm.locator('.ivu-radio-wrapper').filter({hasText: '立即执行'}).click();
        if (enableRollback) {
          const rbItem = execForm.locator('.ivu-form-item').filter({hasText: '数据回滚备份'});
          await rbItem.waitFor();
          await rbItem.locator('.ivu-radio-wrapper').filter({hasText: '开启'}).click();
          assert.equal(await execForm.getByText('Online DDL', {exact: true}).isVisible(), false, '开启回滚备份后不能选择 Online DDL');
          const txItem = execForm.locator('.ivu-form-item').filter({hasText: '事务'});
          assert.equal(await txItem.locator('input[type=radio]').first().isDisabled(), true, '开启数据回滚备份后事务单选应禁用');
        } else {
          const txItem = execForm.locator('.ivu-form-item').filter({hasText: '事务'});
          if (await txItem.isVisible() && await txItem.locator('input[type=radio]').first().isEnabled()) {
            await txItem.locator('.ivu-radio-wrapper').filter({hasText: '开启'}).click();
          }
        }
        await successfulAction(page, 'approval/confirm', () => button(detail.locator('.ticket-execute-config__actions'), '确认').click());

        // Poll until execution step reaches finished state.
        const finishDeadline = Date.now() + 90000;
        while (Date.now() < finishDeadline) {
          const execStep = detail.locator('.ticket-progress-step--finished').filter({hasText: '执行'});
          if (await execStep.isVisible()) break;
          await page.waitForTimeout(1500);
          await button(detail, '刷新').click().catch(() => {});
        }
        await detail.locator('.ticket-progress-step--finished').filter({hasText: '执行'}).waitFor({timeout: 5000});
        assert.equal(await detail.locator('.ticket-sql-section .ivu-alert').count(), 0, '原工单 SQL 区不应再显示回滚警告横幅');
        return bizId;
      }

      // 3. Normal 3-statement DML ticket -> linked backup header -> preview with source SQL -> rollback execution -> exact restoration.
      const dmlSql = [
        "UPDATE demo_rollback_orders SET amount = amount + 10.00, remark = '已加运费' WHERE id IN (101, 102);",
        'DELETE FROM demo_rollback_orders WHERE id = 102;',
        "INSERT INTO demo_rollback_orders (id, amount, remark) VALUES (104, 88.00, '新增订单');"
      ].join('\n');
      const sourceTicketId = await createDmlTicket('codex_ticket_' + runId, dmlSql);
      const sourceBizId = await approveAndExecute(sourceTicketId, {enableRollback: true});
      const detail = page.locator('.ticket-detail-page');
      const backupLink = detail.locator('.ticket-meta-item--backup .ticket-meta-item__link');
      const linkDeadline = Date.now() + 30000;
      while (Date.now() < linkDeadline && !await backupLink.isVisible()) {
        await page.waitForTimeout(1000);
        await button(detail, '刷新').click().catch(() => {});
      }
      await backupLink.waitFor({timeout: 5000});
      assert.match((await backupLink.innerText()).trim(), /^备份 #\d+$/);
      await capture('ticket-backup-link');

      await backupLink.click();
      await page.waitForURL('**/#/data-access/backups?keyword=' + sourceBizId);
      assert.equal(await search.inputValue(), sourceBizId);
      const row = list.locator('tbody tr').filter({hasText: sourceBizId}).first();
      await row.locator('.ant-tag-success').filter({hasText: '已提交'}).waitFor({timeout: 30000});
      await row.getByText('4', {exact: true}).waitFor();
      await capture('committed');

      await successfulAction(page, 'approval/rollback/preview', () => button(row, '预览').click());
      const previewDialog = page.getByRole('dialog').filter({hasText: '自动生成的回滚 SQL'});
      await previewDialog.locator('.preview-meta').filter({hasText: '备份编号'}).waitFor();
      const previewLines = previewDialog.locator('.monaco-editor .view-lines');
      await previewLines.filter({hasText: /Rollback\s+for\s+statement\s+#3/}).waitFor();
      const previewText = (await previewLines.innerText()).replace(/\u00a0/g, ' ');
      assert(previewText.includes('-- Rollback for statement #3 (INSERT): INSERT INTO demo_rollback_orders'), '预览缺少 #3 原 SQL 注释头：' + previewText.slice(0, 200));
      assert(previewText.includes('-- Rollback for statement #2 (DELETE): DELETE FROM demo_rollback_orders'), '预览缺少 #2 原 SQL 注释头');
      assert(previewText.includes('-- Rollback for statement #1 (UPDATE): UPDATE demo_rollback_orders'), '预览缺少 #1 原 SQL 注释头');
      await capture('preview');

      const [createRbRes] = await Promise.all([
        page.waitForResponse('**/api/entry/approval/rollback/createTicket'),
        button(previewDialog, '创建回滚工单').click()
      ]);
      const createRbBody = await createRbRes.json();
      assert(createRbBody.success && createRbBody.data?.ticketId, '创建回滚工单失败');
      const rollbackTicketId = createRbBody.data.ticketId;
      record('rollback-ticket-created', {sourceTicketId, rollbackTicketId});

      // Verify delete is disabled while rollback ticket is still active.
      await open('/data-access/backups?keyword=' + sourceBizId);
      const activeRow = list.locator('tbody tr').filter({hasText: sourceBizId}).first();
      await activeRow.locator('a[href*="#/ticket/' + rollbackTicketId + '"]').waitFor();
      assert.equal(await button(activeRow, '删除').isDisabled(), true, '关联回滚工单未结束时删除按钮应禁用');

      // Approve and execute rollback ticket, then verify exact 3-row restoration including NULL.
      await approveAndExecute(rollbackTicketId, {enableRollback: false});
      assert.equal(readOrders(), baseline, '回滚后 demo_rollback_orders 未精确恢复三行基线');
      record('rollback-restored', {rows: 3});

      // Return to backup list: re-preview hides create button; delete cancel keeps row; delete confirm marks DELETED.
      await open('/data-access/backups?keyword=' + sourceBizId);
      const finishedRow = list.locator('tbody tr').filter({hasText: sourceBizId}).first();
      await finishedRow.locator('.ant-tag-success').filter({hasText: '已提交'}).waitFor();
      assert.equal(await button(finishedRow, '删除').isEnabled(), true, '回滚工单结束后应恢复可删除');
      await successfulAction(page, 'approval/rollback/preview', () => button(finishedRow, '预览').click());
      const secondPreview = page.getByRole('dialog').filter({hasText: '自动生成的回滚 SQL'});
      await secondPreview.locator('.preview-meta').waitFor();
      assert.equal(await button(secondPreview, '创建回滚工单').count(), 0, '已有回滚工单后预览不应再显示创建按钮');
      await button(secondPreview, '关闭').click();
      await secondPreview.waitFor({state: 'hidden'});

      await button(finishedRow, '删除').click();
      const deleteDialog = page.getByRole('dialog').filter({hasText: '删除备份'});
      await deleteDialog.waitFor();
      await button(deleteDialog, '取消').click();
      await deleteDialog.waitFor({state: 'hidden'});
      await finishedRow.locator('.ant-tag-success').filter({hasText: '已提交'}).waitFor();

      await button(finishedRow, '删除').click();
      await deleteDialog.waitFor();
      await successfulAction(page, 'approval/rollback/delete', () => button(deleteDialog, '删除备份').click());
      await finishedRow.locator('.ant-tag-default').filter({hasText: '已删除'}).waitFor({timeout: 15000});
      assert.equal(await button(finishedRow, '预览').count(), 0);
      await capture('deleted');

      // 4. Controlled CAPTURE_FAILED -> View Error modal -> Manual Retry -> auto-poll recovery to COMMITTED.
      mysqlExec("REVOKE REPLICATION SLAVE ON *.* FROM 'lab'@'%'; FLUSH PRIVILEGES;");
      try {
        const failTicketId = await createDmlTicket('codex_ticket_retry_' + runId, "UPDATE demo_rollback_orders SET remark = 'retry-check' WHERE id = 103;");
        const failBizId = await approveAndExecute(failTicketId, {enableRollback: true});
        await open('/data-access/backups?keyword=' + failBizId);
        const failRow = list.locator('tbody tr').filter({hasText: failBizId}).first();
        await failRow.locator('.ant-tag-error').filter({hasText: '采集失败'}).waitFor({timeout: 30000});
        await capture('capture-failed');

        await button(failRow, '查看报错').click();
        const errDialog = page.getByRole('dialog').filter({hasText: '采集失败原因'});
        await errDialog.locator('.backup-error-detail').waitFor();
        assert((await errDialog.locator('.backup-error-detail').innerText()).trim().length > 0, '报错弹窗内容不应为空');
        await capture('capture-error-modal');
        await button(errDialog, '关闭').click();
        await errDialog.waitFor({state: 'hidden'});

        mysqlExec("GRANT REPLICATION SLAVE ON *.* TO 'lab'@'%'; FLUSH PRIVILEGES;");
        await successfulAction(page, 'approval/rollback/retryCapture', () => button(failRow, '重试').click());
        await failRow.locator('.ant-tag-success').filter({hasText: '已提交'}).waitFor({timeout: 35000});
        await capture('retry-recovered');
      } finally {
        mysqlExec("GRANT REPLICATION SLAVE ON *.* TO 'lab'@'%'; FLUSH PRIVILEGES;");
      }
    }
  },
  'cicd-list': {
    routes: ['/cicd'],
    async run(ctx) {
      const list = await flowList(ctx);
      const input = list.getByPlaceholder('请输入发布流名称查询');
      await input.fill('codex_missing_' + ctx.runId);
      await successfulAction(ctx.page, 'cicd/flow/list', () => input.press('Enter'));
      assert.equal(await list.locator('.flow-desktop-table .flow-name-text').count(), 0);
      await ctx.capture('empty');
      await input.clear();
      await successfulAction(ctx.page, 'cicd/flow/list', () => button(list.locator('.option'), '查询').click());
      assert.equal(await input.inputValue(), '');
      await ctx.capture('reset');
    }
  },
  'cicd-create': {
    routes: ['/cicd/create'],
    async run(ctx) {
      await createFlow(ctx, 'single', '单一发布流');
      const {page, capture} = ctx;
      const input = page.getByPlaceholder('请输入发布流名称', {exact: true});
      const value = 'codex_flow_' + ctx.runId;
      await input.fill(value);
      const builtIn = page.locator('.source-type-card:has(img[alt=CloudDM])');
      await builtIn.click();
      assert.equal(await builtIn.getAttribute('aria-pressed'), 'true');
      assert.equal(await input.inputValue(), value);
      await capture('draft');
      await input.clear();
      await page.locator('.release-flow-page .primary-action').click();
      await page.locator('.basic-form .ivu-form-item-error-tip').first().waitFor();
      await capture('required');
    }
  },
  'cicd-batch': {
    routes: ['/cicd/create'],
    async run(ctx) {
      await createFlow(ctx, 'batch', '发布流编排');
      const {page, capture} = ctx;
      const nodes = page.locator('.batch-node');
      await nodes.first().waitFor();
      const count = await nodes.count();
      const edges = page.locator('.batch-edges path');
      assert.equal(await edges.count(), count - 1);
      await capture('before');
      await page.locator('.batch-toolbar__button--add').click();
      assert.equal(await nodes.count(), count + 1);
      assert.equal(await edges.count(), count);
      await capture('added');
      await page.locator('.batch-toolbar__button--delete').click();
      assert.equal(await nodes.count(), count);
      assert.equal(await edges.count(), count - 1);
      await capture('removed');
    }
  },
  'cicd-detail': {
    mysql: true,
    routes: ['/cicd/:id', '/cicd/:id/config', '/cicd/:id/release-flow/add', '/cicd/:id/change-records', '/cicd/change/:id'],
    async run(ctx) {
      const {page, capture, open} = ctx;
      const name = 'codex_cascade_' + ctx.runId;
      await createFixtureFlow(ctx, name);
      const list = await flowList(ctx);
      const input = list.getByPlaceholder('请输入发布流名称查询');
      await input.fill(name);
      await successfulAction(page, 'cicd/flow/list', () => input.press('Enter'));
      const row = list.locator('.flow-desktop-table tr').filter({hasText: name});
      assert.equal((await row.locator('.flow-name-text').innerText()).trim(), name);
      await button(row, '详情').click();
      const heading = page.locator('.overview-flow-name').filter({hasText: name});
      await heading.waitFor();
      const route = new URL(page.url()).hash.slice(1);
      assert.match(route, /^\/cicd\/\d+$/);
      await capture('detail');
      await button(page.locator('.detail-toolbar'), '配置项').click();
      const config = page.locator('.flow-config-section');
      await config.waitFor();
      for (const [title, status] of [['回调配置', '未配置'], ['IM消息', '未开启']]) {
        const item = config.locator('.config-row').filter({has: page.getByText(title, {exact:true})});
        assert.equal(await item.locator('.config-status').innerText(), status);
      }
      assert.equal(new URL(page.url()).hash, '#' + route + '/config');
      await capture('config');
      await open(route + '/change-records');
      await heading.waitFor();
      assert.equal(new URL(page.url()).hash, '#' + route);
      const records = page.locator('.change-record-page');
      const ticket = button(records, '工单').first();
      await triggerFixtureChange(ctx);
      await ticket.waitFor({timeout: 18000});
      const refresh = await page.waitForResponse('**/api/entry/cicd/change/changeList', {timeout: 10000});
      const result = await refresh.json();
      assert(result.success && result.data.records.length === 1, '一次变更应只产生一条记录');
      const {ticketId} = result.data.records[0];
      assert(ticketId, '自动刷新后应保留变更关联的工单号');
      await capture('changes');
      await ticket.click();
      await page.locator('.ticket-detail-page .ticket-progress-step').first().waitFor();
      assert.match(new URL(page.url()).hash, /^#\/ticket\/\d+/);
      assert.equal(new URL(page.url()).hash, '#/ticket/' + ticketId);
      await page.locator('.ticket-meta-item__ticket-id strong').filter({hasText: /^ticket\w+$/}).waitFor();
      await capture('linked-ticket');
    }
  },
  'integration-git': {
    routes: ['/system/devops', '/integrations/git', '/integrations/git/create', '/integrations/git/:scmId/edit'],
    run: ctx => providerDraft(ctx, 'git', 'devops', '.scm-type-card')
  },
  'integration-im': {
    routes: ['/system/im', '/integrations/im', '/integrations/im/create', '/integrations/im/:imId/edit'],
    run: ctx => providerDraft(ctx, 'im', 'im', '.im-type-card')
  },
  'integration-sso': {
    routes: ['/system/sso', '/integrations/sso', '/integrations/sso/create', '/integrations/sso/:type/edit'],
    async run(ctx) {
      const list = await integration(ctx, 'sso', 'sso', 'sso');
      await switchProviders(ctx, 'sso', [
        ['LDAP', 'LDAP 主机'], ['AD', 'LDAP 主机'], ['OIDC', 'Client ID'],
        ['钉钉', 'AppKey'], ['飞书', 'App ID'], ['企业微信', '企业 ID']
      ]);
      await cancelIntegration(ctx, list, ctx.page.locator('.sso-form-footer'));
    }
  },
  'approval-teams': {
    routes: ['/integrations/approval'],
    async run({open, page, capture, requireState, runId}) {
      await open('/integrations/approval');
      const tab = page.getByRole('tab', {name: '团队', exact: true});
      await requireState(tab, '需要主账号审批配置权限');
      await tab.click();
      await page.waitForURL('**/#/integrations/approval?tab=teams');
      await page.reload();
      await page.locator('.approval-teams').waitFor();
      assert.equal(await tab.getAttribute('aria-selected'), 'true');
      const add = button(page.locator('.approval-teams'), '新增');
      await requireState(add, '需要审批团队写权限');
      await add.click();
      const draft = 'codex_approval_' + runId;
      const form = page.locator('.approval-team-form');
      const name = form.locator('.ivu-form-item').filter({hasText: '团队名称'}).locator('input');
      await name.fill(draft);
      const actions = page.locator('.approval-team-modal-actions');
      await capture('draft');
      await button(actions, '保存').click();
      await page.getByText('请填写团队名称并选择成员', {exact: true}).first().waitFor();
      assert.equal(await name.inputValue(), draft);
      await capture('members-required');
      await button(actions, '取消').click();
      await form.waitFor({state: 'hidden'});
      await add.click();
      assert.equal(await name.inputValue(), '');
      await button(actions, '取消').click();
      await form.waitFor({state: 'hidden'});
      await capture('cancelled');
    }
  },
  'approval-engine': {
    routes: ['/integrations/approval', '/integrations/approval/create', '/integrations/approval/internal/:engineId/edit'],
    async run(ctx) {
      const list = await integration(ctx, 'approval', 'approval');
      const {page, capture} = ctx;
      await page.locator('.approval-type-card').filter({hasText: '内置审批'}).click();
      const form = page.locator('.approval-form-page');
      await form.locator('.approval-form-grid input').fill('codex_approval_' + ctx.runId);
      const nodes = form.locator('.approval-node');
      await nodes.first().waitFor();
      assert.equal(await nodes.count(), 1);
      const remove = form.locator('.approval-toolbar__button--delete');
      assert(await remove.isDisabled());
      await capture('initial');
      await button(form.locator('.approval-toolbar'), '添加').click();
      assert.equal(await nodes.count(), 2);
      await capture('added');
      await remove.click();
      assert.equal(await nodes.count(), 1);
      assert(await remove.isDisabled());
      await capture('removed');
      await cancelIntegration(ctx, list, form.locator('.approval-form-footer'));
    }
  },
  'approval-provider': {
    routes: ['/integrations/approval', '/integrations/approval/create', '/integrations/approval/:type/edit'],
    async run(ctx) {
      const list = await integration(ctx, 'approval', 'approval');
      await switchProviders(ctx, 'approval', [['钉钉审批', 'App Key'], ['飞书审批', 'App ID'], ['微信审批', '企业 ID']]);
      await cancelIntegration(ctx, list, ctx.page.locator('.approval-form-footer'));
    }
  }
};
