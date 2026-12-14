// Generated from apps/mobile/src/lib/character-rig.ts. Do not edit.
export const REST_SIGNALS = { working: 0, tool: 0, thinking: 0, needs: 0, error: 0, offline: 0, upload: 0, look: 0, lookX: 0, lookY: 0 };
export const REACTION_SECONDS = { none: 0, hello: 1.1, finished: 2.6, boop: 1.5, annoyed: 1.7, dizzy: 2.4, received: 1.2 };
export function signalsFor(state, needs = false, activity, look) {
    'worklet';
    const busy = state === 'working';
    return {
        working: busy ? 1 : 0, tool: busy && activity === 'tool' ? 1 : 0, thinking: busy && activity === 'thinking' ? 1 : 0,
        needs: needs || state === 'needs_you' ? 1 : 0, error: state === 'error' ? 1 : 0, offline: state === 'offline' ? 1 : 0,
        upload: activity === 'upload' ? 1 : 0, look: look ? 1 : 0, lookX: look ? look.x : 0, lookY: look ? look.y : 0,
    };
}
export function badgeFor(state, needs = false, done = false) {
    'worklet';
    if (state === 'offline')
        return 'none';
    if (needs || state === 'needs_you')
        return 'needs';
    if (state === 'error')
        return 'error';
    if (state === 'working')
        return 'working';
    return done ? 'done' : 'none';
}
function clamp(n, lo, hi) {
    'worklet';
    return Math.max(lo, Math.min(hi, n));
}
function mix(a, b, t) {
    'worklet';
    return a + (b - a) * t;
}
function smooth(n) {
    'worklet';
    const v = clamp(n, 0, 1);
    return v * v * (3 - 2 * v);
}
/** Overshoots then settles: the eye arrives, the head catches up. */
function settle(n) {
    'worklet';
    const v = clamp(n, 0, 1), c = 1.9;
    return 1 + (c + 1) * Math.pow(v - 1, 3) + c * Math.pow(v - 1, 2);
}
/** in / hold / out envelope, 0..1. */
function clip(age, start, attack, hold, release) {
    'worklet';
    return smooth((age - start) / attack) * (1 - smooth((age - start - attack - hold) / release));
}
/** Deterministic 0..1 noise from two integers; no per-frame randomness. */
export function rigHash(seed, index) {
    'worklet';
    let h = (seed ^ Math.imul(index + 1, 0x9E3779B1)) >>> 0;
    h = Math.imul(h ^ (h >>> 16), 0x85EBCA6B) >>> 0;
    h = Math.imul(h ^ (h >>> 13), 0xC2B2AE35) >>> 0;
    return ((h ^ (h >>> 16)) >>> 0) / 4294967296;
}
const GLANCE_SLOT = 2.9;
function glanceTarget(seed, slot) {
    'worklet';
    // Roughly two of every five slots look somewhere; the rest rest on the viewer.
    if (rigHash(seed, slot * 3) > .42)
        return [0, 0];
    const side = rigHash(seed, slot * 3 + 1) * 2 - 1, up = rigHash(seed, slot * 3 + 2) * 2 - 1;
    return [side * .62, up * .2 - .04];
}
export function blinkAt(t, seed) {
    'worklet';
    // One blink window per 3.4 s slot, jittered; one in four is a double blink.
    const slot = Math.floor(t / 3.4), local = t - slot * 3.4, at = .5 + rigHash(seed, slot * 7 + 11) * 2.2;
    const twice = rigHash(seed, slot * 7 + 12) > .75 ? clip(local, at + .26, .06, .02, .12) * .85 : 0;
    return Math.max(clip(local, at, .065, .03, .15), twice);
}
/** toolTime is the integral of the blended tool weight over active seconds. Keep it across activity
 * changes: multiplying elapsed time by a changing speed would scrub through past animation cycles. */
export function rigPose(time, seed, s, reaction = 'none', age = 99, moving = true, toolTime = 0) {
    'worklet';
    const phase = (seed % 9973) / 9973 * 40;
    const t = moving ? time + phase : 0;
    const awake = 1 - s.offline, calm = awake * (1 - s.error);
    const busy = Math.max(s.working, s.tool, s.thinking);
    // ── alive ────────────────────────────────────────────────────────────────
    const bob = moving ? Math.sin(t * Math.PI / 2.6) : 0;
    const slot = Math.floor(t / GLANCE_SLOT), local = (t - slot * GLANCE_SLOT) / GLANCE_SLOT;
    const from = glanceTarget(seed, slot - 1), to = glanceTarget(seed, slot);
    const eyeLead = moving ? settle(local / .16) : 1, headFollow = moving ? smooth((local - .04) / .3) : 1;
    let yaw = mix(from[0], to[0], eyeLead), pitch = mix(from[1], to[1], eyeLead);
    let roll = mix(from[0], to[0], headFollow) * 5.5;
    let blink = moving ? blinkAt(t, seed) : 0;
    // ── signal ───────────────────────────────────────────────────────────────
    const read = moving ? Math.sin(t * 1.5 + toolTime * 1.9) : 0;
    const drift = moving ? Math.sin(t * .55) : 0;
    const free = calm * (1 - s.needs) * (1 - s.look) * (1 - s.upload);
    yaw = yaw * free * (1 - busy) + busy * free * mix(read * .3, .48 + drift * .1, s.thinking) + s.look * clamp(s.lookX, -1, 1) * .8;
    pitch = pitch * free * (1 - busy) + busy * free * mix(.13 + s.tool * .05, -.34 + drift * .05, s.thinking)
        + s.look * clamp(s.lookY, -1, 1) * .5 + s.error * .16 + s.offline * .2 + s.upload * .3;
    roll = roll * free * (1 - busy) + busy * free * read * 1.6 * (1 - s.thinking) + s.thinking * free * 5;
    const call = moving ? clip(t % 4.2, .4, .16, .12, .5) : 0;
    roll += s.needs * (6.5 + call * 4) - s.error * 5;
    let lift = bob * .9 * calm + s.needs * call * 3.2 - s.error * 1.2 - s.offline * 2;
    let sx = 1 + bob * .006 * calm, sy = 1 - bob * .006 * calm, scale = 1, shiftX = 0;
    let tint = mix(mix(.44, .82 + (moving ? Math.sin(t * 1.3) * .05 : 0), busy), .66, s.error);
    tint = mix(tint, .5, s.needs) * (1 - s.offline * .8);
    let flash = 0, badge = 1;
    // Eyes start as the resting capsule and are reshaped by signals, then by reactions.
    let w = 5, h = mix(11.4, 9.4, s.tool) * (1 + s.needs * .14), round = 1, lid = 0, lidTilt = 0, floor = 0, bend = 0, gap = 11.6, eyeRoll = 0;
    // error: flat dashes. offline: closed. upload: sleepy bowls.
    w = mix(w, 7.4, s.error);
    h = mix(h, 2.5, s.error);
    w = mix(w, 6.6, s.offline);
    h = mix(h, 1.5, s.offline);
    bend += s.offline * .5;
    w = mix(w, 7, s.upload);
    h = mix(h, 5.4, s.upload);
    lid = Math.max(lid, s.upload * .52);
    lid = Math.max(lid, s.tool * .16);
    let leftOpen = 1, rightOpen = 1;
    // ── reaction ─────────────────────────────────────────────────────────────
    if (moving && reaction !== 'none' && age >= 0 && age < REACTION_SECONDS[reaction] + .2) {
        if (reaction === 'hello') {
            const pop = settle(age / .42);
            scale *= mix(.55, 1, pop);
            const wide = clip(age, .1, .14, .25, .35);
            h *= 1 + wide * .22;
            lift += wide * 2.4;
            blink = Math.max(blink, clip(age, .62, .06, .02, .14));
        }
        else if (reaction === 'finished') {
            // Turns away, content. The working tint drains while it holds the pose.
            const e = clip(age, 0, .34, 1.35, .7);
            yaw = mix(yaw, .62, e);
            pitch = mix(pitch, -.3, e);
            roll = mix(roll, 13, e);
            w = mix(w, 7.6, e);
            h = mix(h, 2.3, e);
            bend = mix(bend, 1.2, e);
            eyeRoll += e * .16;
            lift += clip(age, 0, .16, .05, .4) * 4.5;
            tint = mix(tint, .22, e);
        }
        else if (reaction === 'boop') {
            const hit = clip(age, 0, .05, .04, .3), wince = clip(age, .02, .07, .16, .28), recover = clip(age, .42, .12, .04, .3);
            sx += hit * .1;
            sy -= hit * .1;
            lift -= hit * 2.2;
            h = mix(h, 4.4, wince) * (1 + recover * .22);
            w = mix(w, 4.6, wince);
            round = mix(round, .25, wince);
            flash = clip(age, 0, .04, .1, .5);
            tint *= smooth((age - .25) / 1.15);
            badge = smooth((age - .7) / .16) * (1 + clip(age, .78, .08, .02, .2) * .18);
        }
        else if (reaction === 'annoyed') {
            const e = clip(age, 0, .1, .95, .45), shake = clip(age, .05, .05, .2, .25);
            yaw = mix(yaw, 0, e);
            pitch = mix(pitch, .06, e);
            roll = mix(roll, 0, e);
            w = mix(w, 7.2, e);
            h = mix(h, 6.4, e);
            lid = Math.max(lid, e * .46);
            lidTilt = e * .5;
            gap += e * 1.4;
            shiftX += shake * Math.sin(age * 58) * 1.5;
            flash = clip(age, 0, .04, .06, .35);
            tint *= 1 - e * .85;
            badge = smooth((age - 1.25) / .16) * (1 + clip(age, 1.33, .08, .02, .2) * .18);
            blink = 0;
        }
        else if (reaction === 'dizzy') {
            const e = clip(age, 0, .14, 1.35, .7), swell = clip(age, 0, .12, .2, .6);
            scale *= 1 + swell * .13;
            roll += e * Math.sin(age * 7.5) * 11;
            yaw = mix(yaw, Math.sin(age * 9) * .42, e);
            pitch = mix(pitch, Math.cos(age * 9) * .3, e);
            h = mix(h, 5.2, e);
            w = mix(w, 5.2, e);
            round = mix(round, .3, clip(age, 0, .1, .3, .4));
            eyeRoll += e * age * 5;
            flash = clip(age, 0, .04, .08, .4);
            tint *= 1 - e * .7;
            badge = smooth((age - 1.95) / .16) * (1 + clip(age, 2.03, .08, .02, .2) * .18);
            blink = 0;
        }
        else if (reaction === 'received') {
            const gulp = clip(age, 0, .12, .12, .5);
            sy += gulp * .07;
            sx -= gulp * .05;
            lift -= gulp * 1.5;
            blink = Math.max(blink, clip(age, .1, .07, .2, .2));
        }
    }
    const lidded = (1 - blink * .96);
    leftOpen *= lidded;
    rightOpen *= lidded;
    // Dizzy eyes counter-rotate; everything else rolls them together. Normalised so a rest pose never carries -0.
    const leftRoll = eyeRoll ? (reaction === 'dizzy' ? -eyeRoll : eyeRoll) : 0, rightRoll = eyeRoll ? -eyeRoll : 0;
    const left = { x: -gap, y: 0, w, h: Math.max(.9, h * leftOpen), round, lid: leftOpen < .5 ? 0 : lid, lidTilt, floor, bend: bend + (1 - leftOpen) * .25, roll: leftRoll };
    const right = { x: gap, y: 0, w, h: Math.max(.9, h * rightOpen), round, lid: rightOpen < .5 ? 0 : lid, lidTilt: -lidTilt, floor, bend: bend + (1 - rightOpen) * .25, roll: rightRoll };
    return {
        yaw: clamp(yaw, -1.05, 1.05) * awake, pitch: clamp(pitch, -.7, .7), lift, shiftX: shiftX + yaw * 2.2 * awake, tilt: roll * awake, sx, sy, scale,
        opacity: 1 - s.offline * .45, grey: s.offline, tint: clamp(tint, 0, 1), alarm: s.error, flash, slot: s.upload,
        left, right,
        badge: clamp(badge, 0, 1.2), wave: moving ? (t * .9 + toolTime) % 1 : 0, waveSpeed: mix(.9, 1.9, s.tool),
    };
}
/** Points per eye outline. Small faces use fewer; the editor uses more. */
export function eyeSamples(size) {
    'worklet';
    return size < 44 ? 14 : size < 120 ? 22 : 34;
}
export function faceSurface(outline, cx, cy) {
    'worklet';
    const radii = [], count = outline.length / 2, steps = 64;
    for (let i = 0; i < steps; i++) {
        const a = i * Math.PI * 2 / steps, dx = Math.cos(a), dy = Math.sin(a);
        let nearest = 100;
        for (let j = 0; j < count; j++) {
            const k = (j + 1) % count, ax = outline[j * 2] - cx, ay = outline[j * 2 + 1] - cy;
            const ex = outline[k * 2] - outline[j * 2], ey = outline[k * 2 + 1] - outline[j * 2 + 1];
            const cross = dx * ey - dy * ex;
            if (Math.abs(cross) < 1e-8)
                continue;
            const distance = (ax * ey - ay * ex) / cross, along = (ax * dy - ay * dx) / cross;
            if (distance > 0 && along >= -1e-7 && along <= 1 + 1e-7)
                nearest = Math.min(nearest, distance);
        }
        radii.push(nearest);
    }
    return { cx, cy, radii, coreRadius: Math.min(43, Math.min(...radii) * 1.45) };
}
/** Rotate a point ON a sphere, rather than adding pitch to its latitude. The latter makes both eyes
 * move vertically together and misses the opposing slopes visible in Novra's diagonal turn. */
export function rotateFacePoint(u, v, yaw, pitch, radius = 43) {
    'worklet';
    const lon = u / radius, lat = v / radius;
    const x = Math.sin(lon) * Math.cos(lat), y = Math.sin(lat), z = Math.cos(lon) * Math.cos(lat);
    const X = x * Math.cos(yaw) + z * Math.sin(yaw), Z = z * Math.cos(yaw) - x * Math.sin(yaw);
    return [X, y * Math.cos(pitch) + Z * Math.sin(pitch), Z * Math.cos(pitch) - y * Math.sin(pitch)];
}
export function projectSurfacePoint(point, surface) {
    'worklet';
    const a = (Math.atan2(point[1], point[0]) + Math.PI * 2) % (Math.PI * 2);
    const f = a / (Math.PI * 2) * surface.radii.length, i = Math.floor(f), t = f - i;
    const rim = surface.radii[i % surface.radii.length] * (1 - t) + surface.radii[(i + 1) % surface.radii.length] * t;
    // A smooth central cap, with silhouette deformation increasing towards the limb.
    // core <= 1.45 * minimum rim keeps the radial map monotone: no folds near narrow edges.
    const rho2 = Math.min(1, point[0] * point[0] + point[1] * point[1]);
    const radius = surface.coreRadius + (rim - surface.coreRadius) * rho2;
    return [surface.cx + point[0] * radius, surface.cy + point[1] * radius];
}
/** Sample the eye in tangent space, rotate it in 3D, clip the rear hemisphere, then project.
 * The hidden eye disappears behind the limb instead of reflecting or sticking to a flat clipping edge. */
export function eyePath(e, yaw, pitch, cx, cy, radius, samples, surface) {
    'worklet';
    const cosR = Math.cos(e.roll), sinR = Math.sin(e.roll);
    // Rotation is shared by every sampled point; do not recompute four trig functions per vertex.
    const cosY = Math.cos(yaw), sinY = Math.sin(yaw), cosP = Math.cos(pitch), sinP = Math.sin(pitch);
    const w = Math.max(.5, e.w), h = Math.max(.5, e.h), r = Math.max(.05, clamp(e.round, 0, 1) * Math.min(w, h));
    const ex = w - r, ey = h - r, arc = Math.PI * r / 2, perimeter = 4 * (ex + ey + arc);
    const top = -h + e.lid * 2 * h, bottom = h - e.floor * 2 * h;
    const points = [];
    for (let i = 0; i < samples; i++) {
        let s = (i % samples) / samples * perimeter, x = 0, y = 0;
        if (s < ex) {
            x = s;
            y = -h;
        }
        else if ((s -= ex) < arc) {
            x = ex + r * Math.sin(s / r);
            y = -ey - r * Math.cos(s / r);
        }
        else if ((s -= arc) < 2 * ey) {
            x = w;
            y = -ey + s;
        }
        else if ((s -= 2 * ey) < arc) {
            x = ex + r * Math.cos(s / r);
            y = ey + r * Math.sin(s / r);
        }
        else if ((s -= arc) < 2 * ex) {
            x = ex - s;
            y = h;
        }
        else if ((s -= 2 * ex) < arc) {
            x = -ex - r * Math.sin(s / r);
            y = ey + r * Math.cos(s / r);
        }
        else if ((s -= arc) < 2 * ey) {
            x = -w;
            y = ey - s;
        }
        else if ((s -= 2 * ey) < arc) {
            x = -ex - r * Math.cos(s / r);
            y = -ey - r * Math.sin(s / r);
        }
        else {
            s -= arc;
            x = -ex + s;
            y = -h;
        }
        const lidLine = top + e.lidTilt * x;
        if (y < lidLine)
            y = lidLine;
        if (y > bottom)
            y = bottom;
        y += e.bend * (x * x / w - w * .33) * .55;
        const rx = x * cosR - y * sinR + e.x, ry = x * sinR + y * cosR + e.y;
        const lon = rx / radius, lat = ry / radius, cosLat = Math.cos(lat);
        const px = Math.sin(lon) * cosLat, py = Math.sin(lat), pz = Math.cos(lon) * cosLat;
        const X = px * cosY + pz * sinY, Z = pz * cosY - px * sinY;
        points.push([X, py * cosP + Z * sinP, Z * cosP - py * sinP]);
    }
    const front = [];
    for (let i = 0; i < points.length; i++) {
        const a = points[i], b = points[(i + 1) % points.length];
        if (a[2] >= 0)
            front.push(a);
        if ((a[2] >= 0) !== (b[2] >= 0)) {
            const t = a[2] / (a[2] - b[2]);
            front.push([mix(a[0], b[0], t), mix(a[1], b[1], t), 0]);
        }
    }
    if (front.length < 3)
        return '';
    const projected = front.map(p => surface ? projectSurfacePoint(p, surface) : [cx + p[0] * radius, cy + p[1] * radius]);
    const round = (n) => Math.round(n * 1000) / 1000;
    const last = projected[projected.length - 1], first = projected[0];
    let d = `M${round((last[0] + first[0]) / 2)} ${round((last[1] + first[1]) / 2)}`;
    for (let i = 0; i < projected.length; i++) {
        const a = projected[i], b = projected[(i + 1) % projected.length];
        d += `Q${round(a[0])} ${round(a[1])} ${round((a[0] + b[0]) / 2)} ${round((a[1] + b[1]) / 2)}`;
    }
    return d + 'Z';
}
/** Eyes only change shape during glances, blinks and clips; between them the key is stable and no path is rebuilt.
 * `detail` shrinks the bins for larger faces (Avatar passes size / 52) so a rebuild never lags by a visible step. */
export function eyeKey(p, detail = 1) {
    'worklet';
    const q = (v, step) => Math.round(v * detail / step);
    return q(p.yaw, .012) * 7 + q(p.pitch, .012) * 131 + q(p.left.h, .12) * 1009 + q(p.right.h, .12) * 3001 + q(p.left.w, .12) * 7919
        + q(p.left.bend, .04) * 104729 + q(p.left.lid, .03) * 15485863 + q(p.left.roll, .03) * 32452843 + q(p.left.round, .05) * 49979687 + q(p.left.x, .1) * 67867967;
}
// ── Material ─────────────────────────────────────────────────────────────────
function channel(hex, at) { return parseInt(hex.slice(at, at + 2), 16); }
function normalHex(color) {
    const raw = color.replace('#', '');
    const full = raw.length === 3 ? raw.split('').map(v => v + v).join('') : raw.slice(0, 6);
    return /^[0-9a-f]{6}$/i.test(full) ? full : 'FF6B00';
}
export function mixHex(a, b, amount) {
    const x = normalHex(a), y = normalHex(b);
    return '#' + [0, 2, 4].map(i => Math.round(channel(x, i) + (channel(y, i) - channel(x, i)) * amount).toString(16).padStart(2, '0')).join('');
}
export const RIG_INK = '#0B0B0D';
export const RIG_ALARM = '#F0453A';
export const RIG_BADGE = { working: '#2EA8FF', needs: '#FFB020', error: '#F0453A', done: '#5BE04A' };
/** Soft ceramic: the whole body carries identity, with a warm highlight and a cool coloured shadow.
 * Compact forms keep more pigment, but never lose eye contrast. Shared by native and the live webpage. */
export function rigMaterial(color, dark, solid = false) {
    const identity = '#' + normalHex(color);
    return {
        light: mixHex(identity, '#FFF5E8', solid ? .10 : dark ? .32 : .24),
        shade: mixHex(identity, '#25213D', solid ? .02 : .06),
        tint: mixHex(identity, '#FFFFFF', .08), tintDeep: identity, alarm: mixHex(RIG_ALARM, '#FFFFFF', .3),
        rim: dark || solid ? 'transparent' : '#0000001F',
    };
}
