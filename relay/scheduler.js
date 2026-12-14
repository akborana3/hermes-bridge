'use strict';
const crypto = require('node:crypto');
const VALID_REPEAT = new Set(['once','daily','weekdays','weekly']);
const TZ_OK = new Set([...Intl.supportedValuesOf('timeZone'), 'Asia/Kolkata', 'US/Eastern', 'US/Pacific', 'UTC']);
function parseSchedule(input, now = new Date()) {
  const name = String(input.name || '').trim().slice(0,80);
  const prompt = String(input.prompt || '').trim().slice(0,4000);
  const at = String(input.at || '').trim();
  const timezone = String(input.timezone || 'UTC');
  const repeat = String(input.repeat || 'once').toLowerCase();
  if (!name || !prompt) throw new Error('schedule name and prompt are required');
  if (!/^([01]\d|2[0-3]):[0-5]\d$/.test(at)) throw new Error('at must be HH:MM (24-hour)');
  if (!TZ_OK.has(timezone)) throw new Error('timezone must be a valid IANA timezone');
  if (!VALID_REPEAT.has(repeat)) throw new Error('repeat must be once, daily, weekdays or weekly');
  const id = String(input.id || crypto.randomUUID());
  return { id, name, prompt, at, timezone, repeat, enabled: true, created_at: now.toISOString(), next_run_at: nextRun(at, timezone, repeat, now), last_run_at: null, last_status: null };
}
function partsAt(date, timezone) {
  const p = new Intl.DateTimeFormat('en-CA',{timeZone:timezone,year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',weekday:'short',hourCycle:'h23'}).formatToParts(date);
  return Object.fromEntries(p.filter(x=>x.type!=='literal').map(x=>[x.type,x.value]));
}
function nextRun(at, timezone, repeat, now = new Date()) {
  const [hh,mm] = at.split(':').map(Number);
  for (let n=1;n<=9*24*60;n++) {
    const d = new Date(Math.ceil(now.getTime()/60000)*60000 + n*60000);
    const p = partsAt(d,timezone);
    if (+p.hour!==hh || +p.minute!==mm) continue;
    if (repeat==='weekdays' && ['Sat','Sun'].includes(p.weekday)) continue;
    if (repeat==='weekly' && p.weekday!==partsAt(now,timezone).weekday) continue;
    return d.toISOString();
  }
  throw new Error('could not compute next run in schedule horizon');
}
module.exports={parseSchedule,nextRun};
