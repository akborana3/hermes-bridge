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
      method:body?'POST':'GET',redirect:'error',signal:AbortSignal.timeout(path==="/cmd"?95000:15000),
      headers:{Authorization:'Bearer '+config.AGENT_TOKEN,'Content-Type':'application/json'},
      body:body?JSON.stringify(body):undefined
    });
    if(!res.ok) throw Error('Local relay HTTP '+res.status);
    return res.json();
  };
}

async function reply(text) {
  const input='Respond conversationally to the paired phone owner. This is the conversation channel of Hermes Relay. The app routes supported owner commands to phone tools in both modes. Never claim you performed a phone action or that Relay lacks tools. For other phone controls suggest /phone help.\n'+text.slice(0,6000);
  const task=execFile('hermes',['chat','--quiet','--toolsets','clarify','--query-file','-'],{
    timeout:90000,maxBuffer:262144,cwd:require('node:os').homedir(),
    env:{HOME:process.env.HOME,PATH:process.env.PATH,LANG:process.env.LANG||'en_US.UTF-8'}
  });
  task.child.stdin.on('error',()=>{}); // execFile reports spawn and exit failures
  task.child.stdin.end(input);
  const {stdout}=await task;
  if (!stdout.trim()) throw Error('No model reply');
  return stdout.trim().slice(0,6000);
}

// Parse only whole phone-owner messages with a small vocabulary. Never accept
// JSON, command strings or action names from a model or a guest.
function phoneTask(input) {
  const s=input.trim();
  if (!/^\/phone(?:\s|$)/i.test(s)) {
    const timer=/^(?:set (?:a )?)?timer (?:for )?([1-9][0-9]{0,4}) (seconds?|minutes?)[.!]?$/i.exec(s);
    if(timer) return phoneTask('/phone timer '+(+timer[1]*(/^m/i.test(timer[2])?60:1)));
    const light=/^(?:turn )?(?:torch|flashlight) (on|off)[.!]?$/i.exec(s);
    if(light) return phoneTask('/phone torch '+light[1]);
    return null;
  }
  const q=s.slice(6).trim();
  if(/^battery$/i.test(q)) return {action:'health',params:{}};
  if(/^agenda$/i.test(q)) return {action:'agenda',params:{hours:24}};
  let m;
  if((m=/^torch (on|off)$/i.exec(q))) return {action:'torch',params:{enabled:m[1].toLowerCase()==='on'}};
  if((m=/^timer ([1-9][0-9]{0,4})$/i.exec(q)) && +m[1]<=86400)
    return {action:'timer',params:{seconds:+m[1]}};
  if((m=/^open (whatsapp|telegram|instagram|youtube|chrome)$/i.exec(q)))
    return {action:'open_app',params:{pkg:m[1].toLowerCase()}};
  if((m=/^maps (.{1,150})$/i.exec(q))) return {action:'map_search',params:{query:m[1]}};
  return {help:true};
}
async function respond(api,input,chat=reply) {
  const task=phoneTask(input);
  if(!task) return chat(input);
  if(task.help) return 'Try /phone battery, /phone agenda, /phone timer 60, /phone torch on, /phone maps Delhi or /phone open YouTube.';
  let replyData;
  try {
    replyData=await api('/cmd',{...task,timeout_ms:90000});
  } catch {
    return 'No confirmed result. Check the phone and its approval card before retrying.';
  }
  if(!replyData.ok) return 'The phone did not confirm this task.';
  const result=replyData.result||{};
  if(task.action==='health' && Number.isFinite(result.battery_pct)) return 'Battery · '+result.battery_pct+'%';
  if(task.action==='agenda') {
    const list=Array.isArray(result.events)?result.events:null;
    if(!list) return 'Calendar data unavailable.';
    return list.map(e=>new Date(e.start).toLocaleString()+' · '+e.title).join('\n')||'No events returned in the next 24 hours.';
  }
  return 'Android accepted the '+task.action+' request. Check the result on the phone.';
}

async function handleTurn(api,item,chat=reply) {
  // Older relays have no progress channel. Never retry or skip a command on that account.
  try { await api('/event',{kind:'progress',id:item.id,status:phoneTask(item.text)?'working':'thinking'}) } catch {}
  let answer;
  try {answer=await respond(api,item.text,chat)}
  catch {answer='Hermes CLI did not return a reply. Check your model and CLI configuration.'}
  await api('/agent_message',{text:answer,reply_to:item.id});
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
        await handleTurn(api,item);
      }
    } catch { console.error('Relay unavailable. No automatic resend.');await delay(5000); }
  }
}
if(require.main===module) main(process.argv[2]).catch(e=>{console.error(e.message);process.exitCode=1});
module.exports={client,reply,phoneTask,respond,handleTurn};
