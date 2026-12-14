'use strict';
const assert = require('node:assert/strict');
const { execFile } = require('node:child_process');
const { promisify } = require('node:util');
const { once } = require('node:events');
const { WebSocket } = require('ws');
const exec = promisify(execFile);
const port = Number(process.env.PORT || 3000);
const base = `http://127.0.0.1:${port}`;
const wsBase = `ws://127.0.0.1:${port}`;
const auth = { Authorization: `Bearer ${process.env.AGENT_TOKEN}`, 'Content-Type': 'application/json' };
async function cmd(id, action) {
  const res = await fetch(`${base}/cmd`, { method: 'POST', headers: auth, body: JSON.stringify({ id, action, params: {} }) });
  return { status: res.status, body: await res.json() };
}
async function main() {
  assert.equal((await fetch(`${base}/status`, { headers: { Authorization: 'Bearer bad-token' } })).status, 401);
  assert.equal((await fetch(`${base}/cmd`, { method: 'POST', headers: { Authorization: 'Bearer bad-token' }, body: '{}' })).status, 401);
  console.log('Bad agent tokens: GET /status and POST /cmd -> 401');
  assert.equal((await fetch(`${base}/tools`)).status, 401);
  assert.equal((await fetch(`${base}/tools`, { headers: { Authorization: 'Bearer bad-token' } })).status, 401);
  const toolsResponse = await fetch(`${base}/tools`, { headers: auth });
  assert.equal(toolsResponse.status, 200);
  const tools = await toolsResponse.json();
  assert.equal(tools.ok, true);
  const expectedTools = 'ping observe act notifications notif_action sms_send sms_list call_log call device_info open_url open_app screenshot tap_text find_nodes describe_node wait screen_hash diff_screen long_press drag pinch scroll press_key clipboard_read clipboard_write get_apps current_app speak speak_stop mic_record mic_stop mic_status mic_fetch screen_record_start screen_record_stop events events_stream files_list files_search files_count file_get file_put file_delete location torch volume media alarm timer notify_reply search_contacts send_intent broadcast health'.split(' ');
  assert.deepEqual(tools.tools, expectedTools);
  console.log(`GET /tools: missing/bad token -> 401; authenticated -> 200, ${tools.tools.length} tools`);
  for (const body of [{}, { path: '/' }, { action: '' }]) {
    const response = await fetch(`${base}/cmd`, { method: 'POST', headers: auth, body: JSON.stringify(body) });
    assert.equal(response.status, 400);
    assert.match((await response.json()).error, /action/);
  }
  console.log('Missing action/path -> clear 400');
  const bad = new WebSocket(`${wsBase}/phone?token=bad`);
  const [code] = await once(bad, 'close');
  assert.equal(code, 4401);
  console.log('Bad device token: WS close 4401');
  for (const [path, method] of [['/phone_messages', 'GET'], ['/agent_message', 'POST']]) {
    assert.equal((await fetch(`${base}${path}`, { method })).status, 401);
  }
  console.log('New endpoints without token -> 401');
  for (const [path, method] of [['/health', 'GET'], ['/history', 'GET'], ['/approval?id=x', 'GET'], ['/event', 'POST'], ['/approval_request', 'POST']]) {
    assert.equal((await fetch(`${base}${path}`, { method })).status, 401);
    assert.equal((await fetch(`${base}${path}`, { method, headers: { Authorization: 'Bearer bad-token' } })).status, 401);
  }
  console.log('v9 endpoints (/health /history /approval /event /approval_request) without/bad token -> 401');

  // v6 TTS proxy: auth + validation paths only (no live monica.im dependency).
  // Both agent and device tokens are accepted; an absent/bad token is 401.
  assert.equal((await fetch(`${base}/tts`, { method: 'POST' })).status, 401);
  assert.equal((await fetch(`${base}/tts/status`)).status, 401);
  const deviceAuth = { Authorization: ['Bearer', process.env.DEVICE_TOKEN].join(' '), 'Content-Type': 'application/json' };
  for (const body of [{}, { text: '' }, { text: '   ' }, { text: 42 }]) {
    const response = await fetch(`${base}/tts`, { method: 'POST', headers: deviceAuth, body: JSON.stringify(body) });
    assert.equal(response.status, 400);
  }
  const ttsStatus = await (await fetch(`${base}/tts/status`, { headers: auth })).json();
  assert.equal(ttsStatus.ok, true);
  for (const field of ['cacheEntries', 'queued', 'lastError', 'lastVoice', 'lastHttpCode']) {
    assert.ok(field in ttsStatus, `tts/status missing ${field}`);
  }
  assert.equal(typeof ttsStatus.cacheEntries, 'number');
  assert.equal(typeof ttsStatus.queued, 'number');
  console.log('POST /tts (auth/validation) + GET /tts/status diagnostics verified');

  const phone = new WebSocket(`${wsBase}/phone?token=${process.env.DEVICE_TOKEN}`);
  await once(phone, 'open');
  const pushes = [];
  const events = [];
  phone.on('message', raw => {
    const msg = JSON.parse(raw);
    if (msg.action === 'hermes_message') { pushes.push(msg); return; }
    if (msg.action === 'hermes_event') { events.push(msg); return; }
    assert.deepEqual(msg.params, {});
    if (msg.action === 'typed_collision') {
      phone.send(JSON.stringify({ type: 'phone_message', id: msg.id, text: 'not a response', ts: new Date().toISOString(), ok: true }));
    }
    if (msg.action === 'timeout' || msg.action === 'mic_fetch') return;
    if (msg.action === 'screenshot') {
      phone.send(JSON.stringify({ id: msg.id, ok: true, result: 'x'.repeat(5 * 1024 * 1024) }));
      return;
    }
    if (msg.action === 'error') phone.send(JSON.stringify({ id: msg.id, ok: false, error: 'fake device error' }));
    else phone.send(JSON.stringify({ id: msg.id, ok: true, result: { uptime_ms: 12345, battery_pct: 87, device: 'Fake test phone' } }));
  });
  const sent = await fetch(`${base}/agent_message`, { method: 'POST', headers: auth, body: JSON.stringify({ text: 'hello phone' }) });
  assert.equal(sent.status, 200);
  assert.deepEqual(await sent.json(), { ok: true });
  for (let i = 0; i < 50 && !pushes.length; i++) await new Promise(resolve => setTimeout(resolve, 10));
  assert.equal(pushes.length, 1);
  assert.equal(pushes[0].params.text, 'hello phone');
  assert.ok(Number.isFinite(Date.parse(pushes[0].params.ts)));
  assert.equal(pushes[0].id, undefined);
  console.log('POST /agent_message -> hermes_message push, 200 without ack');
  const before = await (await fetch(`${base}/phone_messages`, { headers: auth })).json();
  const ts = new Date().toISOString();
  for (let i = 1; i <= 205; i++) phone.send(JSON.stringify({ type: 'phone_message', id: `phone-${i}`, text: `message ${i}`, ts }));
  let inbox;
  for (let i = 0; i < 100; i++) {
    inbox = await (await fetch(`${base}/phone_messages`, { headers: auth })).json();
    if (inbox.latest === before.latest + 205) break;
    await new Promise(resolve => setTimeout(resolve, 10));
  }
  assert.equal(inbox.ok, true);
  assert.equal(inbox.messages.length, 200);
  assert.equal(inbox.latest, before.latest + 205);
  assert.deepEqual(inbox.messages[0], { seq: before.latest + 6, id: 'phone-6', text: 'message 6', ts });
  const page = await (await fetch(`${base}/phone_messages?after=${inbox.latest - 2}`, { headers: auth })).json();
  assert.deepEqual(page.messages.map(msg => msg.id), ['phone-204', 'phone-205']);
  assert.equal(page.latest, inbox.latest);
  assert.deepEqual((await (await fetch(`${base}/phone_messages?after=${inbox.latest}`, { headers: auth })).json()).messages, []);
  assert.equal((await fetch(`${base}/phone_messages?after=bad`, { headers: auth })).status, 400);
  const collision = await cmd('typed-collision', 'typed_collision');
  assert.equal(collision.body.result.uptime_ms, 12345);
  console.log('Phone-message ring capacity 200, monotonic seq, after-pagination and typed command-ID collision verified');
  const other = new WebSocket(`${wsBase}/phone?token=${process.env.DEVICE_TOKEN}`);
  assert.equal((await once(other, 'close'))[0], 4409);
  console.log('Single phone slot: second authenticated phone rejected (4409)');
  const { stdout } = await exec('curl', ['--silent', '--show-error', '--fail-with-body', `${base}/cmd`, '-H', `Authorization: Bearer ${process.env.AGENT_TOKEN}`, '-H', 'Content-Type: application/json', '--data', JSON.stringify({ id: 'test-ping-1', action: 'ping', params: {} })]);
  assert.deepEqual(JSON.parse(stdout), { ok: true, id: 'test-ping-1', result: { uptime_ms: 12345, battery_pct: 87, device: 'Fake test phone' } });
  console.log('curl POST /cmd round-trip: ' + stdout);
  const status = await (await fetch(`${base}/status`, { headers: auth })).json();
  assert.equal(status.phone_connected, true);
  assert.equal(status.device_name, 'Fake test phone');
  console.log('Connected /status: ' + JSON.stringify(status));
  assert.equal((await cmd('error-test', 'error')).body.error, 'fake device error');
  for (const body of [{ action: 'ping', params: {} }, { path: '/ping' }, { id: 0, path: 'ping' }]) {
    const response = await fetch(`${base}/cmd`, { method: 'POST', headers: auth, body: JSON.stringify(body) });
    assert.equal(response.status, 200);
    const result = await response.json();
    assert.equal(result.ok, true);
    if (body.id === undefined) assert.match(result.id, /^[0-9a-f-]{36}$/);
    else assert.equal(result.id, body.id);
  }
  console.log('Action/path styles, generated IDs and numeric ID round-trip verified');
  const large = await cmd('large-screenshot', 'screenshot');
  assert.equal(large.status, 200);
  assert.equal(large.body.result.length, 5 * 1024 * 1024);
  console.log('5MiB screenshot WS response accepted (above previous 4MiB limit)');
  const heavyStarted = Date.now();
  const heavyPromise = cmd('heavy-timeout-test', 'mic_fetch').then(result => ({ result, elapsed: Date.now() - heavyStarted }));
  const started = Date.now();
  const result = await cmd('timeout-test', 'timeout');
  assert.equal(result.status, 504);
  assert.equal(result.body.ok, false);
  assert.ok(Date.now() - started >= 29500);
  console.log('30s timeout verified: ' + JSON.stringify(result));
  const heavy = await heavyPromise;
  assert.equal(heavy.result.status, 504);
  assert.equal(heavy.result.body.ok, false);
  assert.equal(heavy.result.body.error, 'Command timed out after 90s');
  assert.ok(heavy.elapsed >= 89500);
  console.log('90s heavy timeout verified: ' + JSON.stringify(heavy.result));
  // ---- v9: /event push, approval round-trip, /history, /health (phone connected) ----
  const waitFor = async (fn, ms = 3000) => {
    const end = Date.now() + ms;
    while (Date.now() < end) {
      const v = await fn();
      if (v) return v;
      await new Promise(resolve => setTimeout(resolve, 10));
    }
    throw new Error('waitFor timeout');
  };
  const postEvent = async body => {
    const res = await fetch(`${base}/event`, { method: 'POST', headers: auth, body: JSON.stringify(body) });
    return { status: res.status, body: await res.json() };
  };
  const getApproval = async id => (await fetch(`${base}/approval?id=${encodeURIComponent(id)}`, { headers: auth })).json();

  assert.deepEqual(await postEvent({ kind: 'tool_step', id: 'step-1', tool: 'ping', label: 'Pinging phone', status: 'running', detail: '{}' }), { status: 200, body: { ok: true } });
  const stepRunning = await waitFor(() => events.find(e => e.params.kind === 'tool_step' && e.params.id === 'step-1' && e.params.status === 'running'));
  assert.equal(stepRunning.action, 'hermes_event');
  assert.equal(stepRunning.params.label, 'Pinging phone');
  assert.deepEqual(await postEvent({ kind: 'tool_step', id: 'step-1', tool: 'ping', label: 'Ran ping', status: 'done' }), { status: 200, body: { ok: true } });
  await waitFor(() => events.find(e => e.params.kind === 'tool_step' && e.params.id === 'step-1' && e.params.status === 'done'));
  await postEvent({ kind: 'stream', id: 'bubble-1', text: 'Hel', done: false });
  await postEvent({ kind: 'stream', id: 'bubble-1', text: 'lo', done: true });
  const streamFinal = await waitFor(() => events.find(e => e.params.kind === 'stream' && e.params.id === 'bubble-1' && e.params.done === true));
  assert.equal(streamFinal.params.text, 'lo');
  assert.equal(events.filter(e => e.params.kind === 'stream' && e.params.id === 'bubble-1').length, 2);
  assert.equal((await postEvent({ kind: 'bogus', id: 'x' })).status, 400);
  assert.equal((await postEvent({ kind: 'tool_step', status: 'running' })).status, 400);
  assert.equal((await postEvent({ kind: 'tool_step', id: 'x', status: 'weird' })).status, 400);
  assert.equal((await postEvent({ kind: 'stream', id: 'x', text: 42 })).status, 400);
  console.log('POST /event: tool_step running/done + stream chunks pushed as hermes_event; invalid bodies -> 400');

  const apReq = await fetch(`${base}/approval_request`, { method: 'POST', headers: auth, body: JSON.stringify({ id: 'ap-1', title: 'Send SMS?', detail: 'to +919****3210', command: 'sms_send to=+919****3210 body="hi"' }) });
  assert.equal(apReq.status, 200);
  assert.deepEqual(await apReq.json(), { ok: true, id: 'ap-1' });
  const apPush = await waitFor(() => events.find(e => e.params.kind === 'approval_request' && e.params.id === 'ap-1'));
  assert.equal(apPush.action, 'hermes_event');
  assert.equal(apPush.params.title, 'Send SMS?');
  assert.equal(apPush.params.command, 'sms_send to=+919****3210 body="hi"');
  assert.deepEqual(await getApproval('ap-1'), { ok: true, decided: false, allowed: null });
  phone.send(JSON.stringify({ type: 'approval_response', id: 'ap-1', allowed: true }));
  assert.deepEqual(await waitFor(async () => { const d = await getApproval('ap-1'); return d.decided ? d : null; }), { ok: true, decided: true, allowed: true });
  phone.send(JSON.stringify({ type: 'approval_response', id: 'ap-1', allowed: false }));
  await new Promise(resolve => setTimeout(resolve, 100));
  assert.deepEqual(await getApproval('ap-1'), { ok: true, decided: true, allowed: true });
  const ap2 = await fetch(`${base}/approval_request`, { method: 'POST', headers: auth, body: JSON.stringify({ id: 'ap-2', title: 'Delete file?', command: 'file_delete path=/sdcard/x' }) });
  assert.equal(ap2.status, 200);
  await waitFor(() => events.find(e => e.params.kind === 'approval_request' && e.params.id === 'ap-2'));
  phone.send(JSON.stringify({ type: 'approval_response', id: 'ap-2', allowed: false }));
  assert.deepEqual(await waitFor(async () => { const d = await getApproval('ap-2'); return d.decided ? d : null; }), { ok: true, decided: true, allowed: false });
  const apAuto = await (await fetch(`${base}/approval_request`, { method: 'POST', headers: auth, body: JSON.stringify({ title: 'Auto id?' }) })).json();
  assert.equal(apAuto.ok, true);
  assert.match(apAuto.id, /^[0-9a-f-]{36}$/);
  await waitFor(() => events.find(e => e.params.kind === 'approval_request' && e.params.id === apAuto.id));
  assert.equal((await fetch(`${base}/approval_request`, { method: 'POST', headers: auth, body: JSON.stringify({ id: 'ap-1', title: 'dup' }) })).status, 409);
  assert.equal((await fetch(`${base}/approval_request`, { method: 'POST', headers: auth, body: JSON.stringify({}) })).status, 400);
  assert.equal((await fetch(`${base}/approval?id=nope`, { headers: auth })).status, 404);
  assert.equal((await fetch(`${base}/approval`, { headers: auth })).status, 400);
  console.log('Approval round-trip: push -> pending poll -> WS approval_response -> decided (allow + deny, first decision wins); 409/404/400');

  const hist = await (await fetch(`${base}/history?limit=500`, { headers: auth })).json();
  assert.equal(hist.ok, true);
  assert.ok(hist.total <= 500);
  assert.equal(hist.messages.length, hist.total);
  assert.ok(hist.messages.some(m => m.role === 'agent' && m.text === 'hello phone'));
  assert.ok(hist.messages.some(m => m.role === 'phone' && m.id === 'phone-205'));
  const idxAgent = hist.messages.findIndex(m => m.role === 'agent' && m.text === 'hello phone');
  const idxPhone = hist.messages.findIndex(m => m.role === 'phone' && m.id === 'phone-1');
  assert.ok(idxAgent >= 0 && idxPhone > idxAgent);
  const tail = await (await fetch(`${base}/history?limit=3`, { headers: auth })).json();
  assert.deepEqual(tail.messages.map(m => m.id), ['phone-204', 'phone-205', 'typed-collision']);
  if (process.env.HISTORY_FILE) {
    const { readFile } = require('node:fs/promises');
    const lines = (await readFile(process.env.HISTORY_FILE, 'utf8')).split('\n').filter(l => l.trim()).map(l => JSON.parse(l));
    assert.deepEqual(lines.slice(-500), hist.messages);
  }
  console.log(`GET /history: ${hist.total} messages (phone+agent), limit/order/persisted jsonl verified`);

  const health = await (await fetch(`${base}/health`, { headers: auth })).json();
  assert.equal(health.ok, true);
  assert.equal(health.phone_connected, true);
  assert.equal(typeof health.uptime_s, 'number');
  assert.ok(health.cmd_count > 0);
  assert.equal(typeof health.tts_cache, 'number');
  assert.equal(health.approvals_pending, 1); // only the auto-id approval is undecided
  console.log('GET /health: ' + JSON.stringify(health));

  const disconnected = once(phone, 'close');
  phone.close();
  await disconnected;
  assert.equal((await cmd('offline-test', 'ping')).status, 503);
  assert.equal((await fetch(`${base}/agent_message`, { method: 'POST', headers: auth, body: JSON.stringify({ text: 'offline' }) })).status, 503);
  assert.equal((await postEvent({ kind: 'tool_step', id: 'off', status: 'running' })).status, 503);
  assert.equal((await fetch(`${base}/approval_request`, { method: 'POST', headers: auth, body: JSON.stringify({ id: 'ap-off', title: 'offline?' }) })).status, 503);
  const healthOff = await (await fetch(`${base}/health`, { headers: auth })).json();
  assert.equal(healthOff.ok, true);
  assert.equal(healthOff.phone_connected, false);
  assert.deepEqual(await getApproval('ap-1'), { ok: true, decided: true, allowed: true });
  assert.equal((await fetch(`${base}/history?limit=1`, { headers: auth })).status, 200);
  console.log('Phone disconnected: /cmd /agent_message /event /approval_request -> 503; /health /history /approval still serve; all tests passed');
}
main().catch(err => { console.error(err); process.exit(1); });
