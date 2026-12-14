'use strict';
const assert = require('node:assert/strict');
const { parseTask } = require('./intent-engine');

const cases = [
  ['Call Deep Roommate on WhatsApp', { app: 'whatsapp', contact: 'Deep Roommate', action: 'voice_call' }],
  ['video call Deep roommate on WhatsApp', { app: 'whatsapp', contact: 'Deep roommate', action: 'video_call' }],
  ['Open Telegram, search Testing Userbot group, send "hello"', { app: 'telegram', contact: 'Testing Userbot group', action: 'send_message', message: 'hello' }],
  ['Open Settings WiFi', { app: null, target: 'wifi_settings', action: 'open_settings' }],
];
for (const [input, expected] of cases) assert.deepEqual(parseTask(input), expected, input);
assert.equal(parseTask('Hi'), null);
assert.deepEqual(parseTask('Video call Deep roommate on WhatsApp'), { app: 'whatsapp', contact: 'Deep roommate', action: 'video_call' });
assert.deepEqual(parseTask('Call Deep Roommate on WhatsApp'), { app: 'whatsapp', contact: 'Deep Roommate', action: 'voice_call' });
console.log(`ok ${cases.length + 4} agent intent parser cases`);
assert.deepEqual(parseTask('Open WhatsApp and search Deep Roommate and call him video call'), { app: 'whatsapp', contact: 'Deep Roommate', action: 'video_call' });
