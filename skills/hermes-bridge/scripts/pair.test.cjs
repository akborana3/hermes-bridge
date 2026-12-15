'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const path=require('node:path');
const fs=require('node:fs');
const {fork}=require('node:child_process');
const {once}=require('node:events');
const {randomBytes}=require('node:crypto');
const {setTimeout:delay}=require('node:timers/promises');
const {client,respond}=require('./client.cjs');
const server=path.resolve(__dirname,'../../../relay/server.js');
const {WebSocket}=require('node:module').createRequire(server)('ws');

test('local fake phone receives one reviewed request and replies to owner commands',{timeout:18000},async t=>{
  const dir=fs.mkdtempSync(path.join(require('node:os').tmpdir(),'pair-test-'));
  const config={PORT:35244,BIND_HOST:'127.0.0.1',AGENT_TOKEN:randomBytes(32).toString('hex'),
    DEVICE_TOKEN:randomBytes(32).toString('hex'),SCHEDULE_FILE:path.join(dir,'schedule.json'),
    HISTORY_FILE:path.join(dir,'history.jsonl'),STATE_DIR:dir};
  const child=fork(server,[],{env:config});
  let socket;
  t.after(async()=>{
    socket?.terminate();
    if(child.exitCode===null) {
      const exited=once(child,'exit');
      child.kill();await exited;
    }
    fs.rmSync(dir,{recursive:true,force:true});
  });
  const api=client(config);
  for(let n=0;n<60;n++){
    try { if((await api('/status')).ok) break } catch {}
    await delay(100);
  }
  const base='127.0.0.1:'+config.PORT;
  const post=(route,data,token)=>fetch('http://'+base+route,{method:'POST',
    headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},body:JSON.stringify(data)});
  assert.equal((await post('/inbox/new',{},config.DEVICE_TOKEN)).status,503);
  socket=new WebSocket('ws://'+base+'/phone',{headers:{Authorization:'Bearer '+config.DEVICE_TOKEN}});
  await once(socket,'open');
  const guest=[];
  socket.on('message',raw=>{
    const m=JSON.parse(raw);
    if(m.action==='guest_request') { guest.push(m);return }
    assert.ok(['ping','health'].includes(m.action));
    socket.send(JSON.stringify({id:m.id,ok:true,result:{battery_pct:72}}));
  });
  assert.ok((await api('/status')).phone_connected);
  assert.ok((await api('/cmd',{action:'ping',params:{}})).ok);
  assert.equal(await respond(api,'/phone battery'),'Battery · 72%');
  assert.equal((await post('/inbox/new',{},config.AGENT_TOKEN)).status,404);
  const {code}=await (await post('/inbox/new',{},config.DEVICE_TOKEN)).json();
  assert.equal(code.length,64);
  assert.equal((await post('/cmd',{action:'ping'},code)).status,401);
  assert.equal((await post('/inbox/ask',{code,consent:true,text:'hi'})).status,403);
  const draft={code,text:'Please call tomorrow',action:'call'};
  assert.equal((await post('/inbox/request',draft)).status,202);
  assert.equal((await post('/inbox/request',draft)).status,403);
  await delay(200);
  assert.deepEqual(guest,[{action:'guest_request',code,text:draft.text}]);
  assert.deepEqual((await api('/phone_messages?after=0')).messages,[]);
});
