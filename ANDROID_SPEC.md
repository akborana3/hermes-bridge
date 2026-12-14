# Android App Spec: Hermes Bridge APK

Build debug APK at /data/workspace/hermes-bridge/android/. No Android SDK on VM —
download cmdline-tools (dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip),
install to /opt/android-sdk (root disk has 8.8G free; /data only 1.3G), sdkmanager:
platform-tools, platforms;android-34, build-tools;34.0.0. Gradle 8.x + AGP 8.x via wrapper-less
plain gradle is fine. Memory 8G ok. If SDK download/build fails, fall back to building the APK
in a docker container (docker is installed) — image `cimg/android` or `mingc/android-build-box`.

## App: minSdk 26, targetSdk 34, package ai.hermes.bridge. Kotlin, minimal deps
(androidx.core, appcompat, material, okhttp for WS). Single-activity, simple dark UI.

## Components
1. MainActivity: status card (server URL field + Save, Connect button, connection state,
   last command log, battery %). Buttons: grant accessibility (opens Settings), grant
   notifications (ACTION_NOTIFICATION_LISTENER_SETTINGS), SMS/calls permission prompts.
   Shows device token QR/text for relay registration.
2. BridgeService (foreground, START_STICKY): OkHttp WebSocket to
   wss://<relay>/phone?token=<DEVICE_TOKEN>. Reconnect w/ backoff (5s..60s). On JSON cmd
   (see /data/workspace/hermes-bridge/PROTOCOL.md) dispatch to handlers, reply same id.
3. BridgeAccessibilityService: builds snapshot tree (text/desc/cls/clickable/bounds/id),
   performs tap/swipe/text/back/home/recents via dispatchGesture + GLOBAL_ACTION_*. Toggle in
   app settings to pause (security). Node cap 400.
4. NotificationCatcher extends NotificationListenerService: list/dismiss/open/reply (reply via
   Notification.Action remote input when available).
5. SmsCallModule: sms_send (SmsManager.sendTextMessage), sms_list (content://sms), call_log
   (content://calllog), call (ACTION_CALL intent). Runtime permissions requested from UI.
6. All handlers wrapped in try/catch → error JSON. No cleartext HTTP except localhost.

## Manifest highlights
FOREGROUND_SERVICE, POST_NOTIFICATIONS, INTERNET, ACCESSIBILITY_SERVICE (service intent +
accessibility service XML with canPerformGestures=true), NotificationListener binding, SEND_SMS,
READ_SMS, RECEIVE_SMS, CALL_PHONE, READ_CALL_LOG, RECEIVE_BOOT_COMPLETED (autostart service).

## Deliverable
Debug APK signed with debug key: /data/workspace/hermes-bridge/android/app/build/outputs/apk/debug/app-debug.apk
Verify: apkanalyzer or unzip -l shows classes.dex + AndroidManifest.xml. Report final path.
Build pitfalls: use -Dorg.gradle.jvmargs=-Xmx4g; disable daemon after build.
