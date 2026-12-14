# Hermes Bridge v2 — Upgrade Plan (2026-11-17)

Four user requirements:

## R1. App UI: Voice Orb redesign
Reference: https://aqualang89.github.io/shipnotes-components/components/voice-orb/demo.html
(A dark interface with an animated voice orb; states Idle/Listening/Thinking/Speaking;
canvas animation. Save the demo HTML from the web for extraction.)
Rebuild MainActivity UI in this style: full-screen dark surface, central orb that
reflects bridge state (Idle = not connected, Listening = connected+idle,
Thinking = command executing, Speaking = TTS/speaking mode), tap orb to talk
(push-to-talk to Hermes), minimal controls. Keep the technical panel (server URL,
token, permissions buttons) behind a settings drawer/screen. All features kept:
server URL + token fields, SAVE/CONNECT/DISCONNECT, status, last cmd, battery,
grant buttons, pause accessibility, device token display.

## R2. Full Android toolset (modeled on FlipsiBridge android_tool.py)
Reference saved at /data/workspace/hermes-bridge/reference-flipsi-android_tool.py.md
Tools to implement on phone (new protocol actions) + relay passthrough:
- screenshot (MediaProjection API; returns base64 JPEG)
- tap_text, find_nodes, describe_node, wait (element), diff_screen/screen_hash
- long_press, drag, pinch, scroll (direction-based), press_key extended
  (power menu, notifications shade, quick settings, wake, lock, take_screenshot)
- clipboard read/write
- get_apps (installed list), current_app
- TTS speak/speak_stop (TextToSpeech engine)
- mic_record/mic_stop/mic_status (WAV capture), screen_record (MediaProjection)
- events (recent accessibility events buffer) + event_stream toggle
- files_list / files_search / files_count / file_get / file_put / file_delete
  (shared storage via SAF/MediaStore)
- location (FusedLocation or LocationManager, ACCESS_FINE_LOCATION)
- torch (camera flash), volume (audio streams), media control (play/pause/next)
- alarm/timer (AlarmClock intents), notify_reply (reply to notification)
- search_contacts (ContactsContract), send_intent, broadcast
- health (battery/temp), read_widgets (home screen)
Keep existing: ping, observe, act, notifications, notif_action, sms_send, sms_list,
call_log, call, device_info, open_url, open_app.
Relay: /cmd passthrough already generic — no relay changes needed except optional
new endpoint /tools listing. Binary results (screenshot/mic/screen_record/file_get)
return base64 in result; keep payload under relay maxPayload (4MB; raise to 24MB).

## R3. Phone → Hermes control (full agent control from phone)
- Phone app gets a "Talk to Hermes" mode: voice or text input → sends to Hermes.
- Implementation: the app talks to the Telegram bot API directly using the bot
  token (set once in app settings), sending messages as the owner to the bot chat.
  Hermes receives them as normal chat messages and responds; app displays reply.
- Voice: SpeechRecognizer on phone → text → same path. Optional TTS reply via
  android_speak on phone when the reply arrives (user toggle).
- This gives full Hermes control from phone without leaving the app.

## R4. Pairing: token generated inside APK; user gives token to Hermes
- App generates DEVICE_TOKEN itself on first run (SecureRandom 64-hex), shows it
  with copy button + QR.
- User enters ONLY the WebSocket URL in the app (relay URL pre-filled default).
- User copies the token from the app → sends to Hermes (DM) → Hermes puts it in
  relay tokens.env (DEVICE_TOKEN=...) → relay restart → app connects with its token.
- Agent token stays server-side only. Remove the token input field from app UI;
  replace with "Your device token" display + copy/QR + a "connection request"
  status line ("waiting for relay to recognize this token").
- MainActivity shows pairing state: token generated → waiting → connected.

## Security notes carried over
- Accessibility pause toggle retained; audit log screen later.
- SMS/call/SMS-send remain user-granted; consider confirm prompts later.

## Work split (subagents)
- Agent A (relay): R2 relay-side passthrough verification + maxPayload raise +
  /tools listing + nothing breaking; keep tests green (update test.js).
- Agent B (Android app): R1 voice-orb UI, R2 all phone-side tools, R4 token
  generation + pairing UX. Big job; split into B1 (UI) and B2 (tools) if needed.
- Agent C (Hermes integration): R3 phone→Hermes control (Telegram bot API from
  app is B's job; C documents usage + wires agent-side helpers/aliases).
- Build + deliver: rebuild APK, publish, send to user.
