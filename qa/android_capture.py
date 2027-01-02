#!/usr/bin/env python3
"""Actual native Android UI verification with real emulator screen recording. Refuse physical/personal devices."""
import argparse, json, os, re, subprocess, time, xml.etree.ElementTree as ET
from pathlib import Path
from evidence import load_config, start, capture, record_video, finish, safe_name


def rect(n):
    b = list(map(int, re.findall(r"-?\d+", n["bounds"])))
    if len(b) != 4 or b[2] <= b[0] or b[3] <= b[1]:
        raise ValueError("Invalid node bounds")
    return b


def locate(ns, spec):
    keys = {"text": "text", "id": "resource-id", "desc": "content-desc"}
    has_exact = any(k in spec for k in keys)
    contains = spec.get("contains")
    if not has_exact and not contains:
        raise ValueError("Selector needs text/id/desc/contains")
    got = []
    for n in ns:
        if has_exact and not all(n.get(keys[k]) == v for k, v in spec.items() if k in keys):
            continue
        if contains is not None and contains not in (n.get("text") or ""):
            continue
        got.append(n)
    if spec.get("any"):
        if not got:
            raise LookupError(f"Expected at least one matching node for {spec}")
        rect(got[0])
        return got[0]
    if len(got) != 1:
        raise LookupError(f"Expected one visible matching node for {spec}, got {len(got)}")
    rect(got[0])
    return got[0]


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--config", default="qa/project.json")
    p.add_argument("--apk", required=True)
    p.add_argument("--serial", default="emulator-5554")
    p.add_argument("--out", required=True)
    p.add_argument("--record", default="android-qa.mp4", help="Output MP4 filename inside --out (empty to disable)")
    a = p.parse_args()
    c = load_config(a.config, "android")
    pkg = c["package"]
    activity = c["activity"]
    if not re.fullmatch(r"emulator-\d+", a.serial):
        raise ValueError("Disposable emulator only; never use personal physical devices")
    if not re.fullmatch(r"[A-Za-z0-9_.]+", pkg) or not re.fullmatch(r"[A-Za-z0-9_.$]+", activity):
        raise ValueError("Invalid package/activity")
    if c["kind"] not in {"native-app", "native-fixture"}:
        raise ValueError("Invalid Android evidence kind")
    if "replace" in pkg.lower():
        raise ValueError("Adapt package/activity before running")
    r = start(c["kind"], a.out, "Android emulator / UIAutomator / adb screencap + screenrecord")

    def adb(*args, timeout=30, data=None, check=True):
        proc = subprocess.run(
            ["adb", "-s", a.serial, *map(str, args)],
            input=data,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            timeout=timeout,
            check=check,
        )
        return proc.stdout

    def sh(*args, check=True):
        return adb("shell", *args, check=check).decode("utf8", "replace").strip()

    def nodes():
        path = "/data/local/tmp/agent-qa-window.xml"
        sh("uiautomator", "dump", "--compressed", path)
        root = ET.fromstring(adb("exec-out", "cat", path))
        return [n.attrib for n in root.iter("node") if n.get("package") == pkg]

    def wait(specs):
        last = None
        for _ in range(20):
            try:
                ns = nodes()
                return [locate(ns, s) for s in specs]
            except (LookupError, ValueError, ET.ParseError, subprocess.SubprocessError) as e:
                last = e
            time.sleep(0.5)
        raise RuntimeError(f"Expected Android UI not found for {specs}") from last

    def launch_activity(target_activity, locale=None):
        if not re.fullmatch(r"[A-Za-z0-9_.$]+", target_activity):
            raise ValueError("Invalid target activity")
        sh("am", "force-stop", pkg)
        if locale:
            if not re.fullmatch(r"[A-Za-z0-9_-]{2,15}", locale):
                raise ValueError("Invalid locale")
            sh("cmd", "locale", "set-app-locales", pkg, "--locales", locale, check=False)
        result = sh("am", "start", "-W", "-n", pkg + "/" + target_activity)
        if "Error" in result:
            raise RuntimeError(f"Launch failed for {target_activity}: {result}")
        time.sleep(0.8)

    rec_proc = None
    remote_mp4 = "/data/local/tmp/android-qa-recording.mp4"
    try:
        if sh("getprop", "ro.kernel.qemu") != "1":
            raise RuntimeError("Not emulator")
        if sh("settings", "get", "global", "airplane_mode_on") != "1":
            raise RuntimeError("Airplane mode must be on")
        adb("install", "-r", a.apk, timeout=180)
        if "android.permission.INTERNET" in sh("dumpsys", "package", pkg):
            raise RuntimeError("APK has network permission; rebuild offline fixture before starting")
        sh("input", "keyevent", "KEYCODE_WAKEUP")
        sh("wm", "dismiss-keyguard")
        sh("am", "force-stop", pkg)
        # Optional app-specific synthetic fixture, ONLY in a disposable debug APK.
        if c.get("seed_json"):
            if not c.get("synthetic_fixture_confirmed"):
                raise ValueError("Explicit synthetic fixture confirmation required")
            sh("run-as", pkg, "mkdir", "-p", "files")
            for name, obj in c["seed_json"].items():
                safe_name(name)
                if not name.endswith(".json"):
                    raise ValueError("Fixture must be a JSON filename")
                adb(
                    "exec-in",
                    f"run-as {pkg} sh -c 'cat > files/{name}'",
                    data=json.dumps(obj, ensure_ascii=False).encode(),
                )
        if a.record:
            sh("rm", "-f", remote_mp4, check=False)
            rec_proc = subprocess.Popen(
                [
                    "adb",
                    "-s",
                    a.serial,
                    "shell",
                    "screenrecord",
                    "--size",
                    "720x1600",
                    "--bit-rate",
                    "3000000",
                    "--time-limit",
                    "180",
                    remote_mp4,
                ],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
            time.sleep(0.8)

        initial_locale = c.get("initial_locale")
        launch_activity(activity, locale=initial_locale)

        for case in c["cases"]:
            safe_name(case["name"])
            if case.get("launch") or case.get("locale"):
                launch_activity(case.get("launch") or activity, locale=case.get("locale"))
            for action in case.get("actions", []):
                if "tap" in action:
                    x1, y1, x2, y2 = rect(wait([action["tap"]])[0])
                    sh("input", "tap", (x1 + x2) // 2, (y1 + y2) // 2)
                    time.sleep(0.6)
                elif "swipe" in action:
                    v = action["swipe"]
                    if len(v) != 5 or not all(isinstance(i, int) and i >= 0 for i in v):
                        raise ValueError("Swipe requires integer x1,y1,x2,y2,ms")
                    sh("input", "swipe", *v)
                    time.sleep(0.6)
                elif "sleep_ms" in action:
                    time.sleep(max(0, int(action["sleep_ms"])) / 1000.0)
                else:
                    raise ValueError("Unsupported action")
            if not case.get("assert"):
                raise ValueError("Each case needs assertions")
            checks = []
            for spec in case["assert"]:
                if "above" in spec:
                    x, y = wait(spec["above"])
                    b1, b2 = rect(x), rect(y)
                    if b1[3] > b2[1]:
                        raise RuntimeError("Expected first element above second")
                    checks.append({"above": spec["above"], "bounds": [b1, b2]})
                else:
                    n = wait([spec])[0]
                    checks.append({"selector": spec, "bounds": rect(n)})
            capture(a.out, r, case["name"], adb("exec-out", "screencap", "-p"), checks, kind=case.get("kind"))
            time.sleep(0.5)

        if rec_proc is not None:
            sh("pkill", "-2", "screenrecord", check=False)
            try:
                rec_proc.wait(timeout=10)
            except subprocess.TimeoutExpired:
                rec_proc.kill()
            time.sleep(1.0)
            local_mp4 = Path(a.out) / safe_name(a.record)
            adb("pull", remote_mp4, str(local_mp4), timeout=60)
            raw = local_mp4.read_bytes()
            local_mp4.unlink()
            record_video(a.out, r, a.record, raw, runtime="adb screenrecord (720x1600, 3Mbps, MP4)")
            sh("rm", "-f", remote_mp4, check=False)
            rec_proc = None

        finish(a.out, r, True)
        print(f"{len(r['screenshots'])} actual Android screenshots, {len(r['videos'])} recordings")
    except Exception as e:
        finish(a.out, r, False, type(e).__name__)
        raise
    finally:
        if rec_proc is not None:
            try:
                sh("pkill", "-2", "screenrecord", check=False)
                rec_proc.wait(timeout=5)
            except Exception:
                rec_proc.kill()
        try:
            sh("am", "force-stop", pkg)
        except Exception:
            pass


if __name__ == "__main__":
    main()
