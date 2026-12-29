#!/usr/bin/env python3
"""Actual native Android UI verification. Refuse physical/personal devices."""
import argparse,json,os,re,subprocess,time,xml.etree.ElementTree as ET
from pathlib import Path
from evidence import load_config,start,capture,finish,safe_name
def rect(n):
    b=list(map(int,re.findall(r"-?\d+",n["bounds"])))
    if len(b)!=4 or b[2]<=b[0] or b[3]<=b[1]:raise ValueError("Invalid node bounds")
    return b
def locate(ns,spec):
    keys={"text":"text","id":"resource-id","desc":"content-desc"}
    got=[n for n in ns if all(n.get(keys[k])==v for k,v in spec.items() if k in keys)]
    if not any(k in spec for k in keys): raise ValueError("Selector needs text/id/desc")
    if len(got)!=1: raise LookupError("Expected one visible matching node")
    rect(got[0]); return got[0]

def main():
    p=argparse.ArgumentParser();p.add_argument("--config",default="qa/project.json");p.add_argument("--apk",required=True);p.add_argument("--serial",default="emulator-5554");p.add_argument("--out",required=True);a=p.parse_args()
    c=load_config(a.config,"android"); pkg=c["package"];activity=c["activity"]
    if not re.fullmatch(r"emulator-\d+",a.serial):raise ValueError("Disposable emulator only; never use personal physical devices")
    if not re.fullmatch(r"[A-Za-z0-9_.]+",pkg) or not re.fullmatch(r"[A-Za-z0-9_.$]+",activity):raise ValueError("Invalid package/activity")
    if c["kind"] not in {"native-app","native-fixture"}:raise ValueError("Invalid Android evidence kind")
    if "replace" in pkg.lower():raise ValueError("Adapt package/activity before running")
    r=start(c["kind"],a.out,"Android emulator / UIAutomator / adb screencap")
    def adb(*args,timeout=30,data=None):
        proc=subprocess.run(["adb","-s",a.serial,*map(str,args)],input=data,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=timeout,check=True);return proc.stdout
    def sh(*args):return adb("shell",*args).decode("utf8","replace").strip()
    def nodes():
        path="/data/local/tmp/agent-qa-window.xml"
        sh("uiautomator","dump","--compressed",path)
        root=ET.fromstring(adb("exec-out","cat",path))
        return [n.attrib for n in root.iter("node") if n.get("package")==pkg]
    def wait(specs):
        last=None
        for _ in range(16):
            try:
                ns=nodes();return [locate(ns,s) for s in specs]
            except (LookupError,ValueError,ET.ParseError,subprocess.SubprocessError) as e:last=e
            time.sleep(.5)
        raise RuntimeError("Expected Android UI not found: check configured selectors") from last
    try:
        if sh("getprop","ro.kernel.qemu")!="1":raise RuntimeError("Not emulator")
        if sh("settings","get","global","airplane_mode_on")!="1":raise RuntimeError("Airplane mode must be on")
        adb("install","-r",a.apk,timeout=180)
        if "android.permission.INTERNET" in sh("dumpsys","package",pkg):
            raise RuntimeError("APK has network permission; rebuild offline fixture before starting")
        sh("input","keyevent","KEYCODE_WAKEUP");sh("wm","dismiss-keyguard")
        sh("am","force-stop",pkg)
        # Optional app-specific synthetic fixture, ONLY in a disposable debug APK.
        if c.get("seed_json"):
            if not c.get("synthetic_fixture_confirmed"):raise ValueError("Explicit synthetic fixture confirmation required")
            sh("run-as",pkg,"mkdir","-p","files")
            for name,obj in c["seed_json"].items():
                safe_name(name)
                if not name.endswith(".json"):raise ValueError("Fixture must be a JSON filename")
                adb("exec-in",f"run-as {pkg} sh -c 'cat > files/{name}'",data=json.dumps(obj,ensure_ascii=False).encode())
        result=sh("am","start","-W","-n",pkg+"/"+activity)
        if "Error" in result:raise RuntimeError("Launch failed")
        for case in c["cases"]:
            safe_name(case["name"])
            for action in case.get("actions",[]):
                if "tap" in action:
                    x1,y1,x2,y2=rect(wait([action["tap"]])[0]); sh("input","tap",(x1+x2)//2,(y1+y2)//2)
                elif "swipe" in action:
                    v=action["swipe"]
                    if len(v)!=5 or not all(isinstance(i,int) and i>=0 for i in v):raise ValueError("Swipe requires integer x1,y1,x2,y2,ms")
                    sh("input","swipe",*v)
                else:raise ValueError("Unsupported action")
            if not case.get("assert"):raise ValueError("Each case needs assertions")
            checks=[]
            for spec in case["assert"]:
                if "above" in spec:
                    x,y=wait(spec["above"]); b1,b2=rect(x),rect(y)
                    if b1[3]>b2[1]:raise RuntimeError("Expected first element above second")
                    checks.append({"above":spec["above"],"bounds":[b1,b2]})
                else:
                    n=wait([spec])[0];checks.append({"selector":spec,"bounds":rect(n)})
            capture(a.out,r,case["name"],adb("exec-out","screencap","-p"),checks)
        finish(a.out,r,True); print(f"{len(r['screenshots'])} actual Android screenshots")
    except Exception as e:finish(a.out,r,False,type(e).__name__);raise
    finally:
        try:sh("am","force-stop",pkg)
        except Exception:pass
if __name__=="__main__":main()
