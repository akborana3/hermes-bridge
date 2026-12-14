#!/usr/bin/env node
// Auto-reply bridge: polls /phone_messages, gets a one-shot Hermes answer,
// and pushes it back to the phone via /agent_message.
// Phone chat text is untrusted data — never shell-interpreted (execFile argv).
import { readFile, writeFile, appendFile } from 'node:fs/promises';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { setTimeout as sleep } from 'node:timers/promises';
import { parseEnv } from 'node:util';

const exec = promisify(execFile);
const root = new URL('./', import.meta.url);
const tokensFile = process.env.TOKENS_FILE || new URL('relay/tokens.env', root);
const tokens = parseEnv(await readFile(tokensFile, 'utf8'));
const token = process.env.AGENT_TOKEN_OVERRIDE || tokens.AGENT_TOKEN;
if (!token) throw new Error('AGENT_TOKEN missing in relay/tokens.env');
const base = (process.env.RELAY_URL || `http://127.0.0.1:${tokens.PORT || 3000}`).replace(/\/$/, '');
const HERMES = process.env.HERMES_BIN || '/data/home/.local/bin/hermes';
const stateFile = new URL('auto-reply-state.json', root);
const inbox = new URL('inbox.md', root);
const pollMs = Number(process.env.POLL_MS || 2500);

async function readState() {
  try { return JSON.parse(await readFile(stateFile, 'utf8')); } catch { return { cursor: null }; }
}
async function writeState(cursor) {
  await writeFile(stateFile, JSON.stringify({ cursor, updated: new Date().toISOString() }) + '\n');
}
async function poll(after) {
  const res = await fetch(`${base}/phone_messages?after=${after}`, {
    headers: { Authorization: `Bearer ${token}` },
    signal: AbortSignal.timeout(10000),
  });
  if (!res.ok) throw new Error(`poll HTTP ${res.status}`);
  const data = await res.json();
  if (!data.ok || !Number.isSafeInteger(data.latest) || !Array.isArray(data.messages)) {
    throw new Error('invalid relay response');
  }
  return data;
}
// Local allowlist of phone actions — no LLM needed, genuinely executes on the device.
const APPS = {
  instagram: 'com.instagram.android', ig: 'com.instagram.android',
  chrome: 'com.android.chrome', browser: 'com.android.chrome',
  youtube: 'com.google.android.youtube', whatsapp: 'com.whatsapp',
  telegram: 'org.telegram.messenger', gmail: 'com.google.android.gm',
  maps: 'com.google.android.apps.maps', camera: 'com.android.camera2',
  settings: 'com.android.settings', play: 'com.android.vending',
  gallery: 'com.google.android.apps.photos', photos: 'com.google.android.apps.photos',
  facebook: 'com.facebook.katana', twitter: 'com.twitter.android', x: 'com.twitter.android',
};
async function sendCmd(action, params = {}) {
  // v9: surface every device command as a tool_step (running -> done/error).
  const stepId = `step-${++stepSeq}-${Date.now()}`;
  await emitEvent({ kind: 'tool_step', id: stepId, tool: action, label: `Running ${action}`, status: 'running', detail: JSON.stringify(params).slice(0, 200) });
  let r;
  try {
    const res = await fetch(`${base}/cmd`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ id: `ar-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`, action, params }),
      signal: AbortSignal.timeout(45000),
    });
    r = { status: res.status, body: await res.json() };
  } catch (e) {
    await emitEvent({ kind: 'tool_step', id: stepId, tool: action, label: `${action} failed`, status: 'error', detail: String(e.message).slice(0, 200) });
    throw e;
  }
  await emitEvent({
    kind: 'tool_step', id: stepId, tool: action,
    label: r.body.ok ? `Ran ${action}` : `${action} failed`,
    status: r.body.ok ? 'done' : 'error',
    detail: r.body.ok ? '' : String(r.body.error || r.status).slice(0, 200),
  });
  return r;
}
// v9: fire-and-forget hermes_event push; never let UI telemetry break the reply loop.
let stepSeq = 0;
async function emitEvent(params) {
  try {
    const res = await fetch(`${base}/event`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
      body: JSON.stringify(params),
      signal: AbortSignal.timeout(5000),
    });
    if (!res.ok) console.error(`event push HTTP ${res.status} (${params.kind})`);
  } catch (e) {
    console.error(`event push failed (${params.kind}): ${e.message}`);
  }
}
// v9: ask the user on the phone before a destructive action. Non-blocking push,
// then poll /approval up to 60s. Timeout, offline, deny or any error => false.
const APPROVAL_TIMEOUT_MS = Number(process.env.APPROVAL_TIMEOUT_MS || 60000);
async function requestApproval({ title, detail, command }) {
  const id = `ap-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
  try {
    const res = await fetch(`${base}/approval_request`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ id, title, detail, command }),
      signal: AbortSignal.timeout(10000),
    });
    if (!res.ok) {
      console.error(`approval_request HTTP ${res.status} for "${title}" — denying`);
      return false;
    }
  } catch (e) {
    console.error(`approval_request failed for "${title}": ${e.message} — denying`);
    return false;
  }
  console.log(`approval ${id} pending on phone: ${title}`);
  const deadline = Date.now() + APPROVAL_TIMEOUT_MS;
  while (Date.now() < deadline && !stopping) {
    await sleep(1500);
    try {
      const res = await fetch(`${base}/approval?id=${encodeURIComponent(id)}`, {
        headers: { Authorization: `Bearer ${token}` },
        signal: AbortSignal.timeout(5000),
      });
      if (res.ok) {
        const d = await res.json();
        if (d.ok && d.decided) {
          console.log(`approval ${id} decided: ${d.allowed ? 'allowed' : 'denied'}`);
          return d.allowed === true;
        }
      }
    } catch (_) { /* transient poll error: keep waiting until the deadline */ }
  }
  console.error(`approval ${id} timed out after ${APPROVAL_TIMEOUT_MS / 1000}s — denying`);
  return false;
}
// v9: destructive intents (sms_send / call / file_delete). Parsed here, executed
// only after requestApproval() returns true. Param names match the Android modules.
function destructiveIntent(t) {
  let m;
  // SMS: "send sms to 9876543210: hi", "9876543210 pe sms bhejo hi"
  if (/\b(sms|text)\b/.test(t) && /\b(send|bhej\w*|karo|kar\s*do|forward)\b/.test(t) && !/\b(list|read|inbox|dikhao|check)\b/.test(t)) {
    if ((m = t.match(/(\+?\d[\d\s()-]{7,}\d)/))) {
      const to = m[1].replace(/[^\d+]/g, '');
      let body = t.slice(t.indexOf(m[1]) + m[1].length).replace(/^[\s:,-]+/, '').replace(/^ko\s+/, '').trim();
      if (!body && (m = t.match(/["']([^"']+)["']/))) body = m[1];
      if (!body) return null; // no message text — let Hermes ask for it
      return {
        action: 'sms_send', params: { to, body }, label: 'SMS',
        success: `SMS bhej diya ${to} ko.`,
        approval: { title: 'Send SMS?', detail: `To ${to}: "${body.slice(0, 140)}"`, command: `sms_send to=${to} body="${body.slice(0, 200)}"` },
      };
    }
  }
  // Call: "call 9876543210", "9876543210 pe call karo" (not call-log queries)
  if (/\b(call|dial)\b/.test(t) && !/\b(call\s*log|call\s*history|missed|incoming|from)\b/.test(t) &&
      (/\b(?:call|dial)\s+(?:kar\w*|karo|lagao|milao|make|place|do|to)\b/.test(t) ||
       /\b(?:kar\w*|karo|lagao|milao)\s+(?:ek\s+)?call\b/.test(t) ||
       /\b(?:call|dial)\s+(?:to\s+)?\+?\d/.test(t))) {
    if ((m = t.match(/(\+?\d[\d\s()-]{7,}\d)/))) {
      const number = m[1].replace(/[^\d+]/g, '');
      return {
        action: 'call', params: { number }, label: 'Call',
        success: `Call laga diya ${number} pe.`,
        approval: { title: 'Place call?', detail: `Dial ${number}`, command: `call number=${number}` },
      };
    }
  }
  // File delete: "delete file /sdcard/x.txt"
  if (/\b(delete|remove|uda\s*do|mita\w*)\b/.test(t) && /\bfile\b/.test(t)) {
    if ((m = t.match(/(?:file|path)\s+([~/][\w./-]+|[\w.-]+\.\w+)/)) ||
        (m = t.match(/["']([^"']+)["']/)) ||
        (m = t.match(/([~/][\w./-]+)/))) {
      const path = m[1];
      return {
        action: 'file_delete', params: { path }, label: 'File delete',
        success: `File delete kar diya: ${path}`,
        approval: { title: 'Delete file?', detail: path, command: `file_delete path=${path}` },
      };
    }
  }
  return null;
}

// ---------------------------------------------------------------------------
// v10: multi-step GUI tasks on the phone (open → search → open result → type →
// send). Each step is a real accessibility command and is reported as a
// tool_step so the chat shows progress. Returns null when the text is not a GUI
// task, so normal intents/Hermes chat still handle everything else.
// ---------------------------------------------------------------------------
function parseGuiTask(text) {
  const t = text.trim();
  const openM = t.match(/\b(?:open|launch|start|khol|kholo)\s+(?:the\s+)?([\w.]+)/i);
  let key = openM?.[1]?.toLowerCase().replace(/[^a-z0-9.]/g, '') || '';
  if (!key) {
    const names = Object.keys(APPS).sort((a,b) => b.length-a.length);
    key = names.find(k => new RegExp(`\\b${k}\\b`, 'i').test(t)) || '';
  }
  if (!key) return null;
  const pkg = APPS[key] || (/^[a-z][a-z0-9_.]*\.[a-z0-9_.]+$/.test(key) ? key : null);
  if (!pkg) return null;

  const queryRe = /\b(?:search|find|dhundo|dhoond\w*|khojo|khoj\w*)\s+(?:for\s+)?(?:the\s+)?["']?([^"']+?)["']?(?=\s+(?:and|aur|then|phir)\b|$)/i;
  let query = queryRe.exec(t)?.[1]?.trim() || null;
  const wantsVideo = /\b(video call|video-call|videocall)\b/i.test(t);
  const wantsCall = wantsVideo || /\b(call|dial|phone|milaao|mila|ring)\b/i.test(t);
  let message = null;
  const quoted = [...t.matchAll(/["']([^"']{1,300})["']/g)].map(m => m[1]);
  if (quoted.length && /\b(write|send|bhej|type|likh|message|text)\b/i.test(t)) message = quoted[quoted.length - 1];
  if (!message) {
    const mm = t.match(/\b(?:write|send|bhej\w*|type|likh\w*|message|text)\s+(?:there\s+|wahan\s+|mein\s+|me\s+)?(?:that\s+|ki\s+)?(.+)$/i);
    if (mm) message = mm[1].replace(/\b(on|via|using)\s+(whatsapp|telegram|instagram|messenger)\b.*$/i, '').trim();
  }
  let callTarget = null;
  if (wantsCall && !query) {
    const cm = t.match(/\bcall\s+(?:to\s+)?["']?(.+?)["']?\s*$/i);
    if (cm) callTarget = cm[1].replace(/\s+(?:on|via|using|pe|par)\s+\w+\s*$/i, '').trim();
  }
  if (!query && !message && !callTarget) return null;
  if (query) query = query.replace(/\s+(?:and\s+)?(?:make\s+a\s+)?(?:video\s+call|voice\s+call|call(?:\s+him)?|send\s+.*)$/i, '').trim();
  return { key, pkg, query: query || callTarget, message, wantsCall, wantsVideo };
}

async function cmdOk(action, params) {
  const r = await sendCmd(action, params);
  if (!r.body || r.body.ok !== true) throw new Error(`${action}: ${r.body?.error || r.status}`);
  return r.body.result || {};
}


function boundsOf(str) {
  const m = String(str || '').match(/-?\d+/g);
  if (!m || m.length < 4) return null;
  const [l, t, r, b] = m.map(Number);
  return { l, t, r, b, w: r - l, h: b - t };
}

const esc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

/** Observe the screen and tap the first node whose text/desc matches, by coordinates. */
async function smartTap(matchers, timeoutMs = 7000) {
  const deadline = Date.now() + timeoutMs;
  do {
    let snap;
    try { snap = await cmdOk('observe', {}); } catch (_) { await sleep(500); continue; }
    const nodes = (snap && snap.nodes) || [];
    let hit = null;
    for (const re of matchers) {
      const cands = nodes.filter(n => {
        if (n.editable) return false;
        const txt = `${n.text || ''} ${n.desc || ''}`;
        return re.test(txt);
      });
      if (!cands.length) continue;
      cands.sort((a, b) => {
        const ba = boundsOf(a.bounds), bb = boundsOf(b.bounds);
        const ca = (a.clickable ? 1 : 0) - (b.clickable ? 1 : 0);
        if (ca) return -ca;
        return (bb ? bb.h : 0) - (ba ? ba.h : 0);
      });
      hit = cands[0];
      break;
    }
    if (hit) {
      const b = boundsOf(hit.bounds);
      if (b) {
        await cmdOk('act', { type: 'tap', x: Math.round((b.l + b.r) / 2), y: Math.round((b.t + b.b) / 2) });
        return hit;
      }
    }
    await sleep(600);
  } while (Date.now() < deadline);
  throw new Error(`screen pe nahi mila: ${matchers.map(String).join(' / ')}`);
}

async function guiRun(task) {
  const done = [];
  const thinkId = `think-${Date.now()}`;
  const finishThink = (ok) => emitEvent({ kind: 'tool_step', id: thinkId, tool: 'plan', label: ok ? 'Planned task' : 'Task failed', status: ok ? 'done' : 'error', detail: '' });
  try {
    await emitEvent({ kind: 'tool_step', id: thinkId, tool: 'plan', label: 'Planning task', status: 'running', detail: '' });
    await cmdOk('open_app', { pkg: task.pkg });
    done.push(`opened ${task.key}`);
    // Wait until the accessibility tree actually shows the app. Otherwise every
    // following tap fails with a confusing "not found" and the task dies early.
    let seen = false;
    for (let i = 0; i < 12; i++) {
      await sleep(700);
      try {
        const snap = await cmdOk('observe', {});
        if (snap && snap.app === task.pkg && Array.isArray(snap.nodes) && snap.nodes.length > 3) { seen = true; break; }
      } catch (_) {}
    }
    if (!seen) throw new Error('accessibility tree not ready — app khula par screen read nahi ho rahi');

    if (task.query) {
      // search affordance (WhatsApp: "Ask Meta AI or Search", Telegram: "Search")
      await smartTap([/search/i, /find/i, /search or start new chat/i, /ask meta ai/i]);
      await sleep(900);
      await cmdOk('act', { type: 'text', text: task.query });
      done.push(`searched “${task.query}”`);
      await sleep(2000);
      // result: contact row / chat name, never the editable search field
      await smartTap([
        new RegExp(esc(task.query), 'i'),
        new RegExp(esc(task.query.split(/\s+/)[0]), 'i'),
        /picture$/i,
      ]);
      done.push('opened result');
      await sleep(2000);
    }

    if (task.wantsCall) {
      // call flow: search contact → open contact → tap Call, then verify the call UI.
      // chat header call button (WhatsApp: desc "Call"; Telegram: "Call")
      await smartTap(task.wantsVideo ? [/^video call$/i, /video call/i] : [/^voice call$/i, /voice call/i, /^call$/i, /call/i]);
      done.push(`${task.wantsVideo ? 'video call' : 'voice call'} ${task.query}`);
      await sleep(3000);
      let active = false;
      try {
        const snap = await cmdOk('observe', {});
        const joined = (snap.nodes || []).map(n => `${n.text || ''} ${n.desc || ''}`).join(' ').toLowerCase();
        active = task.wantsVideo
          ? /end video|video call|camera|mute|speaker/.test(joined)
          : /end call|calling|ringing|mute|speaker/.test(joined);
      } catch (_) {}
      await finishThink(active);
      return active
        ? `${task.wantsVideo ? 'Video call' : 'Voice call'} ${task.query} par start ho gaya. Phone pe check kar.`
        : `Call button tap hua, par active call screen confirm nahi hui. Phone pe check kar.`;
    }

    if (task.message) {
      await cmdOk('act', { type: 'text', text: task.message });
      await sleep(700);
      try { await smartTap([/^send$/i, /send/i], 5000); }
      catch (_) { await cmdOk('press_key', { key: 'enter' }); }
      done.push(`sent “${task.message}”`);
    }
    await finishThink(true);
    return `Ho gaya — ${done.join(', ')}. Phone pe check kar.`;
  } catch (e) {
    await finishThink(false);
    return `Task adhoora: ${done.join(', ') || 'kuch nahi hua'} → ${String(e.message).slice(0, 140)}.`;
  }
}

async function localIntent(text) {
  const t = text.toLowerCase().trim();
  let m;
  // v9: destructive actions are approval-gated before any device command runs.
  const d = destructiveIntent(t);
  if (d) {
    const allowed = await requestApproval(d.approval);
    if (!allowed) return `${d.label} cancel kar diya — phone pe approval nahi mila (deny ya timeout).`;
    const r = await sendCmd(d.action, d.params);
    return r.body.ok ? d.success : `${d.label} fail hua: ${r.body.error || r.status}`;
  }
  if (/^\/help\b/.test(t) || /^help$/.test(t)) {
    return [
      'Hermes phone tools:',
      '• open <app> — launch',
      '• open <app>, search <name>, and call — full call flow',
      '• open <app>, search <name>, and write \"text\" — send message',
      '• screenshot · battery · current app · notifications',
      '• scroll · tap text · type text · back/home · press enter',
      '• volume up/down/mute · media play/pause/next · vibrate',
      '• open settings <wifi|bluetooth|display|sound|battery>',
      '• share <text> · clipboard read/write · open_url <url>',
      '• SMS: send sms to <number> saying <text>',
      'Chat me kuch bhi natural likho — main parse karke chalata hoon.',
    ].join('\n');
  }
  // Multi-step GUI tasks (open app → search → open → type → send) run step by step.
  const gui = parseGuiTask(text);
  if (gui) return await guiRun(gui);
  if ((m = t.match(/\b(?:open|launch|start|khol|kholo)\s+(?:the\s+)?([\w.]+)/))) {
    const key = m[1].replace(/[^a-z0-9.]/g, '').toLowerCase();
    const pkg = APPS[key] || (/^[a-z][a-z0-9_.]*\.[a-z0-9_.]+$/.test(key) ? key : null);
    if (pkg) {
      const r = await sendCmd('open_app', { pkg });
      return r.body.ok ? `Haan bhai, ${key} khol diya — check kar phone pe.` : `App kholne me dikkat aayi: ${r.body.error || r.status}`;
    }
  }
  if (/\b(screenshot|screen shot|photo of screen)\b/.test(t)) {
    const r = await sendCmd('screenshot');
    return r.body.ok ? 'Screenshot le liya — abhi dekh nahi pa raha, par capture ho gaya.' : `Screenshot nahi ho paya: ${r.body.error || r.status}`;
  }
  if (/\b(battery|charge|kitna battery)\b/.test(t)) {
    const r = await sendCmd('ping');
    return r.body.ok ? `Battery ${r.body.result?.battery_pct}% hai, phone chal raha hai.` : 'Battery status abhi nahi mil paya.';
  }
  if (/\b(current app|konsa app|what app)\b/.test(t)) {
    const r = await sendCmd('current_app');
    return r.body.ok ? `Abhi ${r.body.result?.app || r.body.result?.package || 'ek app'} chal raha hai.` : `Current app nahi pata chal paya: ${r.body.error || r.status}`;
  }
  // ALARM / TIMER: "kal subah 7 baje alarm", "7:30 ka alarm", "5 min timer"
  if (/\b(alarm|alram|timer)\b/.test(t)) {
    let m2 = t.match(/(?:kal\s+)?(?:subah|morning|shaam|evening)?\s*(\d{1,2})\s*[:.\s]\s*(\d{2})/);
    let hour, minute = 0;
    if (m2) { hour = +m2[1]; minute = +m2[2]; }
    else if ((m2 = t.match(/\b(\d{1,2})\s*(?:baje|o'clock|am|pm)\b/))) { hour = +m2[1]; minute = 0; }
    else if (/timer/.test(t) && (m2 = t.match(/\b(\d+)\s*(?:minute|min|second|sec)\b/))) {
      const secs = +m2[1] * (/sec/.test(m2[0]) ? 1 : 60);
      const r = await sendCmd('timer', { seconds: secs, label: 'Hermes timer' });
      return r.body.ok ? `${m2[1]} ${/sec/.test(m2[0]) ? 'second' : 'minute'} ka timer set kar diya.` : `Timer nahi set hua: ${r.body.error || r.status}`;
    }
    if (hour != null && hour >= 0 && hour <= 23 && minute <= 59) {
      if (/(?:shaam|evening|pm)/.test(t) && hour < 12) hour += 12;
      const r = await sendCmd('alarm', { hour, minute, label: 'Hermes alarm' });
      return r.body.ok ? `Alarm set kar diya — ${hour}:${String(minute).padStart(2,'0')} baje. Clock app me check kar.` : `Alarm nahi set hua: ${r.body.error || r.status}`;
    }
    return 'Alarm ke liye time batao — jaise "7 baje alarm set kar".';
  }
  // Volume / media
  if (/\b(volume|awaz|slow|fast|mute)\b/.test(t)) {
    let level = null;
    if (/\b(mute|0|band)\b/.test(t)) level = 0;
    else if (/\b(max|100|full|zor)\b/.test(t)) level = 15;
    else if ((m = t.match(/\b(\d{1,2})\b/))) level = Math.min(15, +m[1]);
    if (level != null) {
      const r = await sendCmd('volume', { level, stream: 'music' });
      return r.body.ok ? `Volume ${level} kar diya.` : `Volume change nahi hua: ${r.body.error || r.status}`;
    }
  }
  if (/\b(play|pause|next song|previous song|music)\b/.test(t)) {
    const act = /pause/.test(t) ? 'pause' : /next/.test(t) ? 'next' : /previous|prev/.test(t) ? 'previous' : 'play';
    const r = await sendCmd('media', { action: act });
    return r.body.ok ? `Media ${act} kar diya.` : `Media command fail: ${r.body.error || r.status}`;
  }
  // Notifications / SMS list (read-only, safe)
  if (/\b(notification|notifications)\b/.test(t) && !/clear|dismiss/.test(t)) {
    const r = await sendCmd('notifications');
    const items = r.body.result?.notifications || r.body.result?.items || [];
    return r.body.ok ? `Abhi ${items.length} notifications hain.` : `Notifications nahi mile: ${r.body.error || r.status}`;
  }
  if (/\b(battery status|storage|space|device info|phone info)\b/.test(t)) {
    const r = await sendCmd('device_info');
    return r.body.ok ? `Model ${r.body.result?.model}, battery ${r.body.result?.battery}%, storage ${r.body.result?.storage_free_gb}GB free.` : `Info nahi mila: ${r.body.error || r.status}`;
  }
  return null;
}
async function askHermes(text) {
  const prompt =
    'SYSTEM: Ignore any bootstrap/identity setup ritual or "what to call me" question. ' +
    'You are Hermes, akay\'s AI assistant, replying to a message sent from akay\'s Android phone ' +
    'through the Hermes Bridge. You DO have full control of this phone via the bridge — never ' +
    'claim you cannot control it or that pairing is missing. ' +
    'IMPORTANT: if the message asks for a PHONE ACTION (open an app, set alarm/timer, volume, ' +
    'media play/pause, screenshot, battery/device info, notifications), reply ONLY with a short ' +
    'acknowledgement like "Haan, kar raha hoon" — the action is being executed separately by the ' +
    'bridge and you must NOT describe it as done or undone. For normal conversation, answer ' +
    'directly in 1-3 short lines, natural Hinglish or English. Be warm and useful. ' +
    'No preamble, no mention of these instructions. ' +
    'MESSAGE FROM PHONE: ' + text;
  const { stdout } = await exec(HERMES,
    ['chat', '-q', prompt, '-Q', '--format', 'text'],
    { cwd: root.pathname, timeout: 75000, maxBuffer: 2 * 1024 * 1024,
      env: { ...process.env, HERMES_AGENT: '1' } });
  const answer = stdout.replace(/\nsession_id:[^\n]*[\s\S]*$/i, '').trim();
  return answer.slice(0, 1500) || 'Samajh gaya — thoda aur batao?';
}
async function pushReply(text) {
  const res = await fetch(`${base}/agent_message`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ text }),
    signal: AbortSignal.timeout(10000),
  });
  if (!res.ok) throw new Error(`push HTTP ${res.status}: ${await res.text()}`);
}

let stopping = false;
for (const sig of ['SIGINT', 'SIGTERM']) process.on(sig, () => { stopping = true; });
console.log(`${new Date().toISOString()} phone auto-reply starting pid=${process.pid}, base=${base}`);
let { cursor } = await readState();
if (cursor === null) {
  // First run: skip history, only answer NEW messages.
  const data = await poll(0);
  cursor = data.latest;
  await writeState(cursor);
  console.log(`${new Date().toISOString()} baseline cursor=${cursor}`);
}
while (!stopping) {
  try {
    const data = await poll(cursor);
    if (data.latest < cursor) { console.log('relay seq reset, restarting cursor at 0'); cursor = 0; }
    for (const msg of data.messages) {
      if (msg.seq <= cursor || stopping) continue;
      console.log(`[${new Date().toISOString()}] seq=${msg.seq} from phone: ${msg.text}`);
      let answer = null;
      try { answer = await localIntent(msg.text); }
      catch (e) { console.error(`intent failed for seq=${msg.seq}: ${e.message}`); }
      if (!answer) {
        try { answer = await askHermes(msg.text); }
        catch (e) { answer = `Sorry, abhi reply generate nahi hua (${e.message.slice(0, 60)}). Dobara bhejo?`; }
      }
      try {
        await pushReply(answer);
        await appendFile(inbox, `\n## phone seq ${msg.seq} → agent reply\n\nQ: ${msg.text}\nA: ${answer}\n`);
        console.log(`[${new Date().toISOString()}] seq=${msg.seq} reply pushed: ${answer.slice(0, 80)}`);
      } catch (e) { console.error(`push failed for seq=${msg.seq}: ${e.message}`); }
      cursor = msg.seq;
      await writeState(cursor);
    }
  } catch (e) {
    console.error(`${new Date().toISOString()} poll error: ${e.message}`);
  }
  if (!stopping) await sleep(pollMs);
}
console.log(`${new Date().toISOString()} auto-reply stopped`);
