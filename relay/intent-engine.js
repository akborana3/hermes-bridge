'use strict';
const APPS = {
  whatsapp: 'com.whatsapp', wa: 'com.whatsapp',
  telegram: 'org.telegram.messenger', tg: 'org.telegram.messenger',
  instagram: 'com.instagram.android', ig: 'com.instagram.android',
  chrome: 'com.android.chrome', browser: 'com.android.chrome',
  youtube: 'com.google.android.youtube', gmail: 'com.google.android.gm',
  maps: 'com.google.android.apps.maps', camera: 'com.android.camera2',
  settings: 'com.android.settings', gallery: 'com.google.android.apps.photos',
  photos: 'com.google.android.apps.photos', facebook: 'com.facebook.katana',
  twitter: 'com.twitter.android', x: 'com.twitter.android',
};
const norm = s => String(s || '').replace(/[.,!?]+$/g, '').trim();
const stripApp = s => norm(s.replace(/\s+(?:on|via|using|in|inside)\s+(?:the\s+)?(?:whatsapp|wa|telegram|tg|instagram|ig|messenger)\s*$/i, ''));

function parseTask(input) {
  const t = norm(input);
  if (!t) return null;
  if (/^\/(help|tools|schedule)\b/i.test(t)) return { action: 'command', command: t };
  const st = t.match(/\b(?:open|show|khol|kholo)\s+(?:settings|setting)\s+(wifi|wi-fi|bluetooth|display|sound|battery|accessibility|notifications)\b/i);
  if (st) return { app: null, target: `${st[1].toLowerCase().replace('-', '')}_settings`, action: 'open_settings' };
  const open = t.match(/\b(?:open|launch|start|khol|kholo)\s+(?:the\s+)?([\w.]+)/i);
  let app = open?.[1]?.toLowerCase().replace(/[^a-z0-9.]/g, '') || null;
  if (!app) app = Object.keys(APPS).sort((a,b)=>b.length-a.length).find(k => new RegExp(`\\b${k}\\b`, 'i').test(t)) || null;
  if (!app || !APPS[app]) return null;

  const video = /\b(video\s*call|videocall)\b/i.test(t);
  const call = video || /\b(voice\s*call|call|dial|phone|ring)\b/i.test(t);
  const send = /\b(send|write|message|text|bhej|likh)\b/i.test(t);
  const search = t.match(/\b(?:search|find|look\s+for|dhundo|dhoond\w*|khojo|khoj\w*)\s+(?:for\s+)?(?:the\s+)?["']?(.+?)["']?(?=\s+(?:and|then|aur|phir|send|write|message|call|video|voice)\b|$)/i);
  let contact = search?.[1] ? stripApp(search[1]) : null;
  if (!contact && (call || send)) {
    const m = t.match(/\b(?:call|dial|message|text|send|video\s*call|voice\s*call)\s+(?:to\s+)?["']?(.+?)["']?(?:\s+(?:on|via|using)\s+(?:the\s+)?(?:whatsapp|wa|telegram|tg|instagram|ig))?$/i);
    if (m) contact = stripApp(m[1]);
  }
  if (call) return { app, contact, action: video ? 'video_call' : 'voice_call' };
  if (send) {
    const quoted = [...t.matchAll(/["']([^"']{1,1000})["']/g)].map(x => x[1]);
    const message = quoted.at(-1) || norm((t.match(/\b(?:saying|that|text|message)\s+(.+)$/i) || [])[1] || '');
    return { app, contact, action: 'send_message', message };
  }
  if (contact) return { app, contact, action: 'open_chat' };
  if (open) return { app, action: 'open_app' };
  return null;
}
module.exports = { parseTask, APPS };
