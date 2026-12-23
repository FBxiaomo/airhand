#!/usr/bin/env python3
"""Native Android screenshots of the real Compose side menu with layout-only test data.
No remote relay, credentials, connected machine, online traffic or injected frames.
"""
from __future__ import annotations
import hashlib
import json
import os
import re
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PKG="app.airhand.android.debug"
ACT="app.airhand.android.ui.session.MenuPreviewActivity"
COMP=PKG+"/"+ACT
DUMP="/data/local/tmp/airhand-menu-layout.xml"
KINDS=("QUICK","VIDEO","MOUSE_TOUCH","KEYBOARD","FILES","GAME")
OUT=Path(os.environ["QA_DIR"])/"images"
APK=Path(os.environ["QA_APK"])
TITLE="原生 Android 模拟器 · 测试数据 · 仅布局"

def adb(*cmd,timeout=20,check=True):
    proc=subprocess.run(["adb",*map(str,cmd)],capture_output=True,timeout=timeout)
    if check and proc.returncode: raise RuntimeError("ADB operation failed: "+str(cmd[0]))
    return proc.stdout

def shell(*args,check=True):
    return adb("shell",*args,check=check).decode(errors="replace").strip()

def dump():
    shell("rm","-f",DUMP)
    adb("shell","uiautomator","dump",DUMP,timeout=9)
    return ET.fromstring(adb("exec-out","cat",DUMP))

def labels(root):
    return [val.strip() for node in root.iter("node") if node.get("package")==PKG
            for key in ("content-desc","text") if (val:=node.get(key,"")).strip()]

def confirm_page(page,timeout=14):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        try: root=dump()
        except (ET.ParseError,RuntimeError,subprocess.TimeoutExpired): continue
        xs=labels(root)
        stamp="测试数据 · 仅布局 · "+page
        if any(stamp in v or "airhand-layout:"+page in v for v in xs):
            return root
        time.sleep(.3)
    raise RuntimeError("Production menu page marker not observed: "+page)

def verify_png(b):
    if len(b)<25000 or b[:8]!=b"\x89PNG\r\n\x1a\n" or b[12:16]!=b"IHDR" or b[-8:-4]!=b"IEND":
        raise RuntimeError("Native screenshot incomplete")
    w,h=struct.unpack(">II",b[16:24])
    if not (w>h and h>=420 and w>=800): raise RuntimeError("Actual frame not landscape")
    return w,h

def persist(result):
    dest=OUT/"verification.json";tmp=dest.with_suffix(".tmp")
    tmp.write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding="utf8")
    tmp.replace(dest)

def run():
    if os.environ.get("GITHUB_ACTIONS")!="true" or os.environ.get("AIRHAND_MENU_PREVIEW")!="1":
        raise RuntimeError("Dedicated CI preview job only")
    OUT.mkdir(parents=True,exist_ok=True)
    result={"kind":TITLE,"sha":os.environ.get("GITHUB_SHA",""),"runId":os.environ.get("GITHUB_RUN_ID",""),
            "runtime":"Android emulator API 35 (x86_64), adb exec-out screencap",
            "authenticatedSession":False,"remoteVideo":False,"screenshots":[],"failedPages":[]}
    try:
        if shell("settings","get","global","airplane_mode_on")!="1":
            raise RuntimeError("Emulator network isolation not enabled")
        adb("install","-r",APK,timeout=95)
        if not shell("pm","path",PKG).startswith("package:"): raise RuntimeError("Preview APK missing")
        shell("cmd","locale","set-app-locales",PKG,"--user","0","--locales","zh-CN")
        shell("cmd","uimode","night","yes")
        for i,page in enumerate(KINDS,1):
            try:
                cmd=shell("am","start","-S","-W","-n",COMP,"--es","page",page)
                if "Error" in cmd or "Exception" in cmd: raise RuntimeError("Preview Activity launch failed")
                confirm_page(page)
                time.sleep(.35)
                b=adb("exec-out","screencap","-p");w,h=verify_png(b)
                digest=hashlib.sha256(b).hexdigest()
                if any(x["sha256"]==digest for x in result["screenshots"]):
                    raise RuntimeError("Duplicate screen from a different page")
                name=f"{i:02d}-{page.lower().replace('_','-')}-native-layout.png"
                (OUT/name).write_bytes(b)
                result["screenshots"].append(dict(page=page,file=name,width=w,height=h,sha256=digest,evidence=TITLE))
                print(f"Native layout rendered: {name} ({w}x{h})",flush=True)
            except (RuntimeError,subprocess.TimeoutExpired) as e:
                # Partial coverage is explicit; successful pages remain downloadable.
                error=str(e) if isinstance(e,RuntimeError) else "ADB timed out"
                result["failedPages"].append({"page":page,"error":error})
                print(f"::warning::{page}: {error}",flush=True)
            finally: persist(result)
        if any(x["page"]=="QUICK" for x in result["screenshots"]):
            # Verify a real touch on the production rail separately from direct
            # Activity page selection. A failed interaction is never a visual pass.
            try:
                shell("am","start","-S","-W","-n",COMP,"--es","page","QUICK")
                root=confirm_page("QUICK")
                for n in root.iter("node"):
                    if n.get("package")!=PKG: continue
                    if not any(v.strip() in ("影音","Media") for v in (n.get("text",""),n.get("content-desc",""))): continue
                    coords=list(map(int,re.findall(r"\d+",n.get("bounds",""))))
                    if len(coords)!=4: continue
                    x,y,r,b=coords
                    if r<=x or b<=y: continue
                    shell("input","tap",(x+r)//2,(y+b)//2)
                    confirm_page("VIDEO")
                    result["railTouch"]={"from":"QUICK","to":"VIDEO","verified":True}
                    break
                else: raise RuntimeError("Media tab not exposed by the rail")
            except (RuntimeError,subprocess.TimeoutExpired) as e:
                result["railTouch"]={"from":"QUICK","to":"VIDEO","verified":False,
                                     "note":str(e) if isinstance(e,RuntimeError) else "ADB timed out"}
        result["complete"]=len(result["screenshots"])==len(KINDS)
    finally:
        persist(result)
        adb("shell","am","force-stop",PKG,check=False)
    return 0 if result["complete"] else 1

if __name__=="__main__": sys.exit(run())
