# Hermes Bridge v9 — Full Jaunty feature parity + server upgrade

Deep reference: /data/workspace/hermes-bridge/reference/jaunty/ (index.html, site.css, site.js, character.js, character-rig.js, avatar-shapes.js, guide.html). READ site.js sections: maker (line ~264), approval (~196), chat (~160), computer/term (~215).

## Jaunty features to port (priority order)
1. MAKER / bot identity: 8 shapes (circle blob square pill tri hex cloud drop) + 15 colors. site.js COLORS = ['#D5F478','#F1A87E','#B2ACEF','#86C9BE','#8B5CF6','#3B82F6','#22C55E','#14B8A6','#F97316','#EF4444','#EC4899','#6366F1','#A0522D','#EAB308','#64748B']. Shape picker + color swatches in Settings; persist; apply to CharacterFace (setShape/setColor with spring morph + hello reaction).
2. APPROVAL flow (needs_you): agent asks to run something risky → phone shows approval card (face + title + command code + Deny/Allow-once pills) → decision sent back → card resolves to "Allowed once"/"Denied" with tick/cross, face finished/annoyed.
3. TOOL STEPS in chat: work row (small face + "Running …") then step pill (tick #5BE04A "Ran … · N passed" or spin while running). Driven by server tool_step events.
4. STREAMING replies: typewriter reveal of Hermes text into a bot bubble (site.js chat types draft char-by-char ~38ms; reply streams). 
5. PRESENCE: green #34C759 dot on chat-head face when connected; status text Online/Working…/Offline.
6. COMPOSER polish: attach pill + draft pill + mic + send (already partly there).

## WIRE PROTOCOL (all three agents MUST follow exactly)
Relay adds agent-authenticated POST /event that pushes to the phone over WS as
`{action:"hermes_event", params:{...}}`. params.kind is one of:
- `tool_step`: {kind, id, tool, label, status:"running"|"done"|"error", detail}
- `stream`: {kind, id, text, done:boolean}  (append text to bubble id; done=true finalizes)
- `approval_request`: {kind, id, title, detail, command}
Phone→relay approval decision: WS `{type:"approval_response", id, allowed:boolean}`.
Relay stores approvals in memory Map; agent polls `GET /approval?id=<id>` (Bearer AGENT_TOKEN) → {ok, decided:boolean, allowed:boolean|null}. `POST /approval_request` (agent auth) body {id,title,detail,command} pushes approval_request to phone and returns {ok:true,id} immediately (non-blocking). If phone offline → 503.
Relay also: `GET /history?limit=N` → recent phone+agent messages (persist to relay/history.jsonl, cap 500). `GET /health` → {ok, phone_connected, uptime_s, cmd_count, tts_cache, approvals_pending}. Keep ALL existing endpoints (/cmd,/status,/tools,/phone_messages,/agent_message,/tts,/tts/status,/face_status via phone) working.

## AGENT 1 — SERVER (owns relay/server.js, relay/test.js, agent-listener.mjs, phone-auto-reply.mjs)
- Implement /event, /approval_request, /approval, /history, /health per contract. Persist history.jsonl. Serialize nothing new that breaks /tts queue.
- Update relay/test.js: cover /event push to fake phone, approval_request→approval_response→/approval poll, /history, /health, auth 401s. Keep existing tests green. Run isolated on PORT=3100 with test tokens (real phone owns 3000 slot).
- phone-auto-reply.mjs: before executing a destructive localIntent (sms_send/call/file_delete) OR when Hermes one-shot wants a risky action, emit an approval_request via /approval_request and wait (poll /approval up to 60s) before proceeding; emit tool_step events around sendCmd calls (running→done). Keep it robust; if approval times out, deny.
- Restart production relay with new code; verify /health + /history over public URL. Report.

## AGENT 2 — ANDROID PROTOCOL (owns BridgeService.kt, ExtendedTools.kt, CommandDispatcher.kt, Prefs.kt, BridgeSupport.kt)
- BridgeService inbound: handle action=="hermes_event" (route by params.kind to broadcasts), action=="approval_request". Add broadcasts: ACTION_TOOL_STEP, ACTION_STREAM, ACTION_APPROVAL (extras carry the params JSON). Keep ACTION_HERMES_MESSAGE working.
- Add sendApprovalResponse(id, allowed) over WS {type:"approval_response",id,allowed}.
- Prefs: add botShape(ctx)/setBotShape (default "circle"), botColor(ctx)/setBotColor (default "#FF5A36"). Keep all existing prefs.
- Expose a tiny helper object JauntyEvents with the broadcast action constants + JSON keys so Agent 3 can register receivers without editing these files.
- Build until SUCCESSFUL. Do NOT edit UI files (CharacterFace/MainActivity/Settings/OrbView) or relay.

## AGENT 3 — ANDROID UI (owns CharacterFace.kt, MainActivity.kt, SettingsActivity.kt, OrbView.kt/BridgeUi)
- CharacterFace: add setShape(name) (spring-morph outline between the 8 shapes, already have makeOutline), setColor(hex) (paint lerp), react("hello"). Use Prefs.botShape/botColor on init. Keep existing state API.
- MainActivity: register JauntyEvents receivers. tool_step → add work row then step pill (tick/spin). stream → typewriter into a bot bubble (create on first chunk, append, finalize on done). approval_request → show approval card overlay (face needs_you + title + command mono + Deny/Allow-once); on tap call BridgeService.sendApprovalResponse + resolve card (Allowed once / Denied). Presence dot + status text in chat-head. Keep 3s auto-send, talk-on-face-tap, WS.
- SettingsActivity: MAKER section — 8 shape buttons (mini outline previews) + 15 color swatches; on select Prefs.setBotShape/setBotColor + live CharacterFace preview reacts hello. Jaunty card styling.
- Build until SUCCESSFUL. Do NOT edit Agent 1/2 files.

## Deliverable
Parent: combined build, verify strings + /health, publish APK + fresh source zip.
