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
