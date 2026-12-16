'use strict';
// Local stdio transport. Use the paired relay's existing authenticated /cmd path.
const {createInterface}=require('node:readline');
const {readFileSync}=require('node:fs');
const {parseEnv}=require('node:util');
const {client}=require('./client.cjs');
const empty={};
const apps=['telegram','whatsapp','instagram','youtube','chrome'];
const tools=[
  ['phone_battery','Read battery level after phone review',empty],
  ['phone_agenda','Read the next 24 hours of calendar events after phone review',empty],
  ['phone_timer','Request a timer on the paired phone',{seconds:{type:'integer',minimum:1,maximum:86400}}],
  ['phone_open','Open one supported app on the paired phone',{app:{type:'string',enum:apps}}],
  ['phone_search_map','Open a location search for review',{place:{type:'string',minLength:1,maxLength:150}}]
].map(([name,description,properties])=>({name,description,inputSchema:{type:'object',properties,required:Object.keys(properties),additionalProperties:false}}));

function command(name,args) {
  const def=tools.find(t=>t.name===name);
  if(!def || !args || typeof args!=='object'||Array.isArray(args)) return null;
  if(Object.keys(args).sort().join('|')!==def.inputSchema.required.join('|')) return null;
  switch(name) {
    case 'phone_battery':return {action:'health',params:{}};
    case 'phone_agenda':return {action:'agenda',params:{hours:24}};
    case 'phone_timer':return Number.isInteger(args.seconds)&&args.seconds>0&&args.seconds<=86400?
      {action:'timer',params:{seconds:args.seconds}}:null;
    case 'phone_open':return apps.includes(args.app)?{action:'open_app',params:{pkg:args.app}}:null;
    case 'phone_search_map':return typeof args.place==='string'&&args.place.trim()&&args.place.length<=150?
      {action:'map_search',params:{query:args.place}}:null;
    default:return null;
  }
}
function handler(api) {
  let initialized=false;
  return async function answer(req) {
    const id=req?.id??null;
    const fail=(code,message)=>({jsonrpc:'2.0',id,error:{code,message}});
    const ok=result=>({jsonrpc:'2.0',id,result});
    if(req?.jsonrpc!=='2.0'||typeof req.method!=='string') return fail(-32600,'Invalid request');
    if(id===null) return;
    if(req.method==='initialize') {
      const version=req.params?.protocolVersion;
      initialized=true;
      return ok({protocolVersion:['2025-11-25','2025-06-18','2025-03-26','2024-11-05'].includes(version)?version:'2025-11-25',
        capabilities:{tools:{}},serverInfo:{name:'hermes-phone',version:'9.0.0'}});
    }
    if(req.method==='ping') return ok({});
    if(!initialized) return fail(-32600,'Initialize first');
    if(req.method==='tools/list') return ok({tools});
    if(req.method!=='tools/call') return fail(-32601,'Unknown method');
    const cmd=command(req.params?.name,req.params?.arguments??{});
    if(!cmd) return fail(-32602,'Invalid tool or arguments');
    const reply=(text,isError=false)=>ok({content:[{type:'text',text}],isError});
    try {
      const res=await api('/cmd',{...cmd,timeout_ms:90000});
      if(!res.ok) return reply('Declined or unavailable. Check the phone.',true);
      if(cmd.action==='health') return reply(JSON.stringify({battery_pct:res.result?.battery_pct??null}));
      if(cmd.action==='agenda') return reply(JSON.stringify({events:res.result?.events??[]}).slice(0,12000));
      return reply('Android accepted the request. Check the paired phone for the outcome.');
    } catch {return reply('Relay unavailable. No automatic retry.',true)}
  };
}
async function serve() {
  const api=client(parseEnv(readFileSync('tokens.env','utf8')));
  const handle=handler(api);
  const lines=createInterface({input:process.stdin,crlfDelay:Infinity});
  for await(const line of lines) {
    let reply;
    try {
      if(line.length>16384) throw Error();
      reply=await handle(JSON.parse(line));
    } catch { reply={jsonrpc:'2.0',id:null,error:{code:-32700,message:'Invalid JSON'}} }
    if(reply) process.stdout.write(JSON.stringify(reply)+'\n');
  }
}
if(require.main===module) serve().catch(()=>{console.error('Start in the private relay folder with tokens.env.');process.exitCode=1});
module.exports={handler,command};
