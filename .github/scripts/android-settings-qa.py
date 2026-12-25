#!/usr/bin/env python3
"""Offline Android native settings UI capture with real assertions and evidence hashes."""
import hashlib
import json
import os
import platform
import re
import struct
import subprocess
import time
import xml.etree.ElementTree as ET
import zlib
from pathlib import Path

PKG = "app.airhand.android.debug"
MAIN = PKG + "/app.airhand.android.ui.MainActivity"
OUT = Path(os.environ["QA_DIR"]) / "images"


def png_info(data):
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("Not a PNG")
    off, wh, end, idat = 8, None, False, False
    while off + 12 <= len(data):
        size, kind = struct.unpack(">I4s", data[off:off + 8])
        stop = off + 12 + size
        if stop > len(data):
            raise ValueError("Truncated PNG")
        body = data[off + 8:off + 8 + size]
        crc = struct.unpack(">I", data[stop - 4:stop])[0]
        if zlib.crc32(kind + body) & 0xffffffff != crc:
            raise ValueError("PNG CRC mismatch")
        if off == 8:
            if kind != b"IHDR" or size != 13:
                raise ValueError("Invalid IHDR")
            wh = struct.unpack(">II", body[:8])
        if kind == b"IDAT":
            idat = True
        off = stop
        if kind == b"IEND":
            end = size == 0 and off == len(data)
            break
    if not (end and wh and idat):
        raise ValueError("Incomplete PNG")
    return {"width": wh[0], "height": wh[1], "sha256": hashlib.sha256(data).hexdigest(), "bytes": len(data)}


def write_json(path, obj):
    Path(path).write_text(json.dumps(obj, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


OUT.mkdir(parents=True, exist_ok=True)
result = {
    "schema": 1, "kind": "native-app", "runtime": "Android API 35 emulator / UIAutomator / adb screencap",
    "host": platform.system(), "sha": os.environ.get("GITHUB_SHA"), "run_id": os.environ.get("GITHUB_RUN_ID"),
    "run_url": ("https://github.com/" + os.environ["GITHUB_REPOSITORY"] + "/actions/runs/" + os.environ["GITHUB_RUN_ID"])
    if os.environ.get("GITHUB_RUN_ID") and os.environ.get("GITHUB_REPOSITORY") else None,
    "started_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), "passed": False, "screenshots": [], "failures": [],
}
write_json(OUT / "verification.json", result)


def adb(*args, data=None, timeout=60):
    return subprocess.run(["adb", *map(str, args)], input=data, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=timeout, check=True).stdout


def sh(*args):
    return adb("shell", *args)


def nodes():
    sh("uiautomator", "dump", "--compressed", "/data/local/tmp/settings-qa.xml")
    root = ET.fromstring(adb("exec-out", "cat", "/data/local/tmp/settings-qa.xml"))
    return [n.attrib for n in root.iter("node") if n.get("package") == PKG]


def rect(n):
    b = list(map(int, re.findall(r"-?\d+", n.get("bounds", ""))))
    if len(b) != 4 or b[2] <= b[0] or b[3] <= b[1]:
        raise ValueError("Bad bounds: " + str(n))
    return b


def match(ns, text):
    exact = [n for n in ns if text in (n.get("text"), n.get("content-desc")) and len(re.findall(r"-?\d+", n.get("bounds", ""))) == 4]
    if exact:
        return exact[0]
    for n in ns:
        t = n.get("text") or ""
        if text in t and t:
            try:
                rect(n)
                return n
            except ValueError:
                pass
    return None


def wait(*labels):
    last = None
    for _ in range(25):
        try:
            ns = nodes()
            found = [match(ns, l) for l in labels]
            if all(x is not None for x in found):
                return ns, found
        except (subprocess.SubprocessError, ET.ParseError, ValueError) as e:
            last = e
        time.sleep(0.6)
    raise RuntimeError("Missing labels on screen: " + ", ".join(labels) + " err=" + str(last))


def exact_count(ns, text):
    return sum(1 for n in ns if n.get("text") == text)


def click_node(n):
    x1, y1, x2, y2 = rect(n)
    sh("input", "tap", (x1 + x2) // 2, (y1 + y2) // 2)
    time.sleep(0.9)


def tap_label(label):
    ns, found = wait(label)
    click_node(found[0])


def scroll_down():
    sh("input", "swipe", 540, 1750, 540, 950, 350)
    time.sleep(0.8)


def scroll_up():
    sh("input", "swipe", 540, 950, 540, 1750, 350)
    time.sleep(0.8)


def capture(name, ns, checks):
    data = adb("exec-out", "screencap", "-p")
    info = png_info(data)
    if info["width"] != 1080 or info["height"] != 2400:
        raise ValueError(f"Unexpected screenshot size {info['width']}x{info['height']}")
    (OUT / (name + ".png")).write_bytes(data)
    result["screenshots"].append({"file": name + ".png", "case": name, "checks": checks, **info})
    write_json(OUT / "verification.json", result)


def snap(name, ns, labels):
    found = [match(ns, l) for l in labels]
    if any(n is None for n in found):
        raise AssertionError(f"Assertion labels missing for {name}: {labels}")
    checks = []
    for label, n in zip(labels, found):
        b = rect(n)
        if b[0] < 0 or b[2] > 1080:
            raise AssertionError(f"Label {label} out of horizontal bounds: {b}")
        checks.append({"text": label, "bounds": b})
    capture(name, ns, checks)


def open_settings(label, content_label):
    for _ in range(6):
        try:
            ns = nodes()
        except Exception:
            time.sleep(0.8)
            continue
        if match(ns, content_label) is not None:
            return ns
        btn = match(ns, label)
        if btn is not None:
            try:
                click_node(btn)
            except Exception:
                pass
        time.sleep(1.0)
    raise RuntimeError("Could not open settings tab: " + label)

try:
    if sh("getprop", "ro.kernel.qemu").decode().strip() != "1":
        raise RuntimeError("Refusing to run on non-emulator")
    if sh("settings", "get", "global", "airplane_mode_on").decode().strip() != "1":
        raise RuntimeError("Airplane mode must be enabled")

    adb("install", "-r", os.environ["QA_APK"], timeout=180)
    perms = sh("dumpsys", "package", PKG).decode("utf-8", "replace")
    if "android.permission.INTERNET" in perms:
        raise RuntimeError("APK still has INTERNET permission")

    sh("run-as", PKG, "mkdir", "-p", "files")
    seed_settings = {
        "server": "127.0.0.1:1", "serverName": "QA Relay A", "fingerprint": "",
        "language": "zh", "checkUpdates": False, "selectedServer": "",
        "relays": [
            {"server": "127.0.0.1:2", "name": "QA Relay B", "fingerprint": "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff"},
        ],
    }
    seed_devices = [{"server": "127.0.0.1:2", "code": "123456", "hostName": "QA Laptop", "hostOs": "windows", "lastUsed": 1780000000000}]

    def write_seed(lang):
        sh("am", "force-stop", PKG)
        time.sleep(0.8)
        obj = dict(seed_settings, language=lang)
        adb("exec-in", f"run-as {PKG} sh -c 'cat > files/settings.json'", data=json.dumps(obj, ensure_ascii=False).encode("utf-8"))
        adb("exec-in", f"run-as {PKG} sh -c 'cat > files/devices.json'", data=json.dumps(seed_devices).encode("utf-8"))

    def relaunch():
        sh("am", "force-stop", PKG)
        r = sh("am", "start", "-W", "-n", MAIN).decode("utf-8", "replace")
        if "Error" in r:
            raise RuntimeError("App launch failed: " + r)
        time.sleep(1.5)

    # Dark theme, Chinese UI
    sh("cmd", "uimode", "night", "yes")
    sh("settings", "put", "global", "window_animation_scale", "0")
    sh("settings", "put", "global", "transition_animation_scale", "0")
    sh("settings", "put", "global", "animator_duration_scale", "0")
    write_seed("zh")
    relaunch()

    # 1. 影音: group header appears once (no duplicate jump chip / section title pair)
    tap_label("设置")
    ns, found = wait("影音", "视频与画面", "默认画质", "自适应码率")
    if exact_count(ns, "视频与画面") != 1:
        raise AssertionError("Expected exactly one 视频与画面 group header")
    ns, _ = wait("音频", "播放对方的声音", "音画同步")
    snap("01-media-dark-zh", ns, ["影音", "视频与画面", "默认画质", "自适应码率", "音频", "播放对方的声音", "音画同步"])

    # 2. 操控: 3 groups instead of 4 + jump chips
    tap_label("操控")
    ns, _ = wait("鼠标与触控", "操作方式", "拖动窗口时显示本地光标", "双指滑动速度")
    if exact_count(ns, "鼠标与触控") != 1:
        raise AssertionError("Expected exactly one 鼠标与触控 header")
    snap("03-controls-dark-zh", ns, ["鼠标与触控", "操作方式", "双指滑动速度"])
    for _ in range(4):
        scroll_down()
    ns, _ = wait("键盘与输入", "双击侧边线开关键盘", "控制手机时显示导航键")
    snap("04-controls-keyboard-dark-zh", ns, ["键盘与输入", "双击侧边线开关键盘", "控制手机时显示导航键"])

    # 3. 终端: 终端 title only once (top tab), help moved to dialog
    tap_label("终端")
    ns, _ = wait("字号", "进入终端时打开键盘", "使用帮助")
    if exact_count(ns, "终端") != 1:
        raise AssertionError(f"Expected exactly one standalone 终端 label (top tab), got {exact_count(ns, '终端')}")
    snap("05-terminal-dark-zh", ns, ["终端", "字号", "进入终端时打开键盘", "使用帮助"])
    tap_label("使用帮助")
    ns, _ = wait("点 + 新建终端", "Ctrl")
    snap("06-terminal-help-dialog", ns, ["点 + 新建终端"])
    sh("input", "keyevent", "4")
    time.sleep(0.8)

    # 4. 连接: servers + route preference + 本机, disabled rows dimmed & not clickable
    tap_label("连接")
    ns, _ = wait("服务器", "添加服务器", "连接偏好")
    ns, _ = wait("设备名称", "更换控制码", "配对过的设备", "尚未配对")
    snap("07-connection-dark-zh", ns, ["服务器", "添加服务器", "连接偏好", "设备名称", "更换控制码", "配对过的设备"])
    tap_label("设备名称")
    ns, _ = wait("连接时对方看到的名字")
    snap("02-device-name-dialog-dark-zh", ns, ["连接时对方看到的名字"])
    tap_label("取消")
    time.sleep(0.8)

    # 5. 通用: 通用 and 关于 each appear once; crash log disabled has no chevron
    tap_label("通用")
    ns, _ = wait("语言 / Language", "关于", "版本", "崩溃日志", "清除已保存的设备", "数据")
    if exact_count(ns, "通用") != 1 or exact_count(ns, "关于") != 1:
        raise AssertionError(f"Header/tab duplication still present: 通用={exact_count(ns, '通用')} 关于={exact_count(ns, '关于')}")
    snap("09-general-dark-zh", ns, ["语言 / Language", "关于", "版本", "崩溃日志", "清除已保存的设备", "数据"])

    # 5b. Shared Toggle/SettingRow used by Share tab (buttons & toggles inside cards)
    tap_label("共享本机")
    ns, _ = wait("开始共享屏幕")
    snap("10-share-top-dark-zh", ns, ["开始共享屏幕"])
    for _ in range(4):
        scroll_down()
    ns, _ = wait("权限", "远程操作")
    snap("11-share-permissions-dark-zh", ns, ["权限", "远程操作"])
    scroll_up()
    scroll_up()
    tap_label("设置")

    # 6. Light theme check on 影音
    sh("cmd", "uimode", "night", "no")
    relaunch()
    open_settings("设置", "默认画质")
    ns, _ = wait("视频与画面", "默认画质", "播放对方的声音")
    snap("10-media-light-zh", ns, ["视频与画面", "默认画质", "播放对方的声音"])

    # 7. Switch language via the real Language setting row (API 33+ stores in LocaleManager, not settings.json)
    sh("cmd", "uimode", "night", "yes")
    relaunch()
    open_settings("设置", "默认画质")
    tap_label("通用")
    wait("语言 / Language")
    tap_label("语言 / Language")
    ns, _ = wait("跟随系统", "English", "简体中文")
    snap("11-language-picker-dark-zh", ns, ["跟随系统", "English", "简体中文"])
    tap_label("English")
    ns, _ = wait("Settings")
    tap_label("Media")
    ns, _ = wait("Media", "Controls", "Terminal", "Network", "General", "Default quality")
    for label in ["Media", "Controls", "Terminal", "Network", "General"]:
        n = [x for x in ns if x.get("text") == label]
        if not n:
            raise AssertionError("English tab missing without overflow: " + label)
        b = rect(n[0])
        if b[0] < 0 or b[2] > 1080:
            raise AssertionError("English tab off-screen: " + label)
    snap("12-media-en-dark", ns, ["Media", "Controls", "Network", "General"])
    tap_label("Network")
    ns, _ = wait("Server", "Add server")
    snap("13-connection-en-dark", ns, ["Server", "Add server"])

    result["passed"] = True
    result["ended_at"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
    write_json(OUT / "verification.json", result)
    print(f"Captured {len(result['screenshots'])} verified native screenshots")
except Exception as e:
    result["passed"] = False
    seen_texts = []
    try:
        (OUT / "99-failure-state.png").write_bytes(adb("exec-out", "screencap", "-p"))
        seen_texts = [n.get("text") for n in nodes() if n.get("text")][:30]
    except Exception:
        pass
    result["failures"].append(type(e).__name__ + ": " + str(e)[:300] + " | visible=" + json.dumps(seen_texts, ensure_ascii=False)[:500])
    result["ended_at"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
    write_json(OUT / "verification.json", result)
    raise
finally:
    try:
        sh("am", "force-stop", PKG)
    except Exception:
        pass
