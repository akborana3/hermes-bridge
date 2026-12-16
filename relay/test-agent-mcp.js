'use strict';
const {handler,command}=require('../skills/hermes-bridge/scripts/mcp.cjs');
const {test}=require('node:test');
const assert=require('node:assert/strict');
test('MCP validates tools and arguments and never executes a notification',async()=>{
  const calls=[];
  const handle=handler(async(...args)=>{calls.push(args);return {ok:true,result:{battery_pct:31,secret:'private'}}});
  const request=(method,params,id=1)=>handle({jsonrpc:'2.0',method,params,id});
  assert.ok((await request('tools/list')).error);
  const hello=await request('initialize',{protocolVersion:'2025-06-18'});
  assert.equal(hello.result.protocolVersion,'2025-06-18');
  assert.equal((await request('tools/list')).result.tools.length,5);
  for(const name of ['shell','act','sms_send','phone_call','phone_timer','phone_battery']) {
    assert.ok((await request('tools/call',{name,arguments:{extra:1}})).error);
  }
  assert.equal(await request('tools/call',{name:'phone_battery'},null),undefined);
  assert.equal(calls.length,0);
  const out=await request('tools/call',{name:'phone_battery'});
  assert.equal(out.result.content[0].text,'{"battery_pct":31}');
  assert.deepEqual(calls,[['/cmd',{action:'health',params:{},timeout_ms:90000}]]);
  assert.equal(command('phone_timer',{seconds:0}),null);
  assert.equal(command('phone_open',{app:'custom'}),null);
  assert.equal(command('phone_open',{app:'telegram'}).params.pkg,'telegram');
});
test('denials remain errors without repeats',async()=>{
  let count=0;
  const handle=handler(async()=>{count++;return {ok:false}});
  await handle({jsonrpc:'2.0',id:1,method:'initialize'});
  const r=await handle({jsonrpc:'2.0',id:2,method:'tools/call',params:{name:'phone_timer',arguments:{seconds:30}}});
  assert.equal(r.result.isError,true);
  assert.equal(count,1);
});
