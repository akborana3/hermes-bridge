#!/usr/bin/env bash
set -euo pipefail
tools="$ANDROID_HOME/build-tools/34.0.0"
unsigned=android/app/build/outputs/apk/release/app-release-unsigned.apk
apk=Hermes-Bridge-7.1-preview.apk
key="$RUNNER_TEMP/preview.jks"
trap 'rm -f "$key"' EXIT
if [[ -n "${PREVIEW_KEYSTORE_BASE64:-}" ]]; then
  printf '%s' "$PREVIEW_KEYSTORE_BASE64" | base64 -d > "$key"
  : "${PREVIEW_ALIAS:?}" "${PREVIEW_PASSWORD:?}"
else
  export PREVIEW_PASSWORD="$(openssl rand -hex 32)"
  export PREVIEW_ALIAS=preview
  keytool -genkeypair -keystore "$key" -alias preview -storepass:env PREVIEW_PASSWORD \
    -keypass:env PREVIEW_PASSWORD -keyalg RSA -keysize 3072 -validity 3650 -dname "CN=Hermes Bridge Preview"
fi
"$tools/zipalign" -f -p 4 "$unsigned" "$RUNNER_TEMP/aligned.apk"
"$tools/apksigner" sign --ks "$key" --ks-key-alias "$PREVIEW_ALIAS" --ks-pass env:PREVIEW_PASSWORD \
  --key-pass env:PREVIEW_PASSWORD --out "$apk" "$RUNNER_TEMP/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$apk"
"$tools/aapt" dump badging "$apk" > "$RUNNER_TEMP/apk-info"
head -1 "$RUNNER_TEMP/apk-info"
grep -q "^package: name='ai.hermes.bridge.preview71'" "$RUNNER_TEMP/apk-info"
grep -q "^launchable-activity: name='ai.hermes.bridge.ComposeHomeActivity'" "$RUNNER_TEMP/apk-info"
sha256sum "$apk" | tee "$apk.sha256"
