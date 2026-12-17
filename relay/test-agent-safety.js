'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const path=require('node:path');
const fs=require('node:fs');
const {fork}=require('node:child_process');
const {randomBytes}=require('node:crypto');
const {once}=require('node:events');
const {setTimeout:delay}=require('node:timers/promises');
const {WebSocket}=require('ws');

async function fixture(t,port) {
  const dir=fs.mkdtempSync(path.join(require('node:os').tmpdir(),'hermes-ci-'));
  const config={PORT:String(port),AGENT_TOKEN:randomBytes(32).toString('hex'),DEVICE_TOKEN:randomBytes(32).toString('hex'),
    SCHEDULE_FILE:path.join(dir,'tasks'),HISTORY_FILE:path.join(dir,'history'),STATE_DIR:dir};
  const proc=fork(path.join(__dirname,'server.js'),[],{env:config});
  const sockets=[];
  t.after(async()=>{
    sockets.forEach(ws=>ws.terminate());
    if(proc.exitCode===null) { const exit=once(proc,'exit');proc.kill();await exit; }
    fs.rmSync(dir,{recursive:true,force:true});
  });
  const host='127.0.0.1:'+config.PORT;
  const call=(path,body,signal)=>fetch('http://'+host+path,{signal,headers:{Authorization:'Bearer '+config.AGENT_TOKEN,
    'Content-Type':'application/json'},...(body===undefined ? {}:{method:'POST',body:JSON.stringify(body)})});
  for(let i=0;i<80;i++) {
    try { if((await call('/status')).ok) break; } catch {}
    await delay(50);
  }
  const open=async(path,token)=>{
    const ws=new WebSocket('ws://'+host+path,{headers:token?{Authorization:'Bearer '+token}:{}});
    sockets.push(ws);
    await once(ws,'open');
    return ws;
  };
  return {call,open,config};
}

test('reject URL tokens, protect history and resolve in-flight work on reconnection',{timeout:20000},async t=>{
  const {call,open,config}=await fixture(t,35258);
  await assert.rejects(open('/phone?token='+config.DEVICE_TOKEN),/401/);
  await assert.rejects(open('/phone',config.AGENT_TOKEN),/401/);
  assert.equal((await call('/cmd',null)).status,400);
  const first=await open('/phone',config.DEVICE_TOKEN);
  const received=once(first,'message');
  const inFlight=call('/cmd',{id:'a',action:'ping',params:{}});
  await received;
  const closed=once(first,'close');
  const second=await open('/phone',config.DEVICE_TOKEN);
  assert.equal((await closed)[0],4410);
  assert.equal((await inFlight).status,502);
  assert.equal((await (await call('/status')).json()).pending,0);
  const next=once(second,'message');
  assert.equal((await call('/agent_message',{text:'hello'})).status,200);
  assert.equal(JSON.parse((await next)[0].toString()).params.text,'hello');
  assert.equal(fs.statSync(config.HISTORY_FILE).mode & 0o077,0);
});

test('cancel acknowledges the caller and closes only the matching command',{timeout:10000},async t=>{
  const {call,open,config}=await fixture(t,35259);
  const ws=await open('/phone',config.DEVICE_TOKEN);
  const frame=async()=>JSON.parse((await once(ws,'message'))[0].toString());
  const first=frame();
  const result=call('/cmd',{id:'waiting',action:'health'});
  assert.equal((await first).id,'waiting');
  assert.equal((await call('/cancel',{id:'other'})).status,404);
  assert.equal((await (await call('/status')).json()).pending,1);
  const abort=frame();
  const response=await call('/cancel',{id:'waiting'},AbortSignal.timeout(2000));
  assert.equal(response.status,200);
  assert.deepEqual(await response.json(),{ok:true,id:'waiting',status:'cancel_requested'});
  assert.deepEqual(await abort,{id:'waiting',action:'cancel',params:{}});
  assert.equal((await result).status,499);
  assert.equal((await call('/cancel',{id:'waiting'})).status,404);
  assert.equal((await (await call('/status')).json()).pending,0);
  const next=frame();
  const ping=call('/cmd',{id:42,action:'ping'});
  assert.equal((await next).id,42);
  ws.send(JSON.stringify({id:'waiting',ok:true,result:'late'}));
  ws.send(JSON.stringify({id:42,ok:true,result:'current'}));
  assert.equal((await (await ping).json()).result,'current');
});

test('timeouts and client disconnects withdraw pending phone reviews',{timeout:10000},async t=>{
  const {call,open,config}=await fixture(t,35260);
  const ws=await open('/phone',config.DEVICE_TOKEN);
  assert.equal((await call('/cmd',{action:'cancel'})).status,400);
  for(const id of [17,'aborted']) {
    const client=new AbortController();
    const request=once(ws,'message');
    const result=call('/cmd',{id,action:'health',timeout_ms:1000},client.signal);
    assert.equal(JSON.parse((await request)[0].toString()).id,id);
    const withdrawn=once(ws,'message');
    if(id==='aborted') {
      client.abort();
      await assert.rejects(result,{name:'AbortError'});
    } else {
      assert.equal((await result).status,504);
    }
    assert.deepEqual(JSON.parse((await withdrawn)[0].toString()),{id,action:'cancel',params:{}});
    assert.equal((await (await call('/status')).json()).pending,0);
  }
});
