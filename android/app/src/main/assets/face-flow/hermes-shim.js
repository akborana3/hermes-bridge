/* Hermes bridge shim: connects window.faceFlow (Ship Notes AI Face Flow) to
   the native HermesBridge JavascriptInterface and exposes window.hermesFace
   for Kotlin to drive via WebView.evaluateJavascript(). */
(function(){
 'use strict';
 var B=window.HermesBridge;
 var ready=false, activeId=null, seq=0, queue=[];
 function call(name,a){ try{ if(B&&typeof B[name]==='function') B[name](a); }catch(e){} }
 function call2(name,a,b){ try{ if(B&&typeof B[name]==='function') B[name](a,b); }catch(e){} }
 function flush(){ var q=queue; queue=[]; for(var i=0;i<q.length;i++){ try{q[i]()}catch(e){} } }
 function enqueue(fn){ if(ready) fn(); else queue.push(fn); }
 function markReady(){ if(ready)return; ready=true; call('onFaceReady'); flush(); }
 function nextId(){ return 'reply-'+(++seq); }

 window.hermesFace={
  begin:function(text){
   var mine=nextId(), old=activeId;
   if(old!==null){ enqueue(function(){ try{window.faceFlow.cancelResponse(old)}catch(e){} call('cancelResponse',old); }); }
   activeId=mine;
   enqueue(function(){ try{window.faceFlow.beginResponse(mine)}catch(e){} call('beginResponse',mine); });
   if(text!=null && String(text).length) window.hermesFace.caption(text);
   return mine;
  },
  level:function(v){
   v=Number(v)||0; if(v<0)v=0; if(v>1)v=1; var mine=activeId;
   enqueue(function(){ if(mine!==null){ try{window.faceFlow.setLevel(v,mine)}catch(e){} call2('setLevel',v,mine); } });
  },
  end:function(){
   var mine=activeId; if(mine===null)return; activeId=null;
   enqueue(function(){ try{window.faceFlow.endResponse(mine)}catch(e){} call('endResponse',mine); });
  },
  cancel:function(){
   var mine=activeId; if(mine===null)return; activeId=null;
   enqueue(function(){ try{window.faceFlow.cancelResponse(mine)}catch(e){} call('cancelResponse',mine); });
  },
  caption:function(text){ call('showCaption',String(text==null?'':text)); },
  isReady:function(){ return ready; },
  webgl2:function(){
   try{ var c=document.createElement('canvas'); return !!(window.WebGL2RenderingContext && c.getContext('webgl2')); }
   catch(e){ return false; }
  }
 };

 // scene.js loads ~11MB of local assets asynchronously; poll until faceReady.
 var tries=0;
 var timer=setInterval(function(){
  if(window.faceError){ clearInterval(timer); call('onFaceError',String(window.faceError)); return; }
  if(window.faceReady && window.faceFlow){ clearInterval(timer); markReady(); return; }
  if(++tries>250){ clearInterval(timer); call('onFaceError','Face Flow failed to initialise'); }
 },100);
})();
