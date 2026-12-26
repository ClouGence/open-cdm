'use strict';
const assert = require('node:assert/strict');
const {randomBytes} = require('node:crypto');
const {execute} = require('./live-query.cjs');

function plan(type, table) {
  const special = ['Redis','Valkey','MongoDB','Kafka','ElasticSearch','OpenSearch','Etcd','IoTDB','GreptimeDB'].includes(type);
  return require(special ? './special-plans.cjs' : './sql-plans.cjs').plan(type,table);
}

async function run(ctx, action) {
  const {type,page,target,requireState,lookup,record,id} = ctx;
  const table = 'cdm_probe_' + randomBytes(8).toString('hex');
  const mysql = type === 'MySQL';
  const instanceName = mysql ? 'codex_mysql' : table;
  const path = mysql ? ['codex_lab'] : target?.namespace;
  const sql = plan(type, table);
  if (mysql) {
    await ctx.open('/sql');
  } else {
    await requireState(target?.allowWrites === true, type + ' 未配置可写隔离测试库');
    await requireState(Array.isArray(path) && path.length <= 2 && path.every(s => typeof s === 'string' && s.trim()),
      '需要明确工作台 namespace');
    await requireState(path.length > 0 || ['Kafka','ElasticSearch','OpenSearch','Etcd'].includes(type),
      '该类型需要指定目标数据库或 Schema');
    if (type === 'IoTDB') {
      await requireState(path[0] === 'TREE' && path[1] === 'root.cdmops', '需要 TREE 模型隔离库 root.cdmops');
    }
    await action(ctx);
    await page.locator('.add-ds-name-input input').fill(instanceName);
    const [res] = await Promise.all([
      page.waitForResponse('**/api/entry/datasource/addDs',{timeout:45000}),
      page.locator('.add-dataSource-actions .primary-action').click()
    ]);
    if (!res.ok() || !(await res.json()).success) throw Error('测试实例注册失败');
    await page.locator('.success-add-title').waitFor();
  }
  const [env,dsId] = lookup(instanceName);
  Object.assign(ctx,{levels:[env,dsId,...path],instanceName,dsId,database:path[0],schema:path[1]});
  for (const [name,reason] of Object.entries(sql.reasons || {})) {
    record('unsupported',{id,name,reason});
  }
  const step = async (name, statement) => {
    record('operation',{id,table,name});
    const rows = await execute(ctx,statement,name === 'read');
    record('operation-complete',{id,name});
    return rows;
  };
  async function read(expected) {
    const rows = await step('read',sql.read);
    const matched = sql.check ? sql.check(rows,expected) :
      rows.length===1 && rows[0].length===1 && String(rows[0][0])===String(expected);
    record('readback',{id,expected,rows:rows.length,matched});
    assert(matched,'回读不符');
  }
  if (sql.create) await step('create',sql.create);
  else await read(0);
  try {
    await step('insert',sql.insert);
    await read(101);
    if (sql.update) {
      await step('update',sql.update);
      await read(202);
    }
    if (sql.remove) {
      await step('remove',sql.remove);
      await read(0);
    }
    await require('./live-ticket.cjs').runTicket({...ctx,sql:sql.ticket});
    await read(303);
  } finally {
    try {
      await step('drop',sql.drop);
    } catch (error) {
      record('cleanup-failed',{id,table});
      throw Error('测试对象清理失败 ' + table + ' ' + error.message);
    }
  }
}
module.exports = {run, plan};
