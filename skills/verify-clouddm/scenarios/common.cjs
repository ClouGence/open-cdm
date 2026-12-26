'use strict';

const assert = require('node:assert/strict');
const {randomBytes} = require('node:crypto');
const createSubaccount = require('./subaccount.cjs');

async function loginPanel(ctx, action) {
  const {page, open} = ctx;
  await open('/settings/profile');
  const visitor = await page.context().browser().newPage({locale:'zh-CN'});
  visitor.setDefaultTimeout(7000);
  try {
    await visitor.goto(new URL(page.url()).origin + '/#/login');
    await visitor.locator('.login-submit').waitFor();
    await action(visitor);
  } finally {
    await visitor.close();
  }
}

const bookmarks = {
  '/system/preference':'/settings/preferences',
  '/system/account':'/manager/account',
  '/system/management/accounts':'/manager/account',
  '/system/management/accounts/account':'/manager/account',
  '/system/role':'/manager/role',
  '/system/management/accounts/role':'/manager/role',
  '/manager/account/role':'/manager/role',
  '/system/management/logs':'/manager/logs',
  '/system/management/logs/operation':'/manager/logs',
  '/system/management/logs/sql':'/manager/logs/sql',
  '/system/sql_log':'/manager/logs/sql',
  '/system/env':'/env',
  '/dmrulelist':'/data-access/rules',
  '/system/dmrulelist':'/data-access/rules',
  '/dmspeclist':'/data-access/rules?tab=security',
  '/system/dmspeclist':'/data-access/rules?tab=security',
  '/dmrule/create':'/data-access/rules/create',
  '/system/dmrule/create':'/data-access/rules/create',
  '/dmmachine':'/data-access/deployment/control',
  '/system/dmmachine':'/data-access/deployment/control',
  '/data-access/cluster':'/data-access/deployment/worker'
};

module.exports = {
  'first-login': {
    routes:['/login','/manager/account'],
    async run(ctx) {
      await loginPanel(ctx, async visitor => {
        const {account,password} = await createSubaccount(ctx);
        await visitor.locator('.login-panel input[type=text]').fill(account);
        const passwords = visitor.locator('.login-panel input[type=password]');
        await passwords.fill(password);
        await visitor.locator('.login-submit').click();
        await visitor.getByText('首次登录修改密码', {exact:true}).waitFor();
        assert.equal(await passwords.count(), 2);
        await ctx.capture('change-required', visitor);
        const next = 'Lab9' + randomBytes(10).toString('hex');
        await passwords.first().fill(next);
        await passwords.last().fill(next);
        await visitor.locator('.completion-submit').click();
        await visitor.locator('.app-user-actions:visible').first().waitFor();
        await visitor.goto(new URL(visitor.url()).origin + '/#/settings/profile');
        await visitor.locator('.profile-field-row').filter({hasText:account}).first().waitFor();
        await ctx.capture('signed-in', visitor);
        await visitor.locator('.app-user-actions:visible > .avatar').first().click();
        await visitor.locator('.app-user-actions .menu a.four:visible').click();
        await visitor.locator('.login-submit').waitFor();
        await visitor.reload();
        await visitor.locator('.login-submit').waitFor();
        await ctx.capture('signed-out', visitor);
      });
    }
  },
  language: {
    routes:['/login'],
    async run(ctx) {
      await loginPanel(ctx, async visitor => {
        for (const [language, label] of [['English', /Welcome back/i], ['中文', /欢迎回来/]]) {
          await visitor.locator('.lang-trigger').click();
          await visitor.locator('.lang-item').getByText(language, {exact:true}).or(
            visitor.locator('.lang-item').filter({hasText:language})).first().click();
          await visitor.getByRole('heading', {name:label}).waitFor();
          await visitor.reload();
          await visitor.getByRole('heading', {name:label}).waitFor();
          await ctx.capture(language, visitor);
        }
      });
    }
  },
  'login-feedback': {
    routes:['/login'],
    async run(ctx) {
      await loginPanel(ctx, async visitor => {
        await visitor.locator('.login-submit').click();
        const close = visitor.getByRole('button', {name:'Close toast'});
        await close.waitFor();
        await ctx.capture('message', visitor);
        await close.click();
        await close.waitFor({state:'hidden'});
        await visitor.locator('.login-submit').waitFor();
        await ctx.capture('dismissed', visitor);
      });
    }
  },
  'home-navigation': {
    routes:['/','/system','/:pathMatch(.*)*','/sql', ...Object.keys(bookmarks)],
    async run({page,open,capture}) {
      for (const [label, route] of [['home','/'], ['fallback','/codex-unknown-route']]) {
        await open(route);
        await page.getByRole('button', {name:'返回工作台'}).waitFor();
        assert.equal(new URL(page.url()).hash, '#/sql');
        await capture(label);
      }
      await open('/system');
      const notice = page.getByRole('alert').filter({hasText:'操作提示'});
      await notice.getByRole('button', {name:'close'}).click();
      await notice.waitFor({state:'hidden'});
      await capture('system');
      const links = Object.entries(bookmarks);
      for (const base of ['/dmmachine','/system/dmmachine','/data-access/cluster']) {
        for (const [tab, target] of [['console','control'],['cluster','worker'],['plugins','plugins']]) {
          links.push([base + '?tab=' + tab, '/data-access/deployment/' + target]);
        }
      }
      for (const [source, target] of links) {
        await open(source);
        await page.waitForURL(url => url.hash === '#' + target);
        await capture('bookmark' + source.replace('?', '-').replace('=', '-'));
      }
    }
  },
  'workbench': {
    routes:['/settings/profile','/sql'],
    async run({page,open,capture}) {
      await open('/settings/profile');
      await page.locator('.profile-field-list').waitFor();
      for (const [width,height] of [[1512,982],[1209,786],[1008,655],[960,600],[390,844]]) {
        await page.setViewportSize({width,height});
        await page.getByRole('tab',{name:'安全'}).click();
        await page.getByRole('heading',{name:/MFA/}).waitFor();
        await capture(String(width));
        await page.getByRole('tab',{name:'账户信息'}).click();
        await page.locator('.profile-field-list').waitFor();
      }
      await page.setViewportSize({width:1440,height:900});
      await page.locator('.app-content-header__link').click();
      await page.getByRole('button',{name:'返回工作台'}).click();
      await page.locator('.profile-field-list').waitFor();
      await capture('returned');
    }
  },
  'offline-assets': {
    routes:['/settings/profile','/sql'],
    async run({page,open,capture}) {
      const failed = [];
      const types = new Set(['font','script','stylesheet','image']);
      let fonts = 0;
      await open('/settings/profile');
      const origin = new URL(page.url()).origin;
      await page.route('**/*', route => {
        const url = new URL(route.request().url());
        if (url.protocol.startsWith('http') && url.origin !== origin) {
          failed.push(url.origin);
          return route.abort();
        }
        return route.continue();
      });
      page.on('response', response => {
        const kind = response.request().resourceType();
        if (kind === 'font' && response.ok()) fonts++;
        if (types.has(kind) && response.status() >= 400) failed.push(new URL(response.url()).pathname);
      });
      await page.reload();
      await page.locator('.profile-field-list').waitFor();
      await page.locator('.app-content-header__link').click();
      await page.locator('.sql-workspace').waitFor();
      await page.evaluate(() => document.fonts.ready.then(() => true));
      await capture('query');
      assert.deepEqual(failed, []);
      assert(fonts > 0, 'No local font loaded');
    }
  },
  'profile-fields': {
    routes:['/userCenter','/system/profile','/settings/profile'],
    async run({page,open,capture}) {
      for (const route of ['/userCenter','/system/profile']) {
        await open(route);
        await page.locator('.profile-field-list').waitFor();
        if (route === '/system/profile') assert.equal(new URL(page.url()).hash, '#/settings/profile');
        for (const label of ['手机','邮箱','登录密码']) {
          const field = page.locator('.profile-field-row').filter({has:page.getByText(label,{exact:true})});
          const original = await field.locator('dd').innerText();
          await field.locator('.cursor-pointer').click();
          await field.locator('input').first().waitFor();
          await field.getByRole('button',{name:/取\s*消/}).click();
          await field.locator('.cursor-pointer').waitFor();
          assert.equal(await field.locator('dd').innerText(), original);
        }
        await capture(route.slice(1));
      }
    }
  },
  'confirm-draft': {
    routes:['/settings/preferences'],
    async run({page,open,capture}) {
      await open('/settings/preferences');
      const policy = page.getByRole('switch', {name:'强密码策略'});
      const before = await policy.getAttribute('aria-checked');
      await policy.click();
      const next = page.getByRole('tab', {name:'CI/CD'});
      await next.click();
      const dialog = page.getByRole('dialog').filter({hasText:'存在未保存的修改'});
      await dialog.waitFor();
      await capture('unsaved');
      await dialog.getByRole('button',{name:/取\s*消/}).click();
      assert.notEqual(await policy.getAttribute('aria-checked'), before);
      await next.click();
      await page.getByText('丢弃并继续', {exact:true}).click();
      await page.getByRole('tab', {name:'CI/CD',selected:true}).waitFor();
      await page.getByRole('tab',{name:'账号安全'}).click();
      assert.equal(await policy.getAttribute('aria-checked'), before);
      await capture('restored');
    }
  },
  'field-help': {
    routes:['/datasource/add'],
    async run({page,open,capture}) {
      await open('/datasource/add?dsType=Kafka');
      const help = page.getByRole('button',{name:'Bootstrap Brokers 说明'});
      await help.click();
      const popup = page.locator('.ui-form-field-help-popover:visible');
      await popup.waitFor();
      assert((await popup.innerText()).trim().length);
      assert.equal(await popup.getByText('复制',{exact:true}).count(), 0);
      await capture('open');
      await page.locator('.app-content-header__title').click();
      await popup.waitFor({state:'hidden'});
      await capture('closed');
    }
  },
  'row-actions': {
    mysql: true,
    routes:['/datasource'],
    async run({page,open,capture,requireState}) {
      await open('/datasource');
      const row = page.getByRole('row').filter({hasText:'codex_mysql'}).first();
      await requireState(row, '未注册本轮 MySQL 实例');
      const actions = row.locator('.table-row-actions');
      for (const name of [/测\s*试/,/编\s*辑/,/删\s*除/]) {
        const button = actions.getByRole('button',{name});
        await button.hover();
        assert(await button.isEnabled());
      }
      await capture('hover');
    }
  }
};
