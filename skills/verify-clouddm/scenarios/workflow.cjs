'use strict';

const assert = require('node:assert/strict');

function button(scope, name) {
  return scope.getByRole('button', {name: new RegExp('^' + name.split('').join('\\s*') + '$')});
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
  await capture('fixture');
  const [res] = await Promise.all([
    page.waitForResponse('**/api/entry/approval/create'),
    button(page.locator('.create-ticket-form-btn'), '校验并提交').click()
  ]);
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
  'ticket-create': {
    routes: ['/ticket_create'],
    async run(ctx) {
      const {page, capture} = ctx;
      await ticketEditor(ctx);
      const purpose = page.locator('.ticket-purpose-radio-group');
      const format = page.locator('.ticket-export-format-label');
      assert.equal(await format.count(), 0);
      await purpose.getByText('数据导出', {exact: true}).click();
      await format.waitFor();
      const selection = page.locator('.ant-form-item').filter({has: format}).locator('.ant-select-selection-item');
      assert.equal((await selection.innerText()).trim(), 'CSV');
      await capture('export-format');
      await purpose.getByText('执行变更', {exact: true}).click();
      await format.waitFor({state: 'hidden'});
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
      await button(page.locator('.sql-mode-actions'), '文件上传').click();
      const name = 'codex_' + ctx.runId + '.sql';
      await page.locator('.sql-upload-dialog input[type=file]').setInputFiles({
        name, mimeType: 'text/plain', buffer: Buffer.from('SELECT 1 AS codex_upload_check;\n')
      });
      await page.locator('.sql-upload-file-name').filter({hasText: name}).waitFor();
      await capture('file');
      await successfulAction(page, 'resource/sqlfile/upload', () => button(page, '确认上传').click());
      await page.locator('.sql-file-name').filter({hasText: name}).waitFor();
      const sql = page.locator('.sql-editor-content .view-lines').filter({hasText: 'codex_upload_check'});
      await sql.waitFor();
      await capture('preview');
      await successfulAction(page, 'resource/sqlfile/preview', () => button(page.locator('.sql-mode-actions'), '在线编辑').click());
      await page.locator('.sql-file-meta').waitFor({state: 'hidden'});
      await sql.waitFor();
      await capture('inline');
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
