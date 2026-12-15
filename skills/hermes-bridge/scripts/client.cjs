'use strict';
const {parseEnv,promisify} = require('node:util');
const {readFileSync} = require('node:fs');
const execFile = promisify(require('node:child_process').execFile);
const delay = require('node:timers/promises').setTimeout;

function client(config) {
  const port=Number(config.PORT||3000);
  if (!Number.isInteger(port)||port<1||port>65535||!config.AGENT_TOKEN) throw Error("Invalid local config");
  return async (path,body) => {
    const res=await fetch('http://127.0.0.1:'+port+path,{
      method:body?'POST':'GET',redirect:'error',signal:AbortSignal.timeout(15000),
      headers:{Authorization:'Bearer '+config.AGENT_TOKEN,'Content-Type':'application/json'},
      body:body?JSON.stringify(body):undefined
    });
    if(!res.ok) throw Error('Local relay HTTP '+res.status);
    return res.json();
  };
}

async function reply(text) {
  const input='Respond conversationally to the paired phone owner. This connection is text-only. Do not claim phone actions. For phone actions suggest Direct mode.\n'+text.slice(0,6000);
  const {stdout}=await execFile('hermes',['chat','--quiet','--toolsets','clarify','--query',input],{
    timeout:90000,maxBuffer:262144,cwd:require('node:os').homedir(),
    env:{HOME:process.env.HOME,PATH:process.env.PATH,LANG:process.env.LANG||'en_US.UTF-8'}
  });
  if (!stdout.trim()) throw Error('No model reply');
  return stdout.trim().slice(0,6000);
}

async function main(op) {
  const api=client(parseEnv(readFileSync('tokens.env','utf8')));
  const status=await api('/status');
  if(op==='status') return console.log('Relay online. Phone connected:',!!status.phone_connected);
  if(op==='ping') {
    if(!status.phone_connected) throw Error('Phone offline');
    const result=await api('/cmd',{action:'ping',params:{}});
    if(!result.ok) throw Error('Phone ping failed');
    return console.log('Phone answered ping');
  }
  if(op!=='listen') throw Error('Unknown mode');
  // Do not replay old conversations on startup. A relay restart resets its counter.
  let cursor=(await api('/phone_messages?after=0')).latest;
  console.log('Listening for new owner chat messages');
  for(;;) {
    await delay(1500);
    try {
      const batch=await api('/phone_messages?after='+cursor);
      if(batch.latest<cursor) {cursor=0;continue}
      for(const item of batch.messages) {
        if(item.seq<=cursor) continue;
        cursor=item.seq;
        if(!item.text?.trim()) continue;
        let answer;
        try {answer=await reply(item.text)}
        catch {answer='Hermes CLI did not return a reply. Check your model and CLI configuration.'}
        await api('/agent_message',{text:answer});
      }
    } catch { console.error('Relay unavailable. No automatic resend.');await delay(5000); }
  }
}
if(require.main===module) main(process.argv[2]).catch(e=>{console.error(e.message);process.exitCode=1});
module.exports={client,reply};
