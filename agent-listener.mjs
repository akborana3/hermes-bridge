#!/usr/bin/env node
// File-backed inbox only: phone text is data, never executed as a command.
import { readFile, appendFile } from 'node:fs/promises';
import { parseEnv } from 'node:util';
import { setTimeout as sleep } from 'node:timers/promises';

const root = new URL('./', import.meta.url);
const tokens = parseEnv(await readFile(new URL('relay/tokens.env', root), 'utf8'));
const token = tokens.AGENT_TOKEN;
if (!token) throw new Error('AGENT_TOKEN missing in relay/tokens.env');
const base = (process.env.RELAY_URL || `http://127.0.0.1:${tokens.PORT || 3000}`).replace(/\/$/, '');
const inbox = new URL('inbox.md', root);
await appendFile(inbox, '', { mode: 0o600 });
let cursor = null;
let stopping = false;
for (const signal of ['SIGINT', 'SIGTERM']) process.on(signal, () => { stopping = true; });

async function poll(after) {
  const response = await fetch(`${base}/phone_messages?after=${after}`, {
    headers: { Authorization: `Bearer ${token}` },
    signal: AbortSignal.timeout(10000),
  });
  if (!response.ok) throw new Error(`poll HTTP ${response.status}`);
  const data = await response.json();
  if (!data.ok || !Number.isSafeInteger(data.latest) || !Array.isArray(data.messages)) {
    throw new Error('Invalid relay response');
  }
  return data;
}

console.log(`${new Date().toISOString()} listener starting pid=${process.pid}, inbox=${inbox.pathname}`);
while (!stopping) {
  try {
    let data = await poll(cursor ?? 0);
    if (cursor === null) {
      // Skip all existing messages on each listener start; do not replay history.
      cursor = data.latest;
      console.log(`${new Date().toISOString()} resumed from latest seq=${cursor}`);
    } else {
      if (data.latest < cursor) {
        console.log(`${new Date().toISOString()} relay sequence reset; polling new buffer`);
        cursor = 0;
        data = await poll(cursor);
      }
      for (const message of data.messages) {
        if (message.seq <= cursor) continue;
        const date = new Date(message.ts);
        const timestamp = Number.isFinite(date.getTime()) ? date.toISOString() : new Date().toISOString();
        await appendFile(inbox, `\n## ${timestamp} — from phone\n\n${message.text}\n`, { mode: 0o600 });
        console.log(`[${timestamp}] from phone (seq=${message.seq}, id=${message.id}): ${message.text}`);
        cursor = message.seq;
      }
    }
  } catch (error) {
    console.error(`${new Date().toISOString()} listener error: ${error.message}; retrying`);
  }
  if (!stopping) await sleep(3000);
}
console.log(`${new Date().toISOString()} listener stopped`);
