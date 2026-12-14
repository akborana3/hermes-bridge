'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const {fork}=require('node:child_process');
const {once}=require('node:events');
const {WebSocket}=require('ws');
const {setTimeout:sleep}=require('node:timers/promises');
test('two phones active concurrently with independent chats and commands',{timeout:20000},async t=>{
  const root=fs.mkdtempSync(path.join(require('node:os').tmpdir(),'hermes-'));
  const users=[0,1].map(i=>({id:'user'+i,port:35210+i,device:String(i).repeat(64),agent:String(3+i).repeat(64)}));
  const file=path.join(root,'users.json');
  fs.writeFileSync(file,JSON.stringify(users));
  const proc=fork(path.join(__dirname,'users.js'),[],{env:{...process.env,USERS_FILE:file,STATE_DIR:root}});
  const sockets=[];
  t.after(async()=>{
    sockets.forEach(s=>s.terminate());
    if(proc.exitCode===null){const done=once(proc,'exit');proc.kill();await done}
    fs.rmSync(root,{recursive:true,force:true});
  });
  const call=(u,p,token=u.agent,body)=>fetch('http://127.0.0.1:'+u.port+p,{
    headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},
    ...(body ? {method:'POST',body:JSON.stringify(body)}:{})});
  for (const u of users) {
    for(let i=0;i<100;i++) {
      try { if((await call(u,'/status')).ok) break; } catch {}
      await sleep(50);
    }
    const ws=new WebSocket('ws://127.0.0.1:'+u.port+'/phone',{headers:{Authorization:'Bearer '+u.device}});
    sockets.push(ws);
    await once(ws,'open');
    ws.on('message',raw=>{
      const m=JSON.parse(raw);
      ws.send(JSON.stringify({id:m.id,ok:true,result:{owner:u.id}}));
    });
    ws.send(JSON.stringify({type:'phone_message',id:'test',text:u.id,ts:Date.now()}));
  }
  for (const u of users) {
    const other=users.find(v=>v!==u);
    assert.equal((await call(u,'/status',other.agent)).status,401);
    assert.equal((await call(u,'/status',u.device)).status,401);
    const res=await call(u,'/cmd',u.agent,{id:'same',action:'ping'});
    assert.equal((await res.json()).result.owner,u.id);
    const logs=await (await call(u,'/phone_messages')).text();
    assert.ok(logs.includes(u.id) && !logs.includes(other.id));
  }
});
