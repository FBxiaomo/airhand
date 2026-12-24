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

DETAILS={
    "QUICK":("画面适配","画面适应","Fit to screen","To portrait","切到竖屏"),
    "VIDEO":("画质预设","Presets"),
    "MOUSE_TOUCH":("外接鼠标滚轮","External mouse wheel"),
    "KEYBOARD":("快捷键","Shortcuts"),
    "FILES":("等待传输","还没有传输任务","No transfers yet","Send files"),
    "GAME":("游戏按键","Game keys"),
}
def confirm_page(page,timeout=26):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        try: root=dump()
        except (ET.ParseError,RuntimeError,subprocess.TimeoutExpired): continue
        xs=labels(root)
        stamp="测试数据 · 仅布局 · "+page
        combined=" ".join(xs)
        rail=sum(any(t in v for v in xs for t in group)
                 for group in (("常用","Quick"),("影音","Media"),("操作","Input"),("文件","Files"),("游戏","Game")))
        if rail>=2 and (any(stamp in v or "airhand-layout:"+page in v for v in xs) or (
                "测试数据" in combined and "仅布局" in combined
                and any(d.casefold() in combined.casefold() for d in DETAILS.get(page,())))):
            return root
        time.sleep(.3)
    raise RuntimeError("Production menu page marker not observed: "+page)

def diagnose(page):
    info={"page":page,"verified":False}
    # Capture before any additional activity queries. This is a fresh offline
    # emulator with no accounts or user documents. The frame is diagnostic ONLY.
    try:
        b=adb("exec-out","screencap","-p")
        if len(b)>1024 and b.startswith(b"\x89PNG\r\n\x1a\n") and b[-8:-4]==b"IEND":
            name="failure-only-"+page.lower()+".png"
            (OUT/name).write_bytes(b)
            w,h=struct.unpack(">II",b[16:24])
            info.update(file=name,width=w,height=h)
    except (RuntimeError,OSError,subprocess.TimeoutExpired): pass
    try:
        act=shell("dumpsys","activity","activities")
        tops=[line for line in act.splitlines() if "mResumedActivity" in line or "topResumedActivity" in line]
        top=" ".join(tops)
        info["foreground"]="preview" if ACT in top or "MenuPreviewActivity" in top else (
            "launcher" if "launcher" in top.lower() else "system or unknown")
        crash=adb("logcat","-d","-b","crash",check=False).decode(errors="replace")
        if PKG in crash:
            info["exceptionTypes"]=sorted(set(re.findall(r"\b(?:[a-zA-Z_][\w$]*\.)+[A-Z][\w$]*(?:Exception|Error)\b",crash)))[-12:]
            info["appFrames"]=list(dict.fromkeys(re.findall(r"\bat (app\.airhand\.android\.[A-Za-z0-9_.$]+)\(",crash)))[:8]
        info["appAlive"]=bool(shell("pidof",PKG,check=False).strip())
    except (RuntimeError,OSError,subprocess.TimeoutExpired): pass
    return info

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
        # Do not let the initial Android immersive-mode tutorial overlay the fixture.
        shell("settings","put","secure","immersive_mode_confirmations","confirmed")
        shell("input","keyevent","KEYCODE_WAKEUP")
        shell("wm","dismiss-keyguard")
        for i,page in enumerate(KINDS,1):
            try:
                cmd=shell("am","start","-S","-W","-n",COMP,"--es","page",page)
                if "Error" in cmd or "Exception" in cmd: raise RuntimeError("Preview Activity launch failed")
                root=confirm_page(page)
                controls=[]
                for node in root.iter("node"):
                    if node.get("package")!=PKG or node.get("clickable")!="true": continue
                    coords=list(map(int,re.findall(r"\d+",node.get("bounds",""))))
                    if len(coords)!=4: continue
                    x,y,r,bottom=coords
                    if r<=x or bottom<=y: continue
                    name=" / ".join(dict.fromkeys(v for child in node.iter("node") for k in ("text","content-desc") if (v:=child.get(k,"").strip())))
                    controls.append(dict(label=name,bounds=coords,width=r-x,height=bottom-y,selected=node.get("selected"),enabled=node.get("enabled")))
                result.setdefault("controlBounds",{})[page]=controls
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
                diagnostic=diagnose(page); diagnostic["error"]=error
                result["failedPages"].append(diagnostic)
                print("Offline diagnostic:",json.dumps(diagnostic,ensure_ascii=False),flush=True)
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
