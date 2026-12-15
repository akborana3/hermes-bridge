#!/usr/bin/env bash
set -euo pipefail
tools="$ANDROID_HOME/build-tools/34.0.0"
unsigned=android/app/build/outputs/apk/release/app-release-unsigned.apk
apk=Hermes-Bridge.apk
bash ci/upgrade-fixture.sh
umask 077
key="$RUNNER_TEMP/personal.p12"
trap 'rm -f "$key"' EXIT
export PREVIEW_ALIAS=personal
if [[ -s SIGNER.sha256 ]]; then
  : "${PREVIEW_KEYSTORE_BASE64:?Set the original Personal signing bundle in Actions secrets. Never regenerate it.}"
  export PREVIEW_PASSWORD="${PREVIEW_KEYSTORE_BASE64%%.*}"
  printf '%s' "${PREVIEW_KEYSTORE_BASE64#*.}" | base64 -d > "$key"
else
  [[ "$GITHUB_REF" == refs/heads/main && -s ci/bootstrap.crt ]]
  export PREVIEW_PASSWORD="$(openssl rand -hex 32)"
  keytool -genkeypair -storetype PKCS12 -keystore "$key" -alias personal -storepass:env PREVIEW_PASSWORD -keypass:env PREVIEW_PASSWORD -keyalg RSA -keysize 3072 -validity 15000 -dname "CN=Hermes Personal"
  # One-time transport. Only RSA-enveloped ciphertext leaves the signing runner.
  sealed=$( { printf '%s.' "$PREVIEW_PASSWORD"; base64 -w0 "$key"; } | openssl cms -encrypt -binary -aes-256-cbc -outform DER -recip ci/bootstrap.crt -keyopt rsa_padding_mode:oaep | base64 -w0 )
  echo "CMS-ENVELOPE=$sealed"
fi
fixture="$RUNNER_TEMP/upgrade-fixture/app/build/outputs/apk/release/app-release-unsigned.apk"
"$tools/zipalign" -f -p 4 "$fixture" "$RUNNER_TEMP/fixture.apk"
"$tools/apksigner" sign --ks "$key" --ks-key-alias "$PREVIEW_ALIAS" --ks-pass env:PREVIEW_PASSWORD \
  --key-pass env:PREVIEW_PASSWORD --out "$RUNNER_TEMP/old.apk" "$RUNNER_TEMP/fixture.apk"
"$tools/zipalign" -f -p 4 "$unsigned" "$RUNNER_TEMP/aligned.apk"
"$tools/apksigner" sign --ks "$key" --ks-key-alias "$PREVIEW_ALIAS" --ks-pass env:PREVIEW_PASSWORD \
  --key-pass env:PREVIEW_PASSWORD --out "$apk" "$RUNNER_TEMP/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$apk" | tee "$RUNNER_TEMP/signer"
if [[ -s SIGNER.sha256 ]]; then
  grep -Fx "Signer #1 certificate SHA-256 digest: $(cat SIGNER.sha256)" "$RUNNER_TEMP/signer"
fi
"$tools/aapt" dump badging "$apk" > "$RUNNER_TEMP/apk-info"
head -1 "$RUNNER_TEMP/apk-info"
grep -q "^package: name='ai.hermes.bridge.personal'" "$RUNNER_TEMP/apk-info"
grep -q "^launchable-activity: name='ai.hermes.bridge.ComposeHomeActivity'" "$RUNNER_TEMP/apk-info"
sha256sum "$apk" | tee "$apk.sha256"
