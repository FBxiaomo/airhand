#!/usr/bin/env python3
"""Build adapter for a disposable GitHub Actions checkout. No personal machine."""
import argparse,glob,json,os,re,subprocess,sys,xml.etree.ElementTree as ET
from pathlib import Path
from evidence import load_config
ANDROID="http://schemas.android.com/apk/res/android";TOOLS="http://schemas.android.com/tools"
p=argparse.ArgumentParser();p.add_argument("stage",choices=["env","build"]);p.add_argument("--config",default="qa/project.json");a=p.parse_args()
if os.environ.get("GITHUB_ACTIONS")!="true":raise SystemExit("This adapter is only for disposable GitHub Actions runner")
c=load_config(a.config,"android")
if a.stage=="env":
    envfile=Path(os.environ["GITHUB_ENV"])
    values={"QA_ANDROID_API":str(c["api"]),"QA_BUILD_TOOLS":c["build_tools"],"QA_SYSTEM_IMAGE":c["system_image"],"QA_ABI":c["abi"],"QA_NDK":c["ndk"] or "", "QA_SIZE":c["size"],"QA_DENSITY":str(c["density"])}
    if not all(re.fullmatch(r"[A-Za-z0-9_.-]*",v) for v in values.values()):raise ValueError("Invalid environment values")
    with envfile.open("a") as f:
        for k,v in values.items():f.write(f"{k}={v}\n")
else:
    root=Path.cwd().resolve()
    def path(value):
        p=(root/value).resolve()
        if not p.is_relative_to(root):raise ValueError("Path escapes checkout")
        return p
    debug=path(Path(c["debug_manifest"]));main=path(Path(c["module_manifest"]))
    if not main.is_file():raise ValueError("Main manifest missing; adapt project config")
    # Preserve existing debug manifest and all its entries; alter this disposable checkout only.
    ET.register_namespace("android",ANDROID);ET.register_namespace("tools",TOOLS)
    tree=ET.parse(debug) if debug.exists() else ET.ElementTree(ET.Element("manifest"))
    m=tree.getroot()
    for node in list(m):
        if node.tag in {"uses-permission","uses-permission-sdk-23"} and node.get(f"{{{ANDROID}}}name")=="android.permission.INTERNET":m.remove(node)
    el=ET.SubElement(m,"uses-permission");el.set(f"{{{ANDROID}}}name","android.permission.INTERNET");el.set(f"{{{TOOLS}}}node","remove")
    debug.parent.mkdir(parents=True,exist_ok=True);tree.write(debug,encoding="utf-8",xml_declaration=True)
    gd=path(c["gradle_dir"]); wrapper=gd/"gradlew"
    if not wrapper.exists():raise ValueError("Gradle wrapper missing")
    subprocess.run(["bash",str(wrapper),*c["build_args"],"--console=plain"],cwd=gd,check=True)
    apks=[Path(v).resolve() for v in glob.glob(c["apk_glob"]) if Path(v).is_file()]
    if len(apks)!=1 or not apks[0].is_relative_to(root):raise ValueError("APK glob must resolve to exactly one fresh debug APK")
    apk=apks[0];aapt=Path(os.environ["ANDROID_HOME"])/"build-tools"/c["build_tools"]/"aapt"
    perm=subprocess.check_output([str(aapt),"dump","permissions",str(apk)],text=True)
    if "android.permission.INTERNET" in perm:raise RuntimeError("Network capable APK rejected")
    if f"package: {c['package']}" not in perm and ("package: name='"+c["package"]+"'") not in perm:raise RuntimeError("Package mismatch")
    with open(os.environ["GITHUB_ENV"],"a") as f:f.write(f"QA_APK={apk}\n")
