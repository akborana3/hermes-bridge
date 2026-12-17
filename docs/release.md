# Install, verify and build Hermes Personal

[Home](../README.md) · [Release downloads](https://github.com/akborana3/hermes-bridge/releases/latest) · [Android workflow](../.github/workflows/android.yml)

## Install or update

**New installation** · On Android 8 or later, get `Hermes-Bridge.apk` from the [latest GitHub release](https://github.com/akborana3/hermes-bridge/releases/latest). If Android asks for permission to install from this source, enable it only for the installation. You can revoke it afterward.

**Existing Personal installation** · Open **Settings → Assistant → App updates**. Tap **Check update → Download update → Install update**. If Android opens permission settings, return to Hermes and tap **Install update** again. Confirm that the installer offers **Update**. If the install fails, keep the existing app and its storage intact. Check the package, version code and signing certificate first.

**Older 7.x preview** · Install Personal alongside the preview and keep the old app for its history. They use different package IDs and keys. Android keeps their databases separate. Configure your provider again in Personal.

The app displays **9.3** followed by the workflow run and attempt numbers. The GitHub tag still starts with `v8.0.` so earlier Personal updaters can find compatible builds. In this release series, the last two numbers in the tag match the last two numbers in the app version.

## Check a download

Get the APK and `Hermes-Bridge.apk.sha256` from the **same release**. In their directory, use a SHA-256 tool and Android SDK Build Tools.

```bash
sha256sum -c Hermes-Bridge.apk.sha256
apksigner verify --verbose --print-certs Hermes-Bridge.apk
aapt dump badging Hermes-Bridge.apk | head -1
```

On macOS use `shasum -a 256 -c Hermes-Bridge.apk.sha256` for the first check. Match the signer certificate SHA-256 against a trusted copy of [SIGNER.sha256](../SIGNER.sha256) and the package against `ai.hermes.bridge.personal`. Stop on any mismatch. The [in-app updater](../android/app/src/main/java/ai/hermes/bridge/PersonalUpdates.kt) checks the checksum, package, expected higher version code and installed signing identity before opening the system installer.

## Build from source

Use JDK 17, Gradle 8.13 on your PATH, Python 3 and an Android SDK with platform 36 and Build Tools 35.0.0. Set `ANDROID_HOME` to its root. Use Node.js 22 or newer with npm for the relay tests. Run from the repository root.

```bash
git clone https://github.com/akborana3/hermes-bridge.git
cd hermes-bridge
python3 ci/preflight.py
npm --prefix relay ci --ignore-scripts --no-audit --no-fund
npm --prefix relay test
gradle -p android --no-daemon -Ppreview --max-workers=2 testReleaseUnitTest assembleRelease
```

The historical `-Ppreview` flag selects the Personal package and title. The unsigned output is `android/app/build/outputs/apk/release/app-release-unsigned.apk`. For local development, `gradle -p android assembleDebug` uses the separate `ai.hermes.bridge` package. Use a test emulator for local builds. A different signing key cannot upgrade the published app.

## Release checks

The [workflow](../.github/workflows/android.yml) runs for changes to the configured app, relay, script and CI paths on `main`, or by manual dispatch. A documentation change alone does not start a release. Publishing is restricted to `main`.

1. Install the locked relay dependency and run isolated Node tests. Check the manifest, update file scope, signing pin and tracked files with [preflight.py](../ci/preflight.py).
2. Run the Android release unit tests and assemble the unsigned APK. Build a separate lower-version test APK from a disposable copy with synthetic chat, provider and pending-task data.
3. Sign using the original Personal key. Check the certificate, package, version, entry point, SDK levels and selected permission restrictions. Compute the APK checksum.
4. On Android 13, install the fixture, check the review overlay and upgrade in place. Check retained data, task recovery, themes, access prompts and a Telegram-style draft in an offline test app. Test real upgrades and third-party apps separately before a wider rollout.
5. On Android 16, check fresh installation, Home, Settings and Chat with no fixture provider.
6. Confirm that the commit is still current. Stage the APK and checksum as a draft, download both and compare them byte for byte. Publish only after verification. Confirm the latest tag before pruning older managed APK releases and their tags.

For a failure, inspect the first failing step in [Actions](https://github.com/akborana3/hermes-bridge/actions/workflows/android.yml). A green build can skip publication if another commit supersedes it. Check the release tag and assets separately. Avoid pushing documentation during a release. If a published version needs a fix, build the corrected source with a higher version code and the same signing identity.

## Signing continuity

Keep the original signing bundle outside the checkout in a password manager. The Actions secret is named `PREVIEW_KEYSTORE_BASE64`. Its single line holds the private store password, a dot and the base64 PKCS12 keystore for alias `personal`. [check-key.sh](../ci/check-key.sh) refuses a different certificate. Never put the bundle in an issue, chat, screenshot or commit.

Only when provisioning the existing key on a trusted host with GitHub CLI access, read it from the protected file.

```bash
gh secret set PREVIEW_KEYSTORE_BASE64 --repo akborana3/hermes-bridge < /private/path/Hermes-Personal-Signing.txt
```

Keep the workflow run counter increasing. The updater maps a run and attempt to `10000 + 100 × run + attempt`. Replacing the workflow or resetting its counter can strand installed clients on a higher version code.
