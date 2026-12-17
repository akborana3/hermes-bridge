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

test('reject URL tokens, protect history and resolve in-flight work on reconnection',{timeout:20000},async t=>{
  const dir=fs.mkdtempSync(path.join(require('node:os').tmpdir(),'hermes-ci-'));
  const config={PORT:'35258',AGENT_TOKEN:randomBytes(32).toString('hex'),DEVICE_TOKEN:randomBytes(32).toString('hex'),
    SCHEDULE_FILE:path.join(dir,'tasks'),HISTORY_FILE:path.join(dir,'history'),STATE_DIR:dir};
  const proc=fork(path.join(__dirname,'server.js'),[],{env:config});
  const sockets=[];
  t.after(async()=>{
    sockets.forEach(ws=>ws.terminate());
    if(proc.exitCode===null) { const exit=once(proc,'exit');proc.kill();await exit; }
    fs.rmSync(dir,{recursive:true,force:true});
  });
  const host='127.0.0.1:'+config.PORT;
  const call=(path,body)=>fetch('http://'+host+path,{headers:{Authorization:'Bearer '+config.AGENT_TOKEN,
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
