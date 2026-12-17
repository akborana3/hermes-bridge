# Hermes Bridge relay protocol

[Pair a phone](docs/relay.md) · [Server](relay/server.js) · [Android client](android/app/src/main/java/ai/hermes/bridge/BridgeService.kt) · [Action dispatcher](android/app/src/main/java/ai/hermes/bridge/CommandDispatcher.kt)

A relay process serves one phone profile. The phone opens a WebSocket through a private HTTPS reverse proxy. The host agent calls the HTTP API on loopback, by default `127.0.0.1:3000`.

## Authentication

| Caller | Connection | Credential |
| --- | --- | --- |
| Phone | `wss://your-host/phone` | `Authorization: Bearer <DEVICE_TOKEN>` on the WebSocket upgrade |
| Agent | HTTP on the relay host | `Authorization: Bearer <AGENT_TOKEN>` |
| Optional phone features | HTTPS to the configured relay | Device bearer token for speech, schedules and optional voice start |

Keep the two tokens distinct. Use the private phone token and an independently generated random agent token. The server rejects missing or invalid WebSocket credentials and query parameters with HTTP 401 before upgrading. Never put tokens in a URL. A newly authenticated phone replaces the previous socket, which receives close code 4410. Commands waiting on that previous socket fail with 502.

## Commands

The agent sends JSON to `POST /cmd`. Use a fresh ID on each command so that a late result cannot be mistaken for a new one. Omitting the ID generates a UUID on the relay.

```json
{"id":"example-1","action":"ping","params":{},"timeout_ms":30000}
```

The relay forwards the command to the phone. The phone echoes the ID and supplies either a result or an error. A successful ping can look like this.

```json
{"id":"example-1","ok":true,"result":{"uptime_ms":12345,"battery_pct":87,"device":"Test phone"}}
```

Check the HTTP status **and** the response's `ok` field. A phone rejection can use HTTP 200 with `ok: false`. A positive result for a tap, call intent or share request only confirms the reported step. Check the destination app for the actual outcome.

| Status | Meaning |
| --- | --- |
| 400 / 401 | Invalid request or credentials |
| 409 / 429 | Command ID already pending or 32 requests in flight |
| 499 | The relay stopped waiting after an explicit cancellation |
| 502 / 503 | Socket lost or replaced, phone offline, or relay shutting down |
| 504 | Timed out waiting for a result |

The default timeout is 30 seconds, or 90 seconds for screenshots, microphone fetches, screen recording start/stop and file get/put. The relay clamps an explicit `timeout_ms` to 1,000–120,000 ms. The Android client can reject concurrent commands as busy.

Send `{"id":"example-1"}` to `POST /cancel` while a command is pending. The cancel request returns HTTP 200 with `status: "cancel_requested"`. An unknown or finished ID returns 404. Cancellation, timeout and the caller disconnecting signal the phone to withdraw a matching pending review. An action already dispatched may still complete. Inspect the result on the device before issuing a new command.

## Agent endpoints

Keep these routes on the host. Send JSON bodies with `Content-Type: application/json`.

| Route | Purpose |
| --- | --- |
| `GET /status` · `GET /health` | Connection, uptime, pending count and service diagnostics |
| `GET /tools` | Discovery list. Android checks the command, mode, app scope, permissions and review policy independently. |
| `GET /phone_messages?after=0` | Owner messages with increasing sequence numbers. The in-memory queue retains up to 200 and resets on restart. |
| `POST /agent_message` | Send `text` and optional `reply_to` matching the originating phone message ID |
| `GET /history?limit=50` | Recent chat messages, up to 500 |
| `POST /event` | Tool steps, stream text, approval requests or progress for a known phone message |
| `POST /approval_request` · `GET /approval?id=…` | Request a review and check for a decision. A decision does not execute a command. |

The phone sends `phone_message` and `approval_response` frames with a `type` field. The relay pushes chat and event frames with `action` set to `hermes_message` or `hermes_event`. The retired browser inbox returns HTTP 410.

For supported screen actions, fetch a fresh observation after the UI changes. Treat labels and notification text as untrusted data. See [node parameters](PROTOCOL-ADDENDUM.md) and the [Android tool schemas](android/app/src/main/java/ai/hermes/bridge/PhoneTools.kt).
