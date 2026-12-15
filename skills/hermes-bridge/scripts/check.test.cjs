'use strict';
const {test} = require('node:test');
const assert = require('node:assert/strict');
const {client,reply}=require('./client.cjs');
const fs=require('node:fs');
const path=require('node:path');
const os=require('node:os');
const http=require('node:http');

test('only an authenticated loopback request can pass the ping check',async t=>{
  let ping=false;
  const server=http.createServer((req,res)=>{
    if(req.headers.authorization!=='Bearer test-agent') {res.writeHead(401);res.end();return;}
    if(req.url==='/cmd') {
      let data='';
      req.on('data',s=>data+=s);
      req.on('end',()=>{
        ping=JSON.parse(data).action==='ping';
        res.end(JSON.stringify({ok:ping}));
      });
    } else res.end(JSON.stringify({phone_connected:true}));
  });
  await new Promise(r=>server.listen(0,'127.0.0.1',r));
  t.after(()=>server.close());
  const PORT=server.address().port;
  const good=client({AGENT_TOKEN:'test-agent',PORT});
  await assert.rejects(client({AGENT_TOKEN:'bad',PORT})('/status'));
  assert.ok((await good('/status')).phone_connected);
  assert.ok((await good('/cmd',{action:'ping',params:{}})).ok && ping);
  assert.throws(()=>client({PORT:'3@remote',AGENT_TOKEN:'abc'}));
});
test('owner text stays literal and relay tokens stay out of the CLI environment', async t=>{
  const dir=fs.mkdtempSync(path.join(os.tmpdir(),'assistant-test-'));
  const old=process.env.PATH;
  t.after(()=>{process.env.PATH=old;fs.rmSync(dir,{recursive:true,force:true})});
  fs.writeFileSync(path.join(dir,'hermes'),'#!/usr/bin/env node\nconsole.log(JSON.stringify({args:process.argv.slice(2),secret:Boolean(process.env.AGENT_TOKEN||process.env.DEVICE_TOKEN)}))',{mode:0o700});
  process.env.PATH=dir+':'+old;
  const prompt='hello "literal" $(example)';
  const out=JSON.parse(await reply(prompt));
  assert.ok(out.args.at(-1).endsWith(prompt));
  assert.equal(out.secret,false);
  assert.equal(out.args[0],'chat');
});
