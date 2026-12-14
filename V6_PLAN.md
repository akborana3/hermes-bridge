# Hermes Bridge v6 — Voice fix (server-side proxy) + Face Flow UI

## Bug: voice still not working after v5.1 rate-limit fix
Root causes identified:
1. Phone direct monica.im call → rate limit (HTTP 200 + JSON 429 body). v5.1 added retries/cache/truncation but user still reports no voice.
2. Phone se live `voice_status` nahi mil paya kyunki relay process band tha (restart kiya gaya ab). Ab `POST /cmd {action:'voice_status'}` se detail dekha ja sakta hai.

Robust fix (Agent A — owns relay/server.js, relay/test.js, phone-auto-reply.mjs, NEW relay/tts-proxy.mjs; and Android VoiceEngine.kt only):

### Relay-side TTS proxy (preferred path)
- New endpoint `POST /tts` on relay server (Bearer AGENT_TOKEN auth for agent; ALSO accept DEVICE_TOKEN bearer from phone so the phone can call it with its device token). Body `{text, voice}`.
- Relay calls monica.im from THIS machine (server-side IP, not phone's mobile network), handles 429 JSON-in-200 with backoff, caches MP3 by sha256(text+voice) in /data/workspace/hermes-bridge/relay/tts-cache (max 100 files), and returns audio/mpeg bytes. Serialize outgoing monica.im calls through a simple promise queue (max 1 concurrent) to avoid rate limiting. Cap text at 450 chars.
- Add GET /tts/status → {cacheEntries, queued, lastError, lastVoice, lastHttpCode} for diagnostics.
- Keep existing endpoints intact; update relay/test.js with a /tts test (skip network if no connectivity — use a mocked flag or just verify auth/validation paths).
- Update phone-auto-reply.mjs prompt/voice status if needed.

### Android side (Agent A also owns VoiceEngine.kt)
- `VoiceEngine.speak` should call the relay `/tts` endpoint using the DEVICE_TOKEN (from Prefs; expose helper if needed) at the same server URL (Prefs.serverUrl) with `/tts` path, falling back to direct monica.im only if relay /tts fails, then system TTS only if strict mode off.
- Keep all public APIs unchanged. lastStatus() gains `engine` field: 'relay' | 'direct' | 'system'.
- Build until BUILD SUCCESSFUL; report md5.

## Face Flow UI (Agent B — owns MainActivity.kt, OrbView.kt, SettingsActivity.kt, NEW FaceFlowView.kt, AndroidManifest.xml, app/build.gradle.kts assets config)
Source downloaded at /data/workspace/hermes-bridge/reference/face-flow/ (index.html, scene.js, dialogue-controller.js, vendor/three-r180.js, vendor/motion.js, assets/*.bin/json/woff2). Need these extra assets still to download: vendor/motion.js, vendor/three-r180.js, assets/head.json, particles-f16.bin, path-ids-mobile.bin, paths-normal-f16.bin, paths-position-f16.bin, runtime-info.json, big-shoulders.woff2, onest.woff2, audio/voice-timeline.wav (or remove the audio element). API: `window.faceFlow` after `window.faceReady === true`; call `beginResponse(id)`, `setLevel(0..1, id)`, `endResponse(id)`, `cancelResponse(id)`, `attachAudioNode(source)`.

- Copy face-flow web files into Android assets (android/app/src/main/assets/face-flow/). Remove demo controls from index.html (or use mode=dialogue and hide dialogue-controls). Keep only canvas + caption area.
- Create `FaceFlowView.kt`: an Android WebView that loads `file:///android_asset/face-flow/index.html?mode=dialogue`, enables JS, sets a JavascriptInterface `HermesBridge` with methods from Kotlin: `onFaceReady()`, `beginResponse(id)`, `setLevel(level,id)`, `endResponse(id)`, `cancelResponse(id)`, `showCaption(text)`. Inject a small JS shim after page load that wires `window.faceFlow` to HermesBridge and exposes `window.hermesFace.begin(text)/level(v)/end()/cancel()/caption(text)`.
- MainActivity: replace OrbView 3D orb with FaceFlowView as the primary visual (keep OrbView class in tree but unused, or keep as fallback toggle in Settings). On Hermes reply: beginResponse, stream caption text, call endResponse when SpeechOutput finishes. While user speaks: setLevel driven by amplitude. Top bar/settings/chat bubbles stay from v5.
- Settings: add toggle "Face Flow visual" on/off (fallback OrbView) — save in Prefs (agent B may add Prefs keys? NO — Prefs owned by A. Use a separate SharedPreferences file in Settings/FaceFlowView directly, or ask A to add faceFlowEnabled(ctx)/setFaceFlowEnabled. Prefer local SharedPreferences in FaceFlowView companion to avoid conflict).
- Set WebView hardware acceleration enabled in manifest for the activity if needed. Ensure WebGL2 available; if not, fallback to OrbView.
- Build until BUILD SUCCESSFUL; report md5.

## Deliverable
Parent verifies APK + publishes APK, skill zip, source zip.
