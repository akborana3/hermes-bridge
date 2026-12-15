# Hermes Bridge 7.1 · Android preview

[Get the latest signed APK](https://github.com/akborana3/hermes-bridge/releases/latest) · [Builds](https://github.com/akborana3/hermes-bridge/actions/workflows/android.yml)

Hermes connects an Android phone to an OpenAI-compatible chat model. The preview installs as **Hermes 7.1** (`ai.hermes.bridge.preview71`, Android 8+). It has its own settings, permissions and chat history. Keep your original app installed if you need its data.

## Personal phone tasks

Open the chat menu **⋮ → Studio** and leave **Chat only** off. The phone icon beside the profile goes back to the main voice page. Voice sessions, Studio, and active task controls live in the menu. Direct mode can run the following patterns locally even without a tool-capable provider.

- **Call Alex** or **Alex ko call laga** resolves the name in Android contacts. Review the number once. With phone permission Android receives a call request. Without it the dialer opens for manual confirmation. Connection is never inferred.
- **Find Alex's number** checks saved contacts. If several numbers match, use the full name or international number.
- **WhatsApp Alex: hello** or **Open WhatsApp search Alex number and message him hello** uses the official [click-to-chat link](https://faq.whatsapp.com/5913398998672934/) after one review. Enable WhatsApp under Studio → App access. Grant Contacts and enable Hermes 7.1 Accessibility for automatic sending. Hermes attempts exactly one Send click for a unique saved name only when WhatsApp exposes a matching title, composer and send control. If those checks fail, inspect the conversation in WhatsApp and send manually if necessary. A click does not confirm delivery. Unsaved numbers and partial names use manual sending.
- Direct mode can navigate recognized search controls in allowed apps and scroll vertically without repeated review. Unrecognized taps and other sensitive actions still require confirmation. Relay commands use a separate policy.

## First chat

1. Open Settings, choose **Direct**, add a provider and enter its HTTPS base URL and key. For example, an endpoint ending in `/v1` must serve `/chat/completions` beneath it. Select or type a model ID. Use a model with tool calling for phone tasks. For text-only endpoints, turn on **Chat only** in Studio to omit the tool schema and block actions.
2. Open a chat and try “Set a timer for five minutes.” Open **Studio** for provider selection, per-chat notes, saved workflows and allowed apps. Tap a workflow to review the instructions, then send to run. A bot's profile model overrides the global model. Clear the field and save to follow the global model.
3. Tap **⋮ → Talk in chat** in a direct chat for consecutive speech recognition and spoken replies. Android handles one turn at a time. Leaving the chat ends the session. The ordinary microphone button transcribes a draft.
4. Attach an image or a PDF of up to six pages. A vision-capable model receives JPEG frames. Protected or non-seekable PDFs may need to be saved locally first. The local history retains the prompt and response. Reattach the file for another visual inspection.

Direct uses the phone's provider configuration. The default Hermes chat can also use Relay mode, where the server agent receives text and must be running. Custom bots use Direct. Switching to a fallback provider is optional. If enabled, a network error, 429 or 5xx can send the request including attachments, notes and recent tool output to that provider. Both providers can charge for a request.

## Control and privacy

* Grant only the Android permissions you need. Studio app access starts empty. Allow a specific package before launching it, reading its visible screen or including its notifications. Supported text drafts open a share target for the user to finish. For media sharing use **Photo** in Studio, choose the image and finish in the target app. Notification replies require a reply action from the source app.
* Direct and relay commands use local review for calls, SMS, file operations, sensitive data requests, screen actions and schedule changes. Open the corresponding chat for approvals. An external approval card cannot authorize a local command. Review the app, recipient and contents. Pause holds direct processing between steps. Stop cancels pending approvals and model work. Actions already submitted to Android or a calling service cannot be undone by Stop.
* Android Keystore protects provider credentials and settings. Chats and action details live in the app's private SQLite database. Screen and tool results may contain private information. Only enable trusted providers and apps. Speech processing may use network services. Network read-aloud can use the configured relay and its voice provider.
* Saved memory is explicit. Edit or forget it in Studio. Clearing messages keeps your notes. Deleting a bot removes its notes and workflows.

## Optional relay

Use Node 22 or later. Run `npm ci` in `relay/`. For a single phone supply unique `AGENT_TOKEN`, `DEVICE_TOKEN` and optional `PORT` in the untracked `tokens.env`, then run `npm start`. Copy the device token from Android Settings. Terminate TLS at a reverse proxy, keep the listener private, and forward the Authorization header and WebSocket upgrades. Set the phone's relay URL to the WSS origin and connect. Never put tokens in source control or URLs. The agent uses its own bearer token. The phone uses its device token for the socket, schedules, speech and optional calling.

For several users run `npm run users`. Set `USERS_FILE` to a private JSON file outside source control, or use `relay/users.private.json`. Use an array of objects, each containing a unique lowercase `id`, integer `port`, phone `device` token and unique `agent` token of at least 32 random characters. Each account runs in a separate process with its own loopback port, WebSocket, pending commands, approvals, history, TTS cache and schedules under `private-state/<id>`. Route a separate TLS hostname to each port. Reconnecting the same profile replaces its previous connection. Run a separate agent for each account. Scheduled prompts are queued on the user's relay. An agent service is required for unattended processing.

## Optional AI voice calls

Disabled by default. The voice bridge uses Twilio outbound calling, speech gathering and an HTTPS chat provider. Configure these environment variables on a private single-user relay, or as fields under each user's `voice` object.

| Setting | Value |
| --- | --- |
| TWILIO_SID, TWILIO_TOKEN, TWILIO_FROM | Account SID, auth token and outbound number |
| VOICE_ALLOW | Comma-separated permitted E.164 numbers with prior permission to call |
| VOICE_ORIGIN | Public HTTPS origin of that relay without a trailing slash |
| VOICE_API, VOICE_KEY, VOICE_MODEL | HTTPS chat base URL, provider key and model |

Forward signed POST callbacks under `/voice/turn/` without changing their paths. Keep the authenticated `/voice/start` route private. In Studio prepare a call, enter the permitted number and goal, and review the paid call request in Direct mode. The English voice agent identifies itself and requires a spoken yes before conversational AI processing. The recipient can say stop. Calls are limited to three minutes and the gateway supports one active call per account. Carrier, speech and inference charges can apply. No ordinary SIM call audio is intercepted.

## Builds and retention

Run `gradle -p android -Ppreview testReleaseUnitTest assembleRelease` with Gradle 8.7, JDK 17 and Android SDK 34. For relay tests run `node --test test-agent*.js test-scheduler-store.js test-users.js test-voice.js` inside `relay/` after dependency installation. Calls use mock transports in tests.

Main builds publish a tagged preview with a SHA-256 file after tests, package checks and signature verification. The job downloads the release and compares the hash before deleting earlier managed preview releases and tags. It uploads no separate Actions artifacts and disables Gradle caching.

**Signing continuity**. A runner generates a fresh preview signing key when no preview secrets exist. A later preview signed differently requires uninstalling the previous preview, which erases its local data. To keep the same certificate across future builds, configure repository secrets `PREVIEW_KEYSTORE_BASE64`, `PREVIEW_ALIAS` and `PREVIEW_PASSWORD` with a dedicated preview keystore using the same key and store password. Keep your production signing key separate.
