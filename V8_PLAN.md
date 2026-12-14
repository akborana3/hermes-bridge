# Hermes Bridge v8 — Full UI rebuild "Jaunty style" (deep copy, whole app)

User: "pura ui bekar hai — jaunty.sunnydx.dev isse inspiration le aur pura ui change kar. Small to big, pura iske jesa. Deep analysis aur deep tak copy maar. GitHub vagera source dekh."

## Reference (downloaded, read ALL of these first)
/data/workspace/hermes-bridge/reference/jaunty/
- index.html (page structure), site.css (39KB, full design system), site.js (19KB, interactions)
- character.js (10.8KB) — the CHARACTER RIG: SVG bot faces with eyes, gaze, blink, morphing shapes, reactions
- character-rig.js (18.9KB) — rig pose/material/signals math
- avatar-shapes.js (6KB) — 8 avatar outlines (circle, blob, square, pill, tri, hex, cloud, drop), 48-sample outlines, spring morphing
- fonts: inter.woff2, jetbrains-mono.woff2

## Jaunty design system (copy EXACTLY)
- Colors: --bg #050506, --bg-2 #09090B, --panel #0C0C0F, --panel-2 #121216, --panel-3 #19191E, --line rgba(255,255,255,.08), --line-2 rgba(255,255,255,.14), --ink #F4F4F6, --body #C6C6CD, --mute #8B8B93, --dim #787880
- State colors: thinking #6FA8FF, working/tool #2EA8FF, needs_you #FFB020, done #5BE04A, offline #8A8A93, vermilion #FF5A36, blue #2F7BFF, green #2FBF63
- Type: Inter (600 h1 clamp(58,9.4vw,136)/.92 -.052em; h2 40-76; h3 20), body 17/1.55, mono JetBrains only for code
- Buttons: pill radius 999, height 44 (54 big / 36 small), primary = WHITE bg #050506 text, ghost = inset 1px line-2, active scale(.97)
- Cards: panel bg, 1px line, radius 22-24, inset top highlight rgba(255,255,255,.08), big soft shadows 0 40px 100px -30px black
- Chat screen (phone mock, EXACT): screen bg #000, chat-head (34px face + 9px green #34C759 presence dot with 2.5px black ring, name 15/600, status 12 #A8A8B3), chat-body .me bubble (#171717, radius 18, padding 10/14, max 78%, pop .35s), .bot plain text, .work row (24px face + label #A8A8B3 13), .step pill (#1A1A1A, 12.5px, tick #5BE04A mask, spin), .card radius 14 #111, composer (attach 38px #121214 border #29292e radius 22, draft-pill flex 1 min-height 38, mic, send)
- Grain overlay: fixed SVG fractalNoise opacity .035 over everything
- Film: reveal animations IntersectionObserver threshold .14 rootMargin -6%, stagger --d i*0.07s
- Pop animation: scale from .9 opacity 0 → 1/1 .35s var(--ease cubic-bezier(.16,1,.3,1))
- Status pill: 7px dot + 4px 18% color-mix ring, label 13/500 mute

## Character rig (the face) — port character.js + character-rig.js + avatar-shapes.js to Android
This is the CORE of the look. Port as native Kotlin Canvas (no WebView):
- SVG viewBox 0 0 100 100 body = one closed outline path (48 samples, spring-morphed between 8 shapes)
- Eyes: two dark eye paths (RIG_INK), gaze offset, blink, eye size 1.12, pupils look with pointer/touch
- Badge: top-right 11.4 ring + 8.6 disc in state color with 3 bars (working) / tick (done) / dot (idle)
- Material: linearGradient light top-left → shade bottom-right from color; tint rect animating y by tint signal; alarm rect opacity
- Reactions: boop / annoyed / dizzy on tap; finished = green tick badge 4.5s
- States → signals: idle (gentle float), thinking (eyes drift up), working (bars badge, toolTime), needs_you (turn to viewer, #FFB020), finished, offline (grey grayscale)
- Spring: k=175 d=21 (morph), signals lerp 1-exp(-dt*7), look 1-exp(-dt*9)
- Map app states: disconnected→offline grey, connected idle, listening→idle+mic level mouth?, command running→working #2EA8FF, TTS speaking→working thinking-eyes, needs approval→needs_you
- Bot identity: shape 'circle', color #FF5A36 (Ember-like) for Hermes bot, name "Hermes"

## Files to build (Agent C owns ALL UI files)
1. NEW CharacterFace.kt — the ported rig (Canvas; ~500 lines; draw loop with Choreographer; signals; springs; badge; reactions; tap escalation)
2. NEW avatar-shapes ported inside CharacterFace.kt (8 outlines as FloatArray 48x2, interpolateOutline, outlinePath → Path)
3. MainActivity.kt — rebuild to Jaunty phone screen exactly: chat-head (face 34dp + presence dot + "Hermes" + status text), chat-body (me/bot/work/step/card bubbles EXACT css values), composer (attach pill + draft pill + mic + send), grain overlay (paint noise or bitmap), status pill under face, reveal animations on open (staggered pop), NO pink, NO old tokens, NO debug text
4. SettingsActivity.kt — Jaunty cards (panel bg, radius 24, inset highlight), pill buttons, same fonts/colors
5. OrbView.kt — keep file but it's now UNUSED fallback (keep captions API for fallback); BridgeUi.kt helpers rebuilt to Jaunty tokens
6. Fonts: copy inter.woff2 + jetbrains-mono.woff2 to assets/fonts, load via Typeface from resources (or use default sans-serif if woff2 loading is unreliable — Inter ≈ Roboto acceptable, but TRY woff2 via WebViewTypeface/CustomFont; simplest: use sans-serif-medium/-light weights to approximate)
7. Voice integration unchanged: SpeechOutput/VoiceEngine calls stay; captions now rendered by CharacterFace word-by-word (reuse speaking-orb caption algorithm inside the face view: caption TextView under face, active word tinted #F4F4F6 on #171717 chip — actually demo uses plain white text; keep plain)

## Ownership (avoid conflicts)
- Agent C (UI): CharacterFace.kt, MainActivity.kt, SettingsActivity.kt, OrbView.kt, BridgeUi.kt, res/ if needed, assets/fonts/
- DO NOT touch: VoiceEngine.kt, Prefs.kt, BridgeService.kt, ExtendedTools.kt, CommandDispatcher.kt, FaceFlowView.kt, AndroidManifest.xml, build.gradle.kts, relay/*
- FaceFlowView stays but unused (MainActivity will prefer CharacterFace; keep the class compiling)

## Build
cd /data/workspace/hermes-bridge/android && ANDROID_HOME=/opt/android-sdk /opt/gradle-8.7/bin/gradle assembleDebug -Dorg.gradle.jvmargs=-Xmx4g --offline
Build until SUCCESSFUL; report md5.
