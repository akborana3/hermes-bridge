// Jaunty landing page. Every face here is a live bot drawn by the app's own rig (characters/*.js is compiled from
// apps/mobile/src/lib by the site build). Taps make them react; nothing follows the pointer.
import { Character } from '../characters/character.js';
import { BRAND_CREW, BRAND_EYE } from '../characters/brand.js';
import { AVATAR_SHAPES, AVATAR_SHAPE_LABELS, shapePath } from '../characters/avatar-shapes.js';
import { BRANDS } from '../characters/brand-icons.js';

const $ = (s, r = document) => r.querySelector(s), $$ = (s, r = document) => [...r.querySelectorAll(s)];
const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches;
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
const BG = '#050506', PANEL = '#0C0C0F';
const GAZE = { yaw: 0, pitch: 0, eyes: 1.12, ink: BRAND_EYE };

/** A bot in `host`, in the stage's material; taps escalate (boop → annoyed → dizzy) as in the app. */
function bot(host, o) {
  const c = new Character(host, { interactive: false, dark: true, ring: BG, gaze: GAZE, ...o });
  host.classList.add('lit-bot'); if (o.color) host.style.setProperty('--glow', o.color + '40');
  host.addEventListener('pointerdown', () => c.tap());
  return c;
}
/** The states the page acts out, mapped onto the rig exactly as the app maps Hermes events. */
function apply(c, state) {
  if (state === 'thinking') c.setState('working', { activity: 'thinking' });
  else if (state === 'tool') c.setState('working', { activity: 'tool' });
  else if (state === 'finished') { c.setState('idle'); c.react('finished'); c.done = 4.5; }
  else c.setState(state);
}
/** Run `fn` while `el` is on screen: a loop that stops when it's scrolled away. */
function whileVisible(el, fn, threshold = 0.25) {
  let running = false, token = 0;
  new IntersectionObserver(([e]) => {
    if (e.isIntersecting && !running) { running = true; const my = ++token; fn(() => running && my === token); }
    else if (!e.isIntersecting) { running = false; token++; }
  }, { threshold }).observe(el);
}

// ── nav and reveals ────────────────────────────────────────────────────────────────────────────────────
const nav = $('.nav');
addEventListener('scroll', () => nav.classList.toggle('scrolled', scrollY > 8), { passive: true });
const revealer = new IntersectionObserver((entries) => {
  for (const e of entries) if (e.isIntersecting) { e.target.classList.add('in'); revealer.unobserve(e.target); }
}, { threshold: 0.14, rootMargin: '0px 0px -6% 0px' });
for (const group of $$('.steps, .qa, .more')) $$('.reveal', group).forEach((el, i) => el.style.setProperty('--d', `${Math.min(i, 8) * 0.07}s`));
$$('.reveal').forEach((el) => revealer.observe(el));

// ── hero: three lights clunk on and find the crew, who then act out their states ───────────────────
const STATE = {
  idle: ['Idle', '#8A8A93'], thinking: ['Thinking', '#6FA8FF'], tool: ['Working', '#2EA8FF'], working: ['Working', '#2EA8FF'],
  needs_you: ['Needs you', '#FFB020'], finished: ['Done', '#5BE04A'],
};
const beams = $$('.beam'), actors = $$('.actor');
const ORDER = [1, 0, 2];                    // centre first, then left, then right: as in the film
const HERO = [
  { shape: 'square', color: '#2F7BFF', id: 'Orbit' },
  { shape: 'circle', color: '#FF5A36', id: 'Ember' },
  { shape: 'drop', color: '#2FBF63', id: 'Moss' },
];
const cast = actors.map((a, i) => {
  const c = bot($('.host', a), { ...HERO[i], badge: true });
  a.setAttribute('role', 'button'); a.tabIndex = 0; a.setAttribute('aria-label', `Poke ${HERO[i].id}`);
  a.addEventListener('keydown', (e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); c.tap(); } });
  return { a, c, label: $('.status span', a), dot: $('.status', a) };
});
function show(i, state) {
  const { c, label, dot } = cast[i];
  apply(c, state);
  const [text, color] = STATE[state];
  label.textContent = text; dot.style.setProperty('--dot', color);
}
// Line the beams up with the actors (they live in the hero, the actors in the stage).
function alignBeams() {
  const hero = $('.hero').getBoundingClientRect();
  actors.forEach((a, i) => {
    const r = $('.host', a).getBoundingClientRect();
    beams[i].style.setProperty('--x', `${r.left + r.width / 2 - hero.left}px`);
    beams[i].style.setProperty('--floor-y', `${hero.bottom - (r.top + r.height * 0.93)}px`);
  });
}
alignBeams(); addEventListener('resize', alignBeams);
document.fonts?.ready.then(alignBeams);
async function lightsOn() {
  const at = [0, 520, 800];
  ORDER.forEach((i, k) => setTimeout(() => {
    beams[i].classList.add('on'); actors[i].classList.add('lit');
    if (i === 1) cast[1].c.react('hello');
    else if (i === 0) cast[0].c.react('boop');
    else cast[2].c.react('hello');
  }, reduced ? 0 : 450 + at[k]));
}
cast.forEach((_, i) => show(i, 'idle'));
lightsOn();
const SCRIPT = [
  () => { show(0, 'thinking'); },
  () => { show(0, 'idle'); show(2, 'tool'); },
  () => { show(2, 'working'); show(1, 'needs_you'); },
  () => { [0, 1, 2].forEach((i) => show(i, 'finished')); },
  () => { [0, 1, 2].forEach((i) => show(i, 'idle')); },
];
if (!reduced) whileVisible($('.stage'), async (alive) => {
  await wait(2400);
  for (let i = 0; alive(); i = (i + 1) % SCRIPT.length) { SCRIPT[i](); await wait(i === 3 ? 3000 : 2200); }
}, 0.2);

// ── the film ───────────────────────────────────────────────────────────────────────────────────────
const small = matchMedia('(max-width: 800px)').matches;
const FILM = small ? 'site/film/film-720.mp4' : 'site/film/film-1080.mp4';
const video = $('#film-video'), soundBtn = $('#film-sound');
video.src = FILM;
let wantPlay = !reduced;
new IntersectionObserver(([e]) => { if (e.isIntersecting && wantPlay) video.play().catch(() => {}); else video.pause(); }, { threshold: 0.35 }).observe(video);
soundBtn.addEventListener('click', () => {
  const on = video.muted;
  video.muted = !on; soundBtn.setAttribute('aria-pressed', String(on)); $('.sound-label', soundBtn).textContent = on ? 'Sound off' : 'Sound on';
  if (on) { video.currentTime = 0; wantPlay = true; video.play().catch(() => {}); }
});
const dialog = $('#film-dialog'), full = $('#film-full');
for (const b of $$('[data-film]')) b.addEventListener('click', () => {
  if (!full.src) full.src = FILM;
  dialog.showModal(); video.pause(); full.currentTime = 0; full.muted = false; full.play().catch(() => {});
});
$('#film-close').addEventListener('click', () => dialog.close());
dialog.addEventListener('click', (e) => { if (e.target === dialog) dialog.close(); });
dialog.addEventListener('close', () => { full.pause(); if (wantPlay) video.play().catch(() => {}); });

// ── faces: each state under its own light ─────────────────────────────────────────────────────────
const FACES = [
  { state: 'thinking', name: 'Thinking', shape: 'square', color: '#2F7BFF', dot: '#6FA8FF', text: 'Reasoning through a problem. Its eyes drift up and away.' },
  { state: 'working', name: 'Working', shape: 'drop', color: '#2FBF63', dot: '#2EA8FF', text: 'Writing its reply. The working badge ripples while it streams.' },
  { state: 'tool', name: 'Using a tool', shape: 'hex', color: '#F97316', dot: '#2EA8FF', text: 'Searching, running the terminal, driving the browser. Quicker, narrower eyes.' },
  { state: 'needs_you', name: 'Needs you', shape: 'circle', color: '#FF5A36', dot: '#FFB020', text: 'Waiting on your approval or an answer. It turns to you and calls.' },
  { state: 'finished', name: 'Done', shape: 'cloud', color: '#8B5CF6', dot: '#5BE04A', text: 'Finished the job. A content look and a green tick.' },
  { state: 'offline', name: 'Offline', shape: 'pill', color: '#64748B', dot: '#8A8A93', text: 'Its server or computer is away. Greyed out, eyes closed.' },
];
const faceGrid = $('#face-grid');
FACES.forEach((f, i) => {
  const tile = document.createElement('button');
  tile.type = 'button'; tile.className = 'face-tile reveal'; tile.style.setProperty('--dot', f.dot); tile.style.setProperty('--d', `${(i % 3) * 0.08}s`);
  tile.setAttribute('aria-label', `${f.name}: ${f.text} Tap to poke it.`);
  tile.innerHTML = `<div class="mini"><i class="ray"><b></b></i><div class="face"></div></div><h3><i></i>${f.name}</h3><p>${f.text}</p>`;
  faceGrid.append(tile);
  const c = bot($('.face', tile), { id: f.name, shape: f.shape, color: f.color });
  tile.addEventListener('click', () => c.tap());
  apply(c, f.state === 'finished' ? 'idle' : f.state);
  if (f.state === 'finished') whileVisible(tile, async (alive) => { while (alive()) { apply(c, 'finished'); await wait(3600); } });
  revealer.observe(tile);
});

// Small faces inside the mock-ups.
const SLOT = { ember: ['circle', '#FF5A36'], 'ember-big': ['circle', '#FF5A36'], 'ember-desk': ['circle', '#FF5A36'], orbit: ['square', '#2F7BFF'], moss: ['drop', '#2FBF63'] };
const slots = new Map();
for (const el of $$('.face-slot')) {
  const [shape, color] = SLOT[el.dataset.face];
  const ring = el.closest('.phone') ? '#000' : el.closest('.panel') ? PANEL : el.closest('.approval') ? '#111113' : BG;
  const big = /big|desk/.test(el.dataset.face);
  if (big) slots.set(el, bot(el, { id: el.dataset.face, shape, color, badge: true, ring }));
  else { slots.set(el, new Character(el, { id: el.dataset.face, shape, color, interactive: false, dark: true, badge: true, ring, gaze: GAZE })); if (!el.closest('.phone')) el.addEventListener('pointerdown', () => slots.get(el).tap()); }
}
const slot = (sel) => slots.get($(sel));

// ── chat: you send, it works on its computer, the reply streams in ────────────────────────────────
const chatBody = $('#chat-body'), chatDraft = $('#chat-draft'), chatStatus = $('#chat-status'), composer = $('.composer'), chatFace = slot('.chat-head .face-slot');
const ICON = {
  monitor: '<svg class="i" viewBox="0 0 24 24"><rect x="2" y="3" width="20" height="14" rx="2"/><path d="M8 21h8M12 17v4"/></svg>',
};
const add = (html, cls) => { const el = document.createElement('div'); el.className = cls; el.innerHTML = html; chatBody.append(el); while (chatBody.children.length > 7) chatBody.firstElementChild.remove(); return el; };
whileVisible($('.phone'), async (alive) => {
  while (alive()) {
    chatBody.replaceChildren(); chatStatus.textContent = 'Online'; apply(chatFace, 'idle');
    add('Morning. Three PRs merged overnight, all green.', 'bot');
    await wait(1100);
    const msg = 'Ship the release notes';
    composer.classList.add('typed');
    for (let i = 1; i <= msg.length && alive(); i++) { chatDraft.textContent = msg.slice(0, i); await wait(38); }
    await wait(280); if (!alive()) break;
    composer.classList.remove('typed'); chatDraft.textContent = 'Message Ember…';
    add(msg, 'me');
    apply(chatFace, 'working'); chatStatus.textContent = 'Working…';
    await wait(500);
    const work = add('<span class="face-slot"></span><span>Running the tests</span>', 'work');
    const wc = new Character($('.face-slot', work), { id: 'work', shape: 'circle', color: '#FF5A36', interactive: false, dark: true, badge: false, gaze: GAZE });
    apply(wc, 'tool'); apply(chatFace, 'tool'); chatStatus.textContent = 'Running the tests';
    await wait(1300); if (!alive()) break;
    add('<span class="tick"></span>Ran npm test · 128 passed', 'step');
    $('span:last-child', work).textContent = 'Using its computer'; chatStatus.textContent = 'Using its computer';
    await wait(700); if (!alive()) break;
    add(`<div class="shot"></div><div class="row">${ICON.monitor}<span>Tagging the release</span><b>Open live</b></div>`, 'card');
    await wait(1300); if (!alive()) break;
    work.remove(); apply(chatFace, 'working');
    const reply = add('', 'bot'), words = 'Tests are green. Tagged v2.4 and published the release.'.split(' ');
    for (let i = 1; i <= words.length && alive(); i++) { reply.textContent = words.slice(0, i).join(' '); await wait(90); }
    apply(chatFace, 'finished'); chatStatus.textContent = 'Online';
    await wait(4200);
  }
});

// ── approval: tap it for real ──────────────────────────────────────────────────────────────────────
const approveStage = $('.approve-stage'), bigEmber = slot('.approve-bot'), cardEmber = slot('.approval .face-slot');
const asking = () => { apply(bigEmber, 'needs_you'); apply(cardEmber, 'needs_you'); approveStage.classList.remove('ok'); };
asking();
function resolve(ok) {
  $('.approval .actions').hidden = true;
  const done = $('#approval-done'); done.hidden = false; done.classList.toggle('denied', !ok);
  $('#approval-text').textContent = ok ? 'Allowed once' : 'Denied';
  approveStage.classList.add('ok');
  for (const c of [bigEmber, cardEmber]) { apply(c, ok ? 'finished' : 'idle'); if (!ok) c.react('annoyed'); }
  setTimeout(() => { $('.approval .actions').hidden = false; done.hidden = true; asking(); }, 4200);
}
$('#allow').addEventListener('click', () => resolve(true));
$('#deny').addEventListener('click', () => resolve(false));

// ── its computer: the terminal types, the caption follows ──────────────────────────────────────────
const term = $('#term'), caption = $('#desk-caption span'), deskBot = slot('.desk-bot');
apply(deskBot, 'working');
const TERM = [['$ npm test', '', 'Running the tests'], ['✓ 128 passed  (4.2s)', 'g', null], ['$ git tag v2.4 && git push --tags', '', 'Tagging the release'], ['→ pushed v2.4', 'b', null], ['$ gh release create v2.4', '', 'Publishing the release'], ['✓ released v2.4', 'g', null]];
whileVisible($('.desk'), async (alive) => {
  while (alive()) {
    term.innerHTML = '';
    for (const [line, cls, cap] of TERM) {
      if (!alive()) return;
      if (cap) { caption.textContent = cap; apply(deskBot, 'tool'); }
      const span = document.createElement('span'); if (cls) span.className = cls; term.append(span, '\n');
      if (line.startsWith('$')) for (let i = 1; i <= line.length && alive(); i++) { span.textContent = line.slice(0, i); await wait(30); }
      else { span.textContent = line; apply(deskBot, 'working'); }
      await wait(line.startsWith('$') ? 450 : 750);
    }
    caption.textContent = 'Released v2.4'; apply(deskBot, 'finished'); await wait(2800);
  }
});

// ── apps: a ring of marks turning around the crew ──────────────────────────────────────────────────
const APPS = ['github', 'slack', 'gmail', 'notion', 'linear', 'googlecalendar', 'figma', 'stripe', 'googledrive', 'discord', 'spotify', 'trello'];
const orbit = $('#orbit');
const tiles = APPS.filter((k) => BRANDS[k]).map((key) => {
  const m = BRANDS[key], ink = '#F2F2F5';
  const paths = (m.fill ? `<path d="${m.fill}" fill="${ink}"/>` : '') + (m.stroke || []).map((d) => `<path d="${d}" fill="none" stroke="${ink}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>`).join('');
  const el = document.createElement('span'); el.className = 'app'; el.title = m.title;
  el.innerHTML = `<svg viewBox="0 0 24 24" role="img" aria-label="${m.title}">${paths}</svg>`;
  orbit.append(el);
  return el;
});
const orbitCrew = $('#orbit-crew');
[['square', '#2F7BFF', 0], ['circle', '#FF5A36', 110], ['drop', '#2FBF63', 220]].forEach(([shape, color, x], i) => {
  const host = document.createElement('div'); host.style.left = `${x}px`; if (i === 1) { host.style.width = host.style.height = '122px'; host.style.left = '104px'; }
  orbitCrew.append(host); bot(host, { id: `ring-${shape}`, shape, color, badge: false });
});
let ringAngle = 0, ringLast = 0, ringOn = false;
function ring(now) {
  if (!ringOn) return;
  const dt = Math.min(0.05, (now - (ringLast || now)) / 1000); ringLast = now; ringAngle += dt * 0.35;
  const w = orbit.clientWidth, rx = Math.min(300, w * 0.46), ry = 92, cy = orbit.clientHeight - 214;
  tiles.forEach((el, i) => {
    const a = ringAngle + (i / tiles.length) * Math.PI * 2, depth = Math.sin(a);
    const s = 0.7 + 0.42 * (depth + 1) / 2;
    el.style.transform = `translate(${Math.cos(a) * rx}px, ${cy - orbit.clientHeight / 2 + depth * ry}px) scale(${s})`;
    el.style.zIndex = depth > 0 ? 10 : 1;
    el.style.opacity = String(0.45 + 0.55 * (depth + 1) / 2);
  });
  requestAnimationFrame(ring);
}
new IntersectionObserver(([e]) => { ringOn = e.isIntersecting; ringLast = 0; if (ringOn) requestAnimationFrame(ring); }, { threshold: 0.1 }).observe(orbit);
if (reduced) { ringOn = true; ring(0); ringOn = false; }

// ── make it yours ──────────────────────────────────────────────────────────────────────────────────
const COLORS = ['#D5F478', '#F1A87E', '#B2ACEF', '#86C9BE', '#8B5CF6', '#3B82F6', '#22C55E', '#14B8A6', '#F97316', '#EF4444', '#EC4899', '#6366F1', '#A0522D', '#EAB308', '#64748B'];
const maker = bot($('#maker-face'), { id: 'Yours', shape: 'blob', color: '#8B5CF6', badge: false, ring: PANEL });
const shapesBox = $('#maker-shapes'), colorsBox = $('#maker-colors');
for (const shape of AVATAR_SHAPES) {
  const b = document.createElement('button'); b.type = 'button'; b.setAttribute('aria-label', AVATAR_SHAPE_LABELS[shape]); b.setAttribute('aria-pressed', String(shape === 'blob'));
  b.innerHTML = `<svg viewBox="0 0 100 100"><path d="${shapePath(shape)}"/></svg>`;
  b.onclick = () => { maker.setShape(shape); maker.react('hello'); for (const x of shapesBox.children) x.setAttribute('aria-pressed', String(x === b)); };
  shapesBox.append(b);
}
for (const color of COLORS.slice(0, 10)) {
  const b = document.createElement('button'); b.type = 'button'; b.style.background = color; b.setAttribute('aria-label', `Colour ${color}`); b.setAttribute('aria-pressed', String(color === '#8B5CF6'));
  b.onclick = () => { maker.setColor(color); $('#maker-face').style.setProperty('--glow', color + '40'); for (const x of colorsBox.children) x.setAttribute('aria-pressed', String(x === b)); };
  colorsBox.append(b);
}

// ── finale: the crew in the light, as on the icon; they say hello when you arrive ──────────────────
const finaleHost = $('#finale-crew');
const finale = BRAND_CREW.map((m, i) => {
  const el = document.createElement('div');
  el.className = 'crew-bot';
  Object.assign(el.style, { left: `${m.x - 50 * m.scale}%`, top: `${m.y - 50 * m.scale}%`, width: `${m.scale * 100}%`, height: `${m.scale * 100}%`, transform: `rotate(${m.tilt}deg)` });
  finaleHost.append(el);
  return bot(el, { id: ['Orbit', 'Moss', 'Ember'][i], shape: m.shape, color: m.color, badge: false, gaze: { yaw: m.yaw, pitch: m.pitch, eyes: m.eyes, ink: BRAND_EYE },
    halo: i === BRAND_CREW.length - 1 ? { color: BG, width: 9 } : null });
});
let greeted = false;
new IntersectionObserver(([e]) => {
  if (!e.isIntersecting || greeted) return;
  greeted = true; finale.forEach((c, i) => setTimeout(() => c.react('hello'), 150 + i * 160));
}, { threshold: 0.5 }).observe(finaleHost);
