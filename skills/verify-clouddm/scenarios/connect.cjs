'use strict';

const fs = require('node:fs');

function connections(cases) {
  const file = process.env.CLOUDDM_CONNECTIONS;
  if (!file) return {};
  try {
    const targets = JSON.parse(fs.readFileSync(file, 'utf8'));
    const types = new Set([...cases.values()].map(spec => spec.type).filter(type => type && type !== 'MySQL'));
    if (targets && typeof targets === 'object' && !Array.isArray(targets)
        && Object.entries(targets).every(([key, value]) => types.has(key)
          && (value === null || (typeof value === 'object' && !Array.isArray(value))))) return targets;
  } catch {
    // A parser message can include the value being parsed.
  }
  throw Error('CLOUDDM_CONNECTIONS 应指向可读的 JSON 文件，键名和配置对象请参照 connections.example.json');
}

function category(message = '') {
  if (/EOFException|unexpected end of stream/i.test(message)) return '服务端提前关闭连接 (EOF)';
  if (/compatibility mode mismatch/i.test(message)) return '数据库兼容模式与选型不符';
  if (/timed? ?out|timeout|超时/i.test(message)) return '连接超时';
  if (/refused|拒绝连接/i.test(message)) return '连接被拒绝';
  if (/authentication|password|login failed|auth failed|密码|认证失败|invalid credential/i.test(message)) return '账号或认证方式不匹配';
  if (/driver|驱动|ClassNotFound/i.test(message)) return '驱动异常';
  if (/ssl|certificate|tls/i.test(message)) return 'TLS 连接失败';
  if (/not exist|unknown database|不存在/i.test(message)) return '目标库或对象不存在';
  return '数据库连接未通过';
}

async function connect(ctx, type) {
  const { page, id, requireState, record, target, proofOfConnection } = ctx;
  await requireState(Boolean(target), '缺少 ' + type + ' 的实库配置，请设置 CLOUDDM_CONNECTIONS');
  const endpoint = typeof target.host === 'string' && target.host.trim() && Number.isInteger(Number(target.port))
    && Number(target.port) > 0 && Number(target.port) <= 65535;
  const accessKey = ['MaxCompute', 'Hologres'].includes(type);
  const hasAddress = type === 'MaxCompute' || endpoint;
  const credentials = !accessKey || ((target.user || target.fields?.['Access Key']) && target.password);
  await requireState(Boolean(hasAddress && credentials), type + ' 实库配置不完整');
  await requireState(!target.scheme || ['http','https'].includes(target.scheme), '连接协议应为 http 或 https');
  const form = page.locator('.datasource-config-content');
  const tools = page.locator('.add-dataSource-actions');
  const ready = tools.locator('.primary-action:enabled');
  const download = page.locator('.driver-status-button:enabled').filter({hasText:/下\s*载/});
  if (target.driver) {
    await form.locator('.driver-family-select .ivu-select-selection').click();
    const driver = page.locator('.ivu-select-item:visible').filter({hasText:target.driver});
    await requireState(driver.first(), '指定驱动不在可用列表');
    await driver.first().click();
  }
  await ready.or(download).first().waitFor({timeout:15000}).catch(() => {});
  if (await download.isVisible() && process.env.CLOUDDM_FETCH_DRIVERS === '1') {
    await download.click();
    await ready.waitFor({timeout:45000}).catch(() => {});
  }
  await requireState(ready, '当前选定驱动未就绪，请检查 CLOUDDM_DRIVERS 或启用驱动下载');
  let stage = '配置';
  const row = label => form.locator('.ivu-form-item').filter({has:page.getByText(label,{exact:true})});
  async function field(label, value) {
    stage = '填写连接字段';
    await row(label).locator('input:visible,textarea:visible').first().fill(String(value));
  }
  async function choose(label, value) {
    stage = '选择连接选项';
    const input = row(label).locator('.ivu-select-selection:visible').first();
    await input.click();
    await page.locator('.ivu-select-item:visible').filter({hasText:value}).first().click();
  }
  try {
    const {host,port,user,password,database,schema} = target;
    if (type !== 'MaxCompute') {
      stage = '填写地址';
      const address = form.locator('.network-address-input input');
      if (await address.isVisible()) {
        await address.fill(host);
        await form.locator('.network-address-port-input input').fill(String(port));
      } else {
        const label = {Kafka:'Bootstrap Brokers', ElasticSearch:'ES 地址', OpenSearch:'OpenSearch 地址'}[type] || '地址';
        const prefix = ['Etcd','ElasticSearch','OpenSearch'].includes(type) ? (target.scheme || 'http') + '://' : '';
        await field(label, prefix + host + ':' + port);
      }
    }
    if (type === 'Oracle' && database) {
      await choose('连接方式', /service/i);
      await field('Service Name', database);
    } else if (database) {
      await field(({Hana:'租户数据库', MaxCompute:'项目'})[type] || 'Catalog', database);
    }
    if (schema) await field('Schema', schema);
    const auth = target.auth || (accessKey ? 'AK/SK' : user ? password ? '账号和密码' : '仅账号' : password ? '仅密码' : '无');
    if (!['账号和密码','AK/SK'].includes(auth) && await row('认证方式').isVisible()) await choose('认证方式', auth);
    for (const [label, value] of Object.entries(target.select || {})) await choose(label, value);
    if (user) await field(accessKey ? 'Access Key' : '账号', user);
    for (const [label, value] of Object.entries(target.fields || {})) await field(label, value);
    if (password) {
      stage = '填写密码';
      await form.locator('input[type=password]:visible').first().fill(password);
    }
    stage = '等待测试连接响应';
    record('connect-click', {id});
    const isConnect = request => request.method() === 'POST'
      && new URL(request.url()).pathname === '/api/entry/datasource/connectDs';
    page.on('request', request => {
      if (isConnect(request)) record('connect-request', {id});
    });
    const [response] = await Promise.all([
      page.waitForResponse(r => isConnect(r.request()), {timeout:65000}),
      tools.getByRole('button',{name:'测试连接'}).click()
    ]);
    const body = await response.json();
    const ok = response.ok() && body.success === true && body.data?.success === true;
    const version = String(body.data?.version || '').match(/\b\d+\.\d+(?:\.\d+){0,3}\b/)?.[0];
    record('connect-result',{id, http:response.status(), success:ok, version:ok ? version : undefined});
    if (!ok) {
      stage = category(body.data?.message || body.msg);
      throw Error();
    }
    stage = '核对测试连接成功提示';
    const toast = page.getByText('测试连接成功',{exact:true}).first();
    await toast.waitFor();
    await proofOfConnection(toast);
  } catch {
    // Never include filled fields, endpoint details, or raw server errors in evidence.
    throw Error(type + ' 实库检查失败，' + stage);
  }
}

module.exports = { connections, connect };
