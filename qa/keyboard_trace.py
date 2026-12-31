"""Measurements of the real Android SurfaceView, IME, extra keys and touch events."""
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
        if mode in ("row", "ime"):
            check(abs(top - (f["vh"] - row - f["ime"])) <= 2, "extra row not aligned to keyboard")
        if mode == "panel":
            check(top < f["vh"] - row - 100, "shortcut panel not visible")
    else:
        top = f["vh"]
        check(not any(n.get("content-desc") == "收起键盘" for n in nodes), "unexpected extra keys")

    if case.get("compose"):
        label = next(o["bounds"] for o in checks if o.get("selector") == {"text": "pin yin"})
        top = label[1]
        check(f["y"] + f["h"] <= top + 1, "composition covers video")
    if not case.get("zoom"):
        check(f["x"] >= -1 and f["y"] >= -1 and f["x"] + f["w"] <= f["vw"] + 1, "cropped edges")
        check(f["y"] + f["h"] <= top + 1, "keyboard or shortcuts cover video")
        check(abs(2*f["x"] + f["w"] - f["vw"]) < 2, "not centered horizontally")
        if not case.get("compose"):
            check(abs(2*f["y"] + f["h"] - top) < 3, "not centered above controls")
            check(abs(f["w"] - f["vw"]) < 2 or abs(f["h"] - top) < 2, "needless downscaling")
    else:
        check(abs(f["h"] - top * 1.8) < 2, "pinch factor lost")
    if case.get("match"):
        baseline = final[case["match"]]
        for k in ("x", "y", "w", "h"):
            check(abs(f[k] - baseline[k]) <= 1, "did not restore " + k)
    previous = list(final.values())[-2] if len(final) > 1 else None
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
