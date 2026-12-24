
from pathlib import Path
import json, os, re, struct, subprocess, time, xml.etree.ElementTree as ET

PKG = "app.airhand.android.debug"
MAIN = PKG + "/app.airhand.android.ui.MainActivity"
OUT = Path(os.environ["QA_DIR"]) / "images"
OUT.mkdir(parents=True, exist_ok=True)
def adb(*args, data=None):
    return subprocess.run(["adb", *map(str,args)], input=data, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=90, check=True).stdout
def sh(*args): return adb("shell", *args)
def nodes():
    sh("uiautomator","dump","--compressed","/sdcard/home-layout.xml")
    return list(ET.fromstring(adb("exec-out","cat","/sdcard/home-layout.xml")).iter("node"))
def rect(n): return list(map(int,re.findall(r"\d+",n.get("bounds",""))))
def find(ns, text):
    for n in ns:
        if text in (n.get("text",""), n.get("content-desc","")) and len(rect(n))==4 and rect(n)[3]>rect(n)[1]:
            return n
def wait(*labels):
    for _ in range(25):
        try:
            ns=nodes()
            if all(find(ns,l) is not None for l in labels): return ns
        except (subprocess.SubprocessError, ET.ParseError): pass
        time.sleep(.7)
    raise RuntimeError("Missing rendered labels: " + ", ".join(labels))
def click(n):
    x1,y1,x2,y2=rect(n)
    sh("input","tap",(x1+x2)//2,(y1+y2)//2)
    time.sleep(.6)
def seed(name,obj):
    adb("exec-in",f"run-as {PKG} sh -c 'cat > files/{name}.json'",data=json.dumps(obj).encode())
def capture(label,ns,device_title):
    code=rect(find(ns,"6-digit control code"))
    dev=rect(find(ns,device_title))
    assert code[3] < dev[1], (label,code,dev)
    data=adb("exec-out","screencap","-p")
    assert data[:8]==b"\x89PNG\r\n\x1a\n"
    w,h=struct.unpack(">II",data[16:24])
    (OUT/(label+".png")).write_bytes(data)
    return {"state":label,"width":w,"height":h,"code_bounds":code,"device_bounds":dev}
adb("install","-r",os.environ["QA_APK"])
sh("am","force-stop",PKG)
sh("run-as",PKG,"mkdir","-p","files")
# Both relays are inert local loopback addresses, no real connections or paired credentials.
seed("settings",{"server":"127.0.0.1:1","serverName":"Empty relay","fingerprint":"","language":"en","relays":[{"server":"127.0.0.1:2","name":"Saved relay","fingerprint":""}],"checkUpdates":False})
now=int(time.time()*1000)
seed("devices",[{"server":"127.0.0.1:2","code":"123456","hostName":"Example laptop","hostOs":"windows","lastUsed":now},{"server":"127.0.0.1:2","code":"234567","hostName":"Example desktop","hostOs":"windows","lastUsed":now-60000}])
sh("am","start","-W","-n",MAIN)
ns=wait("6-digit control code","My devices","Empty relay")
results=[capture("01-empty-relay",ns,"My devices")]
click(find(ns,"Empty relay"))
ns=wait("Saved relay")
click(find(ns,"Saved relay"))
ns=wait("6-digit control code","Recent device","Saved relay")
results.append(capture("02-saved-relay",ns,"Recent device"))
click(find(ns,"Saved relay"))
ns=wait("Empty relay")
click(find(ns,"Empty relay"))
ns=wait("6-digit control code","My devices","Empty relay")
results.append(capture("03-return-empty",ns,"My devices"))
assert len({tuple(r["code_bounds"]) for r in results})==1, results
ns=wait("6-digit control code","Empty relay")
change=next((n for n in ns if "Change" in (n.get("text","")+" "+n.get("content-desc","")) and len(rect(n))==4 and rect(n)[3]>rect(n)[1]),None)
assert change is not None, "Missing connection mode change"
click(change)
ns=wait("Tablet mode")
data=adb("exec-out","screencap","-p")
assert data[:8]==b"\x89PNG\r\n\x1a\n"
(OUT/"04-tablet-mode.png").write_bytes(data)
results.append({"state":"04-tablet-mode","label":"Tablet mode","width":struct.unpack(">II",data[16:24])[0],"height":struct.unpack(">II",data[16:24])[1]})
(OUT/"verification.json").write_text(json.dumps({"mode":"real Android app; synthetic local data; offline; no actual pairing","passed":True,"scenarios":results},indent=2))
print(json.dumps(results,indent=2))
