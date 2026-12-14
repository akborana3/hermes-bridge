#!/usr/bin/env bash
# Run on a clean Android 13 AVD on an Ubuntu hosted runner.
set -euo pipefail
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
sudo chmod 666 /dev/kvm
image='system-images;android-33;default;x86_64'
sdkmanager --install 'emulator' "$image" > "$RUNNER_TEMP/sdk.log"
echo no | avdmanager create avd -n test -k "$image" --force
emulator -avd test -no-window -gpu swiftshader_indirect -noaudio -no-boot-anim -no-snapshot -cores 2 -memory 2048 > "$RUNNER_TEMP/avd.log" 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
timeout 180 adb wait-for-device || { tail -40 "$RUNNER_TEMP/avd.log"; exit 1; }
timeout 180 bash -c 'until adb shell getprop sys.boot_completed | grep -q 1; do sleep 2; done'
adb shell input keyevent 82
adb install Hermes-Bridge-7.0-preview.apk
adb shell am start -W -n ai.hermes.bridge.preview/ai.hermes.bridge.ComposeHomeActivity
sleep 5
adb shell pidof ai.hermes.bridge.preview || { adb logcat -d -b crash; exit 1; }
adb shell uiautomator dump /sdcard/start.xml
adb exec-out cat /sdcard/start.xml > "$RUNNER_TEMP/start.xml"
python3 - "$RUNNER_TEMP/start.xml" <<'PY'
import sys,re,subprocess,xml.etree.ElementTree as ET
root=ET.parse(sys.argv[1])
nodes=[el for el in root.iter('node') if el.get("package")=="ai.hermes.bridge.preview"]
assert nodes, "No active preview window"
print("Android 13 launched the signed preview")
for el in nodes:
    if el.get("text")=="Hermes":
        a,b,c,d=map(int,re.findall(r'\d+',el.get("bounds")))
        subprocess.run(['adb','shell','input','tap',str((a+c)//2),str((b+d)//2)],check=True)
        break
PY
sleep 3
adb shell pidof ai.hermes.bridge.preview || { adb logcat -d -b crash; exit 1; }
adb shell dumpsys activity activities | grep -m1 'mResumedActivity\|topResumedActivity' || true
