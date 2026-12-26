#!/usr/bin/env python3
"""Fetch only pinned, hash-verified upstream assets/API dependencies, not old firmware."""
import argparse, hashlib, json, os, subprocess, sys, tempfile, urllib.request
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
MANIFEST=json.loads((ROOT/'scripts/upstream-assets.json').read_text())
def git_hash(data):
    return hashlib.sha1(b"blob "+str(len(data)).encode()+b"\0"+data).hexdigest()
def fetch(entry):
    path=ROOT/entry['path']
    if path.is_file():
        old=path.read_bytes()
        if len(old)==entry['size'] and git_hash(old)==entry['sha']:
            print("Verified:",entry['path']);return
        raise SystemExit(f"Local file differs: {entry['path']}. Keep a backup or move it manually before retry.")
    url="https://raw.githubusercontent.com/trungtranchplay/waydial-source/"+MANIFEST['commit']+"/"+entry['path']
    req=urllib.request.Request(url,headers={"User-Agent":"MotoHUD-LCD147-Port"})
    with urllib.request.urlopen(req,timeout=60) as r:
        data=r.read(entry['size']+1)
    if len(data)!=entry['size'] or git_hash(data)!=entry['sha']:
        raise SystemExit(f"Upstream hash mismatch: {entry['path']}")
    path.parent.mkdir(parents=True,exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=path.parent,delete=False) as f:
        f.write(data)
        tmp=Path(f.name)
    # A concurrently created file must not be overwritten.
    try:
        os.link(tmp,path)
    finally:
        tmp.unlink(missing_ok=True)
    print("Prepared:",entry['path'])
def prepare_font():
    out=ROOT/"firmware/assets/font.dat"
    if out.exists():
        print("Local font retained:",out.name);return
    candidates=[os.environ.get("WAYDIAL_FONT",""),
                "/usr/share/fonts/dejavu-sans-fonts/DejaVuSans-Bold.ttf",
                "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"]
    try:
        candidates.append(subprocess.check_output(["fc-match","-f","%{file}","DejaVu Sans:style=Bold"],text=True).strip())
    except (OSError,subprocess.CalledProcessError):
        pass
    # Do not silently substitute a proprietary font.
    font=next((f for f in candidates if f and Path(f).is_file() and
               (f==os.environ.get("WAYDIAL_FONT") or "dejavusans-bold" in Path(f).name.lower())),None)
    if not font:
        raise SystemExit("Install dejavu-sans-fonts (or explicitly set WAYDIAL_FONT to an openly licensed bold TTF).")
    try:
        import PIL
    except ImportError:
        raise SystemExit("Install python3-pillow on Fedora.")
    subprocess.run([sys.executable,str(ROOT/"scripts/font_asset.py"),"--font",font,"--out",str(out)],check=True)
def main():
    p=argparse.ArgumentParser()
    p.add_argument("--firmware",action="store_true")
    p.add_argument("--android",action="store_true")
    p.add_argument("--hanoi",action="store_true",help="optional 38 MB ODbL Hanoi offline road data")
    a=p.parse_args()
    firmware=a.firmware or not (a.firmware or a.android)
    android=a.android or not (a.firmware or a.android)
    for entry in MANIFEST["files"]:
        path=entry["path"]
        if path.endswith("/hanoi.wdh") and not a.hanoi: continue
        if (firmware and path.startswith("firmware/")) or (android and path.startswith("android/")):
            fetch(entry)
    if firmware: prepare_font()
    if android: (ROOT/"android/app/src/main/assets").mkdir(parents=True,exist_ok=True)
if __name__=="__main__": main()
