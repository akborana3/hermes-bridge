'use strict';
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const { timingSafeEqual, randomUUID, createHash } = require('node:crypto');

// Discovery only: unknown actions still pass through for forward compatibility.
const TOOLS = Object.freeze([
  'map_search', 'calendar_draft', 'agenda', 'ping', 'observe', 'act', 'notifications', 'notif_action', 'sms_send', 'sms_list',
  'call_log', 'call', 'device_info', 'open_url', 'open_app', 'screenshot', 'tap_text',
  'find_nodes', 'describe_node', 'wait', 'screen_hash', 'diff_screen', 'long_press',
  'drag', 'pinch', 'scroll', 'press_key', 'clipboard_read', 'clipboard_write',
  'get_apps', 'current_app', 'speak', 'speak_stop', 'mic_record', 'mic_stop',
  'mic_status', 'mic_fetch', 'screen_record_start', 'screen_record_stop', 'events',
  'events_stream', 'files_list', 'files_search', 'files_count', 'file_get',
  'file_put', 'file_delete', 'location', 'torch', 'volume', 'media', 'alarm',
  'timer', 'notify_reply', 'search_contacts', 'send_intent', 'broadcast', 'health',
  'schedule_list', 'schedule_create', 'schedule_pause', 'schedule_resume', 'schedule_delete', 'schedule_run',
]);
const HEAVY_ACTIONS = new Set([
  'screenshot', 'mic_fetch', 'screen_record_start', 'screen_record_stop', 'file_get', 'file_put',
]);
const { WebSocketServer, WebSocket } = require('ws');
const { ScheduleStore } = require('./schedule-store');

process.umask(0o077);
const VERSION = '2.1.0';
const voice = require('./voice').voice(process.env);
const SCHEDULE_FILE = process.env.SCHEDULE_FILE || path.join(__dirname, 'schedules.json');
const schedules = new ScheduleStore(SCHEDULE_FILE);
let scheduleRunner = null;
const { AGENT_TOKEN, DEVICE_TOKEN } = process.env;
if (AGENT_TOKEN === DEVICE_TOKEN ||
    ![AGENT_TOKEN,DEVICE_TOKEN].every(v => typeof v==='string' && /^[!-~]{32,256}$/.test(v))) {
  throw Error('Use two separate random agent and device tokens (32–256 printable characters, no spaces).');
}
const PORT = Number(process.env.PORT || 3000);
const BIND_HOST = process.env.BIND_HOST || '127.0.0.1';
if (!Number.isInteger(PORT) || PORT<1 || PORT>65535) throw Error('Invalid relay port');
let phone = null;
let deviceName = null;
let lastSeen = null;
let cmdCount = 0;
const pending = new Map();
const phoneMessages = [];
let latestSeq = 0;
const wss = new WebSocketServer({ noServer: true, maxPayload: 24 * 1024 * 1024 });

// ---------------------------------------------------------------------------
// v9: approvals (in-memory Map) + persisted chat history (history.jsonl, cap 500).
// ---------------------------------------------------------------------------
const APPROVALS_MAX = 200;
const approvals = new Map(); // id -> {id,title,detail,command,decided,allowed,ts}
const HISTORY_FILE = process.env.HISTORY_FILE || path.join(__dirname, 'history.jsonl');
const HISTORY_CAP = 500;
const history = [];
let historyFileLines = 0;

function rewriteHistory() {
  try {
    const temp=HISTORY_FILE+'.tmp';
    fs.writeFileSync(temp, history.map(e => JSON.stringify(e)).join('\n') + (history.length ? '\n' : ''), {mode:0o600});
    fs.renameSync(temp,HISTORY_FILE);
    historyFileLines = history.length;
  } catch (err) {
    console.warn(`${new Date().toISOString()} history rewrite failed: ${err.message}`);
  }
}
function appendHistory(entry) {
  history.push(entry);
  if (history.length > HISTORY_CAP) history.shift();
  try {
    fs.appendFileSync(HISTORY_FILE, JSON.stringify(entry) + '\n');
    historyFileLines++;
    // Let the file grow a little past the cap before compacting (cheap amortized trim).
    if (historyFileLines > HISTORY_CAP + 100) rewriteHistory();
  } catch (err) {
    console.warn(`${new Date().toISOString()} history append failed: ${err.message}`);
  }
}
try {
  fs.chmodSync(HISTORY_FILE,0o600);
  const lines = fs.readFileSync(HISTORY_FILE, 'utf8').split('\n').filter(l => l.trim());
  for (const line of lines.slice(-HISTORY_CAP)) {
    try {
      const e = JSON.parse(line);
      if (e && typeof e.text === 'string' && (e.role === 'phone' || e.role === 'agent')) history.push(e);
    } catch (_) {}
  }
  historyFileLines = lines.length;
  if (historyFileLines > HISTORY_CAP) rewriteHistory();
} catch (err) {
  if (err.code !== 'ENOENT') console.error(`${new Date().toISOString()} history load failed: ${err.message}`);
}

function phoneOnline() {
  return !!phone && phone.readyState === WebSocket.OPEN;
}
function validId(id) {
  return (typeof id === 'string' && id.length > 0) || (typeof id === 'number' && Number.isFinite(id));
}
function str(v) {
  return typeof v === 'string' ? v : '';
}
function registerApproval(params) {
  approvals.set(params.id, {
    id: params.id, title: params.title, detail: str(params.detail), command: str(params.command),
    decided: false, allowed: null, ts: new Date().toISOString(),
  });
  if (approvals.size > APPROVALS_MAX) {
    let victim = null;
    for (const [k, v] of approvals) if (v.decided) { victim = k; break; }
    if (victim === null) victim = approvals.keys().next().value;
    approvals.delete(victim);
  }
}
/** Push a WS payload to the phone; HTTP response is sent from the send callback. */
function pushToPhone(payload, res, okBody) {
  if (!phoneOnline()) return json(res, 503, { ok: false, error: 'Phone not connected' });
  phone.send(JSON.stringify(payload), err => {
    if (err) return json(res, 502, { ok: false, error: 'Phone send failed' });
    json(res, 200, okBody);
  });
}

// ---------------------------------------------------------------------------
// v6: server-side TTS proxy. monica.im is called from THIS host (one serialized
// request at a time), rate-limit responses are retried with backoff, and MP3
// bytes are cached on disk keyed by sha256(text+voice).
// ---------------------------------------------------------------------------
const TTS_ENDPOINT = 'https://monica.im/api/audio/speech';
const TTS_CACHE_DIR = path.join(process.env.STATE_DIR || __dirname, 'tts-cache');
const TTS_CACHE_MAX_FILES = 100;
const TTS_MAX_CHARS = 450;
const TTS_DEFAULT_VOICE = 'af_heart';
const TTS_RETRY_DELAYS_MS = [1500, 3000, 6000]; // max 3 retries after first try
const TTS_MAX_ATTEMPTS = TTS_RETRY_DELAYS_MS.length + 1;

let ttsCacheEntries = 0;
let ttsQueued = 0;
let ttsLastError = '';
let ttsLastVoice = '';
let ttsLastHttpCode = -1;
let ttsChain = Promise.resolve();

try {
  fs.mkdirSync(TTS_CACHE_DIR, { recursive: true });
  ttsCacheEntries = fs.readdirSync(TTS_CACHE_DIR).filter(f => f.endsWith('.mp3')).length;
} catch (err) {
  console.error(`${new Date().toISOString()} TTS cache init failed: ${err.message}`);
}

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));

/** Keep at most 100 MP3 files; evict least-recently-modified first. */
function trimTtsCache() {
  try {
    const files = fs.readdirSync(TTS_CACHE_DIR).filter(f => f.endsWith('.mp3')).map(f => {
      const p = path.join(TTS_CACHE_DIR, f);
      let mtime = 0;
      try { mtime = fs.statSync(p).mtimeMs; } catch (_) {}
      return { p, mtime };
    }).sort((a, b) => a.mtime - b.mtime);
    while (files.length > TTS_CACHE_MAX_FILES) {
      const oldest = files.shift();
      try { fs.unlinkSync(oldest.p); } catch (_) {}
    }
    ttsCacheEntries = Math.max(0, files.length);
  } catch (_) {}
}

/** monica.im rate limits either as HTTP 429 or HTTP 200 + JSON {"code":429}. */
function isRateLimit(code, ctype, buf) {
  if (code === 429) return true;
  const looksJson = (ctype || '').toLowerCase().includes('json') || (buf.length && buf[0] === 0x7b);
  if (!looksJson) return false;
  try {
    const obj = JSON.parse(buf.toString('utf8'));
    return !!obj && (obj.code === 429 || obj.code === '429');
  } catch (_) {
    return false;
  }
}

/** One monica.im request; throws tagged errors so the caller can retry. */
async function monicaOnce(text, voice) {
  const payload = JSON.stringify({ input: text, model: 'elevenlabs', voice_id: voice });
  let res;
  try {
    res = await fetch(TTS_ENDPOINT, {
      method: 'POST',
      headers: {
        'User-Agent': 'Mozilla/5.0',
        'Content-Type': 'application/json',
        'Content-Length': Buffer.byteLength(payload),
      },
      body: payload,
      signal: AbortSignal.timeout(45000),
    });
  } catch (err) {
    throw new Error(`monica.im network error: ${err.message || 'unknown'}`);
  }
  const ctype = res.headers.get('content-type') || '';
  let buf;
  try {
    buf = Buffer.from(await res.arrayBuffer());
  } catch (err) {
    try { await res.body?.cancel(); } catch (_) {}
    throw new Error(`monica.im read failed: ${err.message || 'unknown'}`);
  }
  ttsLastHttpCode = res.status;
  ttsLastVoice = voice;
  const preview = buf.length ? buf.toString('utf8').slice(0, 160).replace(/\s+/g, ' ').trim() : '';
  if (isRateLimit(res.status, ctype, buf)) {
    const err = new Error(`rate limited by voice service (HTTP ${res.status})`);
    err.rateLimited = true;
    err.preview = preview;
    throw err;
  }
  if (res.status < 200 || res.status >= 300) {
    throw new Error(`monica.im HTTP ${res.status}: ${preview}`);
  }
  if (!buf.length) throw new Error('monica.im returned empty audio');
  const audioMagic = buf[0] === 0x49 && buf[1] === 0x44 && buf[2] === 0x33; // ID3
  const mpegMagic = buf[0] === 0xff;
  if (!/audio|mpeg|octet-stream/i.test(ctype) && !audioMagic && !mpegMagic) {
    throw new Error(`unexpected monica.im content-type '${ctype}': ${preview}`);
  }
  return buf;
}

/** Retry rate-limit / transient failures with 1.5s, 3s, 6s backoff. */
async function synthesize(text, voice) {
  for (let attempt = 1; attempt <= TTS_MAX_ATTEMPTS; attempt++) {
    try {
      return await monicaOnce(text, voice);
    } catch (err) {
      ttsLastError = err.message;
      const retryable = err.rateLimited || /network error|read failed|timed out|timeout/i.test(err.message);
      if (retryable && attempt < TTS_MAX_ATTEMPTS) {
        const delay = TTS_RETRY_DELAYS_MS[attempt - 1];
        console.warn(`${new Date().toISOString()} TTS retry ${attempt}/${TTS_RETRY_DELAYS_MS.length} in ${delay}ms: ${err.message}`);
        await sleep(delay);
        continue;
      }
      throw err;
    }
  }
  throw new Error('TTS attempts exhausted');
}

/** Serialize all outgoing synthesis through a max-1-concurrency promise queue. */
function enqueueTts(task) {
  const run = ttsChain.then(task, task);
  ttsChain = run.then(() => {}, () => {}); // swallow: next task always runs
  ttsQueued++;
  const done = () => { ttsQueued--; };
  run.then(done, done);
  return run;
}

function ttsCachePath(key) {
  return path.join(TTS_CACHE_DIR, `${key}.mp3`);
}

/** Read + parse a JSON request body; sends the error response and returns null. */
async function readJsonBody(req, res, limit = 1024 * 1024) {
  let size = 0;
  const chunks = [];
  try {
    for await (const chunk of req) {
      size += chunk.length;
      if (size > limit) {
        json(res, 413, { ok: false, error: 'Request body too large' });
        req.resume();
        return null;
      }
      chunks.push(chunk);
    }
  } catch (_) {
    json(res, 400, { ok: false, error: 'Invalid JSON' });
    return null;
  }
  try {
    const result=JSON.parse(Buffer.concat(chunks).toString('utf8'));
    if (!result || typeof result!=='object' || Array.isArray(result)) {
      json(res,400,{ok:false,error:'Expected a JSON object'});
      return null;
    }
    return result;
  } catch (_) {
    json(res, 400, { ok: false, error: 'Invalid JSON' });
    return null;
  }
}

function audioResponse(res, buf, cacheStatus) {
  res.writeHead(200, {
    'Content-Type': 'audio/mpeg',
    'Content-Length': buf.length,
    'Cache-Control': 'no-store',
    'X-TTS-Cache': cacheStatus,
  });
  res.end(buf);
}

function equal(actual, expected) {
  if (typeof actual !== 'string') return false;
  const a = Buffer.from(actual), b = Buffer.from(expected);
  return a.length === b.length && timingSafeEqual(a, b);
}
function json(res, status, data) {
  if (res.destroyed || res.writableEnded) return;
  res.writeHead(status, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' });
  res.end(JSON.stringify(data));
}
// Stop the relay wait immediately. A phone might already have dispatched the action.
function requestCancel(id) {
  const active = pending.get(id)?.socket;
  if (active === phone && phoneOnline()) {
    active.send(JSON.stringify({ id, action: 'cancel', params: {} }), () => {});
  }
}
function finish(id, status, data) {
  const entry = pending.get(id);
  if (!entry) return;
  pending.delete(id);
  clearTimeout(entry.timer);
  json(entry.res, status, data);
}
const server = http.createServer((req, res) => {
  route(req,res).catch(() => {
    if (!res.headersSent) json(res,500,{ok:false,error:'Relay request failed'});
    else res.destroy();
  });
});
server.requestTimeout=60_000;
server.headersTimeout=15_000;
async function route(req,res) {
  let url;
  try { url=new URL(req.url,'http://localhost'); }
  catch { return json(res,400,{ok:false,error:'Invalid request path'}); }
  const isTtsEndpoint = url.pathname === '/tts' || url.pathname === '/tts/status';
  const agentAuth = equal(req.headers.authorization, `Bearer ${AGENT_TOKEN}`);
  // v6: the phone calls /tts with its DEVICE_TOKEN; existing endpoints stay agent-only.
  const ttsAuth = equal(req.headers.authorization, `Bearer ${DEVICE_TOKEN}`);
  if (url.pathname === '/inbox' || url.pathname.startsWith('/inbox/')) return json(res,410,{ok:false});
  if (req.method === 'POST' && url.pathname.startsWith('/voice/turn/')) {
    try {
      let data = '';
      req.setEncoding('utf8');
      for await (const chunk of req) {
        data += chunk;
        if (data.length > 16384) return json(res,413,{ok:false});
      }
      const response = await voice.turn(req.url,new URLSearchParams(data),req.headers['x-twilio-signature']);
      if (!response) return json(res,403,{ok:false});
      res.writeHead(200,{'Content-Type':'text/xml'});
      return res.end(response);
    } catch { return json(res,400,{ok:false}); }
  }
  if (ttsAuth && req.method === 'POST' && url.pathname === '/voice/start') {
    const body = await readJsonBody(req,res,4096);
    if (body === null) return;
    try { return json(res,202,await voice.start(body)); }
    catch { return json(res,400,{ok:false,error:'Voice unavailable or destination rejected'}); }
  }
  const phoneEndpoint = isTtsEndpoint || ['/schedules','/schedule_tool'].includes(url.pathname);
  if (!agentAuth && !(phoneEndpoint && ttsAuth)) {
    res.setHeader('WWW-Authenticate', 'Bearer');
    return json(res, 401, { ok: false, error: 'Unauthorized' });
  }

  if (req.method === 'GET' && url.pathname === '/tts/status') {
    return json(res, 200, {
      ok: true,
      cacheEntries: ttsCacheEntries,
      queued: ttsQueued,
      lastError: ttsLastError,
      lastVoice: ttsLastVoice,
      lastHttpCode: ttsLastHttpCode,
    });
  }

  if (req.method === 'POST' && url.pathname === '/tts') {
    const body = await readJsonBody(req, res);
    if (body === null) return;
    if (!body || Array.isArray(body) || typeof body !== 'object' ||
        typeof body.text !== 'string' || !body.text.trim()) {
      return json(res, 400, { ok: false, error: 'Missing or invalid text' });
    }
    const text = body.text.length > TTS_MAX_CHARS ? body.text.slice(0, TTS_MAX_CHARS) : body.text;
    const voice = typeof body.voice === 'string' && body.voice.trim()
      ? body.voice.trim() : TTS_DEFAULT_VOICE;
    ttsLastVoice = voice;
    const key = createHash('sha256').update(`${text}\u0000${voice}`).digest('hex');
    const file = ttsCachePath(key);

    try {
      const cached = await fs.promises.readFile(file);
      if (cached.length) return audioResponse(res, cached, 'HIT');
    } catch (_) {}

    try {
      const result = await enqueueTts(async () => {
        // Re-check inside the serialized queue to collapse concurrent misses.
        try {
          const hit = await fs.promises.readFile(file);
          if (hit.length) return { buf: hit, cache: 'HIT' };
        } catch (_) {}
        const buf = await synthesize(text, voice);
        try {
          await fs.promises.writeFile(file, buf);
          trimTtsCache();
        } catch (err) {
          console.warn(`${new Date().toISOString()} TTS cache write failed: ${err.message}`);
        }
        return { buf, cache: 'MISS' };
      });
      if (res.destroyed || res.writableEnded) return;
      return audioResponse(res, result.buf, result.cache);
    } catch (err) {
      ttsLastError = err.message || String(err);
      console.warn(`${new Date().toISOString()} TTS failed: ${ttsLastError}`);
      return json(res, 502, { ok: false, error: 'TTS upstream failed', detail: ttsLastError });
    }
  }

  if (req.method === 'GET' && url.pathname === '/tools') {
    return json(res, 200, { ok: true, tools: TOOLS });
  }
  if (req.method === 'GET' && url.pathname === '/schedules') {
    return json(res, 200, { ok: true, schedules: schedules.list() });
  }
  if (req.method === 'POST' && url.pathname === '/schedules') {
    const body = await readJsonBody(req, res);
    if (body === null) return;
    try { return json(res, 201, { ok: true, schedule: schedules.create(body) }); }
    catch (e) { return json(res, 400, { ok: false, error: e.message }); }
  }
  if (req.method === 'POST' && url.pathname === '/schedule_tool') {
    const body = await readJsonBody(req, res);
    if (body === null) return;
    if (!body || typeof body !== 'object' || Array.isArray(body)) return json(res, 400, { ok: false, error: 'expected object body' });
    const action = String(body.action || '');
    if (!['schedule_list', 'schedule_create', 'schedule_pause', 'schedule_resume', 'schedule_delete', 'schedule_run'].includes(action)) return json(res, 400, { ok: false, error: 'unknown schedule action' });
    if (action !== 'schedule_list' && (!body.params || typeof body.params !== 'object' || Array.isArray(body.params))) return json(res, 400, { ok: false, error: 'params object required' });
    try {
      if (action === 'schedule_list') return json(res, 200, { ok: true, schedules: schedules.list() });
      if (action === 'schedule_create') return json(res, 201, { ok: true, schedule: schedules.create(body.params) });
      const p = body.params;
      if (!/^[a-zA-Z0-9-]+$/.test(String(p.id || ''))) return json(res, 400, { ok: false, error: 'valid schedule id required' });
      if (action === 'schedule_delete') { const ok = schedules.delete(p.id); return json(res, ok ? 200 : 404, { ok }); }
      if (action === 'schedule_pause') return json(res, 200, { ok: true, schedule: schedules.pause(p.id) });
      if (action === 'schedule_resume') return json(res, 200, { ok: true, schedule: schedules.resume(p.id) });
      if (action === 'schedule_run') {
        const job = schedules.list().find(j => j.id === p.id);
        if (!job) return json(res, 404, { ok: false, error: 'schedule not found' });
        if (!phoneOnline()) return json(res, 503, { ok: false, error: 'Phone not connected' });
        const ts = new Date().toISOString();
        return pushToPhone({ action: 'hermes_message', params: { text: `[Scheduled task: ${job.name}] ${job.prompt}`, schedule_id: job.id, ts } }, res, { ok: true, queued: true, schedule_id: job.id });
      }
    } catch (e) { return json(res, 400, { ok: false, error: e.message }); }
  }
  if (req.method === 'POST' && /^\/schedules\/[a-zA-Z0-9-]+\/(pause|resume|delete|run)$/.test(url.pathname)) {
    const [, id, op] = url.pathname.match(/^\/schedules\/([a-zA-Z0-9-]+)\/(pause|resume|delete|run)$/);
    try {
      if (op === 'delete') { const ok = schedules.delete(id); return json(res, ok ? 200 : 404, { ok }); }
      if (op === 'pause') return json(res, 200, { ok: true, schedule: schedules.pause(id) });
      if (op === 'resume') return json(res, 200, { ok: true, schedule: schedules.resume(id) });
      if (op === 'run') {
        const job = schedules.list().find(j => j.id === id);
        if (!job) return json(res, 404, { ok: false, error: 'schedule not found' });
        if (!phoneOnline()) return json(res, 503, { ok: false, error: 'Phone not connected' });
        const ts = new Date().toISOString();
        const push = { action: 'hermes_message', params: { text: `[Scheduled task: ${job.name}] ${job.prompt}`, schedule_id: job.id, ts } };
        return pushToPhone(push, res, { ok: true, queued: true, schedule_id: id });
      }
    } catch (e) { return json(res, 404, { ok: false, error: e.message }); }
  }

  if (req.method === 'GET' && url.pathname === '/status') {
    return json(res, 200, {
      ok: true,
      version: VERSION,
      phone_connected: phoneOnline(),
      device_name: deviceName,
      last_seen: lastSeen,
      last_seen_age_s: lastSeen ? Math.round((Date.now() - Date.parse(lastSeen)) / 1000) : null,
      cmd_count: cmdCount,
      pending: pending.size,
      uptime_s: Math.floor(process.uptime()),
    });
  }
  if (req.method === 'GET' && url.pathname === '/health') {
    let approvalsPending = 0;
    for (const a of approvals.values()) if (!a.decided) approvalsPending++;
    return json(res, 200, {
      ok: true,
      version: VERSION,
      phone_connected: phoneOnline(),
      uptime_s: Math.floor(process.uptime()),
      cmd_count: cmdCount,
      pending: pending.size,
      tts_cache: ttsCacheEntries,
      approvals_pending: approvalsPending,
    });
  }
  if (req.method === 'GET' && url.pathname === '/history') {
    let limit = Number(url.searchParams.get('limit') ?? 50);
    if (!Number.isFinite(limit)) limit = 50;
    limit = Math.max(1, Math.min(HISTORY_CAP, Math.floor(limit)));
    return json(res, 200, { ok: true, messages: history.slice(-limit), total: history.length });
  }
  if (req.method === 'GET' && url.pathname === '/approval') {
    const id = url.searchParams.get('id');
    if (!id) return json(res, 400, { ok: false, error: 'Missing id query parameter' });
    const a = approvals.get(id);
    if (!a) return json(res, 404, { ok: false, error: 'Unknown approval id' });
    return json(res, 200, { ok: true, decided: a.decided, allowed: a.allowed });
  }
  if (req.method === 'GET' && url.pathname === '/phone_messages') {
    const after = Number(url.searchParams.get('after') ?? 0);
    if (!Number.isSafeInteger(after) || after < 0) {
      return json(res, 400, { ok: false, error: 'after must be a non-negative integer seq' });
    }
    return json(res, 200, { ok: true, messages: phoneMessages.filter(msg => msg.seq > after), latest: latestSeq });
  }
  if (req.method === 'POST' && (url.pathname === '/event' || url.pathname === '/approval_request')) {
    const body = await readJsonBody(req, res);
    if (body === null) return;
    if (!body || Array.isArray(body) || typeof body !== 'object') {
      return json(res, 400, { ok: false, error: 'Expected a JSON object' });
    }
    if (url.pathname === '/approval_request') {
      const id = body.id === undefined ? randomUUID() : body.id;
      if (typeof id !== 'string' || !id.length) {
        return json(res, 400, { ok: false, error: 'id must be a non-empty string' });
      }
      if (typeof body.title !== 'string' || !body.title.trim()) {
        return json(res, 400, { ok: false, error: 'Missing or invalid title' });
      }
      if (approvals.has(id)) return json(res, 409, { ok: false, error: 'Approval id already exists' });
      if (!phoneOnline()) return json(res, 503, { ok: false, error: 'Phone not connected' });
      const params = { kind: 'approval_request', id, title: body.title, detail: str(body.detail), command: str(body.command) };
      registerApproval(params);
      return pushToPhone({ action: 'hermes_event', params }, res, { ok: true, id });
    }
    // POST /event: body is the params object (a {params:{...}} wrapper is also accepted).
    const params = (body.params && typeof body.params === 'object' && !Array.isArray(body.params) &&
      typeof body.params.kind === 'string') ? body.params : body;
    const kind = params.kind;
    if (kind === 'progress') {
      if (typeof params.id !== 'string' || !phoneMessages.some(msg=>msg.id===params.id) ||
          !['thinking','working'].includes(params.status)) return json(res,400,{ok:false,error:'Invalid turn status'});
      return pushToPhone({action:'hermes_event',params:{kind,id:params.id,status:params.status}},res,{ok:true});
    }
    if (!['tool_step', 'stream', 'approval_request'].includes(kind)) {
      return json(res, 400, { ok: false, error: 'kind must be tool_step, stream or approval_request' });
    }
    if (!validId(params.id)) {
      return json(res, 400, { ok: false, error: 'Missing or invalid id' });
    }
    let normalized;
    if (kind === 'tool_step') {
      if (!['running', 'done', 'error'].includes(params.status)) {
        return json(res, 400, { ok: false, error: 'tool_step status must be running, done or error' });
      }
      normalized = { kind, id: params.id, tool: str(params.tool), label: str(params.label), status: params.status, detail: str(params.detail) };
    } else if (kind === 'stream') {
      if (typeof params.text !== 'string') {
        return json(res, 400, { ok: false, error: 'stream text must be a string' });
      }
      normalized = { kind, id: params.id, text: params.text, done: params.done === true };
    } else {
      if (typeof params.id !== 'string') {
        return json(res, 400, { ok: false, error: 'approval_request id must be a string' });
      }
      if (typeof params.title !== 'string' || !params.title.trim()) {
        return json(res, 400, { ok: false, error: 'Missing or invalid title' });
      }
      if (approvals.has(params.id)) return json(res, 409, { ok: false, error: 'Approval id already exists' });
      normalized = { kind, id: params.id, title: params.title, detail: str(params.detail), command: str(params.command) };
    }
    if (!phoneOnline()) return json(res, 503, { ok: false, error: 'Phone not connected' });
    if (kind === 'approval_request') registerApproval(normalized);
    return pushToPhone({ action: 'hermes_event', params: normalized }, res, { ok: true });
  }
  if (req.method === 'POST' && url.pathname === '/cancel') {
    const body = await readJsonBody(req, res);
    if (body === null) return;
    if (!body || !validId(body.id)) return json(res, 400, { ok: false, error: 'Missing or invalid id' });
    if (!pending.has(body.id)) return json(res, 404, { ok: false, error: 'Unknown or already finished id' });
    requestCancel(body.id);
    finish(body.id, 499, { id: body.id, ok: false, error: 'Cancelled by caller' });
    return json(res, 200, { ok: true, id: body.id, status: 'cancel_requested' });
  }
  if (req.method !== 'POST' || !['/cmd', '/agent_message'].includes(url.pathname)) {
    return json(res, 404, { ok: false, error: 'Not found' });
  }
  const body = await readJsonBody(req, res, 20 * 1024 * 1024);
  if (body === null) return;
  if (!body || Array.isArray(body) || typeof body !== 'object') {
    return json(res, 400, { ok: false, error: 'Expected {action, params} or {path, params}; id is optional' });
  }
  if (url.pathname === '/agent_message') {
    if (typeof body.text !== 'string' || !body.text.trim() || body.text.length>65536) {
      return json(res, 400, { ok: false, error: 'Missing or invalid text' });
    }
    if (!phone || phone.readyState !== WebSocket.OPEN) {
      return json(res, 503, { ok: false, error: 'Phone not connected' });
    }
    const push = { action: 'hermes_message', params: { text: body.text, ts: new Date().toISOString() } };
    if (typeof body.reply_to==='string' && validId(body.reply_to)) push.params.reply_to=body.reply_to;
    phone.send(JSON.stringify(push), err => {
      if (err) return json(res, 502, { ok: false, error: 'Phone send failed' });
      appendHistory({ role: 'agent', text: body.text, ts: push.params.ts });
      json(res, 200, { ok: true });
    });
    return;
  }
  // Legacy path callers may use either "ping" or "/ping". Explicit action wins.
  const action = body.action ?? (typeof body.path === 'string' ? body.path.replace(/^\/+|\/+$/g, '') : undefined);
  if (typeof action !== 'string' || !action.trim()) {
    return json(res, 400, { ok: false, error: 'Missing or invalid action: provide action or a non-empty path' });
  }
  if (action === 'cancel') return json(res, 400, { ok: false, error: 'Use POST /cancel with the pending command id' });
  const id = body.id === undefined ? randomUUID() : body.id;
  if (!((typeof id === 'string' && id.length > 0) ||
        (typeof id === 'number' && Number.isFinite(id))) ||
      (body.params !== undefined && (!body.params || Array.isArray(body.params) || typeof body.params !== 'object'))) {
    return json(res, 400, { ok: false, error: 'Expected a non-empty string or finite number id and object params' });
  }
  if (!phone || phone.readyState !== WebSocket.OPEN) {
    return json(res, 503, { id, ok: false, error: 'Phone not connected' });
  }
  if (pending.has(id)) return json(res, 409, { id, ok: false, error: 'Command id already pending' });
  if (pending.size>=32) return json(res,429,{ok:false,error:'Too many pending commands'});
  const socket = phone;
  const requested = Number(body.timeout_ms);
  const timeoutMs = Number.isFinite(requested)
    ? Math.max(1000, Math.min(120000, Math.floor(requested)))
    : (HEAVY_ACTIONS.has(action) ? 90000 : 30000);
  const timer = setTimeout(() => {
    requestCancel(id);
    finish(id, 504, { id, ok: false, error: `Command timed out after ${timeoutMs / 1000}s` });
  }, timeoutMs);
  pending.set(id, { res, timer, socket, action });
  res.on('close', () => {
    if (pending.get(id)?.res === res) {
      requestCancel(id);
      clearTimeout(timer);
      pending.delete(id);
    }
  });
  cmdCount++;
  socket.send(JSON.stringify({ id, action, params: body.params ?? {}, timeout_ms: timeoutMs }), (err) => {
    if (err && pending.get(id)?.res === res) finish(id, 502, { id, ok: false, error: 'Phone send failed' });
  });
}

function disconnect(ws,reason) {
  if(phone===ws) phone=null;
  for (const [id, entry] of pending) {
    if(entry.socket===ws) finish(id,502,{id,ok:false,error:reason});
  }
}
server.on('upgrade', (req, socket, head) => {
  let url;
  try { url = new URL(req.url, 'http://localhost'); } catch { socket.destroy(); return; }
  if (url.pathname !== '/phone') {
    socket.end('HTTP/1.1 404 Not Found\r\nConnection: close\r\nContent-Length: 0\r\n\r\n');
    return;
  }
  // Keep credentials out of proxy access logs and reject before allocating a socket.
  if (url.search || !equal(req.headers.authorization, `Bearer ${DEVICE_TOKEN}`)) {
    socket.end('HTTP/1.1 401 Unauthorized\r\nConnection: close\r\nContent-Length: 0\r\n\r\n');
    return;
  }
  wss.handleUpgrade(req, socket, head, (ws) => {
    // Replace a stale/duplicate phone socket instead of refusing: a client that
    // lost track of an earlier socket must be able to take over on reconnect.
    if (phone) {
      const old = phone;
      disconnect(old,'Phone reconnected. Verify the last action before retrying.');
      try { old.close(4410, 'Replaced by a newer connection'); } catch (_) { try { old.terminate(); } catch (_) {} }
    }
    phone = ws;
    deviceName = null;
    lastSeen = new Date().toISOString();
    ws.alive = true;
    ws.on('pong', () => { if (phone!==ws) return; ws.alive = true; lastSeen = new Date().toISOString(); });
    ws.on('error', () => ws.terminate());
    ws.on('message', (raw, isBinary) => {
      if (phone!==ws) return;
      lastSeen = new Date().toISOString();
      if (isBinary) return;
      let msg;
      try { msg = JSON.parse(raw.toString()); } catch { return; }
      if (!msg || typeof msg !== 'object') return;
      if (msg.type === 'phone_message') {
        if (typeof msg.id !== 'string' || !msg.id || msg.id.length>256 ||
            typeof msg.text !== 'string' || msg.text.length>65536 ||
            !(Number.isFinite(msg.ts) || (typeof msg.ts==='string' && msg.ts.length<=64))) return;
        phoneMessages.push({ seq: ++latestSeq, id: msg.id, text: msg.text, ts: msg.ts });
        if (phoneMessages.length > 200) phoneMessages.shift();
        appendHistory({ role: 'phone', id: msg.id, text: msg.text, ts: msg.ts });
        return;
      }
      if (msg.type === 'approval_response') {
        const a = approvals.get(msg.id);
        if (a && !a.decided && typeof msg.allowed === 'boolean') {
          a.decided = true;
          a.allowed = msg.allowed;
          a.decidedAt = new Date().toISOString();
        }
        return;
      }
      const entry = pending.get(msg.id);
      if (!entry || entry.socket !== ws || typeof msg.ok !== 'boolean') return;
      if (msg.ok) {
        if (entry.action === 'ping' && typeof msg.result?.device === 'string') deviceName = msg.result.device;
        if (entry.action === 'device_info' && typeof msg.result?.model === 'string') deviceName = msg.result.model;
        finish(msg.id, 200, { ok: true, id: msg.id, result: msg.result ?? null });
      } else {
        finish(msg.id, 200, { id: msg.id, ok: false, error: typeof msg.error === 'string' ? msg.error : 'Phone command failed' });
      }
    });
    ws.on('close', () => disconnect(ws,'Phone disconnected'));
  });
});
// Durable scheduler tick. It submits due jobs to the phone as ordinary agent messages.
// Job completion is marked queued; model execution occurs on the existing phone auto-reply service.
scheduleRunner = setInterval(() => {
  if (!phoneOnline()) return;
  for (const job of schedules.due()) {
    const ts = new Date().toISOString();
    const msg = { action: 'hermes_message', params: { text: `[Scheduled task: ${job.name}] ${job.prompt}`, schedule_id: job.id, ts } };
    phone.send(JSON.stringify(msg), err => {
      try { schedules.complete(job.id, err ? 'send_error' : 'queued'); } catch (e) { console.warn('schedule persist:', e.message); }
    });
  }
}, 30000);
const heartbeat = setInterval(() => {
  if (!phone) return;
  if (!phone.alive) { phone.terminate(); return; }
  phone.alive = false;
  phone.ping();
}, 15000);
function shutdown() {
  clearInterval(heartbeat);
  if (scheduleRunner) clearInterval(scheduleRunner);
  for (const [id] of pending) finish(id, 503, { id, ok: false, error: 'Relay shutting down' });
  for (const ws of wss.clients) ws.terminate();
  server.close(() => process.exit(0));
  setTimeout(() => process.exit(0), 2000).unref();
}
process.on('SIGTERM', shutdown);
process.on('SIGINT', shutdown);
server.listen(PORT, BIND_HOST, () => console.log(`${new Date().toISOString()} Hermes bridge listening on ${PORT}`));
