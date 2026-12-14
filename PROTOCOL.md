# Hermes Bridge Protocol v1

Relay: Node 22 (ws package). Phone = outbound WebSocket client. Agent = HTTP caller on same VM.

## Endpoints (relay, port 3000)
- `GET /status` → `{phone_connected, device_name, last_seen, cmd_count}` (token auth via `Authorization: Bearer <AGENT_TOKEN>`)
- `POST /cmd` body `{id, action, params}` → forwards to phone over WS, waits for result (timeout 30s) → `{ok, id, result}` or `{ok:false, error}`. Same Bearer auth.
- `WS /phone?token=<DEVICE_TOKEN>` → phone connects here. Relay tags it as THE phone (single device).
- Auth: env `AGENT_TOKEN` (agent HTTP) and `DEVICE_TOKEN` (phone WS). Reject wrong tokens with 401/close 4401.

## Command contract (JSON, phone side)
All: request `{id, action, params}` → response `{id, ok, result|error}`.
- `ping` → `{uptime_ms, battery_pct, device}`
- `observe` → accessibility snapshot: `{app, activity, nodes:[{id, text, desc, cls, clickable, bounds, focused}]}` (max ~400 nodes, skip invisible)
- `act` params `{type: tap|swipe|text|back|home|recents, x?,y?,x2?,y2?,text?,node_id?}` → `{done:true}`
- `notifications` → list of active notifications `{key, app, title, text}`
- `notif_action` `{key, act: dismiss|open|reply, text?}`
- `sms_send` `{to, body}`; `sms_list` `{limit?}` recent threads/messages
- `call_log` `{limit?}`; `call` `{number}` (places call via CALL intent)
- `device_info` → `{model, android_ver, battery, storage_free_gb, permissions:{...granted booleans}}`

Error shape: `{id, ok:false, error:"..."}`.

## Deployment
- Code: /data/workspace/hermes-bridge/relay/server.js (+package.json). `npm i ws` only.
- Run persistently: systemd user service or `terminal background` w/ persist_on_release; log to file.
- Public URL: `instabox-port publish 3000` (prints https URL). Phone uses `wss://<url>/phone`.
- Config file /data/workspace/hermes-bridge/relay/tokens.env: AGENT_TOKEN=..., DEVICE_TOKEN=<10+ chars>. Generate strong randoms, chmod 600.
