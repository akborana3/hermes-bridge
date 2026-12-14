'use strict';
// Dedicated listeners allow each phone to keep its own relay URL and token.
// Bind these ports to loopback and terminate TLS at the reverse proxy.
const fs = require('node:fs');
const path = require('node:path');
const { fork } = require('node:child_process');

function profiles(users, root) {
  if (!Array.isArray(users) || !users.length) throw Error('Expected an array of users');
  const seen = new Set();
  return users.map(({ id, port, device, agent, voice = {} }) => {
    if (typeof id !== 'string' || !/^[a-z0-9_-]{1,48}$/.test(id) ||
        !Number.isInteger(port) || port < 1024 || port > 65535 ||
        ![agent,device].every(s => typeof s === 'string' && /^[a-zA-Z0-9_-]{32,128}$/.test(s))) {
      throw Error('Invalid user, port or credentials');
    }
    for (const v of [id,port,device,agent]) {
      if (seen.has(v)) throw Error('Duplicate user, port or credential');
      seen.add(v);
    }
    const dir = path.join(root,id);
    const settings = Object.fromEntries(Object.entries(voice).filter(([key]) =>
      ['TWILIO_SID','TWILIO_TOKEN','TWILIO_FROM','VOICE_ALLOW','VOICE_ORIGIN','VOICE_MODEL','VOICE_API','VOICE_KEY'].includes(key)));
    return { ...settings, PORT: String(port), BIND_HOST:'127.0.0.1',
      DEVICE_TOKEN:device, AGENT_TOKEN:agent, STATE_DIR:dir,
      HISTORY_FILE:path.join(dir,'history.jsonl'), SCHEDULE_FILE:path.join(dir,'schedules.json') };
  });
}

if (require.main === module) {
  const config = fs.readFileSync(process.env.USERS_FILE || 'users.private.json','utf8');
  const children = [];
  let closing = false;
  function close(code) {
    if (closing) return;
    closing = true;
    process.exitCode = code;
    for (const child of children) child.kill('SIGTERM');
  }
  for (const env of profiles(JSON.parse(config), path.resolve(process.env.STATE_DIR || 'private-state'))) {
    fs.mkdirSync(env.STATE_DIR,{recursive:true,mode:0o700});
    const child = fork(path.join(__dirname,'server.js'),[],{env:{PATH:process.env.PATH,...env}});
    children.push(child);
    child.once('exit',()=>close(1));
    child.once('error',()=>close(1));
  }
  process.once('SIGINT',()=>close(0));
  process.once('SIGTERM',()=>close(0));
}
module.exports={ profiles };
