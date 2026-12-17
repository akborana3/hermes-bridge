'use strict';
const { WebSocket } = require('ws');
const BASE = 'http://127.0.0.1:3111';
const AGENT = 'agent-test-token'.repeat(3);
const DEVICE = 'device-test-token'.repeat(3);

async function call(path, opts = {}) {
  const res = await fetch(BASE + path, {
    ...opts,
    headers: { Authorization: `Bearer ${AGENT}`, 'Content-Type': 'application/json', ...(opts.headers || {}) },
  });
  const text = await res.text();
  let body; try { body = JSON.parse(text); } catch { body = text; }
  return { status: res.status, body };
}

(async () => {
  const status0 = await call('/status');
  console.log('status(no phone):', status0.status, status0.body.phone_connected, 'v' + status0.body.version);

  const ws = new WebSocket(`ws://127.0.0.1:3111/phone`, {headers:{Authorization:'Bearer '+DEVICE}});
  await new Promise((resolve, reject) => { ws.on('open', resolve); ws.on('error', reject); });
  ws.on('message', raw => {
    const m = JSON.parse(raw.toString());
    if (m.action === 'cancel') return;
    ws.send(JSON.stringify({ id: m.id, ok: true, result: { echo: m.action, params: m.params } }));
  });

  const status1 = await call('/status');
  console.log('status(phone):', status1.body.phone_connected, 'pending', status1.body.pending);

  const cmd = await call('/cmd', { method: 'POST', body: JSON.stringify({ id: 'c1', action: 'ping', params: {} }) });
  console.log('cmd:', cmd.status, JSON.stringify(cmd.body));

  const big = 'x'.repeat(2 * 1024 * 1024);
  const put = await call('/cmd', { method: 'POST', body: JSON.stringify({ id: 'c2', action: 'file_put', params: { path: 'a.txt', data: big } }) });
  console.log('large cmd 2MB:', put.status, put.body.ok);

  const ap = await call('/event', { method: 'POST', body: JSON.stringify({ kind: 'approval_request', id: 'a1', title: 'Allow?', command: 'rm -rf x' }) });
  console.log('approval push:', ap.status);
  const apq = await call('/approval?id=a1');
  console.log('approval query:', apq.body.decided, apq.body.allowed);

  const cancel = await call('/cancel', { method: 'POST', body: JSON.stringify({ id: 'nope' }) });
  console.log('cancel unknown:', cancel.status);

  const hist = await call('/history?limit=5');
  console.log('history total:', hist.body.total);

  const health = await call('/health');
  console.log('health:', health.body.version, health.body.pending);

  ws.close();
})().catch(e => { console.error('FAIL', e); process.exit(1); });
