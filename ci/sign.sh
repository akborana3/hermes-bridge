#!/usr/bin/env bash
set -euo pipefail
tools="$ANDROID_HOME/build-tools/35.0.0"
unsigned=android/app/build/outputs/apk/release/app-release-unsigned.apk
apk=Hermes-Bridge.apk
[[ -n "${PREVIEW_KEYSTORE_BASE64:-}" ]] || { echo "Missing original Personal signing secret PREVIEW_KEYSTORE_BASE64"; exit 1; }
source ci/check-key.sh
fixture="$RUNNER_TEMP/upgrade-fixture/app/build/outputs/apk/release/app-release-unsigned.apk"
"$tools/zipalign" -f -p 4 "$fixture" "$RUNNER_TEMP/fixture.apk"
"$tools/apksigner" sign --ks "$key" --ks-key-alias "$PREVIEW_ALIAS" --ks-pass env:PREVIEW_PASSWORD \
  --key-pass env:PREVIEW_PASSWORD --out "$RUNNER_TEMP/old.apk" "$RUNNER_TEMP/fixture.apk"
"$tools/zipalign" -f -p 4 "$unsigned" "$RUNNER_TEMP/aligned.apk"
"$tools/apksigner" sign --ks "$key" --ks-key-alias "$PREVIEW_ALIAS" --ks-pass env:PREVIEW_PASSWORD \
  --key-pass env:PREVIEW_PASSWORD --out "$apk" "$RUNNER_TEMP/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$apk" | tee "$RUNNER_TEMP/signer"
grep -Fx "Signer #1 certificate SHA-256 digest: $(cat SIGNER.sha256)" "$RUNNER_TEMP/signer"
"$tools/aapt" dump badging "$apk" > "$RUNNER_TEMP/apk-info"
head -1 "$RUNNER_TEMP/apk-info"
grep -q "^package: name='ai.hermes.bridge.personal'" "$RUNNER_TEMP/apk-info"
grep -q "^launchable-activity: name='ai.hermes.bridge.ComposeHomeActivity'" "$RUNNER_TEMP/apk-info"
grep -q "^targetSdkVersion:'36'" "$RUNNER_TEMP/apk-info"
grep -q "^sdkVersion:'26'" "$RUNNER_TEMP/apk-info"
grep -q "versionCode='$((10000+GITHUB_RUN_NUMBER*100+GITHUB_RUN_ATTEMPT))'" "$RUNNER_TEMP/apk-info"
grep -q "versionName='9.3.$GITHUB_RUN_NUMBER.$GITHUB_RUN_ATTEMPT'" "$RUNNER_TEMP/apk-info"
if grep -Eq "^application-debuggable|android.permission.(MANAGE_EXTERNAL_STORAGE|QUERY_ALL_PACKAGES|ACCESS_FINE_LOCATION|RECEIVE_SMS)'" "$RUNNER_TEMP/apk-info"; then
    echo "Unexpected debug build or broad permissions"
    exit 1
fi
sha256sum "$apk" | tee "$apk.sha256"
