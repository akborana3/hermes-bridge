# Hermes Bridge v5 — Voice fix + exact demo UI (bugfix release)

## Bug 1 — Voice change / API voice not actually used
User report: "Voice change not working and even that api voices are not using, it's sound like you using TTS voice only."

Observed code (v4):
- VoiceEngine.kt POSTs to https://monica.im/api/audio/speech with {input, model:'elevenlabs', voice_id:Prefs.voice(ctx)}, UA Mozilla/5.0, plays MP3 via MediaPlayer.
- On ANY failure (network, HTTP, empty body, MediaPlayer error) it SILENTLY falls back to platform TextToSpeech with no user-visible explanation.
- Prefs.voice(ctx)/setVoice live in Prefs.kt; Settings cycles VoiceEngine.VOICES via CHANGE VOICE.
- Endpoint itself verified from this VM: all 11 voices return real MP3 (HTTP 200, audio/mpeg).
- ADB is NOT connected to the phone right now (only the WS bridge), so runtime logcat is unavailable. The app must self-report diagnostics.

Required fixes (Agent A):
1. NO silent fallback by default. Add Prefs `strictVoice(ctx)` (default TRUE) and `setStrictVoice`. When strict: do NOT call system TTS on failure; instead surface the failure visibly (Toast + persist `Prefs.lastVoiceError`) and finish speaking state so captions don't hang. System TTS only when user explicitly disables strict mode.
2. Add a queryable diagnostic action `voice_status` in ExtendedTools.kt / CommandDispatcher returning JSON: selected voice, strict flag, last HTTP code, last Content-Type, last audio byte count, last error string, last success/fallback timestamp, and whether system TTS was used. This lets us call GET /cmd voice_status over the relay from the phone and see the real reason.
3. Harden the HTTP path: verify Content-Type contains "audio" AND bytes start with ID3 or MP3 sync (0xFF 0xFB/F3/F2) before playing; log full reason with status code and a short body preview on failure. Add Log.i/w with TAG "VoiceEngine" at every transition (request start, response, play, fallback, error).
4. Make voice change authoritative: when user changes voice, call `VoiceEngine.stop()` + persist + send a short confirmation speech through the NEW voice in the same Settings tap (Agent B handles Settings UI, expose `VoiceEngine.speak(text, ctx)` already public). Also expose `VoiceEngine.lastStatus()` returning a small JSONObject so Agent B can render it.
5. Keep existing API signatures so Agent B's files compile.
6. Build until BUILD SUCCESSFUL; report md5 + changes.

Owned by Agent A ONLY: VoiceEngine.kt, Prefs.kt, CaptureService.kt (SpeechOutput), BridgeService.kt, ExtendedTools.kt, CommandDispatcher.kt, AndroidManifest.xml, any new file except UI files.

## Bug 2 — UI must match the speaking-orb demo EXACTLY
User: "check this ui of text, fonts, and neon looks must whole same" and "Whole setting ui need some upgraded".

Reference (already downloaded): /data/workspace/hermes-bridge/reference/speaking-orb-demo.html + speaking-orb.js. READ THEM. Exact tokens from demo CSS:
- background #07070c, ink #f4f1fa, mute #a49db4, line rgba(255,255,255,.1), chip rgba(255,255,255,.05)
- kick: 11px/1 ui-monospace SFMono-Regular Consolas monospace, letter-spacing .2em, uppercase, color #d9a3c8
- h1: 30-48px clamp, line-height 1.05, letter-spacing -.03em, weight 650
- header p: color mute
- orb width min(100%,440px)
- panel buttons: chip bg, 1px line, radius 14dp, padding 12/14, min-height 44dp, text left
- input: chip bg, 1px line, radius 14dp, 16px text, flex 1
- primary button: #ff96d6 bg, #1b0c16 text, transparent border, weight 600, hover #ffb0e0
- states buttons: padding 8/12, min-height 36, 14px, mute; pressed → ink + border rgba(255,255,255,.3)
- caption `.cap`: centered, font 600 24px/1.3, letter-spacing -.01em, color ink, text-wrap balance, min-height 2.7em
- focus ring 2px #ff96d6 offset 2px
- neon: #ff96d6 pink is THE single accent. Use it on primary CTA, focus, active state, and a soft (not glowing) highlight on active caption word. No other accent. No gradient text.

Required (Agent B):
1. MainActivity must visually follow the demo page structure adapted to a phone: mono uppercase kick, headline, subtitle, orb, caption area (word-by-word captions already in OrbView — tune to 22-24sp semibold, letter-spacing ~-0.01em, centered, max 2 lines, ink color, active word tinted #ff96d6), then the chat/panel area styled with the demo's chip buttons and input row. Keep chat bubbles but restyle them within the same token system (user bubble = chip + pink hairline; Hermes bubble = chip + white hairline), never a different accent.
2. OrbView: caption font/size/tracking/colors to demo spec; make sure captions appear for incoming hermes_message (already wired), persist long enough to read, and the active word gets the pink tint while speaking.
3. SettingsActivity: full upgrade using same tokens — grouped sections with mono uppercase section headers (#d9a3c8), chip cards with 1px line + 14dp radius, switches/buttons following demo button spec, voice section showing current voice, CHANGE VOICE and TEST VOICE and a STRICT VOICE switch (Prefs.strictVoice) and a VOICE STATUS button that runs /cmd voice_status via BridgeService or simply shows Prefs.lastVoiceError. Keep all existing settings functionality and prefs.
4. Keep all v3/v4 functionality (WS, dispatcher, 3s silence auto-send, chat, no Telegram).
5. Build until BUILD SUCCESSFUL; report md5 + changes.

Owned by Agent B ONLY: MainActivity.kt, OrbView.kt, SettingsActivity.kt, BridgeUi.kt (or a new UI helper). Do NOT touch Agent A's files.

## Deliverable
Parent verifies APK strings (monica.im/voice_id/af_heart present, no telegram), publishes APK + zips.
