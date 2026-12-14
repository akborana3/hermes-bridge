// Browser renderer for the shared character rig. Geometry, motion and material all come from the
// native TypeScript sources (compiled next to this file); only the SVG plumbing lives here.
import { SHAPE_OUTLINES, FACE_CENTERS, interpolateOutline, outlinePath, avatarHash } from './avatar-shapes.js';
import { rigPose, faceSurface, eyePath, eyeSamples, signalsFor, badgeFor, rigMaterial, REACTION_SECONDS, RIG_INK, RIG_BADGE } from './character-rig.js';
const NS='http://www.w3.org/2000/svg';
function el(tag,attrs={},parent){const e=document.createElementNS(NS,tag);for(const[k,v]of Object.entries(attrs))e.setAttribute(k,v);if(parent)parent.append(e);return e}
const lerp=(a,b,t)=>a+(b-a)*t;
const spring=(x,v,target,dt,k=175,d=21)=>{v+=(k*(target-x)-d*v)*dt;return[x+v*dt,v]};
const all=new Set();let enabled=!matchMedia('(prefers-reduced-motion: reduce)').matches,hidden=document.hidden,uid=0;
const observed=new IntersectionObserver(entries=>{for(const entry of entries)entry.target.character.visible=entry.isIntersecting},{rootMargin:'0px'});
export const SPHERE=43;
export class Character {
 constructor(host,{id='scout',shape='circle',color='#AE8CFF',state='idle',activity,needs=false,interactive=true,gaze=null,halo=null,dark=true,ring='#000',badge=true,frozen=false,solid=false}={}){
  Object.assign(this,{host,id,shape,color,state,activity,needs,interactive,gaze,dark,solid,showBadge:badge,frozen,visible:false,time:0,toolTime:0,age:99,reaction:'none',look:null,done:0,seed:avatarHash(id),morph:1,velocity:0,outline:SHAPE_OUTLINES[shape],from:SHAPE_OUTLINES[shape],target:SHAPE_OUTLINES[shape],center:[...FACE_CENTERS[shape]],centerVelocity:[0,0],tapCount:0,lastTap:0,badgeKind:'none',badgeScale:0});
  this.signals=signalsFor(state,needs,activity);this.targetSignals={...this.signals};
  const n=++uid,svg=this.svg=el('svg',{viewBox:'0 0 100 100',role:'img','aria-label':`${id} character`,overflow:'visible'});
  const defs=el('defs',{},svg);
  this.lit=el('linearGradient',{id:`lit${n}`,x1:.25,y1:0,x2:.8,y2:1},defs);this.litA=el('stop',{offset:0},this.lit);this.litB=el('stop',{offset:1},this.lit);
  const grad=(name)=>{const g=el('linearGradient',{id:`${name}${n}`,x1:0,y1:0,x2:0,y2:1},defs);return[el('stop',{offset:0,'stop-opacity':0},g),el('stop',{offset:.46,'stop-opacity':1},g),el('stop',{offset:1,'stop-opacity':1},g)]};
  this.tintStops=grad('tint');this.alarmStops=grad('alarm');
  this.clip=el('path',{},el('clipPath',{id:`body${n}`},defs));
  this.rig=el('g',{},svg);
  // A halo is a thick outline in the page colour behind the body: it separates a character from others it overlaps.
  if(halo)this.halo=el('path',{fill:halo.color,stroke:halo.color,'stroke-width':halo.width,'stroke-linejoin':'round'},this.rig);
  this.body=el('path',{fill:`url(#lit${n})`},this.rig);
  const inside=this.inside=el('g',{'clip-path':`url(#body${n})`},this.rig);
  this.tint=el('rect',{x:-20,width:140,height:140,fill:`url(#tint${n})`},inside);this.alarm=el('rect',{x:-20,width:140,height:140,fill:`url(#alarm${n})`},inside);
  this.slot=el('rect',{x:19,y:16,width:62,height:16,rx:8,fill:'#050506'},inside);
  this.flash=el('path',{fill:'#fff'},inside);this.left=el('path',{fill:RIG_INK},inside);this.right=el('path',{fill:RIG_INK},inside);
  this.rim=el('path',{fill:'none','stroke-width':.8},this.rig);
  this.badge=el('g',{},svg);this.badgeRing=el('circle',{r:11.4,fill:ring},this.badge);this.badgeDisc=el('circle',{r:8.6},this.badge);
  this.bars=[-4.4,0,4.4].map(x=>el('rect',{x:x-1.55,width:3.1,rx:1.55,fill:RIG_INK},this.badge));
  this.paintFrom=this.paint=this.color;this.paintT=1;
  host.append(svg);host.character=this;all.add(this);if(!frozen)observed.observe(host);
  if(interactive){host.tabIndex=0;host.setAttribute('role','button');host.setAttribute('aria-label',`Play with ${id}`);
   host.addEventListener('pointerdown',()=>this.tap());
   host.addEventListener('pointermove',e=>{const r=host.getBoundingClientRect();this.setLook({x:Math.max(-1,Math.min(1,((e.clientX-r.left)/r.width-.5)*2.8)),y:Math.max(-1,Math.min(1,((e.clientY-r.top)/r.height-.5)*2.8))})});
   host.addEventListener('pointerleave',()=>this.setLook(null));
   host.addEventListener('keydown',e=>{if(e.key===' '||e.key==='Enter'){e.preventDefault();this.tap()}});
  }
  this.draw(0,false);
 }
 // Repeated touches escalate, and always hand back to whatever the agent is really doing.
 tap(){const now=performance.now();this.tapCount=now-this.lastTap<2200?this.tapCount+1:1;this.lastTap=now;this.react(this.tapCount%3===0?'dizzy':this.tapCount%3===2?'annoyed':'boop')}
 react(name){if(!enabled&&!this.frozen)return;this.reaction=name;this.age=0}
 setState(state,{activity,needs=false}={}){
  if(this.activity==='upload'&&activity!=='upload')this.react('received');
  if(this.state==='working'&&state==='idle'){this.react('finished');this.done=4.5}
  if(state!=='idle')this.done=0;
  Object.assign(this,{state,activity,needs});this.targetSignals=signalsFor(state,needs,activity,this.look||undefined);
  // Offscreen characters are not ticking; give them the right still so they never scroll in wearing the wrong state.
  if(!enabled||!this.visible){this.signals={...this.targetSignals};this.draw(0,false)}
 }
 setLook(look){this.look=look;this.targetSignals=signalsFor(this.state,this.needs,this.activity,look||undefined)}
 setShape(shape){this.from=[...this.outline];this.target=SHAPE_OUTLINES[shape];this.morph=enabled?0:1;this.velocity=0;this.shape=shape;this.draw(0,enabled)}
 setColor(color){this.paintFrom=this.paint;this.color=color;this.paintT=enabled?0:1;this.draw(0,enabled)}
 setTheme(dark,ring){this.dark=dark;this.badgeRing.setAttribute('fill',ring);this.draw(0,enabled)}
 draw(dt,moving){
  if(moving){this.time+=dt;this.age+=dt;this.done=Math.max(0,this.done-dt);if(this.morph<.99999){[this.morph,this.velocity]=spring(this.morph,this.velocity,1,dt);this.morph=Math.min(1,this.morph)}}
  else if(!this.frozen){this.morph=1;this.signals={...this.targetSignals}}
  if(this.age>REACTION_SECONDS[this.reaction]+.2)this.reaction='none';
  for(const k in this.signals)this.signals[k]=k==='lookX'||k==='lookY'?lerp(this.signals[k],this.targetSignals[k],1-Math.exp(-dt*9)):lerp(this.signals[k],this.targetSignals[k],1-Math.exp(-dt*7));
  if(moving)this.toolTime+=dt*this.signals.tool;
  const p={...rigPose(this.time,this.seed,this.signals,this.reaction,this.age,moving||this.frozen,this.toolTime),...this.poseOverride};
  // The body only squares off for a reason: receiving a file.
  const base=interpolateOutline(this.from,this.target,this.morph);this.outline=base;
  const shown=p.slot>.001?interpolateOutline(base,SHAPE_OUTLINES.square,p.slot):base;
  this.paintT=moving?Math.min(1,this.paintT+dt/.42):1;const blend=this.paintT*this.paintT*(3-2*this.paintT);
  this.paint='#'+[1,3,5].map(i=>Math.round(lerp(parseInt(this.paintFrom.slice(i,i+2),16),parseInt(this.color.slice(i,i+2),16),blend)).toString(16).padStart(2,'0')).join('');
  for(let i=0;i<2;i++){if(moving){[this.center[i],this.centerVelocity[i]]=spring(this.center[i],this.centerVelocity[i],FACE_CENTERS[this.shape][i],dt,170,20)}else this.center[i]=FACE_CENTERS[this.shape][i]}
  const m=rigMaterial(this.paint,this.dark,this.solid),d=outlinePath(shown);
  const cx=lerp(this.center[0],50,p.slot),cy=lerp(this.center[1]-5,56,p.slot);
  this.rig.setAttribute('transform',`translate(${50+p.shiftX} ${50-p.lift}) rotate(${p.tilt}) scale(${p.sx*p.scale} ${p.sy*p.scale}) translate(-50 -50)`);
  svg_opacity(this.svg,p.opacity,p.grey);
  this.body.setAttribute('d',d);this.halo?.setAttribute('d',d);this.clip.setAttribute('d',d);this.flash.setAttribute('d',d);this.rim.setAttribute('d',d);
  this.litA.setAttribute('stop-color',m.light);this.litB.setAttribute('stop-color',m.shade);this.rim.setAttribute('stroke',m.rim);
  for(const s of this.tintStops)s.setAttribute('stop-color',m.tint);for(const s of this.alarmStops)s.setAttribute('stop-color',m.alarm);
  const top=6+(1-p.tint)*88;this.tint.setAttribute('y',top);this.alarm.setAttribute('y',top);
  this.tint.setAttribute('opacity',1-p.alarm);this.alarm.setAttribute('opacity',p.alarm);
  this.flash.setAttribute('opacity',p.flash*.92);this.slot.setAttribute('opacity',p.slot);
  const n=eyeSamples(this.host.clientWidth||120);
  const capKey=this.morph+':'+p.slot+':'+cx+':'+cy;
  if(capKey!==this.capKey){this.cap=faceSurface(shown,cx,cy);this.capKey=capKey}
  // A posed character (the Studio crew) rests its gaze somewhere other than the viewer, with its own eye size and colour.
  const g=this.gaze,look=1-this.signals.look,grow=e=>g?{...e,w:e.w*g.eyes,h:e.h*g.eyes*1.05}:e;
  const yaw=p.yaw+(g?g.yaw*look:0),pitch=p.pitch+(g?g.pitch*look:0);
  this.left.setAttribute('d',eyePath(grow(p.left),yaw,pitch,cx,cy,SPHERE,n,this.cap));this.right.setAttribute('d',eyePath(grow(p.right),yaw,pitch,cx,cy,SPHERE,n,this.cap));
  if(g?.ink){this.left.setAttribute('fill',g.ink);this.right.setAttribute('fill',g.ink)}

  // Badge: pops in and out per kind, rides the body, never rotates with it.
  const kind=this.showBadge?badgeFor(this.state,this.needs,this.done>0):'none';
  if(kind!=='none'&&kind!==this.badgeKind&&this.badgeScale<.05)this.badgeKind=kind;
  const want=kind===this.badgeKind&&kind!=='none'?1:0;
  this.badgeScale=moving?lerp(this.badgeScale,want,1-Math.exp(-dt*(want?16:22))):want;if(!want&&this.badgeScale<.05&&kind!=='none')this.badgeKind=kind;
  const scale=this.badgeScale*p.badge;
  this.badge.setAttribute('transform',`translate(${21+p.shiftX} ${21-p.lift}) scale(${Math.max(0,scale)})`);this.badge.setAttribute('opacity',scale<.02?0:1);
  if(this.badgeKind!=='none')this.badgeDisc.setAttribute('fill',RIG_BADGE[this.badgeKind]);
  this.bars.forEach((bar,i)=>{const on=this.badgeKind==='working',wave=on?Math.max(0,Math.sin((p.wave-i*.17)*Math.PI*2)):0,h=on?3.1+wave*5.4:0;bar.setAttribute('height',h);bar.setAttribute('y',-h/2);bar.setAttribute('opacity',on?1:0)});
 }
}
function svg_opacity(svg,opacity,grey){svg.style.opacity=opacity;svg.style.filter=grey>.01?`grayscale(${grey})`:''}
export function setMotion(value){enabled=value;for(const c of all){c.reaction='none';if(!enabled)c.draw(0,false)}document.dispatchEvent(new CustomEvent('motionchange',{detail:enabled}));schedule()}
export function motionEnabled(){return enabled}
let last=0,raf=0;
function tick(now){raf=0;const dt=Math.min((now-last)/1000||.016,.04);last=now;if(enabled&&!hidden){for(const c of all)if(c.visible&&!c.frozen)c.draw(dt,true);schedule()}}
function schedule(){if(enabled&&!hidden&&!raf){last=performance.now();raf=requestAnimationFrame(tick)}}
document.addEventListener('visibilitychange',()=>{hidden=document.hidden;if(hidden){cancelAnimationFrame(raf);raf=0}else schedule()});
matchMedia('(prefers-reduced-motion: reduce)').addEventListener('change',e=>setMotion(!e.matches));
schedule();
