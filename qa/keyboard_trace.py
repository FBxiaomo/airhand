"""Measurements of the real Android SurfaceView, IME, extra keys and touch events."""
import hashlib
from pathlib import Path
import re
import subprocess
import time


def soft_keyboard(sh, visible):
    # User display preference on a disposable virtual device with hw.keyboard=yes.
    value = "1" if visible else "0"
    sh("settings", "put", "secure", "show_ime_with_hard_keyboard", value)
    if sh("settings", "get", "secure", "show_ime_with_hard_keyboard") != value:
        raise RuntimeError("Cannot set emulator keyboard display preference")
    time.sleep(0.8)


def log(adb):
    return adb("logcat", "-d", "-v", "raw", "-s", "KeyboardQA:I", "*:S").decode().splitlines()


def observe(adb, sh, result, case, checks, nodes, density):
    raw = log(adb)
    keys = "ms vw vh x y w h ime surfaces zoomEvents sw sh open".split()
    frames = [dict(zip(keys, map(float, line.split()[1:]), strict=True)) for line in raw if line.startswith("frame ")]
    if not frames:
        raise RuntimeError("No SurfaceView measurements")
    f = frames[-1]
    name = case["name"]
    trace = result.setdefault("trace", {})
    start = result.get("lastFrame", -1)
    result["lastFrame"] = f["ms"]
    trace[name] = [u for u in frames if u["ms"] > start]
    final = result.setdefault("frames", {})
    final[name] = f
    checks.append({"actual_surface": f})
    print(name, "observed", f, "new frames", len(trace[name]), flush=True)

    def check(condition, message):
        if not condition:
            result.setdefault("geometry_errors", []).append(name + ": " + message)
            print("FAILED", name, message, flush=True)

    mode = case["keyboard"]
    row = 48 * density / 160
    has_row = mode != "none"
    check(bool(f["open"]) == has_row, "keyboard ownership")
    check((f["ime"] > 0) == (mode == "ime"), "system IME visibility")
    check(f["vw"] == (2400 if name[:2] < "14" else 1080), "screen orientation")
    check(f["sw"] == (1920 if name[:2] < "16" else 1080), "remote aspect")
    check(abs(f["w"] * f["sh"] - f["h"] * f["sw"]) <= 2 * f["sw"], "incorrect aspect")
    if has_row:
        x, y, r, b = next(o["bounds"] for o in checks if o.get("selector") == {"desc": "收起键盘"})
        top = (y + b - row) / 2
        checks.append({"keysTop": top})
        targets = {}
        for label in ("Esc", "Tab", "Ctrl", "Alt", "⇧", "键盘" if mode == "panel" else "快捷键"):
            bounds = next((n.get("target", "") for n in nodes if n.get("text") == label), "")
            coords = list(map(int, re.findall(r"-?\d+", bounds)))
            check(len(coords) == 4, "missing key " + label)
            if len(coords) == 4:
                l, t, right, bottom = coords
                check(right-l >= row and bottom-t >= row, "incomplete target " + label)
                targets[label] = coords
        checks.append({"keyTargets": targets})
        toggle = targets.get("键盘" if mode == "panel" else "快捷键")
        if toggle:
            bounds = toggle[::2]
            baseline = result.setdefault("toggleBounds", {}).setdefault(str(int(f["vw"])), bounds)
            check(bounds == baseline, "toggle moved between modes")
        if name in ("02-wide-ime", "07-hardware-row", "17-tall-ime", "18-tall-panel"):
            def inputs(lines):
                return [s for s in lines if s.startswith(("move ", "button "))]
            # The center of a measured gap between Esc and Tab. Also try the wide empty
            # section of the keyboard where the video used to be visible.
            gap = (targets["Esc"][2] + targets["Tab"][0]) // 2
            points = [[gap, round(top+row/2)]]
            if f["vw"] == 2400:
                points.append([1200, round(top+row/2)])
            for pt in points:
                sh("input","tap",*pt)
            time.sleep(.4)
            after = log(adb)
            new = inputs(after)[len(inputs(raw)):]
            check(not new, "keyboard gap leaked pointer input")
            checks.append({"keyboardGaps": points, "remoteEvents": new})
            raw = after
        if name == "07-hardware-row":
            start = [1200, round(top-300)]
            end = [1200, round(top+row/2)]
            sh("input","swipe",*start,*end,300)
            time.sleep(.5)
            before_edges = [s for s in raw if s.startswith("button ")]
            raw = log(adb)
            edges = [s for s in raw if s.startswith("button ")][len(before_edges):]
            check(edges == ["button true","button false"], "drag to keyboard must release once")
            checks.append({"dragAcross": [start,end], "buttonEdges": edges})
        if mode in ("row", "ime"):
            check(abs(top - (f["vh"] - row - f["ime"])) <= 2, "extra row not aligned to keyboard")
        if mode == "panel":
            check(top < f["vh"] - row - 100, "shortcut panel not visible")
    else:
        top = f["vh"]
        check(not any(n.get("content-desc") == "收起键盘" for n in nodes), "unexpected extra keys")

    if case.get("compose"):
        label = next(o["bounds"] for o in checks if o.get("selector") == {"text": "pin yin"})
        check(f["y"] + f["h"] <= label[1] + 1, "composition covers video")
        check(top <= label[1] < label[3] <= top + row, "composition should be inside the landscape row")
    if not case.get("zoom"):
        check(f["x"] >= -1 and f["y"] >= -1 and f["x"] + f["w"] <= f["vw"] + 1, "cropped edges")
        check(f["y"] + f["h"] <= top + 1, "keyboard or shortcuts cover video")
        check(abs(2*f["x"] + f["w"] - f["vw"]) < 2, "not centered horizontally")
        check(abs(2*f["y"] + f["h"] - top) < 3, "not centered above controls")
        check(abs(f["w"] - f["vw"]) < 2 or abs(f["h"] - top) < 2, "needless downscaling")
    else:
        check(abs(f["h"] - top * 1.8) < 2, "pinch factor lost")
    if case.get("match"):
        baseline = final[case["match"]]
        for k in ("x", "y", "w", "h"):
            check(abs(f[k] - baseline[k]) <= 1, "did not restore " + k)
    previous = list(final.values())[-2] if len(final) > 1 else None
    if name[:2] in ("03","04","05","18") and previous:
        for u in trace[name]:
            check(abs(u["h"] - previous["h"]) <= 2, "unnecessary video bounce during handoff")
    if previous and name[:2] not in ("11", "14", "16"):
        check(previous["surfaces"] == f["surfaces"], "surface was recreated")
        check(previous["zoomEvents"] == f["zoomEvents"], "keyboard triggered stream zoom change")
    if case.get("probe"):
        before = sum(s.startswith("move ") for s in raw)
        pt = [round(f["x"] + .75 * f["w"]), round(f["y"] + .75 * f["h"])]
        sh("input", "tap", *pt)
        time.sleep(0.6)
        moves = [s for s in log(adb) if s.startswith("move ")]
        check(len(moves) > before, "no tap at marker")
        if len(moves) > before:
            pos = list(map(float, moves[-1].split()[1:]))
            checks.append({"tap": pt, "remote": pos})
            check(max(abs(x - .75) for x in pos) < .006, "tap mapped to wrong content point")


def record(serial, adb, sh, result, out):
    """After assertions, record a new keyboard cycle on the same offline fixture."""
    remote = "/data/local/tmp/keyboard-qa.mp4"
    args = ["adb", "-s", serial, "shell", "screenrecord", "--size", "720x1600",
            "--bit-rate", "4000000", "--time-limit", "14", remote]
    def press(key):
        sh("input", "keyevent", "KEYCODE_" + key)
    def tap(name, selector):
        shot = next(s for s in result["screenshots"] if s["case"] == name)
        x, y, r, b = next(c["bounds"] for c in shot["checks"] if c.get("selector") == selector)
        sh("input", "tap", (x+r)//2, (y+b)//2)
    with subprocess.Popen(args,stdout=subprocess.PIPE,stderr=subprocess.PIPE) as proc:
        try:
            time.sleep(1)
            if proc.poll() is None:
                press("F7")
                time.sleep(.4)
                press("F1")
                time.sleep(2)
                press("F1")
                time.sleep(1)
                press("F8")
                time.sleep(.7)
                press("F1")
                time.sleep(2.5)
                tap("17-tall-ime", {"text":"快捷键"})
                time.sleep(2)
                tap("18-tall-panel", {"desc":"收起键盘"})
            _, err = proc.communicate(timeout=25)
        finally:
            if proc.poll() is None:
                proc.terminate()
                proc.wait(timeout=5)
    if proc.returncode:
        raise RuntimeError("screenrecord failed: " + err.decode("utf8","replace")[-400:])
    raw = adb("exec-out","cat",remote)
    if b"ftyp" not in raw[:32] or b"moov" not in raw:
        raise RuntimeError("Incomplete emulator recording")
    path = Path(out)/"keyboard-motion.mp4"
    path.write_bytes(raw)
    result["recording"] = {"file":path.name,"bytes":len(raw),"sha256":hashlib.sha256(raw).hexdigest()}
    print("Silent emulator recording",result["recording"],flush=True)
