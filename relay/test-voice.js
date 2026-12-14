'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const { createHmac } = require('node:crypto');
const { voice } = require('./voice');
const { profiles } = require('./users');
const env={ TWILIO_SID:'sid',TWILIO_TOKEN:'fake',TWILIO_FROM:'+15550100000',VOICE_ALLOW:'+15550100001',
  VOICE_ORIGIN:'https://example.test',VOICE_API:'https://llm.test',VOICE_KEY:'unused',VOICE_MODEL:'mock' };
const task={number:env.VOICE_ALLOW,goal:'Ask if the shop is open.'};
test('disabled or unapproved calls cannot leave relay',async()=>{
  let count=0;
  const no = async()=>{count++};
  await assert.rejects(voice({},no).start(task));
  await assert.rejects(voice(env,no).start({...task,number:'+15550100002'}));
  assert.equal(count,0);
});
test('signature, replay protection, consent, XML escaping and hangup',async()=>{
  let first, modelRequests=0;
  const v=voice(env,async (url,opts)=>{
    if (url.includes('twilio.com')) {
      first=new URL(opts.body.get('Url')).pathname;
      return Response.json({sid:'unique'});
    }
    modelRequests++;
    return Response.json({choices:[{message:{content:'<stop> & hello'}}]});
  });
  await v.start(task);
  await assert.rejects(v.start(task));
  function reply(n,text,invalid=false) {
    const path=first.slice(0,-1)+n;
    const form = new URLSearchParams({SpeechResult:text,CallSid:'unique'});
    const sig=createHmac('sha1','fake').update(env.VOICE_ORIGIN+path+'CallSiduniqueSpeechResult'+text).digest('base64');
    return v.turn(path,form,invalid?'bad':sig);
  }
  assert.equal(await reply(0,'',true),null);
  assert.match(await reply(0,''),/AI assistant/);
  assert.equal(await reply(0,''),null);
  assert.equal(modelRequests,0);
  assert.match(await reply(1,'Yes.'),/&lt;stop&gt; &amp; hello/);
  assert.match(await reply(2,'stop'),/Hangup/);
  assert.equal(modelRequests,1);
});
test('distinct storage, ports and credentials required',()=>{
  const a={id:'a',port:3061,device:'a'.repeat(64),agent:'b'.repeat(64)};
  const b={id:'b',port:3062,device:'c'.repeat(64),agent:'d'.repeat(64)};
  const [p,q]=profiles([a,b],'/tmp/data');
  assert.notEqual(p.HISTORY_FILE,q.HISTORY_FILE);
  assert.notEqual(p.SCHEDULE_FILE,q.SCHEDULE_FILE);
  for (const patch of [{agent:a.device},{port:a.port},{id:'../a'}]) assert.throws(()=>profiles([a,{...b,...patch}],'/tmp'));
});
