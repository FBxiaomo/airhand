"""Shared evidence writer. Validation verifies files, not whether a picture depicts truth."""
import hashlib, json, os, platform, re, struct, subprocess, time, zlib
from pathlib import Path
SAFE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_.-]{0,90}$")
def safe_name(name):
    if not isinstance(name,str) or not SAFE.fullmatch(name) or name in {".",".."}:
        raise ValueError("Invalid evidence file/case name")
    return name
def load_config(path, area):
    d=json.loads(Path(path).read_text(encoding="utf-8"))
    if area not in d: raise ValueError("Missing configuration section "+area)
    return d[area]
def png_info(data):
    if data[:8]!=b"\x89PNG\r\n\x1a\n": raise ValueError("Not a PNG")
    off=8; wh=None; end=False; idat=False
    while off+12<=len(data):
        size,kind=struct.unpack(">I4s",data[off:off+8]); stop=off+12+size
        if stop>len(data): raise ValueError("Truncated PNG")
        body=data[off+8:off+8+size]; crc=struct.unpack(">I",data[stop-4:stop])[0]
        if zlib.crc32(kind+body)&0xffffffff!=crc: raise ValueError("PNG CRC mismatch")
        if off==8:
            if kind!=b"IHDR" or size!=13: raise ValueError("Invalid IHDR")
            wh=struct.unpack(">II",body[:8])
            if min(wh)<64 or max(wh)>32768: raise ValueError("Invalid dimensions")
        if kind==b"IDAT": idat=True
        off=stop
        if kind==b"IEND":
            end=size==0 and off==len(data); break
    if not (end and wh and idat): raise ValueError("Incomplete PNG")
    return {"width":wh[0],"height":wh[1],"sha256":hashlib.sha256(data).hexdigest(),"bytes":len(data)}
def git_sha():
    try: return subprocess.check_output(["git","rev-parse","HEAD"],stderr=subprocess.DEVNULL,text=True,timeout=5).strip()
    except (subprocess.SubprocessError,OSError): return None
def write_json(path,obj):
    p=Path(path); p.parent.mkdir(parents=True,exist_ok=True)
    tmp=p.with_name(p.name+".tmp")
    tmp.write_text(json.dumps(obj,indent=2,ensure_ascii=False)+"\n",encoding="utf-8"); tmp.replace(p)
def start(kind,out,runtime):
    out=Path(out)
    if out.exists() and any(out.iterdir()): raise ValueError("Output must be new/empty; avoid stale screenshot evidence")
    out.mkdir(parents=True,exist_ok=True)
    result={"schema":1,"kind":kind,"runtime":runtime,"host":platform.system(),"sha":os.environ.get("GITHUB_SHA") or git_sha(),"run_id":os.environ.get("GITHUB_RUN_ID"),"run_url":("https://github.com/"+os.environ["GITHUB_REPOSITORY"]+"/actions/runs/"+os.environ["GITHUB_RUN_ID"]) if os.environ.get("GITHUB_RUN_ID") and os.environ.get("GITHUB_REPOSITORY") else None,"started_at":time.strftime("%Y-%m-%dT%H:%M:%SZ",time.gmtime()),"passed":False,"screenshots":[],"videos":[],"failures":[]}
    write_json(out/"verification.json",result)
    return result
def capture(out,result,name,data,checks,kind=None):
    name=safe_name(name)+".png"; info=png_info(data)
    if not checks: raise ValueError("At least one real UI assertion is required")
    if any(x["file"]==name for x in result["screenshots"]): raise ValueError("Duplicate case")
    (Path(out)/name).write_bytes(data)
    entry={"file":name,"case":name[:-4],"checks":checks,**info}
    if kind: entry["kind"]=kind
    result["screenshots"].append(entry)
    write_json(Path(out)/"verification.json",result)
def record_video(out,result,filename,data,runtime=None):
    filename=safe_name(filename)
    if not (filename.endswith(".mp4") or filename.endswith(".webm")): raise ValueError("Video must be .mp4 or .webm")
    if len(data)<1024: raise ValueError(f"Video {filename} is unexpectedly small ({len(data)} bytes)")
    if any(x["file"]==filename for x in result.setdefault("videos",[])): raise ValueError("Duplicate video")
    (Path(out)/filename).write_bytes(data)
    entry={"file":filename,"sha256":hashlib.sha256(data).hexdigest(),"bytes":len(data)}
    if runtime: entry["runtime"]=runtime
    result["videos"].append(entry)
    write_json(Path(out)/"verification.json",result)
def finish(out,result,passed,error=None):
    result["passed"]=bool(passed)
    if error: result["failures"].append(str(error)[:500])
    result["ended_at"]=time.strftime("%Y-%m-%dT%H:%M:%SZ",time.gmtime())
    write_json(Path(out)/"verification.json",result)
