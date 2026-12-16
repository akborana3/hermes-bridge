#!/usr/bin/env bash
# External, offline UI stand-in for the package lookup on a disposable CI emulator.
# Never distributed. No permissions, login UI, internet, send button or real chat data.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "$(adb get-serialno)" == emulator-* ]]
if adb shell pm path org.telegram.messenger | grep -q '^package:'; then exit 1; fi
d=$(mktemp -d)
cd "$d"
tools="$ANDROID_HOME/build-tools/34.0.0"
jar="$ANDROID_HOME/platforms/android-34/android.jar"
cat > AndroidManifest.xml <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.telegram.messenger">
  <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="34" />
  <application android:label="Offline CI fixture" android:theme="@android:style/Theme.Material.Light.NoActionBar">
    <activity android:name=".Fixture" android:exported="true" android:windowSoftInputMode="stateAlwaysHidden|adjustResize">
      <intent-filter>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LAUNCHER" />
      </intent-filter>
    </activity>
  </application>
</manifest>
XML
cat > Fixture.java <<'JAVA'
package org.telegram.messenger;
import android.widget.*;
import android.view.*;
public class Fixture extends android.app.Activity {
    LinearLayout pane;
    int bar;
    public void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        bar=(int)(64*getResources().getDisplayMetrics().density);
        pane=new LinearLayout(this);
        pane.setOrientation(LinearLayout.VERTICAL);
        setContentView(pane);
        Button start=new Button(this);
        start.setContentDescription("Search chats");
        start.setText("Offline CI fixture");
        pane.addView(start,-1,bar);
        start.setOnClickListener(v->search());
    }
    void search() {
        pane.removeAllViews();
        EditText input=new EditText(this);
        input.setHint("Search");
        pane.addView(input,-1,bar);
        Button result=new Button(this);
        result.setContentDescription("Group. Testing Userbot, 42 members");
        result.setVisibility(View.GONE);
        pane.addView(result,-1,bar);
        result.setOnClickListener(v->chat());
        input.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(android.text.Editable s) {
                result.setVisibility("testing userbot".equals(s.toString()) ? View.VISIBLE : View.GONE);
            }
        });
    }
    void chat() {
        pane.removeAllViews();
        TextView group=new TextView(this);
        group.setText("Testing Userbot");
        pane.addView(group,-1,bar);
        pane.addView(new View(this),new LinearLayout.LayoutParams(-1,0,1f));
        EditText draft=new EditText(this);
        draft.setHint("Message");
        pane.addView(draft,-1,bar);
    }
}
JAVA
"$tools/aapt2" link -I "$jar" --manifest AndroidManifest.xml -o chat.apk
javac -source 8 -target 8 -classpath "$jar" -d . Fixture.java
"$tools/d8" --min-api 26 --lib "$jar" org/telegram/messenger/*.class
zip -q chat.apk classes.dex
keytool -genkeypair -keystore fixture.jks -storepass fixture -keypass fixture -alias test -dname CN=Fixture -keyalg RSA -validity 2
"$tools/apksigner" sign --ks fixture.jks --ks-pass pass:fixture chat.apk
adb install chat.apk
adb shell settings put secure enabled_accessibility_services ai.hermes.bridge.personal/ai.hermes.bridge.BridgeAccessibilityService
adb shell settings put secure accessibility_enabled 1
sleep 3
