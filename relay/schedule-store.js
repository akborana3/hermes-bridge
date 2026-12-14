'use strict';
const fs = require('node:fs');
const path = require('node:path');
const { parseSchedule, nextRun } = require('./scheduler');
class ScheduleStore {
  constructor(file) { this.file=file; this.jobs=new Map(); this.load(); }
  load() { try { for(const j of JSON.parse(fs.readFileSync(this.file,'utf8'))) this.jobs.set(j.id,j); } catch(e) { if(e.code!=='ENOENT') throw e; } }
  persist() {
    fs.mkdirSync(path.dirname(this.file),{recursive:true});
    const tmp=this.file+'.tmp'; fs.writeFileSync(tmp,JSON.stringify([...this.jobs.values()],null,2)+'\n',{mode:0o600});
    fs.renameSync(tmp,this.file); try { fs.chmodSync(this.file,0o600); } catch(_) {}
  }
  list() { return [...this.jobs.values()].sort((a,b)=>a.next_run_at.localeCompare(b.next_run_at)); }
  create(input) { const j=parseSchedule(input); if(this.jobs.has(j.id)) throw new Error('schedule id exists'); this.jobs.set(j.id,j); this.persist(); return j; }
  pause(id) { return this.mutate(id,j=>{j.enabled=false; return j;}); }
  resume(id) { return this.mutate(id,j=>{j.enabled=true; j.next_run_at=nextRun(j.at,j.timezone,j.repeat); return j;}); }
  delete(id) { const ok=this.jobs.delete(id); if(ok)this.persist(); return ok; }
  mutate(id,fn) { const j=this.jobs.get(id); if(!j) throw new Error('schedule not found'); const clone={...j}; const out=fn(clone); this.jobs.set(id,clone); this.persist(); return out; }
  due(now=new Date()) { return this.list().filter(j=>j.enabled && Date.parse(j.next_run_at)<=now.getTime()); }
  complete(id,status,now=new Date()) { return this.mutate(id,j=>{j.last_run_at=now.toISOString(); j.last_status=status; if(j.repeat==='once') j.enabled=false; else j.next_run_at=nextRun(j.at,j.timezone,j.repeat,now); return j;}); }
}
module.exports={ScheduleStore};
