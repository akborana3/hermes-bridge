<div align="center">

# Hermes Personal

**An Android assistant for voice, chat and phone tasks.**

[**Download the signed APK**](https://github.com/akborana3/hermes-bridge/releases/latest/download/Hermes-Bridge.apk) · [Release notes & checksum](https://github.com/akborana3/hermes-bridge/releases/latest) · [हिन्दी में शुरू करें](QUICKSTART-HI.md)

[![Android build and device checks](https://github.com/akborana3/hermes-bridge/actions/workflows/android.yml/badge.svg?branch=main)](https://github.com/akborana3/hermes-bridge/actions/workflows/android.yml)
**Android 8+** · Personal 9.3 · Kotlin · Jetpack Compose

</div>

Ask `battery kitni hai` for a local answer, draft a message in Telegram, or bring your own model for a longer task. **Direct** runs on the phone with an optional AI provider. **Relay** connects your main chat to Hermes Agent on your computer.

<p align="center">
  <a href="docs/screenshots/berry.jpg"><img src="docs/screenshots/berry.jpg" width="31%" alt="Berry Home with voice, Chats, Calls, Live and Studio controls"></a>
  <a href="docs/screenshots/grape.jpg"><img src="docs/screenshots/grape.jpg" width="31%" alt="Grape Home in dark mode with reduced motion"></a>
  <a href="docs/screenshots/appearance.jpg"><img src="docs/screenshots/appearance.jpg" width="31%" alt="Bot profile with shape and colour choices in Appearance"></a>
</p>

<p align="center"><em>Berry · Grape in dark mode · Bot appearance</em><br>Captured on an Android 13 emulator with sample data. Tap an image for the full view.</p>

## Your first minute

1. Install **Hermes-Bridge.apk** from [Releases](https://github.com/akborana3/hermes-bridge/releases/latest). Already using Personal? Choose **Update** to keep your chats and settings. The `v8.0.` tag prefix keeps earlier updaters working. [Verify the download or troubleshoot an upgrade](docs/release.md#install-or-update).
2. Leave **Direct** selected and type `battery` on Home. This shortcut works without a model, computer, microphone or Accessibility access.
3. Tap the jelly to speak, or open **Chats** to type. Drag the jelly to move it without starting the mic. The dots change the theme and the motion button reduces motion.

## What would you like to do?

| Try this | What happens | What you need |
| --- | --- | --- |
| `device info` | Shows the Android version, battery and free space | Phone tools enabled |
| `aaj ka schedule` | Reads the next 24 hours of calendar events | Calendar permission |
| `Maps Jaipur station` | Opens a place search | An app that opens map links |
| `Telegram Team: Hello` | Prepares a draft in the matching chat and leaves Send to you | Telegram and Accessibility |
| `retry` | Resumes the pending task in this chat when safe | An unfinished task |
| `Guide Search` | Outlines a matching control in the current app | A [Live session](docs/guide.md#live-controls) |

**Before enabling screen control**, open **Studio → App access → Only selected apps** and choose the apps you want Hermes to use. Accessibility can read visible text and act on controls. Keep the default reviews on while learning how tasks work.

## Add AI when you need it

### Direct on Android

Open **Settings → Assistant → Direct → Add provider**. Pick a preset or enter an OpenAI-compatible HTTPS base URL and a separate key. Tap **Choose model** and select or enter a model ID.

- For text conversations, turn on **⋮ → Studio → Chat only**.
- For multi-step phone tasks, choose a model with tool calling and leave **Chat only** off.
- For an image or PDF, attach it in Direct and choose a vision model. Choose a PDF with one to six pages. Hermes sends them as images.

### Relay with Hermes Agent

On your phone, open **Settings → Relay → Relay setup guide → Copy prompt**. Give that prompt to Hermes Agent on your computer. A working setup has a private relay, a paired phone and a running chat listener. Check all three with the [pairing guide](docs/relay.md).

<details>
<summary>Copy the setup prompt here</summary>

#### Prompt to activate your own Hermes relay

```text
Set up my personal Hermes Bridge from https://github.com/akborana3/hermes-bridge.
Read skills/hermes-bridge/SKILL.md in the checkout. Reuse my existing configuration.
Start the local relay and check authenticated status. Give me the exact WSS URL
for my approved HTTPS host. Let me enter the device token privately on the host.
Wait for pairing, verify ping and connect the Hermes chat listener.
Report relay, phone and listener status separately. Keep secrets out of chat.
Do not open a public port, place calls or make paid requests during setup.
```

</details>

## Stay in control

- **Review actions.** Check the recipient and content before allowing a call or message. **Approve all** can skip eligible prompts in one Direct chat for up to 15 minutes. Tap **End now** to revoke it. Screenshots and other sensitive actions keep separate checks.
- **Pause or stop.** Use the chat menu, or double-tap the floating Live control to stop and close Live. Check the receiving app before repeating an action whose outcome is uncertain.
- **Choose where data goes.** AI requests may include recent messages, notes, files and screen content. An enabled fallback can receive the same data. Both providers can charge. Online voice is a separate opt-in. [See data storage and permissions](docs/guide.md#privacy-and-storage).

## Guides and development

| Guide | Inside |
| --- | --- |
| [Using Hermes](docs/guide.md) · [हिन्दी](QUICKSTART-HI.md) | Voice, Studio, task recovery, calls and permissions |
| [Run a private relay](docs/relay.md) · [Protocol](PROTOCOL.md) | Pairing, Linux services, multi-user hosting and troubleshooting |
| [Build, test and release](docs/release.md) · [Android architecture](ANDROID_SPEC.md) | Build commands, signing identity and emulator checks |
| [Changelog](CHANGELOG.md) · [Report a problem](https://github.com/akborana3/hermes-bridge/issues/new) | Include app version, Android version and steps with sample data. Remove keys, phone numbers and private messages. |
