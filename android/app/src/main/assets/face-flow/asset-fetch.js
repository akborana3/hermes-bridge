/* Local asset loader for WebView file:// pages.
   Chromium blocks fetch() from opaque file:// origins even with file access
   enabled; XMLHttpRequest to sibling file:// assets works. route the component's
   relative asset requests through XHR so scene.js can load its binaries/JSON. */
(function(){
 if(location.protocol!=='file:') return;
 var nativeFetch=window.fetch?window.fetch.bind(window):null;
 window.fetch=function(input,init){
  var url=(typeof input==='string')?input:(input&&input.url)?input.url:null;
  if(!url || !/^(assets|audio)\//.test(url)){
   if(nativeFetch) return nativeFetch(input,init);
   return Promise.reject(new Error('fetch unavailable'));
  }
  return new Promise(function(resolve,reject){
   try{
    var x=new XMLHttpRequest();
    x.open('GET',url,true);
    x.responseType=/\.(bin|woff2|png|jpg|mp3|wav)$/.test(url)?'arraybuffer':'text';
    x.onload=function(){
     var ok=(x.status===0)||(x.status>=200&&x.status<300);
     if(!ok){ reject(new Error('HTTP '+x.status+' for '+url)); return; }
     var body=x.response;
     resolve({
      ok:true, status:x.status||200,
      arrayBuffer:function(){ return Promise.resolve(body instanceof ArrayBuffer?body:new ArrayBuffer(0)); },
      text:function(){ return Promise.resolve(typeof body==='string'?body:x.responseText||''); },
      json:function(){ try{ return Promise.resolve(JSON.parse(typeof body==='string'?body:x.responseText)); }catch(e){ return Promise.reject(e); } }
     });
    };
    x.onerror=function(){ reject(new Error('failed to load '+url)); };
    x.send();
   }catch(e){ reject(e); }
  });
 };
})();
