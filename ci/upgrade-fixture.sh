#!/usr/bin/env bash
# Build a disposable lower-version fixture outside the release checkout.
set -euo pipefail
unset PREVIEW_KEYSTORE_BASE64 PREVIEW_ALIAS PREVIEW_PASSWORD
dest="$RUNNER_TEMP/upgrade-fixture"
mkdir -p "$dest/app"
cp android/{build.gradle.kts,settings.gradle.kts,gradle.properties} "$dest/"
cp -r android/gradle "$dest/"
cp -r android/app/{src,build.gradle.kts} "$dest/app/"
sed -i 's/versionCode = 10000 + serial \* 100 + attempt/versionCode = 9000/' "$dest/app/build.gradle.kts"
sed -i '/ChatStore.ensureRelay(this)/a\        ChatRecorder.user(this,"relay","Show my battery status")\n        AiProviders.add(this,AiProviders.Provider("fixture","TestProvider","https://example.invalid/v1","test-only"))' "$dest/app/src/main/java/ai/hermes/bridge/HermesApp.kt"
sed -i '/ChatStore.ensureRelay(this)/a\        check(TaskShelf.add(this,"relay","battery"))' "$dest/app/src/main/java/ai/hermes/bridge/HermesApp.kt"
# Synthetic interrupted draft. The emulator has no messenger and no Accessibility service.
sed -i '/ChatStore.ensureRelay(this)/a\        PendingTask.begin(this,"relay","open telegram and search testing userbot and agent group and write hello from Hermes app",false)!!.after("open_app",true,"telegram")' "$dest/app/src/main/java/ai/hermes/bridge/HermesApp.kt"
# The disposable app only asks the gate for a decision. It never dispatches a command.
sed -i '/ChatStore.ensureRelay(this)/a\        Thread { Thread.sleep(6000); ActionGate.authorize(this,"fixture-review","sms_send",org.json.JSONObject().put("body","Emulator review only"),false,90L) }.start()' "$dest/app/src/main/java/ai/hermes/bridge/HermesApp.kt"
gradle -p "$dest" --offline -Ppreview --no-daemon --max-workers=2 assembleRelease
