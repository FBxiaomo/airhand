#!/usr/bin/env python3
"""Run one explicitly supplied command and record real return code and elapsed time. No shell."""
import argparse, subprocess, time, sys
from evidence import write_json,git_sha
p=argparse.ArgumentParser();p.add_argument("--out",required=True);p.add_argument("--timeout",type=int,default=1800);p.add_argument("command",nargs=argparse.REMAINDER);a=p.parse_args()
cmd=a.command[1:] if a.command[:1]==["--"] else a.command
if not cmd: p.error("Command required")
start=time.monotonic()
try: rc=subprocess.run(cmd,timeout=a.timeout).returncode
except subprocess.TimeoutExpired: rc=124
except FileNotFoundError: rc=127
# Record executable basename alone; command arguments can contain secrets.
write_json(a.out,{"sha":git_sha(),"executable":cmd[0],"elapsed_seconds":round(time.monotonic()-start,3),"exit_code":rc,"passed":rc==0,"test_count":None,"note":"Read project test report for actual test counts; arguments deliberately not saved."})
sys.exit(rc if rc>=0 else 1)
