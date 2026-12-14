# Hermes Bridge 3.0 (Jaunty UI)

## App
- New Chats screen (crew roster): search, new bot, unread badges, per-chat drafts.
- New Chat screen: markdown bubbles, code blocks with copy, streaming text, tool-step pills, approval cards (Allow once / Deny), attachments, mic input.
- SQLite store: threads + messages, per-thread agent history, relay + direct threads.
- Bot profile: 8 shapes, 15 colours, per-bot model, voice toggle.
- Settings rebuilt in Jaunty style: relay connection, AI providers (API key / Codex OAuth / Nous OAuth with copyable sign-in link), model picker, voice, permissions.
- Hardened: markdown parser, RecyclerView updates, chat recorder (survives screen closes).

## Relay 1.1.0
- `/status` and `/health` now report version, uptime, pending count, last-seen age.
- `/cmd` accepts `timeout_ms` (1–120 s); 20 MB request cap for file uploads.
- New `/cancel` endpoint; fixed pending-entry leak on send failure; phone-offline guard.
- Verified with `relay/test-upgrade.js` (status, cmd, 2 MB upload, approval push, cancel, history, health).
