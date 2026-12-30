'use strict';

const assert = require('node:assert/strict');
const { randomBytes } = require('node:crypto');
const createSubaccount = require('./subaccount.cjs');

function button(root, label) {
  const name = label.length === 2 ? new RegExp('^' + label[0] + '\\s*' + label[1] + '$') : label;
  return root.getByRole('button', { name, exact: true });
}
const tab = (page, name) => page.getByRole('tab', { name, exact: true });
const text = (root, value) => root.getByText(value, { exact: true });

async function selectTab(page, name) {
  const target = tab(page, name);
  await target.click();
  await page.getByRole('tab', {name, selected: true, exact: true}).waitFor();
}

async function accountRow(ctx) {
  const { page, capture } = ctx;
  const { account } = await createSubaccount(ctx);
  const list = page.locator('.sub-account');
  await list.getByPlaceholder('请输入用户名/账号/uid查询').fill(account);
  const [response] = await Promise.all([
    page.waitForResponse(r => new URL(r.url()).pathname === '/api/entry/user/manager/listSubAccounts'),
    button(list, '查询').click()
  ]);
  assert(response.ok() && (await response.json()).success, '账户查询失败');
  await list.locator('.account-display-text').filter({hasText: account}).first().waitFor();
  await capture('filtered');
  return { list, account };
}

async function verifyPermissions(ctx) {
  const { page, capture, requireState } = ctx;
  const { account, password } = await createSubaccount(ctx);
  await createSubaccount.signedIn(page, { account, password }, async (sub, origin) => {
    await sub.goto(origin + '/#/settings/profile');
    const nav = sub.locator('.app-sidebar-nav');
    await nav.waitFor();
    const mine = nav.getByRole('link', {name: '我的权限'});
    if (!await mine.isVisible()) await button(nav, '设置').click();
    await requireState(mine, '需要已完成首次改密并有“我的权限”入口的子账号');
    await mine.click();
    await sub.getByPlaceholder('过滤对象').waitFor();
    const apply = button(sub, '提交申请');
    assert(!await apply.isVisible());
    await capture('mine', sub);
    await nav.getByRole('link', {name: '权限申请'}).click();
    await apply.waitFor();
    assert(!await apply.isDisabled());
    assert.match(sub.url(), /\/system\/permission\?type=apply/);
    await capture('apply', sub);
  });
}

async function openNewSpec({ page, capture, requireState }) {
  const list = page.locator('.spec-list-container');
  const add = button(list, '新建安全规则');
  await requireState(add, '需要安全规则管理权限以新建隔离规则');
  const name = 'codex_spec_' + randomBytes(4).toString('hex');
  await add.click();
  const dialog = page.getByRole('dialog');
  const fields = dialog.getByRole('textbox');
  await fields.first().fill(name);
  await fields.last().fill('隔离验证');
  await button(dialog, '确认').click();
  await dialog.waitFor({ state: 'hidden' });
  const row = list.getByRole('row').filter({ hasText: name });
  await row.waitFor();
  await list.getByPlaceholder('请输入安全规则名称/描述查询').fill(name);
  const [response] = await Promise.all([
    page.waitForResponse(r => new URL(r.url()).pathname === '/api/entry/security/rules/specList'),
    button(list, '查询').click()
  ]);
  assert(response.ok() && (await response.json()).success, '安全规则检索失败');
  await list.getByText(/共\s*1\s*条/).first().waitFor();
  await capture('specs');
  await row.getByRole('link', { name: '详情' }).click();
  await text(page.locator('.spec-detail thead'), '违规提示').first().waitFor();
}

function preference(key, name, sections, field) {
  return {
    routes: ['/settings/preferences', '/system/preference'],
    async run({ page, open, capture, requireState }) {
      await open('/settings/preferences');
      await requireState(tab(page, name), '需要偏好设置读取权限及“' + name + '”页签');
      await selectTab(page, name);
      const form = page.locator('.preference-form');
      for (const section of sections) {
        await form.locator('.page-section__title').filter({ hasText: new RegExp('^' + section + '$') }).waitFor();
      }
      assert.equal(new URLSearchParams(new URL(page.url()).hash.split('?')[1]).get('tab'), key);
      if (field) {
        const value = form.locator('#' + field);
        await value.waitFor();
        const original = await value.inputValue();
        assert.match(original, /^\d+$/);
        await capture('original');
        if (key === 'data-export') {
          assert.equal(original, '7');
          assert.equal(await form.locator('#exportConcurrency').inputValue(), '2');
          assert.equal(await form.locator('#exportDownloadConcurrency').inputValue(), '4');
          assert.equal(await form.locator('#exportStorageCapacityMegaByte').inputValue(), '10240');
        }
        if (key === 'query') {
          assert.equal(original, '1024');
          await text(form.locator('.preference-setting-field__number').filter({has: page.locator('#' + field)}), 'MB').waitFor();
        }
        await requireState(await value.isEnabled(), '此项为只读，无法检查草稿取消');
        if (key === 'approval') assert.equal(original, '64');
        await value.fill(original === '10' ? '11' : '10');
        await value.blur();
        const footer = page.locator('.preference-footer');
        await button(footer, '取消').click();
        await form.locator('#' + field).waitFor();
        assert.equal(await value.inputValue(), original);
        assert(await button(footer, '保存').isDisabled());
        await capture('cancelled');
      } else {
        await form.locator('.preference-section-status').waitFor();
        await capture('plugin-status');
      }
      await page.reload();
      await page.getByRole('tab', { name, selected: true, exact: true }).waitFor();
      await form.locator('.page-section__title').filter({ hasText: sections[0] }).first().waitFor();
      await capture('restored');
    }
  };
}

module.exports = {
  'accounts': {
    routes: ['/manager/account', '/system/account', '/system/management/accounts', '/system/management/accounts/account'],
    async run(ctx) {
      const { page, capture } = ctx;
      const { list, account } = await accountRow(ctx);
      await button(list, '修改').first().click();
      const input = page.locator('.credential-account-field input');
      assert.equal(await input.inputValue(), account);
      await button(page.getByRole('dialog'), '取消').click();
      await page.reload();
      await list.locator('.account-display-text').filter({hasText: account}).first().waitFor();
      await capture('reloaded');
    }
  },
  'resource-transfer': {
    routes: ['/manager/account'],
    async run(ctx) {
      const { page, capture } = ctx;
      const { list, account } = await accountRow(ctx);
      await button(list, '移交资源').first().click();
      const dialog = page.getByRole('dialog');
      await dialog.locator('.transfer-source').filter({hasText: account}).waitFor();
      await text(dialog, '该账号没有待移交的资源。').waitFor();
      assert(await button(dialog, '移交预览').isDisabled());
      await capture('empty');
      await button(dialog, '关闭').click();
      await dialog.waitFor({state: 'hidden'});
    }
  },
  'account-grants': {
    mysql: true,
    routes: ['/system/account/authdm/:uid', '/system/authdm'],
    async run(ctx) {
      const { page, capture, requireState } = ctx;
      const { list } = await accountRow(ctx);
      const grant = button(list, '授权').first();
      await requireState(grant, '需要资源授权权限');
      await grant.click();
      const filter = page.getByPlaceholder('过滤对象');
      await filter.waitFor();
      assert.match(page.url(), /\/system\/account\/authdm\/[^?]+/);
      await requireState(button(page, '授权预览'), '授权页处于只读状态');
      const instance = page.locator('.auth-container .left .node-wrap').filter({ hasText: 'codex_mysql' }).first();
      await requireState(instance, '树内没有展开的 codex_mysql 实例');
      await filter.fill('codex_missing_instance');
      await filter.press('Enter');
      await instance.waitFor({ state: 'hidden' });
      await capture('no-match');
      await filter.fill('codex_mysql');
      await filter.press('Enter');
      await instance.waitFor();
      await capture('filter');
      await filter.fill('');
      await instance.click();
      await page.locator('.resource-summary__path').filter({hasText: 'codex_mysql'}).waitFor();
      await capture('cleared');
    }
  },
  'batch-grants': {
    routes: ['/manager/account/batch_authorization', '/manager/account/batch_authorization/permissions', '/system/account/authdm/batch'],
    async run(ctx) {
      const { page, capture, requireState } = ctx;
      const { list, account } = await accountRow(ctx);
      await requireState(button(list, '批量授权'), '缺少批量授权管理权限');
      await button(list, '批量授权').click();
      const batch = page.locator('.batch-authorization-page');
      await text(batch, '移除权限').click();
      await batch.locator('.user-selector .ivu-select-selection').click();
      await page.locator('.account-option:visible').filter({hasText: account}).click();
      await text(batch, '授权方式').click();
      await text(batch, '已选择 1 个账户').waitFor();
      await capture('selected');
      await button(batch, '下一步').click();
      await text(page.locator('.batch-auth-context'), '已选择 1 个账户').waitFor();
      await button(page, '移除预览').waitFor();
      await capture('permissions');
    }
  },
  'permissions': { routes: ['/system/permission'], run: verifyPermissions },
  'roles': {
    routes: ['/manager/role', '/manager/role/:roleId/view', '/system/role', '/system/management/accounts/role', '/manager/account/role'],
    async run({ page, open, capture, requireState }) {
      await open('/manager/role');
      const search = page.getByPlaceholder('请输入角色名称');
      await requireState(search, '没有角色列表读取权限');
      const roles = page.locator('.role-name-container');
      await requireState(roles.first(), '没有初始化角色');
      await capture('list');
      await search.fill('codex_missing_role');
      await button(page.locator('.role'), '查询').click();
      await roles.first().waitFor({state: 'hidden'});
      await capture('no-match');
      await search.fill('');
      await button(page.locator('.role'), '查询').click();
      const view = button(page.locator('.role'), '查看').first();
      await requireState(view, '需要显示“查看”的角色管理权限');
      await view.click();
      await page.locator('.role-editor-page .role-auth-toolbar').waitFor();
      assert(await page.locator('.role-basic-form input').isDisabled());
      await capture('view');
    }
  },
  'role-resources': {
    routes: ['/manager/role/create', '/manager/role/:roleId/edit'],
    async run({ page, open, capture, requireState }) {
      await open('/manager/role');
      const add = button(page, '创建角色');
      await requireState(add, '需要角色管理权限');
      await add.click();
      const editor = page.locator('.role-editor-page');
      await editor.locator('.role-basic-form input').fill('codex_role_draft');
      await capture('auth');
      await button(editor, '资源配置').click();
      const tree = page.getByRole('tree', {name: '资源配置'});
      await tree.waitFor();
      await editor.locator('.role-auth-switch .ivu-switch').click();
      await tree.locator('.role-resource-tree__empty').waitFor();
      await capture('selected-only');
      await button(editor, '权限配置').click();
      assert.equal(await editor.locator('.role-basic-form input').inputValue(), 'codex_role_draft');
      await button(editor, '取消').click();
      await page.locator('.role .table-container').waitFor();
    }
  },
  'audit-logs': {
    routes: ['/manager/logs', '/manager/logs/sql', '/manager/logs/report', '/system/management/logs', '/system/management/logs/operation',
      '/system/management/logs/sql', '/system/operation_log', '/system/sql_log'],
    async run({ page, open, capture, requireState }) {
      await open('/manager/logs');
      await requireState(tab(page, '操作审计'), '需要操作审计权限');
      await requireState(tab(page, 'SQL审计'), '需要 SQL 审计权限');
      for (const [name, scope, header, route] of [
        ['操作审计', '.operation-log', '资源类型', '/manager/logs'],
        ['SQL审计', '.sql-log', '环境', '/manager/logs/sql'],
        ['操作审计', '.operation-log', '操作动作', '/manager/logs']
      ]) {
        await selectTab(page, name);
        const pane = page.locator(scope);
        await button(pane, '查询').click();
        await text(pane.locator('thead'), header).first().waitFor();
        assert.equal(new URL(page.url()).hash.split('?')[0], '#' + route);
        await capture(header);
      }
      await requireState(tab(page, '审计报表'), '需要审计报表查看权限');
      await selectTab(page, '审计报表');
      const report = page.locator('.sql-audit-report');
      await report.locator('.report-body').waitFor();
      assert.equal(new URL(page.url()).hash.split('?')[0], '#/manager/logs/report');
      assert.equal(await report.locator('.report-metric').count(), 4);
      await text(report.locator('.report-quick-range'), '昨天').click();
      await text(report, '24 小时分布').waitFor();
      const metrics = report.locator('.report-switch');
      for (const name of ['使用人数', '变更语句数', '查询结果行数', '执行 SQL 数']) {
        await button(metrics, name).click();
        await metrics.getByRole('button', {name, exact: true, pressed: true}).waitFor();
      }
      await capture('report');
    }
  },
  'console-nodes': {
    routes: ['/data-access/deployment', '/data-access/deployment/control', '/dmmachine', '/system/dmmachine'],
    async run({page, open, capture, requireState}) {
      await open('/data-access/deployment');
      const input = page.getByPlaceholder('请输入实例 ID / 通信地址查询');
      await requireState(input, '需要部署管理读取权限和控制集群页');
      const node = page.locator('.deployment-content tbody').getByText(/^console-[a-f0-9]+$/).first();
      await node.waitFor();
      const name = (await node.innerText()).trim();
      await capture('console');
      await input.fill('codex_missing_node');
      await input.press('Enter');
      await node.waitFor({state: 'hidden'});
      await capture('no-match');
      await input.fill(name);
      await input.press('Enter');
      await node.waitFor();
      assert.equal((await node.innerText()).trim(), name);
      await capture('match');
    }
  },
  'worker-nodes': {
    routes: ['/data-access/deployment/worker', '/data-access/deployment/worker/:clusterId', '/data-access/cluster',
      '/data-access/cluster/list/:clusterId', '/dmmachine/list/:clusterId', '/system/dmmachine/list/:clusterId'],
    async run({page, open, capture, requireState}) {
      await open('/data-access/deployment');
      await requireState(tab(page, '工作集群'), '没有工作集群读取权限');
      await selectTab(page, '工作集群');
      const link = text(page.locator('.cluster-table-container'), '机器列表').first();
      await requireState(link, '当前部署没有可浏览的工作集群');
      await capture('clusters');
      await link.click();
      const list = page.locator('.machine-list');
      await list.getByPlaceholder('请输入机器ID/名称查询').waitFor();
      assert.match(page.url(), /\/data-access\/deployment\/worker\/[^/?]+/);
      await button(list, '查询').click();
      await requireState(list.locator('tbody .table-row-actions').first(), '当前集群未登记工作实例');
      await capture('instances');
    }
  },
  'commercial-plugins': {
    routes: ['/data-access/deployment/plugins', '/data-access/cluster', '/dmmachine', '/system/dmmachine'],
    async run({page, open, capture, requireState}) {
      await open('/data-access/deployment');
      await requireState(tab(page, '商业插件'), '缺少部署管理查看权限');
      await selectTab(page, '商业插件');
      const input = page.getByPlaceholder('请输入插件名称查询');
      await input.waitFor();
      await capture('catalog');
      await input.fill('codex_missing_plugin');
      await button(page.locator('.deployment-content'), '查询').click();
      await page.locator('.deployment-content .plugin-name-cell').first().waitFor({state: 'hidden'});
      assert.equal(await input.inputValue(), 'codex_missing_plugin');
      await capture('filtered');
      await input.fill('');
      await input.press('Enter');
      await selectTab(page, '控制集群');
      await open('/dmmachine?tab=plugins');
      await input.waitFor();
      assert.equal(new URL(page.url()).hash.split('?')[0], '#/data-access/deployment/plugins');
      await capture('legacy');
    }
  },
  'security-specs': {
    routes: ['/data-access/rules', '/dmspeclist', '/system/dmspeclist', '/dmspec/:specId', '/system/dmspec/:specId'],
    async run({page, open, capture, requireState}) {
      await open('/dmspeclist');
      const specs = page.locator('.spec-list-container');
      await requireState(specs, '需要安全规则读取权限');
      assert.match(page.url(), /\/data-access\/rules\?.*tab=security/);
      await openNewSpec({ page, capture, requireState });
      await capture('query');
      await page.locator('.spec-detail .ivu-select-selection').click();
      await page.locator('.ivu-select-item:visible').filter({hasText: '脱敏规则'}).first().click();
      await text(page.locator('.spec-detail thead'), '规则描述').first().waitFor();
      await capture('masking');
    }
  },
  'rule-scope': {
    routes: ['/system/dmspec/:specId/rule/:ruleId/detail', '/system/dmspec/:specId/rule/:ruleId/range',
      '/dmspec/:specId/rule/:ruleId/range', '/dmspec/:specId/rule/:ruleId/detail'],
    async run({page, open, capture, requireState}) {
      await open('/data-access/rules');
      await openNewSpec({ page, capture, requireState });
      const row = page.locator('.spec-detail tbody tr').filter({
        has: page.getByRole('button', { name: /详\s*情/, disabled: false })
      }).first();
      await requireState(row, '需要可查看且未弃用的查询规则');
      const range = button(row, '范围');
      if (await range.isDisabled()) {
        const toggle = row.locator('.ivu-switch:not(.ivu-switch-disabled)');
        await requireState(toggle, '需要启用新建安全规则下查询条目的权限');
        const [saved] = await Promise.all([
          page.waitForResponse(r => new URL(r.url()).pathname === '/api/entry/security/rules/specSaveRule'),
          toggle.click()
        ]);
        assert(saved.ok() && (await saved.json()).data?.success, '启用隔离规则失败');
        await page.reload();
      }
      await row.getByRole('button', { name: /范\s*围/, disabled: false }).waitFor();
      await capture('rules');
      await button(row, '详情').click();
      await page.locator('.spec-rule-config-card').waitFor();
      const selected = new URL(page.url()).hash.split('?')[0];
      await capture('detail');
      await page.goBack();
      await button(row, '范围').click();
      await page.locator('.rule-range').waitFor();
      assert.equal(new URL(page.url()).hash.split('?')[0], selected.replace(/\/detail$/, '/range'));
      await button(page.locator('.rule-range'), '查询').click();
      await capture('scope');
    }
  },
  'rule-templates': {
    routes: ['/data-access/rules', '/data-access/rules/create', '/data-access/rules/detail/:id', '/dmrulelist',
      '/dmrule/create', '/dmrule/detail/:id', '/system/dmrulelist', '/system/dmrule/create', '/system/dmrule/detail/:id'],
    async run({page, open, capture, requireState}) {
      await open('/data-access/rules');
      await requireState(tab(page, '规则模版'), '缺少规则模版权限');
      await selectTab(page, '规则模版');
      const list = page.locator('.rule-list-container');
      await text(list.locator('thead'), '违规提示').first().waitFor();
      await capture('query');
      await list.locator('.ivu-select-selection').click();
      await page.locator('.ivu-select-item:visible').filter({hasText: '脱敏规则'}).first().click();
      await text(list.locator('thead'), '规则描述').first().waitFor();
      await capture('sensitive');
      const add = button(list, '新建规则模版');
      await requireState(add, '没有创建规则模版权限');
      await add.click();
      await page.locator('.rule-config-form').waitFor();
      assert.match(page.url(), /\/data-access\/rules\/create\?.*ruleKind=SENSITIVE/);
      await capture('draft');
      await page.goBack();
      const detail = button(list, '详情').first();
      await requireState(detail, '缺少可查看的脱敏模版');
      await detail.click();
      await page.locator('.rule-config-form input[disabled]').first().waitFor();
      await capture('readonly');
    }
  },
  'query-parameters': {
    routes: ['/system/user/config'],
    async run({page, open, capture, requireState}) {
      await open('/system/user/config');
      const input = page.getByPlaceholder('请输入参数名称查询');
      await requireState(input, '当前版本未开放用户查询参数页');
      const panel = page.locator('.param-list .table-container');
      await capture('parameters');
      await requireState(panel.locator('tbody tr[data-row-key]').first(), '旧路径未传有效的数据源 ID，缺少可检索的参数行');
      await input.fill('codex_missing_config');
      await button(page.locator('.param-list').first(), '查询').click();
      await panel.locator('tbody tr[data-row-key]').first().waitFor({state: 'hidden'});
      await capture('filtered');
    }
  },
  'preference-account': preference('account', '账号安全', ['密码策略'], 'accountPwdMinLength'),
  'preference-cicd': preference('cicd', 'CI/CD', ['默认设置'], 'cicdMaxFailedTimes'),
  'preference-export': preference('data-export', '数据导出', ['工单导出文件'], 'exportRetentionDays'),
  'preference-query': preference('query', '数据查询', ['编辑器行为', '语言服务', '在线查询结果限制', '后台任务结果限制'], 'onlineResultCacheCapacityMegaByte'),
  'preference-approval': preference('approval', '工单', ['工单附件', '数据回滚', '工单分析', 'AI 工单分析', '状态同步'], 'approvalSqlFileMaxMegaByte'),
  'preference-audit': preference('sql-audit', 'SQL 审计', ['Kafka 投递']),
  'ai-engines': {
    routes: ['/settings/ai'],
    async run({ page, open, capture, requireState }) {
      await open('/settings/ai');
      const engines = page.locator('.ai-settings');
      const add = button(engines, '新增');
      await requireState(add, '需要 AI 引擎管理权限和可用提供商');
      await capture('list');
      await add.click();
      const form = page.locator('#ai-engine-form');
      await form.waitFor();
      const draft = 'codex_engine_' + randomBytes(4).toString('hex');
      await form.locator('input[type=text]').first().fill(draft);
      await button(page.getByRole('dialog'), '取消').click();
      await form.waitFor({state: 'hidden'});
      await page.reload();
      await engines.getByPlaceholder('输入引擎名称或模型 ID').fill(draft);
      await button(engines, '查询').click();
      await engines.locator('.table-container').waitFor();
      assert.equal(await engines.getByText(draft).count(), 0);
      await capture('discarded');
    }
  }
};
