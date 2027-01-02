#!/usr/bin/env python3
"""Actual Chromium rendering + video recording; only loopback test server; no personal profiles."""
import argparse, ipaddress, json, os, shutil, subprocess, sys, tempfile, time
from urllib.parse import urlsplit
from urllib.request import Request, urlopen
from pathlib import Path
from playwright.sync_api import sync_playwright, expect
from evidence import load_config, start, capture, record_video, finish, safe_name


def loopback(url):
    u = urlsplit(url)
    if u.scheme not in {"http", "https", "ws", "wss"} or u.username or u.password:
        return False
    if u.hostname == "localhost":
        return True
    try:
        return ipaddress.ip_address(u.hostname).is_loopback
    except ValueError:
        return False


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--config", default="qa/project.json")
    p.add_argument("--out", required=True)
    p.add_argument("--chromium", help="optional installed Chromium executable")
    p.add_argument("--record", default="browser-qa.mp4", help="Output video filename inside --out (empty to disable)")
    a = p.parse_args()
    c = load_config(a.config, "browser")
    url = c["url"]
    if not loopback(url):
        raise ValueError("Only isolated loopback HTTP(S) URLs allowed")
    if c["kind"] not in {"browser-app", "browser-fixture"}:
        raise ValueError("Invalid evidence kind")
    r = start(c["kind"], a.out, "Chromium / Playwright actual renderer + video recording")
    video_dir = Path(tempfile.mkdtemp(prefix="qa-browser-video-")) if a.record else None
    try:
        with sync_playwright() as pw:
            launch_args = [
                "--use-fake-device-for-media-stream",
                "--use-fake-ui-for-media-stream",
                "--autoplay-policy=no-user-gesture-required",
            ]
            browser = pw.chromium.launch(headless=True, executable_path=a.chromium, args=launch_args)
            ctx_kwargs = {
                "viewport": c["viewport"],
                "service_workers": "block",
                "permissions": ["microphone"],
            }
            if c.get("locale"):
                ctx_kwargs["locale"] = c["locale"]
            if video_dir is not None:
                ctx_kwargs["record_video_dir"] = str(video_dir)
                ctx_kwargs["record_video_size"] = c["viewport"]
            ctx = browser.new_context(**ctx_kwargs)
            ctx.route("**/*", lambda route: route.continue_() if loopback(route.request.url) else route.abort())
            page = ctx.new_page()
            if c.get("init_local_storage"):
                init_pairs = json.dumps(c["init_local_storage"], ensure_ascii=False)
                page.add_init_script(
                    f"for (const [k, v] of Object.entries({init_pairs})) localStorage.setItem(k, v);"
                )
            page.goto(url, wait_until="domcontentloaded", timeout=30_000)
            time.sleep(0.8)

            for case in c["cases"]:
                safe_name(case["name"])
                checks = []
                for action in case.get("actions", []):
                    if "click" in action:
                        page.locator(action["click"]).click(timeout=10_000)
                        time.sleep(0.6)
                    elif "fill" in action:
                        page.locator(action["fill"]["selector"]).fill(action["fill"]["value"], timeout=10_000)
                        time.sleep(0.4)
                    elif "sleep_ms" in action:
                        time.sleep(max(0, int(action["sleep_ms"])) / 1000.0)
                    elif "post_json" in action:
                        target = action["post_json"]["url"]
                        if not loopback(target):
                            raise ValueError("post_json only allows loopback URL")
                        body = json.dumps(action["post_json"].get("body", {})).encode("utf-8")
                        req = Request(target, data=body, headers={"Content-Type": "application/json"}, method="POST")
                        with urlopen(req, timeout=5) as resp:
                            resp.read()
                        time.sleep(0.6)
                    else:
                        raise ValueError("Unsupported browser action")
                for ass in case["assert"]:
                    loc = page.locator(ass["selector"])
                    expect(loc).to_be_visible(timeout=15_000)
                    if "text" in ass:
                        expect(loc).to_contain_text(ass["text"], timeout=15_000)
                    checks.append({
                        "selector": ass["selector"],
                        "visible": True,
                        **({"expected_text": ass["text"]} if "text" in ass else {}),
                    })
                if not loopback(page.url):
                    raise RuntimeError("Navigated outside loopback")
                page.evaluate("document.fonts.ready")
                capture(a.out, r, case["name"], page.screenshot(animations="disabled"), checks, kind=case.get("kind"))
                time.sleep(0.6)

            video_obj = page.video if video_dir is not None else None
            ctx.close()
            browser.close()

            if video_obj is not None:
                webm_path = Path(video_obj.path())
                out_name = safe_name(a.record)
                if out_name.endswith(".mp4") and shutil.which("ffmpeg"):
                    mp4_tmp = video_dir / out_name
                    subprocess.run(
                        [
                            "ffmpeg", "-y", "-i", str(webm_path),
                            "-c:v", "libx264", "-pix_fmt", "yuv420p", "-movflags", "+faststart",
                            str(mp4_tmp),
                        ],
                        check=True,
                        stdout=subprocess.DEVNULL,
                        stderr=subprocess.DEVNULL,
                    )
                    record_video(a.out, r, out_name, mp4_tmp.read_bytes(), runtime="Playwright Chromium + ffmpeg H.264 MP4")
                else:
                    webm_name = out_name.rsplit(".", 1)[0] + ".webm"
                    record_video(a.out, r, webm_name, webm_path.read_bytes(), runtime="Playwright Chromium WebM")

        finish(a.out, r, True)
        print(f"{len(r['screenshots'])} actual Chromium screenshots, {len(r['videos'])} recordings")
    except Exception as e:
        finish(a.out, r, False, type(e).__name__)
        raise
    finally:
        if video_dir is not None:
            shutil.rmtree(video_dir, ignore_errors=True)


if __name__ == "__main__":
    main()
