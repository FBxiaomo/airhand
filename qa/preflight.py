#!/usr/bin/env python3
"""Read-only project integration check. Fails if a placeholder or required file remains."""
import argparse,json,re,sys
from pathlib import Path
from urllib.parse import urlsplit
p=argparse.ArgumentParser();p.add_argument("--config",default="qa/project.json");p.add_argument("--platform",choices=["android","browser","electron","all"],default="all");a=p.parse_args()
root=Path.cwd().resolve();cfg=Path(a.config)
if not cfg.is_file():raise SystemExit("Create qa/project.json from example and adapt actual project values")
c=json.loads(cfg.read_text(encoding="utf-8"));errors=[]
platforms=([a.platform] if a.platform!="all" else [k for k in ("android","browser","electron") if k in c])
if not platforms:errors.append("No configured platform")
for plat in platforms:
    if plat not in c:errors.append(f"Missing {plat} config");continue
    d=c[plat]
    if not d.get("cases"):errors.append(f"{plat}: no cases")
    for case in d.get("cases",[]):
        if not case.get("assert"):errors.append(f"{plat}: case without assertions")
        if "REPLACE_" in json.dumps(case):errors.append(f"{plat}: placeholder selector")
    if plat=="android":
        if "replace" in d.get("package","").lower() or not d.get("package"):errors.append("android: adapt package/activity")
        for f in (Path(d.get("gradle_dir",""))/"gradlew",Path(d.get("module_manifest",""))):
            if not (root/f).is_file():errors.append(f"android: missing {f}")
    if plat=="browser" and urlsplit(d.get("url","")).hostname not in ("localhost","127.0.0.1","::1"):errors.append("browser: use loopback URL")
    if plat=="electron" and not d.get("args"):errors.append("electron: set application args")
if errors:
    for e in errors:print("FAIL:",e,file=sys.stderr)
    sys.exit(1)
print("Preflight passed for",", ".join(platforms),"; actual builds/rendering remain unverified.")
