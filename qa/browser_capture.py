#!/usr/bin/env python3
"""Actual Chromium rendering; only loopback test server; no personal profiles."""
import argparse, ipaddress, json, os, sys
from urllib.parse import urlsplit
from pathlib import Path
from playwright.sync_api import sync_playwright, expect
from evidence import load_config,start,capture,finish,safe_name
def loopback(url):
    u=urlsplit(url)
    if u.scheme not in {"http","https"} or u.username or u.password: return False
    if u.hostname=="localhost": return True
    try: return ipaddress.ip_address(u.hostname).is_loopback
    except ValueError: return False
def main():
    p=argparse.ArgumentParser(); p.add_argument("--config",default="qa/project.json"); p.add_argument("--out",required=True); p.add_argument("--chromium",help="optional installed Chromium executable");a=p.parse_args()
    c=load_config(a.config,"browser"); url=c["url"]
    if not loopback(url): raise ValueError("Only isolated loopback HTTP(S) URLs allowed")
    if c["kind"] not in {"browser-app","browser-fixture"}: raise ValueError("Invalid evidence kind")
    r=start(c["kind"],a.out,"Chromium / Playwright actual renderer")
    try:
        with sync_playwright() as pw:
            browser=pw.chromium.launch(headless=True,executable_path=a.chromium)
            ctx=browser.new_context(viewport=c["viewport"],service_workers="block")
            ctx.route("**/*",lambda route:route.continue_() if loopback(route.request.url) else route.abort())
            page=ctx.new_page();page.goto(url,wait_until="domcontentloaded",timeout=30_000)
            for case in c["cases"]:
                safe_name(case["name"]); checks=[]
                for action in case.get("actions",[]):
                    if "click" in action: page.locator(action["click"]).click(timeout=10_000)
                    elif "fill" in action: page.locator(action["fill"]["selector"]).fill(action["fill"]["value"],timeout=10_000)
                    else: raise ValueError("Unsupported browser action")
                for ass in case["assert"]:
                    loc=page.locator(ass["selector"]);expect(loc).to_be_visible(timeout=15_000)
                    if "text" in ass: expect(loc).to_contain_text(ass["text"],timeout=15_000)
                    checks.append({"selector":ass["selector"],"visible":True,**({"expected_text":ass["text"]} if "text" in ass else {})})
                if not loopback(page.url): raise RuntimeError("Navigated outside loopback")
                page.evaluate("document.fonts.ready")
                capture(a.out,r,case["name"],page.screenshot(animations="disabled"),checks)
            browser.close()
        finish(a.out,r,True); print(f"{len(r['screenshots'])} actual Chromium screenshots")
    except Exception as e: finish(a.out,r,False,type(e).__name__);raise
if __name__=="__main__": main()
