# Hermes Bridge

Personal bridge between an Android phone and an AI agent (Hermes). The phone runs a Kotlin/Compose app that connects outbound over WebSocket to a small Node relay on a server; the agent drives the phone through the relay's HTTP API — chat, screenshots, taps, notifications, calls, SMS, files, schedule triggers.

```
 Agent (server)  ──HTTP──▶  Relay (Node, :3000)  ◀──WS──  Android app (phone)
                                   │
                                   └── scheduler.js  → timed agent commands
```

## Components

| Path | What it is |
|---|---|
| `android/` | Android app, package `ai.hermes.bridge` (Kotlin + Compose, minSdk 26) |
| `relay/` | Node 22 relay: `server.js` (WS + HTTP API), `scheduler.js` + `schedule-store.js` (timed commands), `intent-engine.js` (local triggers) |
| `reference/` | UI reference material (Jaunty design, face-flow, orbs) |
| `PROTOCOL.md` / `PROTOCOL-ADDENDUM.md` | Wire protocol: endpoints, actions, payloads |
| `ANDROID_SPEC.md` | App spec and build constraints |
| `V*_PLAN.md` | Design/iteration plans (historical) |
| `CHANGELOG.md` | Release notes |

## App features

- Chat UI with streaming text, markdown/code blocks, tool-step pills, approval cards (Allow once / Deny)
- Threads + messages in SQLite, per-thread agent history, relay and direct-LLM threads
- Bot profiles (shape, colour, model, voice), TTS/voice input
- AI provider settings: API key presets, Codex OAuth, Nous OAuth
- Device-side tools: accessibility actions, notifications, SMS/calls, screen capture, file pick

## Build the APK

```bash
cd android
ANDROID_HOME=/opt/android-sdk /path/to/gradle-8.7/bin/gradle assembleRelease --no-daemon
```

Signing uses a local keystore (`keystore.jks`, not committed) with `apksigner`.

## Run the relay

```bash
cd relay
npm install
node server.js
```

The relay reads its agent/device tokens from a local config file that is never committed (see `.gitignore`); supply your own before starting.

Then point the app at `ws(s)://<host>:<port>/phone?token=<device-token>` and call the HTTP API with `Authorization: Bearer <agent-token>`.

## Security

- `relay/tokens.env`, signing keystore, runtime logs/state and build outputs are gitignored.
- The relay is meant to sit behind a private network / tunnel; do not expose it publicly without TLS and rotated tokens.
