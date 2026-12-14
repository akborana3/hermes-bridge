'use strict';
const { createHmac, timingSafeEqual, randomUUID } = require('node:crypto');
const xml = value => String(value).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;');
function signed(url, form, signature, token) {
  if (!signature || !token) return false;
  const keys = [...form.keys()].sort();
  if (new Set(keys).size !== keys.length) return false;
  const input = url + keys.map(k => k + form.get(k)).join('');
  const wanted = createHmac('sha1',token).update(input).digest('base64');
  const got = Buffer.from(signature);
  return got.length === wanted.length && timingSafeEqual(got, Buffer.from(wanted));
}
function voice(env, send = fetch) {
  const { TWILIO_SID:sid, TWILIO_TOKEN:token, TWILIO_FROM:from, VOICE_ALLOW:allow,
    VOICE_ORIGIN:origin, VOICE_API:api, VOICE_KEY:key, VOICE_MODEL:model } = env;
  let current, last = 0;
  const end = '<Response><Say>Thank you. Goodbye.</Say><Hangup/></Response>';
  async function start({number,goal}) {
    if (![sid,token,from,allow,origin,api,key,model].every(Boolean) ||
        !/^https:\/\/[a-z0-9.:-]+$/i.test(origin) || !api.startsWith('https://')) throw Error('Voice disabled');
    if (typeof number !== 'string' || !/^\+[1-9]\d{7,14}$/.test(number) ||
        !allow.split(',').map(n=>n.trim()).includes(number) ||
        typeof goal !== 'string' || !goal.trim() || goal.length > 500) throw Error('Invalid or unapproved destination or goal');
    if (Date.now()-last < 60000 || (current && Date.now()<current.until)) throw Error('Call limit reached');
    last = Date.now();
    const id = randomUUID();
    const url = origin+'/voice/turn/'+id;
    current = { id, url, until:last+240000, n:0, messages:[
      {role:'system',content:'You are an AI assistant on a consented call. Speak one short sentence per turn. Never impersonate a human, request secrets, or make payments. The approved topic is '+goal}
    ] };
    try {
      const r = await send('https://api.twilio.com/2010-04-01/Accounts/'+sid+'/Calls.json',{
        method:'POST', redirect:'error',signal:AbortSignal.timeout(8000),
        headers:{Authorization:'Basic '+Buffer.from(sid+':'+token).toString('base64')},
        body:new URLSearchParams({To:number,From:from,Url:url+'/0',Method:'POST',TimeLimit:'180',Timeout:'25'})
      });
      if (!r.ok) throw Error('Call rejected');
      current.sid = (await r.json()).sid;
      return {ok:true,status:'requested',call:current.sid};
    } catch (e) { current=null; throw e; }
  }
  async function turn(path,form,sig) {
    const c = current;
    if (!c || Date.now()>=c.until || path !== '/voice/turn/'+c.id+'/'+c.n ||
        !c.sid || form.get('CallSid') !== c.sid || !signed(origin+path,form,sig,token)) return null;
    const n = c.n++;
    const gather = text => '<Response><Gather input="speech" speechTimeout="auto" timeout="6" action="'+c.url+'/'+c.n+'" method="POST"><Say>'+xml(text)+'</Say></Gather><Hangup/></Response>';
    if (n===0) return gather('Hello, I am an AI assistant. Your speech will be processed by an AI provider. Say yes to continue, or hang up.');
    const heard = (form.get('SpeechResult')||'').trim().slice(0,800);
    if (!heard || n>9 || (n===1 && !/^yes[.!]?$/i.test(heard)) || /\b(stop|goodbye|hang up|do not call)\b/i.test(heard)) {
      current=null;
      return end;
    }
    c.messages.push({role:'user',content:n===1?'I consent. Please explain why you called.':heard});
    try {
      const r = await send(api.replace(/\/$/,'')+'/chat/completions',{
        method:'POST', redirect:'error',signal:AbortSignal.timeout(7500),
        headers:{Authorization:'Bearer '+key,'Content-Type':'application/json'},
        body:JSON.stringify({model,messages:c.messages,max_tokens:100})
      });
      if (!r.ok) throw Error();
      const text = (await r.json()).choices[0].message.content.trim().slice(0,500);
      if (!text) throw Error();
      c.messages.push({role:'assistant',content:text});
      return gather(text);
    } catch { current=null; return end; }
  }
  return {start,turn};
}
module.exports = { voice, signed };
