# Using Hermes Personal

[Home](../README.md) · [हिन्दी](../QUICKSTART-HI.md) · [Install or update](release.md#install-or-update) · [Pair a computer](relay.md)

## Home and chats

Tap the jelly on Home to speak or type in the field at the bottom. **Chats** opens your conversations. Tap the recent conversation to continue or hold it to see the list. The phone icon in chat takes you back to Home. **Calls**, **Live & tasks** and **Studio** open their own controls.

Choose Berry, Mango, Mint, Blueberry or Grape. The moon changes the light or dark theme. The motion control beside the colours disables idle animation and dragging. Idle motion also pauses in the background, while typing, under Battery Saver and on devices reporting low RAM.

Tap the name at the top of a chat for **Bot profile**. Change the bot's name, face and colour under **Appearance**, then **Save**. Each bot keeps its own appearance across Home theme changes. An explicit bot model overrides the selected global model. Clear the bot model and save to follow the default again.

<p align="center">
  <a href="screenshots/profile.jpg"><img src="screenshots/profile.jpg" width="38%" alt="Hermes bot profile showing assistant and phone tool settings"></a>
  <a href="screenshots/appearance.jpg"><img src="screenshots/appearance.jpg" width="38%" alt="Appearance tab for choosing a bot shape and colour"></a>
</p>

## Direct and Relay

| Setting | Where a request goes |
| --- | --- |
| Direct with phone tools | Recognised local commands run on the phone. Other tasks use the selected AI provider. |
| Direct with Chat only | The model receives a text conversation without the phone tool schema. |
| Relay | Supported commands you enter can still run on the phone. Other main-chat messages go to the paired computer. Custom bots continue to use Direct. |

Try `battery`, `device info` or `terminal uptime` in Direct. **Settings → Phone → Local terminal** lists the fixed read-only diagnostics. Relay agents cannot run terminal commands.

To add AI, go to **Settings → Assistant → Add provider**. Pick a preset or use **Custom**. For example, a base URL ending in `/v1` must serve `/v1/chat/completions`. Keep the key in the API key field. Save, select the provider and tap **Choose model**. If the model list is unavailable, enter the exact model ID. Check the selected model again after switching providers.

In Direct, attach an image or a PDF of one to six pages for a vision-capable model. Hermes renders pages as JPEG images. Save the PDF locally if its source does not support seeking. Reattach the file for another inspection.

## Studio and permissions

Open **⋮ → Studio** in the chat you want to change.

- **Connections** selects the provider. **Chat only** disables phone tools for the current chat.
- **Backup provider** can forward a request to another provider on network errors, HTTP 429 or server errors. Set a separate provider and model ID. Both providers can receive notes, attachments and tool results and both can charge.
- **Memory** holds notes for the chat. **Forget notes** removes them. Clearing the message list leaves the notes in place.
- **App access** controls navigation and screen reads. Turn on **Only selected apps** and choose packages such as `org.telegram.messenger` or `com.whatsapp`. This list is shared across chats. Without that switch, Accessibility can act in a broader set of apps. Notification tools always require selected apps.
- **Workflows** saves instructions per chat. Tap a workflow to review it and send to run. Scheduling a workflow needs a relay.
- **Social drafts** opens text or photo sharing. For photos, select **Photo**, pick one image and finish sharing in the target app.

Open **Settings → Phone** for permissions. Accessibility lets Hermes read visible text, tap controls and type. Notification access can reveal message previews. Overlay lets reviews and controls appear above other apps. You can decline a request, keep reviews in chat or revoke special access later in Android Settings.

## Messages and recovery

### Telegram drafts

Try `Telegram Team: Hello` with your actual chat name, or `Open Telegram, search Team group and write "hello there"`. The local workflow looks for the literal title, then can try the title without the trailing word “group”. A similar name needs your selection. A different draft is preserved. Check the draft and press Send yourself.

### WhatsApp messages

With `WhatsApp Alex: Hello`, check the number and message before approving. For a unique saved contact with Accessibility enabled, Hermes can tap Send once after checking the title, text and button. A partial name or an unsaved number uses manual sending. If verification fails, inspect the chat before taking any further action. A tap cannot establish delivery.

### When a provider is busy

The app can retry a model request once on 429, 502, 503 or 504 before trying an enabled fallback. A longer server delay can leave the task pending. In the same Direct chat, use `retry` or `complete my last task`. An uncertain external action needs a fresh instruction after you check the target app.

### When the relay is offline

Reconnect in **Settings → Relay** and check the paired computer's [status, ping and listener](relay.md#pair-one-phone). The main chat waits for one remote reply at a time. Check the last result before resending a timed-out task.

## Approvals and stopping

1. For review over another app, choose **Settings → Phone → Enable approval pop-ups**. If Android blocks the overlay, **Show alerts** can bring you back to chat.
2. Choose **Allow** or **Deny** after checking the source, app, recipient and content. Navigation and drafting can run without a prompt.
3. **⋮ → Approve all** in a Direct chat can authorise calls, messages and other eligible actions for up to 15 minutes. Stay with the phone. App switching keeps that grant active. **End now**, pause, stop, changing chats or mode, and turning the screen off end it early.
4. Screenshots, sensitive reads, file changes, scheduling changes and paid AI calls keep their own checks. Remote commands have separate review. Classification relies on labels provided by other apps and may miss unfamiliar controls.
5. Use **Pause** to hold further steps and **Stop** to cancel pending work. An action already submitted to Android or a service may still complete. Check its actual result.

## Live controls

In Direct, open **Live & tasks → Live**. Select **Open Accessibility** if needed, then **Start live session** and open the target app. The floating control expires after 15 minutes or on screen lock.

| Gesture | Action |
| --- | --- |
| Tap | Type, pause a running task or replace its instruction |
| Hold | Open a visible voice prompt |
| Drag vertically | Reposition the control |
| Swipe sideways | Open the current chat's task queue |
| Double tap | Stop the task, clear session approvals and close Live |

Start with `Guide Search` to outline a unique label. `Tap Search` presses it. `Type hello` replaces the contents of the focused field. `Scroll down`, `neeche karo` and `Back` work locally. Targets can change as an app redraws, so check the current screen before continuing.

- **Tasks** holds up to 40 queued or interrupted tasks per chat. Select **Run** or **Resume** yourself. Starting a new task can move the previous checkpoint into this queue.
- **Teach** learns one labelled navigation tap each time you arm it for up to 20 seconds. Review up to ten steps in one app, save and replay from the same starting screen. Avoid sensitive screens. Labels can contain private text.
- **Setup** holds speech options, app preferences, model checks and a daily routine. A fast model can handle the first turn of a simple request. Each model test sends a synthetic request that may cost credits.
- **Daily routine** prepares a local report and can queue a task for review. **Settings → Inbox → Proactive suggestions** can check upcoming events, missed calls and low storage at roughly 15-minute intervals. Android controls timing. Grant only the permissions you want to use.

## Voice and calls

The normal chat mic transcribes a draft. **⋮ → Talk in chat** uses consecutive speech recognition and spoken replies in a Direct chat. Leaving that chat ends the session.

### Hands-free

Use **Live → Start hands-free** in a private setting. Anyone nearby may issue commands. Say “Hermes scroll down”, “Hermes pause” or “Hermes resume”. A partial phrase like “Hermes open Telegram and search…” can start opening the app. Other tasks may require transcript review. Say “Stop” to end. The window ends after two minutes, 14 recognition turns, repeated silence, screen lock or an audio interruption.

### Outgoing calls

Use **Calls → This phone** in Direct. Try `Call Aman`, `WhatsApp call Aman` or `Aman ko Telegram par call karo`. SIM calls need phone permission, otherwise complete the call in the dialer. App calls need Accessibility, a matching chat title and a visible voice call button. Check the calling app for connection.

### Incoming calls

Answer a ringing SIM call with the relevant permission. WhatsApp and Telegram require notification access, a selected app in Studio and a supported answer action. **Answer once** arms the selected channel for up to 60 seconds while unlocked and in focus. Any caller on that channel may hear the room. SIM auto-answer requires Android 12+, phone state and answer permissions.

### Second phone

Hermes cannot insert speech into an ordinary call on the same phone. For an experimental conversation, put the calling phone on speaker. On a second Android, select an HTTPS provider and model, open **Calls → Second phone**, allow the mic, choose a language and enter a purpose. Introduce Hermes aloud. Start listening only after everyone agrees. Text can go to your provider and incur charges. Stop when the call ends. Leaving the screen, recognition errors, a stop phrase, ten replies or five minutes can also end the session. Review any proposed task in chat before submitting it.

## Privacy and storage

| Data | Where it goes |
| --- | --- |
| Credentials and task checkpoints | Keystore-backed encrypted preferences on the phone. Removing a provider deletes its local credential. Revoke the key separately at the provider. |
| Messages and action details | A private SQLite database on the phone. The app excludes its data from Android backup and device transfer. Uninstalling or clearing storage can erase it. |
| Direct AI requests | Your selected provider and optional fallback may receive history, notes, selected files, tool output and screen text. |
| Relay conversations | The paired host stores recent messages. Manage its history, schedules, logs and cached speech separately. |
| Speech | Android recognition and playback may use the network. Enable **On-device speech only** where supported for recognition. Transcribed tasks can still go to AI. **Online voice** sends text to Monica.im directly or through the relay. |
| Crash details | A bounded summary stays on the device. It omits exception messages and source filenames. |

Design references include [Freefall](https://github.com/walidboulanouar/freefall) and [OpenAI Skydive](https://openai.com/index/meet-skydive/).
