'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { ScheduleStore } = require('./schedule-store');
const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'hbridge-sched-'));
const file = path.join(dir,'jobs.json');
try {
 const s = new ScheduleStore(file);
 const job=s.create({name:'brief',prompt:'Summarize inbox',at:'09:00',timezone:'UTC',repeat:'daily'});
 assert.equal(s.list().length,1);
 assert.equal(s.pause(job.id).enabled,false);
 assert.equal(s.resume(job.id).enabled,true);
 assert.equal(s.delete(job.id),true);
 assert.equal(s.list().length,0);
 const s2=new ScheduleStore(file); assert.equal(s2.list().length,0);
 console.log('schedule store CRUD/persistence pass');
} finally { fs.rmSync(dir,{recursive:true,force:true}); }
