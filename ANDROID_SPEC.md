# Hermes Personal for Android

[Build and release instructions](docs/release.md) · [User guide](docs/guide.md) · [Relay protocol](PROTOCOL.md)

The published app uses the package `ai.hermes.bridge.personal` and the source namespace `ai.hermes.bridge`. The [app module](android/app/build.gradle.kts) sets the minimum SDK to 26 and the compile and target SDKs to 36. The [manifest](android/app/src/main/AndroidManifest.xml) identifies the active components. Historical design plans describe earlier iterations.

## Request path

1. [ComposeHomeActivity](android/app/src/main/java/ai/hermes/bridge/ComposeHomeActivity.kt) opens the main chat for typed or recognised speech input. [ComposeChatActivity](android/app/src/main/java/ai/hermes/bridge/ComposeChatActivity.kt) checks the thread, mode, attachment and Chat only setting.
2. [OwnerCommand](android/app/src/main/java/ai/hermes/bridge/OwnerCommand.kt) identifies supported commands entered on the phone. These can run locally in either mode. Other main-chat turns in Relay use [BridgeService](android/app/src/main/java/ai/hermes/bridge/BridgeService.kt). Custom bot threads use Direct.
3. [PhoneAgent](android/app/src/main/java/ai/hermes/bridge/PhoneAgent.kt) tries local handlers before provider calls. [PendingTask](android/app/src/main/java/ai/hermes/bridge/PendingTask.kt) records a checkpoint per thread. [TaskShelf](android/app/src/main/java/ai/hermes/bridge/TaskShelf.kt) keeps queued and interrupted tasks.
4. [ActionGate](android/app/src/main/java/ai/hermes/bridge/ActionGate.kt) enforces app scope and review policy. [CommandDispatcher](android/app/src/main/java/ai/hermes/bridge/CommandDispatcher.kt) checks the destination again before dispatch. A remote command has its own review path. The local terminal accepts only fixed diagnostic commands.

## Android services and storage

- The Compose Home launcher is exported. Chat, settings, access services and the update file provider stay private. [PrivateAccess](android/app/src/main/java/ai/hermes/bridge/PrivateAccess.kt) explains each special access request before sending the user to Android Settings.
- The foreground relay service opens an outbound WSS connection with the device bearer token in the upgrade header. Reconnect from Settings after reboot or when Android stops the service. Switching to Direct stops the relay service.
- [Vault](android/app/src/main/java/ai/hermes/bridge/Vault.kt) uses Keystore-backed encrypted preferences. [ChatStore](android/app/src/main/java/ai/hermes/bridge/ChatStore.kt) stores conversations and action details in private SQLite storage. [Backup and transfer rules](android/app/src/main/res/xml/no_transfer.xml) exclude app data.
- [CrashReporter](android/app/src/main/java/ai/hermes/bridge/CrashReporter.kt) retains one bounded local diagnostic. [PrivacyRules](android/app/src/main/java/ai/hermes/bridge/PrivacyRules.kt) controls endpoint validation, speech routing and the fields included in the diagnostic.
