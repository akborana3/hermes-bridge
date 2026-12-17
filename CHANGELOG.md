# Hermes Personal changelog

[Download the latest signed APK](https://github.com/akborana3/hermes-bridge/releases/latest) · [Upgrade and verification](docs/release.md)

## 9.3 · Android 16 and privacy

- Target Android 16 while retaining the Android 8 minimum, Personal package and signing identity.
- Explain Accessibility, notification access and overlays before opening Android Settings. Mask credentials, exclude app data from Android backup and keep a bounded crash summary locally.
- Use Android speech for read-aloud by default. Online voice requires a separate opt-in.
- Reject insecure provider URLs, credentials in URLs and ambiguous path segments. Authenticate the phone WebSocket with a device bearer header.
- Acknowledge relay cancellations and withdraw pending phone reviews on cancellation, timeout or disconnect. Update the relay and phone together. Check any action that may already have started.
- Check an Android 13 fixture upgrade and an Android 16 clean install before publication. Verify both downloaded release assets before promoting the draft.

## 9.2 · Jelly Home

- Tap to speak, drag to play and open Chats, Calls, Live & tasks or Studio from Home.
- Choose from five colour themes with light, dark and reduced-motion settings.
- Run supported owner shortcuts locally in Direct and Relay. Correlate progress with the originating chat turn.

## 9.0–9.1 · Live and tasks

- Control the foreground app, manage per-chat queues and review recorded navigation.
- Use a short hands-free session, on-device speech where supported and daily routines.

## 3.0 · Jaunty UI

### App

- New Chats screen (crew roster): search, new bot, unread badges, per-chat drafts.
- New Chat screen: markdown bubbles, code blocks with copy, streaming text, tool-step pills, approval cards (Allow once / Deny), attachments, mic input.
- SQLite store: threads + messages, per-thread agent history, relay + direct threads.
- Bot profile: 8 shapes, 15 colours, per-bot model, voice toggle.
- Settings rebuilt in Jaunty style: relay connection, AI providers (API key / Codex OAuth / Nous OAuth with copyable sign-in link), model picker, voice, permissions.
- Hardened: markdown parser, RecyclerView updates, chat recorder (survives screen closes).

### Relay 1.1.0

- `/status` and `/health` now report version, uptime, pending count, last-seen age.
- `/cmd` accepts `timeout_ms` (1–120 s); 20 MB request cap for file uploads.
- New `/cancel` endpoint. Fixed pending-entry leak on send failure; phone-offline guard.
- Verified with `relay/test-upgrade.js` (status, cmd, 2 MB upload, approval push, cancel, history, health).
