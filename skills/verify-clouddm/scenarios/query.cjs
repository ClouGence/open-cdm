'use strict';

const assert = require('node:assert/strict');

const createSubaccount = require('./subaccount.cjs');
const { connect } = require('./connect.cjs');
const cases = {};
const instanceName = 'codex_mysql';
const readProbe = 'SELECT id,label FROM codex_lab.probe WHERE id=1;';

async function instances({ page, open, requireState }, path = '/datasource') {
  await open(path);
  await requireState(page.locator('.datasource-page'), '需要实例列表读取权限 RDP_DS_READ');
  assert.equal(new URL(page.url()).hash.split('?')[0], '#/datasource');
}

async function chooseType(ctx) {
  const { page, requireState } = ctx;
  await instances(ctx);
  const add = page.locator('.datasource-header-panel').getByRole('button', { name: /新\s*增/ });
  await requireState(add, '需要新增实例权限');
  await add.click();
  await page.locator('.add-datasource-type-modal-body').waitFor();
}

async function fromCard(ctx, type, deploy) {
  const { page, capture, requireState } = ctx;
  await chooseType(ctx);
  const modal = page.locator('.add-datasource-type-modal-body');
  await modal.locator('.add-datasource-deploy-card').filter({ hasText: deploy }).click();
  await modal.locator('.add-datasource-type-search input').fill(type);
  const cards = modal.locator('.add-datasource-type-card');
  const count = await cards.count();
  await requireState(count > 0, type === 'Redshift'
    ? '亚马逊云没有 Redshift 卡片，当前 backend/settings.gradle 未启用 ds-redshift，需支持该产品的构建'
    : deploy + '下无 ' + type + ' 卡片，请核对实际启用的数据源插件和部署模式');
  // Several compatibility modes share part of a display name.
  const card = count === 1 ? cards : cards.filter({ hasText: new RegExp('^' + (cardLabels[type] || type) + '$', 'i') });
  await requireState(await card.count() === 1, type + ' 未匹配到唯一的产品卡片');
  const label = (await card.locator('.add-datasource-type-name').innerText()).trim();
  await card.click();
  assert.equal(await card.getAttribute('aria-pressed'), 'true');
  await capture('chosen');
  await page.locator('.add-datasource-type-footer').getByRole('button', { name: /确\s*定/ }).click();
  await page.locator('.add-datasource-page').waitFor();
  const params = new URLSearchParams(new URL(page.url()).hash.split('?')[1]);
  assert.equal(params.get('dsType'), type);
  assert.equal(params.get('deployType'), deployTypes[deploy]);
  const form = page.locator('.datasource-config-content');
  await form.locator('.datasource-type-form-name').waitFor();
  assert.equal((await form.locator('.datasource-type-form-name').innerText()).trim(), label);
  await form.getByText(deploy, { exact: true }).waitFor();
  await form.locator('.add-ds-name-input input').fill('codex_' + ctx.runId);
  await page.locator('.add-dataSource-actions').getByRole('button', { name: '测试连接' }).waitFor();
  await capture('draft');
  await form.locator('.datasource-type-switch-btn').click();
  await modal.locator('.add-datasource-type-card.active').getByText(label, { exact: true }).waitFor();
  await page.locator('.add-datasource-type-footer').getByRole('button', { name: /取\s*消/ }).click();
  assert.equal(await form.locator('.add-ds-name-input input').inputValue(), 'codex_' + ctx.runId);
  if (type === 'Dameng') {
    await form.locator('.driver-family-select .ivu-select-selection').getByText('Dameng JDBC Driver', { exact: true }).waitFor();
    const version = form.locator('.driver-version-select .ivu-select-selection');
    await version.getByText('8.1.5.45', { exact: true }).waitFor();
    await version.click();
    await page.locator('.ivu-select-item:visible').filter({ hasText: /^8\.1\.3\.140$/ }).waitFor();
    await page.keyboard.press('Escape');
  }
  await capture('kept');
}

cases['instance-catalog'] = {
  routes: ['/datasource', '/dmdatasource', '/datasource/add'],
  async run(ctx) {
    const { page, capture } = ctx;
    await instances(ctx, '/dmdatasource');
    await capture('legacy-list');
    await chooseType(ctx);
    const modal = page.locator('.add-datasource-type-modal-body');
    await modal.locator('.add-datasource-type-search input').fill('codex_invalid_type');
    await modal.locator('.add-datasource-type-empty').waitFor();
    assert(await page.locator('.add-datasource-type-footer').getByRole('button', { name: /确\s*定/ }).isDisabled());
    await capture('no-match');
    await modal.locator('.add-datasource-type-search input').fill('');
    const tabs = modal.getByRole('tab');
    assert.equal(await tabs.count(), 6);
    for (const tab of await tabs.all()) {
      await tab.click();
      assert.equal(await tab.getAttribute('aria-selected'), 'true');
    }
    await capture('categories');
    await page.locator('.add-datasource-type-footer').getByRole('button', { name: /取\s*消/ }).click();
    await modal.waitFor({ state: 'hidden' });
    await instances(ctx, '/datasource/add');
  }
};

cases['instance-test'] = {
  mysql: true,
  routes: ['/datasource'],
  async run(ctx) {
    const { page, capture, requireState } = ctx;
    await instances(ctx);
    const row = page.locator('.datasource-table tr').filter({ has: page.getByText(instanceName, { exact: true }) });
    const test = row.getByRole('button', { name: /^测\s*试$/ }).first();
    await requireState(test, '需要本轮已创建的 codex_mysql 和测试连接权限');
    await capture('before');
    const [response] = await Promise.all([
      page.waitForResponse(r => new URL(r.url()).pathname === '/api/entry/datasource/testConnect'),
      test.click()
    ]);
    assert(response.ok() && (await response.json()).success, 'codex_mysql 测试连接失败');
    await page.getByText('测试连接成功', { exact: true }).first().waitFor();
    assert(await test.isEnabled());
    await capture('connected');
  }
};

cases['query-environment'] = {
  routes: ['/env', '/system/env'],
  async run({ page, open, capture, requireState, runId }) {
    await open('/system/env');
    const create = page.locator('.env').getByRole('button', { name: '新建环境' });
    await requireState(create, '需要本轮环境管理权限 RDP_ENV_MANAGE');
    assert.equal(new URL(page.url()).hash, '#/env');
    await create.click();
    const dialog = page.getByRole('dialog').filter({ hasText: '创建环境' });
    const name = 'codex_env_' + runId;
    await dialog.locator('.ivu-form-item, .ant-form-item').filter({ hasText: '环境名称' }).locator('input').fill(name);
    await capture('draft');
    await dialog.getByRole('button', { name: /添\s*加/ }).click();
    await dialog.waitFor({ state: 'hidden' });
    await page.reload();
    const search = page.getByPlaceholder('请输入环境名称查询');
    await search.fill(name);
    await search.press('Enter');
    await page.locator('.env').getByText(name, { exact: true }).first().waitFor();
    await capture('persisted');
  }
};

async function workspace({ page, open, requireState }) {
  await open('/sql');
  await requireState(page.locator('.sql-workspace'), '当前账号缺少 SQL 工作台入口');
  await page.locator('.sql-loading-skeleton--workspace').waitFor({ state: 'hidden' });
  const expand = page.getByRole('button', { name: '展开数据源侧边栏' });
  if (await expand.isVisible()) await expand.click();
}

async function mysql(ctx) {
  const { page, requireState } = ctx;
  await workspace(ctx);
  const tree = page.locator('.datasource-tree');
  const instance = tree.locator('.tree-node-label').filter({ hasText: instanceName });
  await requireState(instance, '请先配置本轮 codex_mysql 测试实例并展开所属环境');
  const database = tree.getByText('codex_lab', { exact: true });
  if (!await database.isVisible()) await instance.dblclick();
  await database.waitFor();
  return { instance, database };
}

async function editor(ctx) {
  const { page } = ctx;
  const { database } = await mysql(ctx);
  await database.dblclick();
  const input = page.locator('.sql-editor-stage[aria-busy="false"] .monaco-editor-content');
  await input.waitFor();
  await page.locator('.query-connection-label').waitFor();
  return input;
}

async function typeSql(ctx, sql = readProbe) {
  const input = await editor(ctx);
  await input.locator('.view-line').first().click();
  await ctx.page.keyboard.press('ControlOrMeta+A');
  await ctx.page.keyboard.insertText(sql);
  await input.locator('.view-line').filter({ hasText: /SELECT/i }).first().waitFor();
  await ctx.capture('statement');
  return input;
}

async function queryProbe(ctx) {
  const { page } = ctx;
  await typeSql(ctx);
  await page.locator('.operators').getByRole('button', { name: /^执\s*行$/ }).click();
  const result = page.locator('.result-content-wrapper');
  await result.locator('.vxe-input-tpl').filter({ hasText: 'cloudcheck' }).first().waitFor();
  await ctx.capture('result');
  return result;
}

async function tableMenu(ctx) {
  await editor(ctx);
  const table = ctx.page.locator('.table-list-tree .tree-node-label').filter({ hasText: /^probe$/ });
  await table.click({ button: 'right' });
  await ctx.page.getByText('编辑数据', { exact: true }).waitFor();
  await ctx.capture('table-menu');
}

function sql(id, run) {
  cases[id] = { routes: ['/sql'], mysql: !['sql-start', 'sql-workspace'].includes(id), run };
}

sql('sql-workspace', async ctx => {
  const { page, capture } = ctx;
  await workspace(ctx);
  const collapse = page.getByRole('button', { name: '收起数据源侧边栏' });
  const expand = page.getByRole('button', { name: '展开数据源侧边栏' });
  await collapse.or(expand).first().waitFor();
  if (await expand.isVisible()) await expand.click();
  await collapse.click();
  await expand.waitFor();
  await capture('hidden');
  await expand.click();
  await collapse.waitFor();
  await page.locator('.data-source-filter').getByRole('button', { name: '刷新' }).click();
  await page.locator('.datasource-tree[aria-busy="false"]').waitFor();
  await capture('refreshed');
});

sql('sql-start', async ctx => {
  const { page, capture, requireState } = ctx;
  await workspace(ctx);
  const empty = page.locator('.sql-empty-state');
  await requireState(empty, '请关闭已打开的查询页签，在空工作台复测');
  await empty.getByRole('heading', { name: '开始数据查询' }).waitFor();
  await capture('empty');
  const add = empty.getByRole('button', { name: '新建数据源' });
  await requireState(add, '管理员空态需要 RDP_DS_MANAGE');
  await add.click();
  await page.locator('.datasource-page').waitFor();
  assert.equal(new URL(page.url()).hash, '#/datasource');
  await capture('instances');
});

sql('sql-connection', async ctx => {
  const { instance, database } = await mysql(ctx);
  await database.dblclick();
  const connection = ctx.page.locator('.query-connection-label');
  await connection.waitFor();
  await ctx.capture('online');
  await instance.click({ button: 'right' });
  await ctx.page.getByText('断开连接', { exact: true }).click();
  await database.waitFor({ state: 'hidden' });
  await ctx.page.getByRole('button', { name: '打开连接' }).waitFor();
  await ctx.capture('disconnected');
  await instance.click({ button: 'right' });
  await ctx.page.getByText('重新连接', { exact: true }).click();
  await connection.waitFor();
  await ctx.page.locator('.table-list-tree .tree-node-label').filter({ hasText: /^probe$/ }).waitFor();
  // Reconnecting restores the session but leaves the instance collapsed.
  if (!await database.isVisible()) await instance.dblclick();
  await database.waitFor();
  await ctx.capture('reconnected');
});

sql('sql-execute', async ctx => {
  await queryProbe(ctx);
  await ctx.page.locator('.message-tabs').getByText('执行信息', { exact: true }).click();
  await ctx.page.locator('.result-info-messages').filter({ hasText: 'probe' }).waitFor();
  await ctx.capture('messages');
});

sql('sql-editor', async ctx => {
  const input = await typeSql(ctx, 'select id,label from codex_lab.probe where id=1;');
  const lines = input.locator('.view-lines');
  const before = await lines.innerText();
  await ctx.page.locator('.operators').getByRole('button', { name: /^格\s*式$/ }).click();
  await input.locator('.view-line').filter({ hasText: /^\s*from/i }).first().waitFor();
  assert.notEqual(await lines.innerText(), before);
  await ctx.capture('formatted');
  await input.locator('.view-line').first().click();
  await ctx.page.keyboard.press('ControlOrMeta+z');
  await input.locator('.view-line').filter({ hasText: /select.*probe.*where/i }).waitFor();
  await ctx.capture('undo');
});

sql('sql-plan', async ctx => {
  await typeSql(ctx);
  const button = ctx.page.locator('.operators').getByRole('button', { name: '执行计划' });
  await ctx.requireState(button, '需要查询计划能力和 EXPLAIN 权限');
  await button.click();
  await ctx.page.locator('.result-container').getByText('执行计划', { exact: true }).waitFor();
  await ctx.page.locator('.result-content-wrapper .vxe-input-tpl').first().waitFor();
  await ctx.capture('plan');
});

sql('sql-results', async ctx => {
  const result = await queryProbe(ctx);
  const transpose = result.locator('.tip-footer-transpose-btn');
  await transpose.click();
  await result.locator('.transposed-field-cell').filter({ hasText: 'label' }).waitFor();
  await ctx.capture('transposed');
  await transpose.click();
  await result.locator('.transposed-field-cell').first().waitFor({ state: 'hidden' });
  await result.locator('.vxe-input-tpl').filter({ hasText: 'cloudcheck' }).first().waitFor();
  await ctx.capture('restored');
});

sql('sql-export', async ctx => {
  const result = await queryProbe(ctx);
  await result.locator('.tip-footer-export-btn').click();
  const modal = ctx.page.locator('.export-option-modal');
  await modal.locator('.export-table-cell').filter({ hasText: 'label' }).first().waitFor();
  await modal.getByText('单页导出', { exact: true }).click();
  await ctx.capture('page-export');
  await ctx.page.getByRole('dialog').getByRole('button', { name: /^关\s*闭$/ }).click();
  await modal.waitFor({ state: 'hidden' });
  assert.equal(await result.locator('.export-progress-modal').count(), 0);
  await ctx.capture('cancelled');
});

sql('sql-favorites', async ctx => {
  const { page, capture, runId } = ctx;
  await typeSql(ctx);
  const name = 'codex_fav_' + runId;
  const favorites = page.getByRole('dialog', { name: 'SQL 收藏', exact: true });
  await page.getByRole('button', { name: 'SQL 收藏' }).click();
  await favorites.getByRole('button', { name: '保存' }).click();
  await page.getByText('另存为新收藏', { exact: true }).click();
  await page.getByPlaceholder('请输入收藏名称').fill(name);
  await capture('name');
  await page.getByRole('dialog').filter({ hasText: '另存为 SQL 收藏' }).getByRole('button', { name: /^保\s*存$/ }).click();
  await page.getByText('SQL 收藏已保存', { exact: true }).waitFor();
  await page.getByRole('dialog', { name: '另存为 SQL 收藏', exact: true }).waitFor({ state: 'hidden' });
  if (!await favorites.isVisible()) await page.getByRole('button', { name: 'SQL 收藏', exact: true }).click();
  await favorites.getByPlaceholder('搜索收藏名称').fill(name);
  await favorites.getByRole('button', { name: '刷新' }).click();
  await favorites.locator('.favorites-list:not(.loading)').getByText(name, { exact: true }).waitFor();
  await capture('saved');
});

sql('sql-objects', async ctx => {
  await editor(ctx);
  const list = ctx.page.locator('.table-list-container');
  const search = list.locator('.search-header input');
  await search.fill('codex_nonexistent_table');
  await list.locator('.object-list-pagination__total').filter({ hasText: /0/ }).waitFor();
  await ctx.capture('no-match');
  await search.fill('probe');
  await list.locator('.tree-node-label').filter({ hasText: /^probe$/ }).waitFor();
  await ctx.capture('filtered');
  await list.locator('.object-refresh-button').click();
  await list.locator('.table-list-tree[aria-busy="false"] .tree-node-label').filter({ hasText: /^probe$/ }).waitFor();
  await ctx.capture('reloaded');
  await list.locator('.tree-node-label').filter({ hasText: /^probe$/ }).click({ button: 'right' });
  const [ticket] = await Promise.all([
    ctx.page.context().waitForEvent('page', {timeout: 15000}),
    ctx.page.getByText('数据导入', {exact: true}).click()
  ]);
  try {
    await ticket.waitForURL('**/#/ticket_create?**');
    const panel = ticket.locator('.import-panel');
    await panel.locator('.import-file__drop').waitFor();
    const target = ticket.locator('.ticket-ds-select__table .ivu-select-input');
    await ticket.locator('.ticket-ds-select__table .ivu-select-input:enabled').waitFor();
    assert.equal(await target.inputValue(), 'probe');
    assert.equal(await ticket.locator('.ticket-ds-select .ivu-select-input').nth(1).inputValue(), 'codex_lab');
    assert(await ticket.locator('.create-ticket-form-btn button').last().isDisabled());
    ctx.record('import-prefill', {table:'probe', database:'codex_lab'});
  } finally {
    await ticket.close();
  }
});

sql('sql-design', async ctx => {
  await tableMenu(ctx);
  await ctx.page.getByText('设计表', { exact: true }).click();
  await ctx.page.locator('.table-editor-context__table').filter({ hasText: 'probe' }).waitFor();
  await ctx.page.locator('.table-editor-sidebar__item').filter({ hasText: /字段|列信息/ }).click();
  await ctx.page.getByPlaceholder('搜索字段名').fill('label');
  const rows = ctx.page.locator('.columns-table tbody tr[data-row-index]');
  await rows.first().waitFor();
  assert.equal(await rows.count(), 1);
  const input = rows.locator('input[data-editor-field="name"]');
  if (await input.isVisible()) assert.equal(await input.inputValue(), 'label');
  else await rows.getByText('label', { exact: true }).waitFor();
  await ctx.capture('columns');
});

sql('sql-data', async ctx => {
  await tableMenu(ctx);
  await ctx.page.getByText('编辑数据', { exact: true }).click();
  const grid = ctx.page.locator('.table-data-view');
  await grid.locator('.tdv-cell').filter({ hasText: 'cloudcheck' }).first().waitFor();
  await ctx.capture('loaded');
  await grid.locator('.tdv-header-cell').filter({ hasText: 'label' }).click({ button: 'right' });
  await ctx.page.getByText(/升序排列|升序排序|^升序$/).first().waitFor();
  await ctx.capture('column-menu');
  await ctx.page.keyboard.press('Escape');
});

sql('sql-assistant', async ctx => {
  await editor(ctx);
  const trigger = ctx.page.locator('.operators').getByRole('button', { name: 'AI 助手' });
  await ctx.requireState(trigger, '需要具备 AI SQL 生成功能的授权账号和支持的实例');
  await ctx.requireState(await trigger.isEnabled(), '当前实例未启用 AI 助手');
  await trigger.click();
  const panel = ctx.page.locator('.ai-sql-panel');
  await panel.locator('.ai-messages[aria-busy="false"]').waitFor();
  const input = panel.getByRole('textbox', { name: 'SQL 生成需求' });
  await ctx.requireState(input.and(panel.locator('textarea:enabled')), '当前账号或会话不允许填写草稿');
  const prompt = '只查询 probe 表第一行';
  await input.fill(prompt);
  await ctx.capture('draft');
  assert.equal(await input.inputValue(), prompt);
  if (await panel.getByText(/模型不可用/).first().isVisible()) {
    assert(await panel.getByRole('button', { name: '发送', exact: true }).isDisabled());
  }
});


sql('sql-transaction', async ctx => {
  await editor(ctx);
  const bar = ctx.page.locator('.operators');
  const auto = bar.getByText('自动事务', { exact: true });
  await ctx.requireState(auto, '需支持事务且初始为自动提交的测试会话');
  await auto.click();
  await ctx.page.getByText('手动', { exact: true }).filter({ visible: true }).click();
  const manual = bar.getByText('手动事务', { exact: true });
  await manual.waitFor();
  await bar.getByRole('button', { name: /^回\s*滚$/ }).waitFor();
  await bar.getByRole('button', { name: /^提\s*交$/ }).waitFor();
  await ctx.capture('manual');
  await manual.click();
  await ctx.page.getByText('自动', { exact: true }).filter({ visible: true }).click();
  await auto.waitFor();
  await ctx.capture('auto');
});

async function previewTicket(ctx) {
  await tableMenu(ctx);
  const { page, capture, requireState } = ctx;
  await page.getByText('重命名', { exact: true }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByPlaceholder('请输入新的名字').fill('codex_preview_' + ctx.runId);
  await dialog.getByRole('button', { name: '生成SQL语句' }).click();
  await dialog.locator('.view-lines').filter({ hasText: 'codex_preview_' }).waitFor();
  await capture('preview');
  const ticket = dialog.getByRole('button', { name: '提交工单' });
  await requireState(ticket, '本轮账号可直接执行或未配置工单，需要只能提交工单的测试账号');
  await ticket.click();
  const form = page.getByRole('dialog', { name: '提交工单', exact: true });
  await form.locator('textarea').waitFor();
  assert((await form.locator('input').inputValue()).trim(), '未自动生成工单标题');
  await capture('application');
}

sql('sql-ticket-preview', async ctx => {
  const { page, capture, requireState } = ctx;
  const user = await createSubaccount(ctx);
  const row = page.getByRole('row').filter({ hasText: user.account });
  await row.getByRole('button', { name: /^授\s*权$/ }).click();
  const instance = page.locator('.auth-container .left .node-wrap').filter({ hasText: instanceName }).first();
  await requireState(instance, '授权树缺少本轮 MySQL 实例');
  await instance.click();
  await page.locator('.resource-summary__path').filter({ hasText: instanceName }).waitFor();
  const permission = page.locator('.auth-tabs__content .node:visible').filter({ hasText: /^查询权限\(DQL\)$/ });
  await permission.click();
  await page.getByRole('button', { name: '授权预览' }).click();
  const save = page.getByRole('button', { name: /^保\s*存$/ });
  await save.waitFor();
  await capture('grant-preview');
  const [response] = await Promise.all([
    page.waitForResponse(r => new URL(r.url()).pathname === '/api/entry/auth/modifyUserAuth'),
    save.click()
  ]);
  assert(response.ok() && (await response.json()).success, '授予隔离账号 DQL 权限失败');
  await createSubaccount.signedIn(page, user, async (sub, origin) => {
    await previewTicket({
      ...ctx, page: sub, open: route => sub.goto(origin + '/#' + route),
      capture: label => capture(label, sub)
    });
  });
});

sql('sql-tabs', async ctx => {
  const { page, capture } = ctx;
  const { database } = await mysql(ctx);
  const tabs = page.locator('.sql-tabs-style [role=tab]');
  await database.dblclick();
  await page.locator('.query-connection-label').waitFor();
  const first = page.locator('.sql-tabs-style [role=tab][aria-selected=true]');
  await first.getByText('codex_lab', { exact: true }).waitFor();
  const previous = await first.getAttribute('id');
  const count = await tabs.count();
  // Double-clicking the same database simply selects its existing tab.
  await database.click({ button: 'right' });
  await page.getByText('新查询窗口', { exact: true }).click();
  await tabs.nth(count).waitFor();
  const added = await first.getAttribute('id');
  assert(previous && added && previous !== added);
  await capture('second');
  const original = page.locator('.sql-tabs-style [role=tab][id="' + previous + '"]');
  const created = page.locator('.sql-tabs-style [role=tab][id="' + added + '"]');
  await original.click();
  await original.and(first).waitFor();
  await created.click();
  await created.and(first).waitFor();
  await created.locator('.close-icon').click();
  await created.waitFor({ state: 'hidden' });
  assert.equal(await tabs.count(), count);
  await original.waitFor();
  await capture('closed');
});

const deployTypes = { '自建': 'SELF_MAINTENANCE', '阿里云': 'ALIBABA_CLOUD_HOSTED', '亚马逊云': 'AWS_CLOUD_HOSTED' };
const cardLabels = {
  OceanBase: 'OceanBase MySQL', Db2: 'DB2 z/OS', SQLServer: 'SQL SERVER', PostgreSQL: '(PostgreSQL|PLUGIN_NAME_POSTGRESQL)'
};
const types = [
  'MySQL', 'Oracle', 'SQLServer', 'PostgreSQL', 'CockroachDB', 'Halo', 'MariaDB', 'TiDB', 'Dameng',
  'KingbaseESPostgreSQL', 'KingbaseESMySQL', 'KingbaseESOracle', 'KingbaseESSQLServer',
  'GoldenDBMySQL', 'GoldenDBOracle', 'YashanDBOracle', 'YashanDBMySQL', 'OceanBase', 'ObForOracle',
  'Db2', 'Db2Fori', 'Hana', 'GaussDBForOpenGauss', 'GaussDB', 'PolarDbMySQL', 'PolarDbX', 'PolarDBPg',
  'StarRocks', 'Doris', 'SelectDB', 'ClickHouse', 'Greenplum', 'Cloudberry', 'IoTDB', 'GreptimeDB',
  'Redis', 'Valkey', 'MongoDB', 'Kafka', 'ElasticSearch', 'OpenSearch', 'Etcd',
  'AdbForMySQL', 'Redshift', 'Hologres', 'MaxCompute'
];
for (const type of types) {
  let deploy = '自建';
  if (['AdbForMySQL', 'Hologres', 'MaxCompute'].includes(type)) deploy = '阿里云';
  if (type === 'Redshift') deploy = '亚马逊云';
  cases['ds-' + type.toLowerCase()] = {
    routes: ['/datasource', '/datasource/add'],
    type, mysql: type === 'MySQL',
    async run(ctx) {
      await fromCard(ctx, type, deploy);
      await connect(ctx, type);
    }
  };
}

module.exports = cases;
