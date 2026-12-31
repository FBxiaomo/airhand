#!/usr/bin/env python3
"""Actual native Android UI verification. Refuse physical/personal devices."""
import argparse,json,os,re,subprocess,time,xml.etree.ElementTree as ET
from pathlib import Path
from evidence import load_config,start,capture,finish,safe_name,png_info
def rect(n):
    b=list(map(int,re.findall(r"-?\d+",n["bounds"])))
    if len(b)!=4 or b[2]<=b[0] or b[3]<=b[1]:raise ValueError("Invalid node bounds")
    return b
def locate(ns,spec):
    keys={"text":"text","id":"resource-id","desc":"content-desc"}
    got=[n for n in ns if all(n.get(keys[k])==v for k,v in spec.items() if k in keys)]
    if not any(k in spec for k in keys): raise ValueError("Selector needs text/id/desc")
    if len(got)!=1: raise LookupError(f"{spec}: expected a unique node, got {len(got)}")
    rect(got[0]); return got[0]

def immersive_tip(nodes):
    """Only acknowledge Android's first-use gesture tutorial on the disposable emulator."""
    system = [n for n in nodes if n.get("package") in {"android", "com.android.systemui"}]
    titles = [n for n in system if n.get("text","").strip().casefold()=="viewing full screen"]
    buttons = [n for n in system if n.get("text","").strip().casefold()=="got it"
               and n.get("enabled")=="true" and n.get("clickable")=="true"]
    if len(titles)==1 and len(buttons)==1 and titles[0]["package"]==buttons[0]["package"]:
        return rect(buttons[0])
    return None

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
    fixture=c["kind"]=="native-fixture" and c.get("synthetic_fixture_confirmed") is True
    sidebar=fixture and activity=="app.airhand.android.ui.session.SidebarFixtureActivity"
    launched=False
    stage="launch"
    def nodes():
        path="/data/local/tmp/agent-qa-window.xml"
        # Keep the Compose dialog's full accessibility tree for the fixture.
        if fixture: sh("uiautomator","dump",path)
        else: sh("uiautomator","dump","--compressed",path)
        root=ET.fromstring(adb("exec-out","cat",path))
        all_nodes=[n.attrib for n in root.iter("node")]
        if sidebar and not r.get("tutorial_dismissed"):
            tip=immersive_tip(all_nodes)
            if tip:
                x1,y1,x2,y2=tip
                print("Dismissing Android fullscreen gesture tutorial",tip,flush=True)
                sh("input","tap",(x1+x2)//2,(y1+y2)//2)
                r["tutorial_dismissed"]=True
                raise LookupError("Waiting for the fullscreen tutorial to close")
        visible=[node for node in all_nodes if node.get("package")==pkg]
        if fixture:
            r["last_nodes"]=[{k:n.get(k,"")[:160] for k in ("text","content-desc","bounds","enabled","selected","checked","clickable")}
                             for n in visible if n.get("text") or n.get("content-desc")][:100]
        return visible
    def wait(specs):
        last=None
        for attempt in range(10):
            try:
                ns=nodes();return [locate(ns,s) for s in specs]
            except (LookupError,ValueError,ET.ParseError,subprocess.SubprocessError) as e:
                last=e
                if attempt==0 and fixture:print(stage,str(e),r.get("last_nodes"),flush=True)
                if (sidebar and attempt==3 and specs==[{"text":"QA 100%"}] and not r.get("last_nodes")
                        and not r["screenshots"]):
                    # A non-accessible system tutorial can own the window. Never guess tap coordinates.
                    print("No app nodes on initial launch. Reopening fixture with system bars visible.",flush=True)
                    sh("am","force-stop",pkg)
                    result=sh("am","start","-W","-n",pkg+"/"+activity,"--ez","qa_keep_system_bars","true")
                    if "Error" in result:raise RuntimeError("System-bar fixture launch failed")
                    r["kept_system_bars"]=True
            time.sleep(.5)
        raise RuntimeError(f"{stage}: expected Android UI not found: {last}") from last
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
        launched=True
        print(result,flush=True)
        if sidebar:time.sleep(2)
        for case in c["cases"]:
            stage=safe_name(case["name"])
            print("Checking",stage,flush=True)
            for action in case.get("actions",[]):
                if "tap" in action:
                    x1,y1,x2,y2=rect(wait([action["tap"]])[0]); sh("input","tap",(x1+x2)//2,(y1+y2)//2)
                elif "swipe" in action:
                    v=action["swipe"]
                    if len(v)!=5 or not all(isinstance(i,int) and i>=0 for i in v):raise ValueError("Swipe requires integer x1,y1,x2,y2,ms")
                    sh("input","swipe",*v)
                else:raise ValueError("Unsupported action")
            if not case.get("assert"):raise ValueError("Each case needs assertions")
            # Assert all labels and relationships on the same window snapshot.
            specs=[item for spec in case["assert"] for item in spec.get("above",[spec])]
            try:
                verified=iter(wait(specs))
            except RuntimeError as error:
                if not sidebar or not r.get("last_nodes"):raise
                # A failed assertion still fails the run. Collect the other views if
                # the next action can be uniquely located in this same test package.
                frame=adb("exec-out","screencap","-p")
                filename=safe_name("diagnostic-"+stage+".png")
                r.setdefault("assertion_failures",{})[stage]={"file":filename,**png_info(frame),
                    "error":str(error),"nodes":r.pop("last_nodes")}
                (Path(a.out)/filename).write_bytes(frame)
                print("Failed UI assertion:",error,flush=True)
                continue
            checks=[]
            for spec in case["assert"]:
                if "above" in spec:
                    x,y=next(verified),next(verified); b1,b2=rect(x),rect(y)
                    if b1[3]>b2[1]:raise RuntimeError("Expected first element above second")
                    checks.append({"above":spec["above"],"bounds":[b1,b2]})
                else:
                    n=next(verified);checks.append({"selector":spec,"bounds":rect(n)})
            if fixture:
                r.setdefault("visible_nodes",{})[stage]=r.pop("last_nodes")
            capture(a.out,r,case["name"],adb("exec-out","screencap","-p"),checks)
        if r.get("assertion_failures"):
            raise RuntimeError("Unmet sidebar assertions: "+", ".join(r["assertion_failures"]))
        finish(a.out,r,True); print(f"{len(r['screenshots'])} actual Android screenshots")
    except Exception as e:
        if fixture and launched:
            # Keep diagnostic evidence distinct from successful assertions.
            r["failed_case"]=stage
            try:
                frame=adb("exec-out","screencap","-p")
                r["diagnostic"]={"file":"diagnostic.png",**png_info(frame)}
                (Path(a.out)/"diagnostic.png").write_bytes(frame)
                print("Last visible app nodes",r.get("last_nodes"),flush=True)
                print([line for line in sh("dumpsys","window").splitlines()
                       if "mCurrentFocus" in line or "mFocusedApp" in line],flush=True)
                print(sh("logcat","-d","-b","crash","-t","90","AndroidRuntime:E","*:S"),flush=True)
            except Exception as diagnostic_error:
                print("Diagnostic capture failed:",type(diagnostic_error).__name__,flush=True)
        finish(a.out,r,False,str(e) if fixture and isinstance(e,RuntimeError) else type(e).__name__)
        raise
    finally:
        try:sh("am","force-stop",pkg)
        except Exception:pass
if __name__=="__main__":main()
