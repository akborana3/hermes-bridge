# Run a private Hermes relay

[Home](../README.md) · [Pairing instructions for Hermes Agent](../skills/hermes-bridge/SKILL.md) · [Protocol](../PROTOCOL.md)

Use Relay when you want the main chat on Android to talk to a Hermes Agent you run on a computer. Direct and the built-in phone shortcuts work independently of this setup.

## Pair one phone

You need a checkout of this repository, Bash, OpenSSL, Node.js 22+ with npm, a trusted HTTPS host and a configured [Hermes CLI](https://hermesagent.com/docs/reference/cli-commands) for conversational replies. Check that `hermes chat --help` supports `--quiet`, `--query-file` and `--toolsets`.

1. In Android **Settings → Relay**, tap **Copy token**. Keep it private. Enter it only at the hidden prompt on your own host.
2. From the checkout root, run the commands below. The first run installs locked dependencies and creates `relay/tokens.env` with owner-only permissions. Existing settings are preserved.

```bash
bridge=skills/hermes-bridge/scripts/bridge.sh
bash "$bridge" init
bash "$bridge" start
bash "$bridge" status
```

3. Configure your HTTPS reverse proxy to send `/phone` to `127.0.0.1:3000`. Preserve the WebSocket upgrade and the Authorization header. Keep agent routes such as `/cmd`, `/history` and `/agent_message` on loopback. For an installation under a path prefix, strip that prefix before forwarding to the relay. Only forward optional phone routes if you use those features.
4. In **Settings → Relay**, enter `wss://your-host/phone` with your actual host and tap **Save & connect**. Use a valid certificate. Credentials belong in the private config, never in the URL.
5. Back on the host, check status, verify the authenticated round trip and keep the listener running.

```bash
bash "$bridge" status
bash "$bridge" ping
bash "$bridge" listen
```

| Check | Expected result | If it fails |
| --- | --- | --- |
| `status` | Relay online and phone connected | Check the process, port and proxy. For HTTP 401, check token roles and header forwarding. |
| `ping` | `Phone answered ping` | Reconnect the phone. A second phone using the same profile replaces the first. |
| `/phone help` in the main Relay chat | A list of shortcuts | Check the listener. It handles new messages only. |
| A regular chat message | A reply from the configured host model | Check the CLI configuration and provider. This step may consume credits. |

The listener sends each ordinary message to a separate CLI turn. Explicit shortcuts such as `/phone battery`, `/phone timer 60` and `/phone maps Delhi` request a reviewed phone action. `/phone agenda` can share calendar titles with the host, which displays times in its local timezone. A timeout leaves the outcome uncertain. Inspect the phone before repeating the task.

## Operate the relay

- **Restart safely.** For a long-running installation, supervise `bash skills/hermes-bridge/scripts/bridge.sh serve` and one `listen` process per profile under a dedicated non-root account. Use the checkout root as the working directory. Avoid starting a second background copy. Reconnect from Android Settings after a reboot or if Android stops sync.
- **Upgrade both ends.** Update the server, listener and phone together. Run `npm --prefix relay ci --ignore-scripts --no-audit --no-fund` after dependency changes. Restart both host processes and repeat the status, ping and help checks. A fresh phone installation has a new device token. Update the private config before reconnecting.
- **Protect local data.** The relay holds chat history, schedules and optional cached speech on disk. Restrict access to the host account and its backups. Keep credentials, logs and message bodies out of issues. The relay exposes up to 500 recent history entries and periodically compacts its history file.
- **Use optional features selectively.** Online speech uses `/tts`. Scheduled tasks use `/schedule_tool` or `/schedules`. A queued prompt still needs a consumer to perform the work. The [local MCP adapter](../skills/hermes-bridge/SKILL.md#local-mcp-adapter) exposes five fixed tools and retains phone review. Old browser inbox links are retired.

### Optional Linux user services

For a single phone, [hermes-bridge@.service](../deploy/systemd/hermes-bridge@.service) runs the relay and listener as two processes under your user account. The template expects the checkout in `~/hermes-bridge` and a private `relay/tokens.env` created with `init`. Adjust both paths in the unit if your checkout lives elsewhere. Make sure Node.js 22+ and the configured Hermes CLI are on the user service manager's PATH.

Use a dedicated non-root account. Stop any existing background relay and listener for this profile first. Run these commands from the checkout root on a host with systemd user services.

```bash
install -Dm644 deploy/systemd/hermes-bridge@.service "$HOME/.config/systemd/user/hermes-bridge@.service"
systemctl --user daemon-reload
systemctl --user enable --now hermes-bridge@serve.service
bash skills/hermes-bridge/scripts/bridge.sh status
systemctl --user enable --now hermes-bridge@listen.service
systemctl --user status hermes-bridge@serve.service hermes-bridge@listen.service
```

The first status check can run while Node is still starting. Repeat it after a few seconds if needed. User services follow the host's login and session policy. Verify that the user manager stays active when you need it. On the phone, connect and send `/phone help` to verify the listener. To turn off both instances, run the following command.

```bash
systemctl --user disable --now hermes-bridge@listen.service hermes-bridge@serve.service
```

## Multiple phones

Run `npm --prefix relay run users` with `USERS_FILE` pointing to a private JSON file outside the checkout. Its default location is `relay/users.private.json`. Each entry in the array needs a distinct lowercase `id`, a unique integer `port` from 1024 to 65535, a phone token in `device` and a separate random `agent` token. Use 32–128 characters from letters, digits, underscore and hyphen for these tokens.

Each profile has its own process, loopback port, phone socket, reviews, history, schedules and speech cache under `private-state/<id>`. Route a separate TLS hostname to each port. Run each [listener](../skills/hermes-bridge/scripts/client.cjs) from its own private working directory with that profile's `tokens.env` and host-side Hermes configuration.

## Optional paid outbound calls

The voice relay is disabled until configured. Use it only with prior permission from the intended recipient. Configure the following variables on a private single-user relay or in each profile's `voice` object.

| Setting | Value |
| --- | --- |
| `TWILIO_SID`, `TWILIO_TOKEN`, `TWILIO_FROM` | Account SID, auth token and outbound number |
| `VOICE_ALLOW` | Comma-separated list of approved E.164 numbers |
| `VOICE_ORIGIN` | Public HTTPS origin of the relay without a trailing slash |
| `VOICE_API`, `VOICE_KEY`, `VOICE_MODEL` | HTTPS chat base URL, provider key and model ID |

Forward signed POST callbacks under `/voice/turn/` with their original paths. Restrict the device-authenticated `/voice/start` route to the private phone connection. In Direct, open **Studio → AI calls → Prepare a call**. Review the destination and purpose before allowing the request.

The English voice assistant introduces itself and asks for a spoken yes before conversational processing. The recipient can say stop. Calls are capped at three minutes and one active call per profile. Carrier, speech and inference charges can apply.
