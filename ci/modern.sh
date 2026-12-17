#!/usr/bin/env bash
# Check the signed build on a clean target-API emulator, without credentials.
set -euo pipefail
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
export ANDROID_USER_HOME="$HOME/.android"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
export ANDROID_SERIAL=emulator-5562
image="system-images;android-36;google_apis;x86_64"
for delay in 1 3 5; do
  if sdkmanager --install "$image" > "$RUNNER_TEMP/modern-sdk.log"; then break; fi
  sleep "$delay"
done
avdmanager create avd -n modern -k "$image" --force --device pixel_2 <<< "no"
sed -i -E 's/^hw.lcd.width *=.*/hw.lcd.width=720/;s/^hw.lcd.height *=.*/hw.lcd.height=1600/;s/^hw.lcd.density *=.*/hw.lcd.density=300/' "$ANDROID_AVD_HOME/modern.avd/config.ini"
emulator -port 5562 -avd modern -gpu lavapipe -no-window -noaudio -no-boot-anim -no-snapshot -cores 2 -memory 3072 > "$RUNNER_TEMP/modern.log" 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
trap 'tail -16 "$RUNNER_TEMP/modern.log"; timeout 8 adb logcat -d -b crash | tail -25 || true' ERR
for n in {1..100}; do
  kill -0 "$pid"
  if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then break; fi
  sleep 2
done
[[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" == 36 ]]
adb shell input keyevent 82
adb shell wm dismiss-keyguard || true
adb install --no-incremental Hermes-Bridge.apk
adb shell am start -W -n ai.hermes.bridge.personal/ai.hermes.bridge.ComposeHomeActivity
sleep 5
python3 - <<'PY'
import re, subprocess, time, xml.etree.ElementTree as ET
def adb(*args): return subprocess.check_output(['adb',*args],text=True)
def page():
    adb('shell','uiautomator','dump','/sdcard/state.xml')
    return [n for n in ET.fromstring(adb('exec-out','cat','/sdcard/state.xml')).iter('node')
            if n.get('package')=='ai.hermes.bridge.personal']
def wait_for(key, name):
    for _ in range(4):
        nodes=page()
        node=next((n for n in nodes if n.get(key)==name),None)
        if node is not None:
            a,b,c,d=map(int,re.findall(r'\d+',node.get('bounds')))
            assert a<c and b<d, (name,node.get('bounds'))
            return str((a+c)//2),str((b+d)//2)
        time.sleep(1)
    raise AssertionError(name)
wait_for('content-desc','Hermes, tap to talk')
wait_for('text','DIRECT')
adb('shell','input','tap',*wait_for('content-desc','Settings'))
time.sleep(2)
wait_for('text','Assistant mode')
wait_for('text','Add provider')
assert not any(n.get('text')=='Personal AI' for n in page())
adb('shell','input','keyevent','4')
time.sleep(1)
adb('shell','input','tap',*wait_for('text','Hermes'))
time.sleep(2)
wait_for('content-desc','Call assistant')
wait_for('class','android.widget.EditText')
print("Verified Android 16 clean install, Home, Settings, Chat and absence of test data")
PY
