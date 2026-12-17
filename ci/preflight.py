"""Check release invariants on the checkout before signing or exercising a device."""
import pathlib, re, subprocess, xml.etree.ElementTree as ET

root=pathlib.Path(__file__).resolve().parents[1]
main=root/"android/app/src/main"
android="{http://schemas.android.com/apk/res/android}"
manifest=ET.parse(main/"AndroidManifest.xml").getroot()
app=manifest.find("application")
for flag in ("allowBackup","usesCleartextTraffic"):
    assert app.get(android+flag)=="false",flag
assert app.get(android+"debuggable","false")=="false"
exports=[v.get(android+"name") for v in app if v.get(android+"exported")=="true"]
assert exports==[".ComposeHomeActivity"],exports
assert app.find("provider").get(android+"exported")=="false"
assert [(v.tag,v.get("path")) for v in ET.parse(main/"res/xml/update_paths.xml").getroot()]==[("cache-path","updates/")]
permissions={e.get(android+"name").split(".")[-1] for e in manifest.findall("uses-permission")}
broad=permissions & {"QUERY_ALL_PACKAGES","MANAGE_EXTERNAL_STORAGE","RECEIVE_SMS","ACCESS_FINE_LOCATION",
                      "READ_MEDIA_IMAGES","READ_MEDIA_VIDEO","READ_MEDIA_AUDIO","READ_EXTERNAL_STORAGE","WRITE_EXTERNAL_STORAGE"}
assert not broad, broad
assert re.fullmatch(r"[a-f0-9]{64}",(root/"SIGNER.sha256").read_text().strip())
tracked=subprocess.check_output(["git","ls-files"],cwd=root,text=True).splitlines()
for path in tracked:
    assert not re.search(r"(?i)(?:[.](?:p12|jks|keystore|pem|apk|aab|env)|Hermes-Personal-Signing[.]txt|users[.]private[.]json)$",path),path
print("Verified release permissions, exported components, signing pin and update file boundary")
