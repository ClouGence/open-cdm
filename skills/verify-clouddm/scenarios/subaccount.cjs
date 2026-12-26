'use strict';

const { randomBytes } = require('node:crypto');
const assert = require('node:assert/strict');

module.exports = async function createSubaccount({ page, open, requireState }) {
  await open('/manager/account');
  const add = page.locator('.sub-account').getByRole('button', { name: '添加账号' });
  await requireState(add, '需要账户管理权限和可用的子账号名额');
  await add.click();
  const form = page.locator('.account-form');
  await requireState(form, '未打开新增账号表单，请检查子账号配额与管理权限');
  const account = 'codex_' + randomBytes(5).toString('hex');
  const password = 'Ab9' + randomBytes(10).toString('hex');
  await form.locator('.credential-account-field input').fill(account);
  await form.locator('.credential-role-field .ivu-select-selection').click();
  const role = page.locator('.ivu-select-item:visible .role-name-text').first();
  await requireState(role, '没有可分配给新账号的角色');
  await role.click();
  const passwords = form.locator('input[type=password]');
  assert.equal(await passwords.count(), 2);
  await passwords.first().fill(password);
  await passwords.last().fill(password);
  const create = page.getByRole('dialog').getByRole('button', { name: /^创\s*建$/ });
  const [response] = await Promise.all([
    page.waitForResponse(r => new URL(r.url()).pathname === '/api/entry/user/manager/addSubAccount'),
    create.click()
  ]);
  assert(response.ok() && (await response.json()).success, '创建隔离账号失败');
  await form.waitFor({ state: 'hidden' });
  await page.locator('.sub-account .account-display-text').filter({ hasText: account }).first().waitFor();
  return { account, password };
};

module.exports.signedIn = async function signedIn(page, { account, password }, visit) {
  const sub = await page.context().browser().newPage({ locale: 'zh-CN' });
  sub.setDefaultTimeout(7000);
  try {
    const origin = new URL(page.url()).origin;
    await sub.goto(origin + '/#/login');
    await sub.locator('.login-panel input[type=text]').fill(account);
    await sub.locator('.login-panel input[type=password]').fill(password);
    await sub.locator('.login-submit').click();
    const submit = sub.locator('.completion-submit');
    await submit.waitFor();
    const newPassword = 'N8q' + randomBytes(10).toString('hex');
    const inputs = sub.locator('.login-panel input[type=password]');
    assert.equal(await inputs.count(), 2);
    await inputs.first().fill(newPassword);
    await inputs.last().fill(newPassword);
    await submit.click();
    await sub.locator('.app-user-actions:visible').first().waitFor();
    await visit(sub, origin);
  } finally {
    await sub.close();
  }
};
