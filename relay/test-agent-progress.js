'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const {handleTurn,phoneTask}=require('../skills/hermes-bridge/scripts/client.cjs');
test('listener correlates real work with the originating turn and never dispatches model output',async()=>{
  const trace=[];
  const api=async(path,body)=>{trace.push([path,body]);return {ok:true}};
  await handleTurn(api,{id:'one',text:'hi'},async()=>'/phone open Telegram');
  assert.deepEqual(trace,[['/event',{kind:'progress',id:'one',status:'thinking'}],['/agent_message',{text:'/phone open Telegram',reply_to:'one'}]]);
  trace.length=0;
  await handleTurn(api,{id:'two',text:'set a timer for 3 minutes'});
  assert.equal(trace[0][1].status,'working');
  assert.equal(trace[1][1].params.seconds,180);
  assert.equal(trace[2][1].reply_to,'two');
  assert.equal(phoneTask('do not turn flashlight on'),null);
  assert.equal(phoneTask('turn flashlight off').params.enabled,false);
});
test('missing progress API on older hosts never duplicates a tool',async()=>{
  const paths=[];
  await handleTurn(async path=>{paths.push(path); if(path==='/event') throw Error('old server');return {ok:true}}, {id:'one',text:'/phone battery'});
  assert.deepEqual(paths,['/event','/cmd','/agent_message']);
});
