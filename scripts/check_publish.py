#!/usr/bin/env python3
"""Conservative pre-publish check; reports paths only, not secrets. Not a full secret scanner."""
from pathlib import Path
import json,re,subprocess,sys
root=Path(__file__).resolve().parents[1]
def git(*a):
    return subprocess.check_output(["git","-C",str(root),*a])
files=set(git("ls-files","-c","-o","--exclude-standard","-z").split(b"\0"))-{b""}
private=[]
secret=root/"firmware/src/secrets.h"
if secret.is_file():
    for x in re.finditer(r'(?m)^\s*#\s*define\s+WIFI_(?:PASS|SSID)\s+"([^"\n]+)"',secret.read_text(errors="replace")):
        if len(x.group(1))>=6: private.append(x.group(1).encode())
state=Path.home()/"esp/motohud_wifi_pairing.json"
if state.is_file():
    try:
        x=json.loads(state.read_text())
        for n in ("ssid","key"):
            if isinstance(x.get(n),str) and len(x[n])>=6:private.append(x[n].encode())
    except (ValueError,OSError):pass
patterns=[
    re.compile(rb'-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----'),
    re.compile(rb'gh[pousr]_[A-Za-z0-9]{30,}'),
    re.compile(rb'github_pat_[A-Za-z0-9_]{40,}'),
    re.compile(rb'AKIA[A-Z0-9]{16}'),
    re.compile(rb'(?m)^\s*#\s*define\s+WIFI_PASS\s+"[^"\n]+"'),
    re.compile(rb'(?m)^\s*#\s*define\s+MOTOHUD_AP_KEY\s+"[^"\n]+"'),
]
bad=[]
for path in sorted(files):
    n=path.decode(errors="surrogateescape")
    file=root/n
    if file.is_symlink():
        if not file.exists() or not file.resolve().is_relative_to(root.resolve()):bad.append((n,"external symlink"))
        continue
    if not file.is_file():continue
    name=file.name.lower()
    if name in ("secrets.h","motohud_wifi_pair.h","motohud_pair.json","motohud_wifi_pairing.json","local.properties","keystore.properties","key.properties") or name.endswith((".jks",".keystore",".pem",".p12",".key",".pfx")) or (name.startswith(".env") and name!=".env.example"):
        bad.append((n,"private filename"));continue
    size=file.stat().st_size
    if size>90*1024*1024:
        bad.append((n,"file >90 MiB; keep map/build data outside Git"));continue
    data=file.read_bytes()
    if any(v in data for v in private) or any(rx.search(data) for rx in patterns):
        bad.append((n,"possible secret; review locally, do not send file to chat"))
if bad:
    print("STOP: potential private or oversized files:")
    for n,reason in bad:print(" -",n,":",reason)
    sys.exit(1)
if not files:sys.exit("No source files detected.")
print("Preflight OK:",len(files),"candidate/tracked paths. Manually review other secrets before publishing.")
