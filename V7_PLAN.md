# Hermes Bridge v7 — Three bug fixes (reply voice, Face Flow GPU, exact demo UI)

## Screenshot findings (user-provided)
- Headline clipped: "Your Jarvis needs a fac" — no responsive sizing.
- Four debug-style status lines under orb; duplicate "Listening", duplicate auto-send hints, stray lowercase "connected".
- REAL BUG: chat bubble shows `"Face Flow unavailable (hardware acceleration unavailable) — using the orb instead."` — internal debug text leaked into user UI.
- Multiple inconsistent pinks; secondary text weak; Send button competes with orb.
- User/Hermes/system bubble roles unclear; chat panel clips bubbles.
- Face Flow visual never appears because hardware acceleration check fails.

## Bug 1 — Incoming Hermes message does not speak (voice test works)
Voice test in Settings speaks, but when Hermes replies the phone does not speak. Likely root causes:
- `Prefs.speakReplies(ctx)` defaults to FALSE; Settings toggle may be off.
- `BridgeService` inbound hermes_message branch checks `Prefs.speakReplies` before calling `SpeechOutput.speak` — if no explicit user opt-in, nothing speaks.
- v6 strict voice failed silently on relay path; user wants replies spoken by default.

Fix (Agent A — owns Prefs.kt, BridgeService.kt, VoiceEngine.kt, ExtendedTools.kt, CommandDispatcher.kt, relay/*):
1. Default `speakReplies` to TRUE (new installs), keep existing users' saved value.
2. In BridgeService inbound hermes_message: ALWAYS call `SpeechOutput.speak(text)` (for the caption/orb too), and gate only actual audio playback (mute) on `Prefs.speakReplies`. If strict mode and voice fails, still push `BridgeRuntime.ttsText` so captions work; log error, do not throw.
3. Add `/cmd {action:'voice_status'}` fields: `replySpeakEnabled`, `lastReplyText`, `lastSpeakError`.
4. Ensure `VoiceEngine` relay `/tts` path is primary and errors surface to Prefs.lastVoiceError.
5. Build until BUILD SUCCESSFUL; report md5.

## Bug 2 — Face Flow unavailable (hardware acceleration unavailable)
Fix (Agent B — owns AndroidManifest.xml, FaceFlowView.kt, build.gradle.kts, face-flow assets):
1. Add `android:hardwareAccelerated="true"` on `<application>` and on MainActivity; enable WebGL2 in WebView: `settings.javaScriptEnabled=true`, `setLayerType(View.LAYER_TYPE_HARDWARE, null)`, `WebGL` should work. If WebGL2 genuinely unavailable on device, DO NOT show debug text in chat — fall back silently to the orb (Agent C handles UI copy).
2. Ensure all 20 face-flow assets bundled under assets/face-flow/ (check sizes; head.json 1.35MB, particles-f16.bin 3.24MB, paths ~3.2MB, three.js 2MB).
3. FaceFlowView exposes `beginResponse`, `setLevel`, `endResponse`, `cancelResponse`, `showCaption`, `ready`.
4. Build until BUILD SUCCESSFUL.

## Bug 3 — Exact demo UI (Agent C — owns MainActivity.kt, OrbView.kt, SettingsActivity.kt, BridgeUi.kt)
Reference: /data/workspace/hermes-bridge/reference/speaking-orb-demo.html + speaking-orb.js (READ THEM). The screenshot shows clipped headline "Your Jarvis needs a fac" and debug junk. Required:
1. Headline must fit/wrap cleanly at phone width — "Your Jarvis needs a face." on two lines max, no clipping.
2. Copy exactly from demo: kick `AN INTERFACE FOR YOUR VOICE AGENT`, headline `Your Jarvis needs a face.`, subtitle `It talks, and you can read it with the sound off.`
3. Remove ALL debug status lines from main screen: no "connected" lowercase, no duplicate "Listening", no "auto-sends 3s" duplication, NO "Face Flow unavailable (hardware acceleration unavailable)..." bubble ever. Replace with ONE clean status pill under orb: `Listening — auto-sends after 3s of silence` (or Thinking/Speaking per state).
4. Captions: word-by-word under orb, demo font 600 ~24px/1.3, letter-spacing -.01em, color #f4f1fa, text-wrap balance, active word tinted #ff96d6; use speaking-orb.js caption algorithm (particle-to-glyph feel: words fade/slide in progressively, previous line dims).
5. Colors EXACT demo tokens: bg #07070c, ink #f4f1fa, mute #a49db4, line rgba(255,255,255,.1), chip rgba(255,255,255,.05), kick #d9a3c8, primary #ff96d6 / #1b0c16, focus ring #ff96d6. One accent only. Secondary text #a49db4 (higher contrast).
6. Intro/outro: demo's particle "glyph lands" animation for caption words; orb state transitions smooth (weights lerp k=1-exp(-dt*7)); add subtle fade-in for header and panel on app open (opacity+translateY, <300ms, ease-out). No em dash in visible copy, no emoji.
7. Chat panel: clear roles (user right, Hermes left, system status hidden), scrolls cleanly, no clipped bubbles. Connect/Disconnect contextual (show only the relevant one).
8. Settings: grouped cards, same tokens, no technical dump.
9. Keep 3s silence auto-send, WS, all v3-v6 functionality.
10. Build until BUILD SUCCESSFUL; report md5.

## Deliverable
Parent verifies combined build + publishes APK.
