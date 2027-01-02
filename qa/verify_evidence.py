#!/usr/bin/env python3
"""Verify evidence manifests and file hashes, without asserting real UI behavior."""
import argparse, hashlib, json, sys
from pathlib import Path
from evidence import png_info,safe_name
def main():
    p=argparse.ArgumentParser(); p.add_argument("directory",type=Path); a=p.parse_args()
    r=json.loads((a.directory/"verification.json").read_text(encoding="utf-8"))
    assert r.get("passed") is True, "Capture run did not pass"
    shots=r.get("screenshots",[]); assert shots,"No evidence screenshots"
    seen=set()
    for shot in shots:
        name=safe_name(shot["file"]); assert name.endswith(".png") and name not in seen
        seen.add(name); info=png_info((a.directory/name).read_bytes())
        for k,v in info.items(): assert shot.get(k)==v,(name,k)
        assert shot.get("checks"),"Missing UI assertions"
    videos=r.get("videos",[]); seen_v=set()
    for vid in videos:
        name=safe_name(vid["file"]); assert (name.endswith(".mp4") or name.endswith(".webm")) and name not in seen_v
        seen_v.add(name); raw=(a.directory/name).read_bytes()
        assert len(raw)>=1024 and len(raw)==vid.get("bytes"), (name,"bytes")
        assert hashlib.sha256(raw).hexdigest()==vid.get("sha256"), (name,"sha256")
    vid_note=f", {len(seen_v)}/{len(videos)} videos verified" if videos else ""
    print(f"Evidence integrity: {len(seen)}/{len(shots)} PNGs verified{vid_note}; kind={r.get('kind')}; SHA={r.get('sha')}")
    print("Integrity only: inspect actual images and separate logs before claiming functional success.")
if __name__=="__main__":
    try: main()
    except (AssertionError, ValueError, OSError, KeyError) as e: print(f"FAIL: {e}",file=sys.stderr);sys.exit(1)
