const test = require('node:test');
const assert = require('node:assert/strict');
const {inbox} = require('./inbox');
test('guest cannot select an action, reuse an invite or submit after expiry',()=>{
  let now=0;
  const box=inbox(()=>now);
  const code=box.issue();
  assert.equal(box.take('invalid','hello'),null);
  assert.equal(box.take(code,' '),null);
  assert.equal(box.take(code,'x'.repeat(601)),null);
  assert.deepEqual(box.take(code,'call someone'),{action:'guest_request',code,text:'call someone'});
  assert.equal(box.take(code,'repeat'),null);
  const old=box.issue(), fresh=box.issue();
  assert.equal(box.take(old,'replaced'),null);
  now+=600000;
  assert.equal(box.take(fresh,'expired'),null);
});

test('browser AI requires explicit consent, bounds turns and has no tools or relay secrets',async()=>{
  const env={INBOX_AI:'1',VOICE_API:'https://example.invalid/v1',VOICE_MODEL:'test',VOICE_KEY:'not-real'};
  let count=0;
  const box=inbox(Date.now,env,async(url,req)=>{
    count++;
    assert.equal(url,'https://example.invalid/v1/chat/completions');
    assert.equal(JSON.parse(req.body).tools,undefined);
    assert.equal(req.body.includes('not-real'),false);
    return {ok:true,json:async()=>({choices:[{message:{content:'When?'}}]})};
  });
  const data={code:box.issue(),text:'Meet tomorrow'};
  assert.equal(await box.ask(data),null);
  data.consent=true;
  for(let i=0;i<4;i++) assert.equal(await box.ask(data),'When?');
  assert.equal(await box.ask(data),null);
  assert.equal(count,4);
  assert.equal(box.take(data.code,data.text).action,'guest_request');
  assert.equal(await box.ask(data),null);
});
