# Hermes Personal · Android 8+

[Latest signed APK](https://github.com/akborana3/hermes-bridge/releases/latest) · [Builds](https://github.com/akborana3/hermes-bridge/actions/workflows/android.yml) · [Hermes Agent setup skill](skills/hermes-bridge/SKILL.md) · [हिन्दी में गाइड](QUICKSTART-HI.md)

Turn text or speech into a phone task. **Direct** runs shortcuts on the phone and can use an OpenAI-compatible model for multi-step work. **Relay** pairs the main chat with Hermes Agent on your computer. Open **Settings** to choose a mode. Native phone commands work without a relay.

**Upgrading from 7.x?** Install Personal once alongside the preview. The old preview used a disposable signing key and a different package ID. Keep it installed for its chat history. Android isolates its files and encrypted provider credentials. Configure the providers once in Personal. Future Personal APKs use the same package and signing certificate. Use **Settings → Assistant → App updates → Check update → Download update → Install update**. If Android asks for permission, allow this app as a source and return to Install update. The installer should say Update. Do not uninstall or clear storage.

## Hermes 9.2 · Jelly

Tap the big jelly on Home to talk, or drag and release to bounce it without using the microphone. The four floating buttons open Chats, Calls, Live & tasks and Studio. Tap the recent conversation below the colours to pick up your chat. Hold it for the conversation list. The mode switch and Settings are at the top.

Choose Berry, Mango, Mint, Blueberry or Grape on Home. The moon switches to dark colours. The motion control beside the colours disables idle motion and dragging. You can also change these options in Settings → Assistant → Voice & appearance. Bot profile colours stay separate so custom chat identities survive theme changes.

The one-time launch bar follows local setup. Idle motion pauses when Home is in the background, the keyboard is open, Battery Saver is on or Android reports a low-RAM device. The artwork uses cached native paths and gradients. No remote page or animation download is needed.

## Relay and phone tools

Home and chat share the same owner-command handling. **Open Telegram**, **Battery**, and **Open Telegram, search testing userbot group and write hello there** run locally in either mode, including when the Relay server is unavailable. Leave Studio → Chat only off and enable Accessibility for screen actions. In this example the draft is **hello**. Quote "hello there" to keep both words. The search tries the literal name first, then the name without a trailing “group” for drafts. A similar title requires your selection. Check the draft in Telegram. Hermes never presses Send for this path.

Tap the name at the top of chat for **Assistant** and **Appearance**. The header shows local work or waiting time. Update both relay/server.js and the host's listener in skills/hermes-bridge/scripts/client.cjs, then restart them to see correlated Thinking and Working events, and to use “turn torch on” and “set a timer for 3 minutes”. Typing requires actual stream events. Older servers keep working with a waiting indicator. Unrecognised Relay messages still go to your paired host. The chat waits for one remote reply at a time and does not resend on timeout.

## Live & tasks

The APK uses 9.2 as its display version. GitHub tags keep the v8.0 release channel so installed v8 clients can find and verify this update. Package, signing certificate and increasing version codes remain unchanged.

Open **Home → Live & tasks** in Direct, or open it from a specific chat’s Studio. Enable Android Accessibility, choose **Start live session** and open the target app. The floating control expires after 15 minutes or on screen lock. A running task has its own stop control. Closing the control or revoking a permission cannot undo an action that already ran.

| Gesture | Result |
| --- | --- |
| Tap | Type a command. During a running task this pauses further steps so you can resume or replace the instruction. |
| Hold | Bring up a visible voice window. Stop works on partial speech. Scroll, Back, Home and Guide can run on final recognition. Review other voice input before running. |
| Drag vertically | Move the control |
| Swipe sideways | Open this chat’s task queue |
| Double tap | Stop execution, clear session approvals and close Live. Resume from Live & tasks when ready. |

For a short hands-free window, open **Live → Hands-free → Start hands-free** with microphone and alert permissions. Use a private setting. Anyone nearby could issue a command. Android may send audio to its speech provider unless on-device recognition is selected. The microphone badge and notification show when listening is active. Say “Hermes scroll down”, “Hermes pause” or “Hermes resume”. A partial phrase like “Hermes open Telegram and search…” can start opening the named supported app before the sentence ends. Scroll, Back, Home, Guide and selected local shortcuts can run on final speech. Other actions require reviewing the transcript. Stop ends the task and session. The microphone ends after at most two minutes, 14 recognition turns, repeated silence, a lock or an audio interruption. Speech support and partial transcripts vary by device.

Try **Guide Search** to outline one exact label, **Tap Search**, **Type hello**, **Scroll down**, **neeche karo** or **Back**. These controls run locally against the visible app. Type replaces the contents of the focused field. General model tasks can use fresh element IDs, with checks for changed labels, bounds and windows. Identical actions on the same screen are blocked. A screen change alone cannot verify delivery. Voice input is turn-based. There is no permanent microphone or continuous screen video stream.

* **Tasks** keeps up to 40 queued or interrupted instructions per chat in encrypted storage. When the agent is busy, new text requests can be queued. Choose Run or Resume yourself. A new instruction keeps the earlier unfinished checkpoint. Check external results before repeating anything uncertain.
* **Teach** records one labelled navigation tap each time you arm it in Live for up to 20 seconds. App labels can contain personal data. Review the saved list and replay it from the same starting screen. One app, ten steps maximum. Do not use for sensitive operations. Passwords, typing and recognized commit buttons are excluded.
* **Setup** lets you choose on-device speech when supported for Direct commands. The selected model can still receive transcribed text. Limit screen access using Only selected apps and Studio. Add app preferences here. The active app determines which preference is appended to a model request. Providers and configured fallbacks may receive screen content.
* **Models** accepts an optional fast model ID on the current provider for the first turn of simple requests. Multi-step reasoning continues on the main model. Tests for text, tools, vision and streaming each send one synthetic request only when pressed. They can cost credits. Results are indicators, not certification. See recent timings under Live.
* **Daily routine** prepares a local report and optionally queues an instruction in the main chat for review. Android controls scheduling. Message counts use selected apps with notification access. Enable alerts to receive reminders. Look for results in Settings → Inbox.
* **External agents** can use the [optional local MCP adapter](skills/hermes-bridge/SKILL.md#local-mcp-adapter) with a paired relay. It exposes five fixed tools with phone review.

Design references include [Freefall](https://github.com/walidboulanouar/freefall) and [OpenAI Skydive](https://openai.com/index/meet-skydive/). These Android implementations use the existing Hermes runtime and Android APIs.

## Start here

| I want to… | Where to go |
| --- | --- |
| Chat with my model | Assistant → Direct → Add provider → Choose model |
| Allow WhatsApp and other apps | Settings → Phone → Accessibility. To limit access, turn on Only selected apps in Studio |
| Check battery, storage or OS version | Try “battery”, “device info” or “terminal uptime” in Direct. Phone → Local terminal lists the exact read-only commands |
| Check events or find a place | Try “aaj ka schedule” with Calendar permission, or “Maps New Delhi”. A tool-capable model can prepare event drafts for you to save |
| Get suggestions without asking | Inbox → Proactive suggestions. Allow alerts, Calendar or Call history as needed |
| Call someone | Home → Phone calls → This phone |
| Stop a task | Use the active task controls in the chat menu |

Proactive checks run locally at roughly 15-minute intervals, subject to Android scheduling. They look for a calendar event in the next two hours, unread missed calls within the past day and low free storage. The inbox suggests follow-ups. Alerts omit names and message content. The diagnostic terminal runs only listed read-only utilities with fixed arguments and a timeout. Direct can run those diagnostics without an approval card. Relay callers cannot access the terminal.

## Prompt to activate your own Hermes relay

Paste this into the Hermes Agent on the computer that will host your relay.

> Set up my personal Hermes Bridge from https://github.com/akborana3/hermes-bridge. Read skills/hermes-bridge/SKILL.md and follow it in the checkout. Reuse my existing configuration. Start the local relay, check authenticated status and give me the exact WSS URL for my approved HTTPS host. If a device token is missing, let me enter it privately on the host. Wait for phone pairing, verify ping and connect the Hermes chat listener. Report relay, phone and agent status separately. Do not expose secrets, open a public port or make real calls or paid test requests.

For manual setup, run these from the checkout root with Node 22+, Bash and OpenSSL. The private token comes from Settings → Relay. Use an HTTPS reverse proxy to forward /phone with WebSocket upgrades and authorization headers to the loopback server. Enter `wss://your-host/phone` and tap **Save & connect**.

```bash
bridge=skills/hermes-bridge/scripts/bridge.sh
bash "$bridge" init
bash "$bridge" start
bash "$bridge" status
# Once the phone connects
bash "$bridge" ping
# Keep this process running for new Hermes chat replies
bash "$bridge" listen
```

The listener uses a configured [Hermes CLI](https://hermesagent.com/docs/reference/cli-commands) for regular chat, with separate text-only turns and no desktop terminal toolset. For a reviewed phone action in Relay chat, try `/phone battery`, `/phone timer 60`, `/phone open WhatsApp` or `/phone help`. These shortcuts go directly to the paired phone. Calendar results from `/phone agenda` go through the relay and display in its local timezone. Provider usage may cost money. See the [setup skill](skills/hermes-bridge/SKILL.md) for private networking, operation and diagnostics.

## Phone calls and spoken replies

1. On the calling phone, select Direct. Open **Home → Phone calls → This phone**. Choose SIM, WhatsApp or Telegram and enter one name. In chat, try `Call Aman`, `WhatsApp call Aman` or `Aman ko Telegram par call karo`. SIM calls use phone permissions. App calls need Accessibility and an exact chat title with an exposed voice call button. If Hermes stops, open the chat manually and retry. Check the app for any final confirmation and connection.
2. For an incoming call, open the same screen. Android may allow answering a ringing call with **Answer calls**. For WhatsApp and Telegram, enable **Notification access** and select the app in **Studio → App access**. A button appears for a single supported Answer notification. Check the caller in the calling app before answering. If no button appears, answer there. To answer the next supported voice call, select the channel above and tap **Auto-answer next … call** in Answer once. Any caller on that channel can hear the room. The single-use grant lasts 60 seconds with the page in focus and unlocked. Switching apps or a full-screen call UI can interrupt it. SIM requires Android 12+, phone state and answer permissions. App calls must expose a fresh answer action and voice metadata. No unattended background pickup.
3. [Android limits access to live call audio](https://developer.android.com/media/platform/sharing-audio-input). This APK cannot inject audio into those calls. For an experimental conversation, put phone one on speaker and install Hermes on a second nearby Android. Select an HTTPS chat provider and model on that device. Open **Phone calls → Second phone**, enable the mic, choose Hindi or English and enter a short purpose. Play the introduction and only start listening once the caller agrees. Audio may go to Android's speech service. Text goes to your selected model and may cost money.
4. Speak in turns. Stop manually when the call ends. Switching away, recognition errors, a stop phrase, ten replies or five minutes also stop the session. Noise, echo cancellation or limited speech services can prevent conversation. Review the caller’s words before submitting a task from the second device. The caller has no phone tools. Clear the text with Discard or close the screen.

Old browser invitations are retired. Redeploy the relay to return HTTP 410 for its former inbox endpoints.

## Drafts and recovery

In either mode, try `open telegram and search testing userbot and agent group and write hello from Hermes app`. The local action checks the chat title and verifies the draft without sending or replacing different text. If the app exposes no matching controls, open the correct chat and retry. This path needs no model or screenshot.

Transient HTTP 429, 502, 503 and 504 responses may retry the model request once before the configured fallback. Longer server delays leave the task pending if the fallback cannot help. In the same chat, type `retry` or `complete my last task`. One encrypted checkpoint per conversation keeps the latest instruction and progress until a new task, success or clearing the chat. An uncertain external action requires a fresh instruction. Ordinary greetings are local. Activity cards count tools only. A completed step does not establish delivery or task completion.

## Personal phone tasks

Open the chat menu **⋮ → Studio** and leave **Chat only** off. The phone icon beside the profile goes back to the main voice page. Voice sessions, Studio, and active task controls live in the menu. Direct mode can run the following patterns locally even without a tool-capable provider.

- **Call Alex** or **Alex ko call laga** resolves the name in Android contacts. Review the number once with default approvals. With phone permission Android receives a call request. Without it the dialer opens for manual confirmation. Connection is never inferred.
- **Find Alex's number** checks saved contacts. If several numbers match, use the full name or international number.
- **WhatsApp Alex: hello** or **Open WhatsApp search Alex number and message him hello** uses the official [click-to-chat link](https://faq.whatsapp.com/5913398998672934/) after review by default. If you restrict Studio to selected apps, include WhatsApp. Grant Contacts and enable Hermes Personal Accessibility for automatic sending. Hermes attempts exactly one Send click for a unique saved name only when WhatsApp exposes a matching title, composer and send control. If those checks fail, inspect the conversation in WhatsApp and send manually if necessary. A click does not confirm delivery. Unsaved numbers and partial names use manual sending.
- Direct mode can navigate recognized app controls, search, scroll and type a draft without stopping at each step. Unknown screen targets may still need review. Hermes checks the current app and screen target again before acting.

## Approvals while using another app

1. In **Settings → Phone**, enable Accessibility. Tap **Enable approval pop-ups** and allow Hermes to display over other apps. With **Show alerts** enabled, a notification can bring you back to the chat if Android blocks the pop-up.
2. By default, check the recipient and content before actions such as sending a message or starting a call. Choose **Allow** or **Deny** over the current app. A visible chat displays its review card there instead.
3. For a trusted task, select **⋮ → Approve all** in a Direct chat, or tick the box on an eligible review before allowing it. During this session, calls, outgoing messages and other eligible actions in that chat can run without further confirmation. Stay with the phone. Tap **End now** in chat to revoke this early.
4. The grant lasts up to 15 minutes. App switching keeps it active. Closing the chat, opening a different chat, pausing, stopping, changing mode or turning the screen off cancels it. Relay commands never inherit Direct approval. Paid AI calls, sensitive data reads, screenshots, file writes/deletions, scheduling changes and recognized payment or security controls keep separate checks. Password fields and protected packages are excluded. Screen classification relies on labels supplied by other apps and can miss unfamiliar controls.

## First chat

1. Open Settings, choose **Direct**, add a provider and enter its HTTPS base URL and key. For example, an endpoint ending in `/v1` must serve `/chat/completions` beneath it. Select or type a model ID. Use a model with tool calling for phone tasks. For text-only endpoints, turn on **Chat only** in Studio to omit the tool schema and block actions.
2. Open a chat and try “Set a timer for five minutes.” Open **Studio** for provider selection, per-chat notes, saved workflows and allowed apps. Tap a workflow to review the instructions, then send to run. A bot's profile model overrides the global model. Clear the field and save to follow the global model.
3. Tap **⋮ → Talk in chat** in a direct chat for consecutive speech recognition and spoken replies. Android handles one turn at a time. Leaving the chat ends the session. The ordinary microphone button transcribes a draft.
4. Attach an image or a PDF of up to six pages. A vision-capable model receives JPEG frames. Protected or non-seekable PDFs may need to be saved locally first. The local history retains the prompt and response. Reattach the file for another visual inspection.

Direct uses the phone's provider configuration. The default Hermes chat can also use Relay mode, where the server agent receives text and must be running. Custom bots use Direct. Switching to a fallback provider is optional. If enabled, a network error, 429 or 5xx can send the request including attachments, notes and recent tool output to that provider. Both providers can charge for a request.

## Control and privacy

* Grant only the Android permissions you need. With Accessibility connected, **Only selected apps** is off by default. Existing app selections are kept. Enable the switch to restrict navigation to the selection. Notification access always uses selected packages. Supported text drafts open a share target for the user to finish. For media sharing use **Photo** in Studio, choose the image and finish in the target app. Notification replies require a reply action from the source app.
* Review settings apply to each Direct chat. A relay requires its own approval for phone commands. An external approval card cannot authorize a local command. Review the app, recipient and contents. Pause holds direct processing between steps. Stop cancels pending approvals and model work. Actions already submitted to Android or a calling service cannot be undone by Stop.
* Android Keystore protects provider credentials and settings. Chats and action details live in the app's private SQLite database. Screen and tool results may contain private information. Only enable trusted providers and apps. Speech processing may use network services. Network read-aloud can use the configured relay and its voice provider.
* Saved memory is explicit. Edit or forget it in Studio. Clearing messages keeps your notes. Deleting a bot removes its notes and workflows.

## Optional relay

Use Node 22 or later. Run `npm ci` in `relay/`. For a single phone supply unique `AGENT_TOKEN`, `DEVICE_TOKEN` and optional `PORT` in the untracked `tokens.env`, then run `npm start`. Copy the device token from Android Settings. Terminate TLS at a reverse proxy, keep the listener private, and forward the Authorization header and WebSocket upgrades. Set the phone relay URL to the WSS address ending in /phone. Never put tokens in source control or URLs. The agent uses its own bearer token. The phone uses its device token for the socket, schedules, speech and optional calling.

For several users run `npm run users`. Set `USERS_FILE` to a private JSON file outside source control, or use `relay/users.private.json`. Use an array of objects, each containing a unique lowercase `id`, integer `port`, phone `device` token and unique `agent` token of at least 32 random characters. Each account runs in a separate process with its own loopback port, WebSocket, pending commands, approvals, history, TTS cache and schedules under `private-state/<id>`. Route a separate TLS hostname to each port. Reconnecting the same profile replaces its previous connection. Run a separate agent for each account. Scheduled prompts are queued on the user's relay. An agent service is required for unattended processing.

## Optional paid outbound AI calls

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

The release workflow signs the Personal package `ai.hermes.bridge.personal`. It also builds a disposable lower-version test fixture containing a synthetic chat and provider in a separate directory. The Android 13 test upgrades that app with the real signed APK and checks the chat preview, provider, update controls and setup guide. Only the release APK and SHA-256 checksum are published. The workflow downloads both, verifies the checksum and checks the latest tag before pruning managed older releases. Gradle caching and separate APK artifacts are disabled.

Keep the original Personal signing bundle in a password manager and set it as the single Actions secret `PREVIEW_KEYSTORE_BASE64`. The bundle is a single line with the private store password, a dot and the base64 PKCS12 keystore for alias `personal`. Never commit the bundle or paste it in a chat. The public fingerprint is in `SIGNER.sha256`. A missing or mismatched key blocks publication. Keep the workflow run number increasing. The Android updater checks the release tag, SHA-256, package ID, version code and signing certificate before opening the system installer.

Run `node --test skills/hermes-bridge/scripts/*.test.cjs` from the checkout root after installing relay dependencies for CLI, pairing and simulated phone tests. To configure the original signing bundle from a trusted computer with GitHub CLI access, use `gh secret set PREVIEW_KEYSTORE_BASE64 --repo akborana3/hermes-bridge < Hermes-Personal-Signing.txt`. Keep that file outside the checkout.
