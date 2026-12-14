# Hermes Bridge v3 — Work Order

Two user requirements. Read V2_PLAN.md for context. Source under /data/workspace/hermes-bridge/.

## R5 (bug 1): Remove bot token / chat id — phone becomes a trusted Hermes peer

Current state (to REMOVE): MainActivity + SettingsActivity have a Telegram bot
token field and chat-id handling; TelegramClient.kt code inside MainActivity.kt
posts to api.telegram.org. The app's "talk to Hermes" path must NOT use Telegram.

New design — the phone is an allowlisted Hermes peer over the EXISTING WebSocket:

1. **Relay (relay/server.js)**: add an authenticated agent endpoint
   `POST /agent_message` (same AGENT_TOKEN Bearer auth) with body
   `{text, reply?}`. It forwards `{action:"hermes_message", params:{text, ts}}`
   to the phone over the WS like /cmd does, BUT it is not a command: it is an
   inbound agent→phone message. Also add a persistent queue: messages from the
   phone to the agent arrive as WS messages of shape
   `{type:"phone_message", id, text, ts}`; relay stores the latest 200 in a
   ring buffer and exposes `GET /phone_messages?after=<id>` (Bearer auth) →
   `{ok, messages:[{id, text, ts}]}`. Phone messages are NOT command responses
   — relay must route by `msg.type`.
2. **Phone**: "Talk to Hermes" now works by sending `{type:"phone_message",
   id:<uuid>, text, ts}` over the SAME BridgeService WebSocket whenever the
   user taps the orb and speaks, or types in the box. Receiving: BridgeService
   must also accept inbound `{action:"hermes_message"}` pushes (not tied to a
   pending command id) and hand the text to MainActivity via a broadcast —
   displayed under the orb, and optionally spoken via TTS (existing toggle).
   Remove ALL Telegram bot token / chat id UI and code.
3. **Hermes side (this machine)**: a tiny poller script
   /data/workspace/hermes-bridge/agent-listener.mjs: polls GET /phone_messages
   every 3s with AGENT_TOKEN, and for each new message runs it through the
   Hermes gateway as if typed by the owner. Simplest reliable integration:
   the script writes new messages to a file AND prints them; the agent (me)
   reads them when pinged. ALSO: when the poller sees a message it POSTs
   /agent_message with my reply text (composed by the script calling the
   gateway CLI `hermes agent --message ...` if available; otherwise it just
   appends to /data/workspace/hermes-bridge/inbox.md for the agent to notice).
   Keep the script simple and robust; document in SKILL.md.
4. Update the app Settings screen: remove bot-token field; add nothing (the
   WS URL is all that's needed). Update the reply TextView text under the orb.
5. Update relay test.js: cover /agent_message forward (fake phone receives
   hermes_message), phone_message ring buffer + /phone_messages pagination,
   auth on both. Keep all existing tests passing.

## R6 (bug 2): UI upgrade — merge Signal Orb aesthetics + polish

Reference: /data/workspace/hermes-bridge/reference/signal-orb-demo.html and
signal-orb.js (saved). Key visual differences vs current OrbView.kt:
- 4 states: listening (warm amber 255,185,105), thinking (violet 178,151,255),
  searching (cyan 97,219,249), done (green 136,239,194) — blended smoothly
  between state changes (weights lerp, k=1-exp(-dt*7)).
- ~6000 particles on phone, Fibonacci sphere distribution with jitter.
- Distinct GEOMETRY per state, not just color: listening = organic membrane
  displaced by level (wave=8+level*22, radius ~192); thinking = braided
  toroidal knot (theta=u*tau*3+t*.57, phi=u*tau*8-t*.48, rt=137+41cos(phi)+24sa);
  searching = three tilted orbital bands with bright heads; done = particle
  seal ring + tick mark.
- Halo radial gradient behind, additive blending, depth-sorted alpha
  (alpha=.22+.72*depth, perspective 850/(850-vz)), dot with solid core +
  faint halo + white spark for near particles (vz>75).
- Spin t*.23.

Implement in OrbView.kt as a rewritten native Canvas renderer with the four
geometries and smooth state-weight blending (keep Canvas; no GL needed at 6000
points if we keep it to ~4000 for perf — but DO keep the four geometries and
color blending; use Paint CAP_ROUND dots, additive via PorterDuff.Mode.ADD on
an offscreen layer). Map app states: disconnected→listening(dimmed)/idle, 
connected→listening, command running→thinking, TTS speaking→speaking (use
'done' green geometry while speaking then back). Mic level drives `level`
during listening.

UI polish beyond the orb (keep dark #050507, Inter-ish):
- State label: small caps, letter-spaced, colored to match orb state.
- Add the demo's second line under the state ("A soft pulse. Ready for your
  input." style helper text that changes per state).
- Pill buttons: proper 40dp height, 1dp stroke #33333F, ripple.
- Add a top app bar: "HERMES" wordmark left, connection dot + device name right.
- Reply/log area: rounded card (#121218), monospaced log lines, auto-scroll.
- Settings screen: card-grouped sections (Connection / Permissions / Capture /
  Agent link), section headers in caps #92909F, everything else same.
- Add haptic feedback on orb tap.

## Deliverable
Rebuild APK (gradle assembleDebug, ANDROID_HOME=/opt/android-sdk, --offline),
report md5 + what changed. Do NOT touch relay/ (other agent) except: phone
message/agent message protocol is specified above — the Android agent
implements the phone side only. Relay agent handles relay/ and agent-listener.
