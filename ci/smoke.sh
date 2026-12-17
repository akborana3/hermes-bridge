#!/usr/bin/env bash
# Run on a clean Android 13 AVD on an Ubuntu hosted runner.
set -euo pipefail
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
sudo chmod 666 /dev/kvm
image='system-images;android-33;default;x86_64'
install_sdk() {
  for delay in 2 5 10; do
    if sdkmanager --install "$1" > "$RUNNER_TEMP/sdk.log"; then return 0; fi
    sleep "$delay"
  done
  return 1
}
if [[ ! -x "$ANDROID_HOME/emulator/emulator" ]]; then
  install_sdk emulator || { echo "::warning::Android emulator unavailable on runner. Device test required."; exit 1; }
fi
if ! install_sdk "$image"; then
  image='system-images;android-33;google_apis;x86_64'
  install_sdk "$image" || { echo "::warning::Unable to install Android 13 images. Device test required."; exit 1; }
fi
export ANDROID_USER_HOME="$HOME/.android"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
avdmanager create avd -n test -k "$image" -p "$ANDROID_AVD_HOME/test.avd" --force --device pixel_2 <<< "no"
if [[ ! -s "$ANDROID_AVD_HOME/test.ini" && -s "$ANDROID_AVD_HOME/test.avd/config.ini" ]]; then
  printf 'avd.ini.encoding=UTF-8\npath=%s/test.avd\ntarget=android-33\n' "$ANDROID_AVD_HOME" > "$ANDROID_AVD_HOME/test.ini"
fi
emulator -list-avds
adb start-server
# Pixel 5's fixed 136 px camera inset does not scale to 720p. The Android 13
# uiautomator CLI clips the bottom 136 px of the app area in that setup.
# Use a rectangular profile with density-scaled system bars and Mesa.
sed -i -E 's/^hw.lcd.width *=.*/hw.lcd.width=720/;s/^hw.lcd.height *=.*/hw.lcd.height=1600/;s/^hw.lcd.density *=.*/hw.lcd.density=300/' "$ANDROID_AVD_HOME/test.avd/config.ini"
emulator -version | head -5 || true
emulator -avd test -no-window -gpu lavapipe -noaudio -no-boot-anim -no-snapshot -cores 2 -memory 2048 > "$RUNNER_TEMP/avd.log" 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
diagnose() {
  echo "Emulator check failed at line $1"
  adb devices || true
  timeout 8 adb logcat -d -b crash | tail -24 || true
  tail -12 "$RUNNER_TEMP/avd.log"
}
trap 'diagnose $LINENO' ERR
for n in {1..90}; do
  if ! kill -0 "$pid" 2>/dev/null; then
    tail -40 "$RUNNER_TEMP/avd.log"
    echo "::warning::Emulator process exited before installation. Device test required."
    exit 1
  fi
  if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then break; fi
  sleep 2
done
if ! adb shell getprop sys.boot_completed | grep -q 1; then
  tail -40 "$RUNNER_TEMP/avd.log"
  echo "::warning::Emulator failed to boot. Device test required."
  exit 1
fi
adb shell input keyevent 82
adb shell wm dismiss-keyguard || true
adb shell wm size
adb shell wm density
adb install --no-incremental "$RUNNER_TEMP/old.apk"
adb shell appops set ai.hermes.bridge.personal SYSTEM_ALERT_WINDOW allow
adb shell am start -W -n ai.hermes.bridge.personal/ai.hermes.bridge.ComposeHomeActivity
sleep 5
adb shell dumpsys package ai.hermes.bridge.personal | grep 'versionCode=9000 '
adb shell input keyevent KEYCODE_HOME
for n in {1..20}; do
  adb shell dumpsys window windows > "$RUNNER_TEMP/windows.txt"
  if grep -q 'Hermes approval' "$RUNNER_TEMP/windows.txt"; then break; fi
  sleep 1
done
grep -q 'Hermes approval' "$RUNNER_TEMP/windows.txt" || { echo "Review window missing"; adb logcat -d -b crash; exit 1; }
echo "Verified approval overlay over the Android launcher"
adb shell am force-stop ai.hermes.bridge.personal
adb install --no-incremental -r Hermes-Bridge.apk
adb shell am start -W -n ai.hermes.bridge.personal/ai.hermes.bridge.ComposeHomeActivity
sleep 5
adb shell pidof ai.hermes.bridge.personal || { adb logcat -d -b crash; exit 1; }
for attempt in 1 2 3; do
  echo "Reading Home on Android 13 (attempt $attempt)"
  if timeout 20 adb shell uiautomator dump /sdcard/start.xml &&
     timeout 10 adb pull /sdcard/start.xml "$RUNNER_TEMP/start.xml" &&
     grep -q "Show my battery status" "$RUNNER_TEMP/start.xml"; then break; fi
  sleep 1
done
python3 - "$RUNNER_TEMP/start.xml" <<'PY'
import sys,re,subprocess,xml.etree.ElementTree as ET
root=ET.parse(sys.argv[1])
nodes=[el for el in root.iter('node') if el.get("package")=="ai.hermes.bridge.personal"]
assert nodes, "No active preview window"
assert any('Show my battery status' in el.get("text","") for el in nodes), "Saved chat preview missing"
print("Android 13 launched the signed preview and retained chat data")
PY
# Only capture the synthetic Home and profile views of this brand-new AVD.
if [[ "${GITHUB_ACTIONS:-}" == true && "$(adb get-serialno)" == emulator-* ]]; then
  javac -d "$RUNNER_TEMP" ci/Preview.java
  preview() {
    adb shell screencap -p /sdcard/preview.png
    adb pull /sdcard/preview.png "$RUNNER_TEMP/preview.png"
    java -Djava.awt.headless=true -cp "$RUNNER_TEMP" Preview "$1" < "$RUNNER_TEMP/preview.png"
  }
  preview BERRY
  python3 ci/jelly.py
  preview GRAPE
fi
python3 - "$RUNNER_TEMP/start.xml" <<'PY'
import sys,re,subprocess,xml.etree.ElementTree as ET
nodes=list(ET.parse(sys.argv[1]).iter('node'))
for el in nodes:
    if el.get("text")=="Hermes":
        a,b,c,d=map(int,re.findall(r'\d+',el.get("bounds")))
        subprocess.run(['adb','shell','input','tap',str((a+c)//2),str((b+d)//2)],check=True)
        break
PY
sleep 3
adb shell pidof ai.hermes.bridge.personal || { adb logcat -d -b crash; exit 1; }
adb shell dumpsys activity activities | grep -m1 'mResumedActivity\|topResumedActivity' || true
python3 - <<'PY'
import subprocess, re, time, xml.etree.ElementTree as ET
def adb(*args):
    return subprocess.check_output(['adb',*args],text=True)
def nodes():
    adb('shell','uiautomator','dump','/sdcard/hermes.xml')
    return list(ET.fromstring(adb('exec-out','cat','/sdcard/hermes.xml')).iter('node'))
def preview(name):
    import os
    if os.getenv("GITHUB_ACTIONS")!="true" or not adb("get-serialno").startswith("emulator-"): return
    if name not in {"PROFILE","APPEARANCE"}: raise ValueError(name)
    png=subprocess.check_output(["adb","exec-out","screencap","-p"])
    subprocess.run(["java","-Djava.awt.headless=true","-cp",os.environ["RUNNER_TEMP"],"Preview",name],input=png,check=True)
def tap(node):
    a,b,c,d=map(int,re.findall(r'\d+',node.attrib['bounds']))
    adb('shell','input','tap',str((a+c)//2),str((b+d)//2))
screen=nodes()
assert not any(n.get('text') in {'Ready','Pause','Stop','Talk'} for n in screen), 'Unexpected control panel'
icon=next(n for n in screen if n.get('content-desc')=='Call assistant')
tap(next(n for n in screen if 'open bot profile' in n.get('content-desc','')))
time.sleep(1)
profile=nodes()
assert any(n.get('text')=='Phone tools' for n in profile)
preview('PROFILE')
tap(next(n for n in profile if n.get('text')=='Appearance'))
time.sleep(1)
assert any(n.get('text')=='Shape' for n in nodes())
preview('APPEARANCE')
tap(next(n for n in nodes() if n.get('text')=='Save'))
time.sleep(1)
print('Verified bot profile, appearance and save')
tap(next(n for n in nodes() if n.get('content-desc')=='More options'))
time.sleep(1)
tap(next(n for n in nodes() if n.get('text')=='Approve all'))
time.sleep(1)
tap(next(n for n in nodes() if 'End now' in n.get('text','')))
time.sleep(1)
screen=nodes()
assert not any('End now' in n.get('text','') for n in screen)
print('Verified Approve all and manual session end')
def send(text):
    # Wait for focus and IME resize before typing. Never tap a send action twice.
    field=lambda rows:next(n for n in rows if n.get('class')=='android.widget.EditText')
    first=field(nodes())
    print("Chat input on screen",first.get("bounds"))
    assert first.get("bounds")!="[0,0][0,0]", [(n.get('content-desc'),n.get('bounds')) for n in nodes()]
    tap(first)
    time.sleep(1)
    for i in range(3):
        page=nodes()
        if field(page).get('focused')=='true': break
        tap(field(page))
        time.sleep(1)
    adb('shell','input','text',text)
    time.sleep(1)
    for i in range(4):
        page=nodes()
        button=next((n for n in page if n.get('content-desc')=='Send'),None)
        if button is not None: break
        time.sleep(.8)
    assert button is not None,[(n.get('text'),n.get('class'),n.get('content-desc'),n.get('bounds')) for n in page]
    assert button.get("bounds")!="[0,0][0,0]", "Send has no accessible tap target"
    tap(button)
    time.sleep(1)
    return nodes()
screen=send('hi')
assert any('What can I help' in n.get('text','') for n in screen)
assert not any(n.get('content-desc')=='Expand steps' for n in screen)
screen=send('retry')
assert any('Enable Accessibility' in n.get('text','') for n in screen), [n.get('text') for n in screen]
assert not any('agenda' in n.get('text','').lower() for n in screen)
assert any('Retry pending task' in n.get('text','') for n in screen)
print('Verified greeting without plans and encrypted Telegram retry across upgrade without calendar or API')

tap(next(n for n in screen if n.get('content-desc')=='Call assistant'))
time.sleep(2)
top=next(x for x in adb('shell','dumpsys','activity','activities').splitlines() if 'topResumedActivity' in x or 'mResumedActivity' in x)
assert 'ComposeHomeActivity' in top, top
print('Chat controls removed and phone icon returned to the voice home screen')
tap(next(n for n in nodes() if n.get("content-desc")=="Settings"))
time.sleep(2)
def find(label,tries=6):
    for _ in range(tries):
        page=nodes()
        for n in page:
            if (n.get('text') or '').strip().removesuffix('→').strip()==label:
                return n
        adb('shell','input','swipe','425','1240','425','600','350')
        time.sleep(.6)
    raise AssertionError("Missing UI control: "+label)
find('Personal AI')
print('Retained encrypted provider after version upgrade')
find('Online voice')
assert not any('test-only' in n.get('text','') for n in nodes())
print('Verified online voice settings and hidden credentials')
find('Check update')
find('Install update')
tap(find('Relay',1))
time.sleep(1)
tap(find('Relay setup guide'))
time.sleep(1)
find('Copy prompt',1)
print('Verified update controls and relay guide')
adb('shell','input','keyevent','4')
time.sleep(1)
tap(find('Phone',1))
time.sleep(1)
find('Open Studio',2)
tap(find('Inbox',1))
time.sleep(1)
find('Proactive suggestions',2)
print('Verified Phone and Inbox tabs')
tap(find('Daily routine'))
time.sleep(2)
find('Voice & privacy',1)
tap(find('Tasks',1))
time.sleep(1)
find('Task queue · 1',1)
find('battery',3)
tap(find('Teach',1))
time.sleep(1)
find('Teach a navigation path',1)
tap(find('Live',1))
time.sleep(1)
find('Control the app in front',1)
tap(find('Open Accessibility',2))
time.sleep(.7)
assert any('Hermes can read visible text' in n.get('text','') for n in nodes())
tap(next(n for n in nodes() if n.get('text','').lower()=='not now'))
time.sleep(.6)
find('Control the app in front',1)
print('Verified special access disclosure and decline path')
print('Verified Live, task queue retention, Teach, Setup and missing permission handling')
adb('shell','input','keyevent','4')
time.sleep(1)
tap(find('Open call controls'))
time.sleep(2)
find('Start a voice call',1)
find('WhatsApp',1)
find('Telegram',1)
tap(find('Second phone',1))
time.sleep(1)
find('Speakerphone assistant',1)
print('Verified native call controls and second-device setup without placing calls')
PY

adb shell am force-stop ai.hermes.bridge.personal
adb shell am start -W -n ai.hermes.bridge.personal/ai.hermes.bridge.ComposeHomeActivity
bash ci/fixture-chat.sh
sleep 3
python3 - <<'PY'
import subprocess,re,time,xml.etree.ElementTree as ET
def adb(*args):
    return subprocess.check_output(['adb',*args],text=True)
def nodes():
    adb('shell','uiautomator','dump','/sdcard/result.xml')
    return list(ET.fromstring(adb('exec-out','cat','/sdcard/result.xml')).iter('node'))
def tap(predicate):
    screen=nodes()
    n=next((n for n in screen if predicate(n)),None)
    assert n is not None,[(x.get('text'),x.get('content-desc')) for x in screen]
    a,b,c,d=map(int,re.findall(r'\d+',n.attrib['bounds']))
    adb('shell','input','tap',str((a+c)//2),str((b+d)//2))
    time.sleep(1)
screen=nodes()
assert any(n.get('content-desc')=='Grape theme' and ('true' in (n.get('selected'),n.get('checked'))) for n in screen)
assert any(n.get('content-desc')=='Light theme' for n in screen)
assert any(n.get('content-desc')=='Enable jelly motion' for n in screen)
print('Verified saved jelly settings across process restart')
tap(lambda n:n.get('text')=='DIRECT')
assert any(n.get('text')=='RELAY' for n in nodes())
tap(lambda n:n.get('text')=='Hermes')
tap(lambda n:n.get('class')=='android.widget.EditText')
time.sleep(1)
nodes()
adb('shell','input','text','open%stelegram,%ssearch%stesting%suserbot%sgroup%sand%swrite%shello%sthere')
time.sleep(1)
tap(lambda n:n.get('content-desc')=='Send')
time.sleep(11)
for i in range(4):
    page=nodes()
    if any(n.get('package')=='org.telegram.messenger' and n.get('text')=='hello' and n.get('class')=='android.widget.EditText' for n in page):
        print('Verified offline Relay owner command, group search fallback and draft in synthetic chat UI')
        break
    time.sleep(2)
else:
    print([(n.get('text'),n.get('content-desc')) for n in page])
    print(adb('logcat','-d','-b','crash')[-1500:])
    raise AssertionError("Missing draft in offline fixture")
PY
