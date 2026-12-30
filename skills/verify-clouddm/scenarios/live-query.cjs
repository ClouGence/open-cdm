'use strict';

const {randomUUID} = require('node:crypto');

// Exercise the same session and WS_REQ_QUERY contract as the workbench. A new
// session for each operation makes an uncommitted write fail the next read.
async function execute({page, levels}, sql, expectResult) {
  const base = new URL('/api/entry/query/', page.url());
  async function post(action, data) {
    const res = await page.request.post(new URL(action,base).href, {data, timeout:30000});
    if (!res.ok()) throw Error(action + ' HTTP ' + res.status());
    const body = await res.json();
    if (body.success !== true) throw Error(action + ' 未成功');
    return body.data;
  }
  const {sessionId} = await post('createSession', {levels, initAutoCommit:true, initIsolation:'DEFAULT'});
  if (!sessionId) throw Error('未建立工作台会话');
  try {
    const query = {sessionId, levels, queryString:sql, requestId:randomUUID(), queryType:'RequestQuery',
      rdbAutoCommit:true, rdbReadOnly:false, rdbIsolation:'DEFAULT', receiveMode:'PAGE_FULL',
      basicCodeLine:1, basicCodeColumn:1, force:false, queryArgs:[]};
    const result = await page.evaluate(object => new Promise(resolve => {
      const url = new URL('/api/entry/ws/channel?locale=zh-CN',location.href);
      url.protocol = location.protocol === 'https:' ? 'wss:' : 'ws:';
      const ws = new WebSocket(url);
      const rows = [];
      let resultSet = false;
      const timer = setTimeout(() => finish('工作台请求超时'),30000);
      function finish(error) {
        clearTimeout(timer);
        ws.onclose = null;
        ws.close();
        resolve({error,rows,resultSet});
      }
      ws.onclose = () => finish('工作台连接中断');
      let sent = false;
      ws.onmessage = event => {
        const {type,object:msg} = JSON.parse(event.data);
        if (!sent && type==='WS_SYS_STATUS' && msg.serviceReady) {
          sent = true;
          ws.send(JSON.stringify({type:'WS_REQ_QUERY',object}));
        }
        if (!msg || msg.requestId !== object.requestId) return;
        if (msg.resultType==='RuleCheck') return finish('工作台规则未通过');
        if (msg.resultType==='CancelDone') return finish('工作台执行取消');
        if (msg.resultType==='Message') {
          const error = msg.entities?.find(x => x.level==='Error');
          if (error) {
            const details = String(error.message);
            const code = details.match(/\b(?:ORA-\d+|SQLSTATE[ :=]+\w{5}|[A-Z_]{4,}_(?:ERROR|MISMATCH|UNSUPPORTED)|[A-Z_]*SCOPE_[A-Z_]+)\b/i)?.[0];
            return finish(/privilege|denied|permission|权限/i.test(details) ? '工作台权限不足' :
              '工作台执行失败' + (code ? ' ' + code : ''));
          }
        }
        if (msg.resultType==='ResultSetMeta') resultSet = true;
        if (msg.resultType==='ResultSet') {
          resultSet = true;
          for (const row of msg.rowSet || []) rows.push((row.data || row.row).map(cell => cell?.value));
        }
        if (msg.resultType==='Done') finish(null);
      };
    }),query);
    if (result.error) throw Error(result.error);
    if (expectResult && !result.resultSet) throw Error('回读没有返回结果集');
    return result.rows;
  } finally {
    await post('closeSession',{sessionId:[sessionId]});
  }
}

module.exports = {execute};
