'use strict';
const {randomBytes} = require('node:crypto');
const page = require('node:fs').readFileSync(require('node:path').join(__dirname,'inbox.html'));
exports.inbox = (clock=Date.now, env=process.env, send=fetch) => {
  let active, expiry, turns=0, busy=false;
  const enabled=env.INBOX_AI==='1' && env.VOICE_API?.startsWith('https://') &&
    Boolean(env.VOICE_MODEL && env.VOICE_KEY);
  return {
    page: enabled ? page : Buffer.from(page.toString().replace('id="ask"','id="ask" hidden')),
    async ask({code,text,consent}) {
      if(!enabled || !active || code!==active || clock()>=expiry || busy || turns>=4 ||
           consent!==true || typeof text!=='string' || !text.trim() || text.length>600) return null;
      turns++;
      busy=true;
      try {
        const response=await send(env.VOICE_API.replace(/\/$/,'')+'/chat/completions',{
          method:'POST',redirect:'error',signal:AbortSignal.timeout(10000),
          headers:{Authorization:'Bearer '+env.VOICE_KEY,'Content-Type':'application/json'},
          body:JSON.stringify({model:env.VOICE_MODEL,max_tokens:90,messages:[
            {role:'system',content:'You are the automated receptionist for a private voice inbox. Speak in the caller’s language. In one short sentence ask for a missing detail or confirm the request is ready for the caller to submit. No commitments. Never request credentials, codes, money or sensitive data. You cannot act, access the phone or send messages.'},
            {role:'user',content:text}
          ]})
        });
        if(!response.ok) return null;
        const answer=(await response.json()).choices[0].message.content.trim().slice(0,320);
        return code===active && clock()<expiry ? answer : null;
      } finally { busy=false; }
    },
    issue() {
      active = randomBytes(32).toString('hex');
      turns=0;
      expiry = clock()+600000;
      return active;
    },
    take(code,text) {
      if (!active || clock()>=expiry || active!==code || typeof text!=='string') return null;
      text = text.replace(/[\u0000-\u001f\u202a-\u202e\u2066-\u2069]/g,' ').trim();
      if (!text || text.length>600) return null;
      active = undefined;
      return {action:'guest_request',code,text};
    }
  };
};
