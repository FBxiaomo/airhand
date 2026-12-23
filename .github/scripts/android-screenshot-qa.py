#!/usr/bin/env python3
"""Capture the real Android UI in an isolated, authenticated test session.

Inputs: QA_DIR, QA_HOST_CONFIG, QA_APK; all generated inside the GitHub runner.
No device credentials, production relay, private desktop or release signing keys.
Never prints ephemeral control/pairing numbers or complete UI hierarchy.
"""
from __future__ import annotations

import base64
import json
import os
import re
import struct
import subprocess
import time
import tomllib
import xml.etree.ElementTree as ET
from pathlib import Path

QA = Path(os.environ["QA_DIR"])
OUT = QA / "screenshots"
OUT.mkdir(parents=True, exist_ok=True)
APK = Path(os.environ["QA_APK"])
CONFIG = Path(os.environ["QA_HOST_CONFIG"])
PKG = "app.airhand.android.debug"
ACTIVITY = PKG + "/app.airhand.android.ui.MainActivity"
DUMP = "/sdcard/airhand-qa-window.xml"
SHOTS: list[dict] = []
HOME = ("6 位控制码","6-digit control code","连接到设备","Connect to a device")
RELAY = ("中转服务器：已连接","Relay: Online","已连接","Online")
PIN = ("输入配对码","Enter the pairing code")
BASE_PID = b""
TEST_CODES = set()
PHASES = []
def phase(name):
    if not PHASES or name != PHASES[-1]:
        PHASES.append(name)
        print("QA phase:",name,flush=True)


def adb(*args, data=None, timeout=35, check=True):
    proc = subprocess.run(["adb", *map(str, args)], input=data, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, timeout=timeout)
    if check and proc.returncode:
        raise RuntimeError(f"adb {args[0]} failed ({proc.returncode})")
    return proc.stdout

def shell(*args, check=True):
    return adb("shell", *args, check=check)

def dump(compressed=True):
    for _ in range(3):
        try:
            # uiautomator can exit 0 with "could not get idle state" without
            # replacing yesterday's file. A stale dump must never drive taps.
            shell("rm","-f",DUMP)
            shell("uiautomator", "dump", *(("--compressed",) if compressed else ()), DUMP)
            return ET.fromstring(adb("exec-out", "cat", DUMP))
        except (ET.ParseError, RuntimeError, subprocess.TimeoutExpired):
            time.sleep(0.6)
    return ET.Element("hierarchy")

def bounds(node):
    values = list(map(int, re.findall(r"\d+", node.get("bounds", ""))))
    return values if len(values) == 4 else [0, 0, 0, 0]

def labels(node):
    return (node.get("text", "").strip(), node.get("content-desc", "").strip())

def find(root, names=(), edit=False):
    hits = []
    for n in root.iter("node"):
        x1,y1,x2,y2 = bounds(n)
        if x2 <= x1 or y2 <= y1 or n.get("enabled") == "false":
            continue
        strings = labels(n)
        # Compose nodes sometimes merge label and content in one semantic node.
        if edit and n.get("class", "").endswith("EditText"):
            hits.append((0 if any(v in s for s in strings for v in names) else 1, n))
        elif not edit:
            if any(s == v for s in strings for v in names):
                hits.append((0, n))
            elif any(s.startswith(v + ",") or s.startswith(v + "，") for s in strings for v in names):
                hits.append((1, n))
    if hits:
        return min(hits, key=lambda row: row[0])[1]
    return None

def wait_node(names=(), *, edit=False, seconds=30):
    end = time.monotonic()+seconds
    while time.monotonic()<end:
        n = find(dump(), names, edit)
        if n is not None:
            return n
        time.sleep(0.4)
    raise RuntimeError("UI element not found: " + " / ".join(names or ("editable field",)))

def tap_node(n):
    x1,y1,x2,y2 = bounds(n)
    shell("input","tap",(x1+x2)//2,(y1+y2)//2)
    time.sleep(0.35)

def click(*names, seconds=30):
    tap_node(wait_node(names, seconds=seconds))

def capture(name):
    time.sleep(0.65)
    png=adb("exec-out","screencap","-p",timeout=25)
    if len(png)<1000 or png[:8]!=b"\x89PNG\r\n\x1a\n" or png[12:16]!=b"IHDR":
        raise RuntimeError("native screenshot invalid")
    w,h=struct.unpack(">II",png[16:24])
    path=OUT/(name+".png")
    path.write_bytes(png)
    SHOTS.append({"file":path.name,"width":w,"height":h})
    print(f"captured {path.name} ({w}x{h})",flush=True)
    return w,h

def screen_size():
    data=adb("exec-out","screencap","-p",timeout=25)
    return struct.unpack(">II",data[16:24])

def scroll_panel():
    w,h=screen_size()
    # Inside the scrollable menu body, away from the category rail and edge.
    x=int(w*.70)
    shell("input","swipe",x,int(h*.78),x,int(h*.30),420)
    time.sleep(.4)

def click_scrolled(*names,max_scroll=5):
    for _ in range(max_scroll+1):
        n=find(dump(),names)
        if n is not None:
            tap_node(n)
            return
        scroll_panel()
    raise RuntimeError("menu item not found: " + " / ".join(names))

def get_credentials():
    end=time.monotonic()+90
    while time.monotonic()<end:
        try:
            d=tomllib.loads(CONFIG.read_text())
            ct=d.get("code",{})
            candidates=ct.get("relay",[])
            c=next((r["code"] for r in candidates if r.get("server")=="127.0.0.1:4433"),ct.get("code"))
            p=base64.b64decode(d["host"]["pairing"],validate=True).decode()
            if isinstance(c,int) and 100000<=c<=999999 and re.fullmatch(r"[0-9]{6}",p):
                return f"{c:06d}",p
        except (OSError,ValueError,KeyError,TypeError,UnicodeError):
            pass
        time.sleep(1)
    raise RuntimeError("isolated host did not register; no credentials were printed")

def problem_in_ui(root):
    # Match only known app resource strings; report stable keys, never raw UI text.
    texts=[t.casefold() for n in root.iter("node") for t in labels(n) if t]
    res=Path(__file__).resolve().parents[2]/"android/app/src/main/res"
    for loc in ("values","values-zh"):
        for item in ET.parse(res/loc/"strings.xml").getroot().findall("string"):
            key=item.get("name","")
            if not (key.startswith("problem_") or key=="device_waiting"): continue
            text=("".join(item.itertext()).replace("\\'", "'").split("%",1)[0]).strip().casefold()
            if len(text)>=4 and any(text in t for t in texts):
                return key
    return None

def has_pair_dialog(root):
    if find(root,PIN) is not None: return True
    # Compose may merge a label or omit the title from compressed accessibility
    # data. Never type a PIN unless an app-owned password editor and a pairing
    # label and a dismiss action are visible together.
    nodes=[n for n in root.iter("node") if n.get("package")==PKG]
    return (any(n.get("class","").endswith("EditText") and n.get("password")=="true" for n in nodes)
            and any(t in ("配对码","Pairing code") for n in nodes for t in labels(n))
            and any(t in ("取消","Cancel") for n in nodes for t in labels(n)))

def await_pair_prompt():
    end=time.monotonic()+75
    while time.monotonic()<end:
        # Dialog title, decorated TextField label, and IME are separate nodes.
        root=dump(compressed=False)
        if has_pair_dialog(root):
            phase("pairing-prompt"); return
        if BASE_PID and shell("pidof",PKG,check=False).strip()!=BASE_PID:
            raise RuntimeError("App process exited or restarted after connect")
        issue=problem_in_ui(root)
        if issue and not issue.startswith("problem_pairing"):
            phase(issue)
            raise RuntimeError("Connection stopped at native state: "+issue)
        if find(root,("菜单","Menu")) is not None:
            raise RuntimeError("Unexpected session without observing normal pairing; not counted as verified")
        time.sleep(.35)
    raise RuntimeError("No real pairing dialog before timeout")

def capture_failure():
    root=dump()
    # Never screenshot uncertain foreground, a typed credential, or any field of the pairing screen.
    if not any(n.get("package")==PKG for n in root.iter("node")): return
    if has_pair_dialog(root): return
    if any(n.get("password")=="true" or
           (n.get("class","").endswith("EditText") and n.get("text","").strip()) or
           any(re.search(r"\d",v) for v in labels(n)) and
           any(k in re.sub(r"\D","",v) for v in labels(n) for k in TEST_CODES)
           for n in root.iter("node")): return
    if any(find(root,x) is not None for x in (RELAY, ("视频与画面","Video & display"))):
        capture("failure-state")

def qa_stages():
    b=adb("exec-out","run-as",PKG,"cat","cache/qa-stages.txt",check=False)
    return [t for t in b.decode(errors="replace").splitlines() if
            re.fullmatch(r"(?:ready|none|new-session|session-(?:Live|Failed|Closed|Ended|Connecting|Reconnecting|WaitingHost)(?::[A-Za-z]+)?|driver-observed-request|isolated-auth-request|fixture-rejected|start-exception|video-packet|decoded-frame|surface-frame)",t)]

def request_real_auth(code,pin):
    # Same production API as the PIN dialog. App-private file, atomically handed
    # to a CI-only observer which deletes it before calling startSession.
    if "ready" not in qa_stages(): raise RuntimeError("CI debug observer unavailable")
    data=json.dumps({"code":code,"pin":pin},separators=(",",":")).encode()
    temp="cache/qa-request.tmp"
    dest="cache/qa-request.json"
    # shell -T sends non-PTY stdin via shell-v2 and propagates the remote exit
    # status; an exec-in transport returning 0 does not verify that cat wrote.
    adb("shell","-T",f"run-as {PKG} sh -c 'umask 077; cat > {temp}'",data=data)
    raw=shell("run-as",PKG,"stat","-c","%s",temp).strip()
    if not raw.isdigit() or int(raw)!=len(data):
        raise RuntimeError("Private QA request write was incomplete; not delivered")
    phase("qa-private-write-verified")
    before=qa_stages().count("driver-observed-request")
    shell("run-as",PKG,"mv",temp,dest)
    phase("qa-private-request-renamed")
    deadline=time.monotonic()+10
    while time.monotonic()<deadline:
        stages=qa_stages()
        if stages.count("driver-observed-request")>before:
            phase("qa-driver-receipt"); return
        time.sleep(.25)
    # Check metadata only; never output request data, full UI XML or logcat.
    pending=shell("run-as",PKG,"stat","-c","%s",dest,check=False).strip()
    state="still awaiting pickup" if pending.isdigit() else "no pending file"
    raise RuntimeError("CI driver receipt missing after verified write and rename: "+state)

def wait_media(via_fixture):
    end=time.monotonic()+100
    while time.monotonic()<end:
        stages=qa_stages()
        if via_fixture:
            if "isolated-auth-request" not in stages:
                if "fixture-rejected" in stages: raise RuntimeError("Non-isolated QA target rejected")
                time.sleep(.4); continue
            stages=stages[stages.index("isolated-auth-request")+1:]
        if "new-session" in stages:
            stages=stages[len(stages)-stages[::-1].index("new-session"):]
        if "session-Live" in stages and {"video-packet","decoded-frame","surface-frame"}.issubset(stages):
            phase("real-session-and-decoded-video"); return
        if via_fixture and any(t.startswith(("session-Failed","session-Ended","start-exception")) for t in stages):
            raise RuntimeError("Production authentication or media setup failed: "+",".join(stages))
        time.sleep(.8)
    raise RuntimeError("No verified live session with decoded native video")

def summarize_failure():
    try:
        result["nativeStages"]=qa_stages()
        print("Native phases:",",".join(result["nativeStages"]),flush=True)
        exits=shell("dumpsys","activity","exit-info",PKG,check=False).decode(errors="replace")
        for reason in sorted(set(re.findall(r"\breason=\d+\s*\(([A-Z_ ]{2,40})\)",exits))):
            print("Process exit history category:",reason,flush=True)
        logs=adb("logcat","-d","-b","crash",check=False).decode(errors="replace")
        if PKG in logs:
            for signal in sorted(set(re.findall(r"\bSIG(?:ABRT|SEGV|ILL|BUS|FPE|KILL)\b",logs))):
                print("Crash log signal:",signal,flush=True)
        print("Same Android app process:",bool(BASE_PID) and shell("pidof",PKG,check=False).strip()==BASE_PID,flush=True)
        for kind in ("relay","host"):
            f=QA/(kind+".log")
            if not f.is_file(): continue
            data=f.read_text(errors="replace").lower()
            for marker in ("client connected","client disconnected","host registered","registration refused",
                           "session created","connect request refused","a pairing attempt did not complete","session failed","session ended",
                           "no host with this code","session established","signal version mismatch",
                           "server timed out","pairing required","pairing failed","encoder failed","permission denied"):
                count=data.count(marker)
                if count: print(kind,marker,count,flush=True)
    except (OSError, RuntimeError, subprocess.SubprocessError): pass

def open_menu():
    click("菜单","Menu",seconds=90)
    wait_node(("常用","Quick"),seconds=20)

def main():
    if not APK.is_file():
        raise RuntimeError("debug APK missing")
    global BASE_PID
    adb("install","-r",APK,timeout=150)
    shell("am","force-stop",PKG)
    # This is a fresh ephemeral emulator; seed only ordinary UI preferences.
    # Keep the pinned test relay compiled into the APK and do not change authentication.
    prefs={"language":"zh-CN","deviceName":"Airhand UI QA","checkUpdates":False,
           "showStats":True,"compactStats":True,"autoRotate":False,"route":"relayOnly",
           "tipsSeen":["trackpad","touch","multitouch","passthrough","game"]}
    adb("shell","run-as",PKG,"mkdir","-p","files")
    adb("exec-in",f"run-as {PKG} sh -c 'cat > files/settings.json'",
        data=json.dumps(prefs).encode())
    shell("cmd","uimode","night","no",check=False)
    shell("cmd","locale","set-app-locales",PKG,"--user","0","--locales","zh-CN",check=False)
    shell("am","start","-W","-n",ACTIVITY)
    BASE_PID=shell("pidof",PKG,check=False).strip()
    phase("app-started")
    wait_node(HOME,seconds=60)
    capture("01-home-light")
    click("设置","Settings")
    # Only include a page if a settings-specific category/heading is actually present.
    wait_node(("影音","Media","视频与画面","Video & display"),seconds=25)
    capture("01b-settings")
    target=find(dump(),("操作","Input"))
    if target is not None:
        tap_node(target)
        wait_node(("鼠标与触控","Mouse & touch"),seconds=18)
        capture("01c-settings-input")
    click("远程","Remote")
    wait_node(HOME,seconds=30)
    wait_node(RELAY,seconds=90)
    phase("relay-online")
    code,pairing=get_credentials()
    TEST_CODES.update((code,pairing))
    shell("logcat","-c",check=False)
    print("Relay is connected; entering control code",flush=True)
    # Enter through the production connection form, not an internal session override.
    tap_node(wait_node(HOME,edit=True,seconds=20))
    shell("input","text",code)
    field=wait_node(HOME,edit=True,seconds=15)
    value=field.get("text","")
    if value and value.isascii() and value.isdigit() and value != code:
        raise RuntimeError("control field contains different digits (value withheld)")
    # Resolve the active button only after IME/layout has stabilized.
    click("连接","Connect",seconds=20)
    phase("control-submitted")
    print("Connection submitted through native UI",flush=True)
    fallback=False
    try:
        await_pair_prompt()
    except RuntimeError as exc:
        result["pairDialogVerified"]=False
        result["pairDialogFailure"]=str(exc)
        phase("native-pairing-not-observed")
        summarize_failure()
        fallback=True
    if fallback:
        result["authenticationEntry"]="isolated-test-driver -> production startSession"
        request_real_auth(code,pairing)
        phase("qa-test-request-delivered")
    else:
        result["pairDialogVerified"]=True
        result["authenticationEntry"]="native pairing dialog"
        tap_node(wait_node(edit=True,seconds=15))
        shell("input","text",pairing)
        click("连接","Connect",seconds=20)
        phase("pairing-submitted")
    wait_media(fallback)
    result["nativeStages"]=qa_stages()
    # The production menu is not exposed until a decoded frame is available.
    wait_node(("菜单","Menu"),seconds=120)
    phase("native-menu-accessible")
    capture("02-live-session")
    open_menu()
    capture("03-quick")
    click("影音","Media")
    wait_node(("画质预设","Presets"),seconds=15)
    capture("04-media-quality")
    click("音频","Audio")
    capture("05-media-audio")
    click("操作","Input")
    capture("06-pointer")
    click("键盘","Keyboard")
    capture("07-keyboard")
    click("剪贴板","Clipboard")
    capture("08-clipboard")
    click("文件","Files")
    capture("09-files")
    click("游戏","Game")
    capture("10-game")
    # Gamepad support varies with the real test host.
    p=find(dump(),("手柄","Gamepads","Gamepad"))
    if p is not None:
        tap_node(p)
        capture("11-gamepad")
    click("常用","Quick")
    # The host is landscape; rotate the local window through the real menu.
    w,h=screen_size()
    if w>h:
        click_scrolled("切到竖屏","To portrait")
    else:
        click_scrolled("切到横屏","To landscape")
    end=time.monotonic()+20
    while time.monotonic()<end:
        nw,nh=screen_size()
        if (nw>nh)!=(w>h): break
        time.sleep(.5)
    else: raise RuntimeError("session rotation did not change actual screenshot dimensions")
    open_menu()
    capture("12-quick-other-orientation")
    click("关闭","Close")
    capture("13-live-other-orientation")
    # Return and verify the app has remembered the isolated test device.
    open_menu()
    click_scrolled("断开","Disconnect",max_scroll=8)
    wait_node(("断开连接？","Disconnect?"),seconds=15)
    click("断开","Disconnect",seconds=15)
    wait_node(HOME,seconds=45)
    capture("14-home-recent-light")
    shell("cmd","uimode","night","yes",check=False)
    time.sleep(2)
    wait_node(HOME,seconds=30)
    capture("15-home-recent-dark")

if __name__=="__main__":
    result={"ok":False,"kind":"real native Android emulator / authenticated isolated Linux host","screenshots":SHOTS}
    try:
        main()
        result["ok"]=True
    except Exception as e:
        # Errors report stage/label only; no XML, no test pairing values.
        result["error"]=type(e).__name__ if isinstance(e,subprocess.SubprocessError) else str(e)
        summarize_failure()
        try:
            # Only the isolated emulator has run this app. Print diagnostic categories, never UI text or secrets.
            logs=adb("logcat","-d","-s","AndroidRuntime:E","airhand:I",check=False).decode(errors="replace")
            for line in logs.splitlines():
                if "FATAL EXCEPTION" in line:
                    print("Android fatal exception detected",flush=True)
                elif "AndroidRuntime" in line:
                    m=re.search(r"(?:[\w.$]+(?:Exception|Error))(?=:|$)",line)
                    f=re.search(r"\bat (app\.airhand\.[\w.$]+\([^)]*\))",line)
                    if m: print("Crash type:",m.group(0),flush=True)
                    if f: print("Crash frame:",f.group(1),flush=True)
                elif "airhand" in line:
                    for marker in ("connecting to ","connected to ","session thread failed","failed","serverTimeout","pairingRequired","pairingRejected"):
                        if marker in line:
                            print("Airhand event:",marker.strip(),flush=True)
                            break
            print("App process alive:",bool(shell("pidof",PKG,check=False).strip()),flush=True)
        except Exception: pass
        try: capture_failure()
        except Exception: pass
        raise SystemExit(1) from None
    finally:
        result["phases"]=PHASES
        (OUT/"verification.json").write_text(json.dumps(result,ensure_ascii=False,indent=2))
        shell("run-as",PKG,"rm","-f","cache/qa-request.tmp","cache/qa-request.json",check=False)
        shell("am","force-stop",PKG,check=False)
