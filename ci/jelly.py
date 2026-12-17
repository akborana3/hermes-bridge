"""Home UI regression checks. Run only on the CI emulator containing Show my battery status."""
import os, re, subprocess, time, xml.etree.ElementTree as ET

app="ai.hermes.bridge.personal"
def adb(*args):
    return subprocess.check_output(['adb',*args],text=True).strip()
def page():
    adb('shell','uiautomator','dump','/sdcard/jelly.xml')
    xml=ET.fromstring(adb('exec-out','cat','/sdcard/jelly.xml'))
    result=[n for n in xml.iter('node') if n.get('package')==app]
    assert result, "Home no longer in foreground"
    return result
def control(nodes,name):
    matches=[n for n in nodes if n.get('content-desc')==name]
    assert matches, (name,[n.get('content-desc') for n in nodes])
    a,b,c,d=map(int,re.findall(r'\d+',matches[0].get('bounds')))
    return (a+c)//2,(b+d)//2
def tap(nodes,name):
    x,y=control(nodes,name)
    adb('shell','input','tap',str(x),str(y))
    time.sleep(.45)
assert os.getenv('GITHUB_ACTIONS')=='true' and adb('get-serialno').startswith('emulator-')
nodes=page()
assert any('Show my battery status' in n.get('text','') for n in nodes)
assert {'Calls','Studio','Live & tasks','Chats'}.issubset({n.get('text') for n in nodes})
x,y=control(nodes,"Hermes, tap to talk")
adb('shell','dumpsys','gfxinfo',app,'reset')
time.sleep(1.5)
for line in adb('shell','dumpsys','gfxinfo',app).splitlines():
    if line.startswith('Total frames rendered'):
        print("Jelly emulator idle 1.5s",line)
adb('shell','dumpsys','gfxinfo',app,'reset')
adb('shell','input','swipe',str(x),str(y),str(x+125),str(y+76),'550')
time.sleep(1.8)
for line in adb('shell','dumpsys','gfxinfo',app).splitlines():
    if re.match(r'(Total frames rendered|Janky frames:|50th percentile|90th percentile|95th percentile|99th percentile)',line):
        print("Jelly emulator",line)
nodes=page()
control(nodes,"Hermes, tap to talk")
tap(nodes,"Grape theme")
tap(nodes,"Dark theme")
tap(nodes,"Reduce jelly motion")
changed=page()
control(changed,"Light theme")
control(changed,"Enable jelly motion")
assert any(n.get('content-desc')=='Grape theme' and ('true' in (n.get('selected'),n.get('checked'))) for n in changed)
print("Verified jelly shortcuts, drag without voice activation, palette, dark mode and motion switch")
