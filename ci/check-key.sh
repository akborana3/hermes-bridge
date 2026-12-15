#!/usr/bin/env bash
# Source from sign.sh. Restore only the existing Personal key.
set -euo pipefail
umask 077
: "${PREVIEW_KEYSTORE_BASE64:?Set the saved Hermes Personal signing bundle in Actions secrets. Never regenerate it.}"
[[ -s SIGNER.sha256 && "$PREVIEW_KEYSTORE_BASE64" == *.* ]] || { echo "Missing fingerprint or invalid bundle"; exit 1; }
key="$RUNNER_TEMP/personal.p12"
trap 'rm -f "$key"' EXIT
export PREVIEW_ALIAS=personal
export PREVIEW_PASSWORD="${PREVIEW_KEYSTORE_BASE64%%.*}"
printf '%s' "${PREVIEW_KEYSTORE_BASE64#*.}" | base64 -d > "$key"
unset PREVIEW_KEYSTORE_BASE64
actual="$(keytool -exportcert -keystore "$key" -alias "$PREVIEW_ALIAS" -storepass:env PREVIEW_PASSWORD | sha256sum | cut -d' ' -f1)"
[[ "$actual" == "$(cat SIGNER.sha256)" ]] || { echo "Wrong Personal certificate. Refusing to sign."; exit 1; }
echo "Verified existing Personal certificate $actual"
