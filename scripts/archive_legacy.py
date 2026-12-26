#!/usr/bin/env python3
"""Dry-run by default. Explicit --apply moves only known old MotoHUD release dirs; never deletes."""
import argparse,datetime,shutil,subprocess
from pathlib import Path
p=argparse.ArgumentParser()
p.add_argument("--apply",action="store_true")
a=p.parse_args()
root=Path.home()/"esp"
repo=root/"MotoHUD"
names=("motohud_native_v1","motohud_vector_v2","motohud_portrait_v21","motohud_capture_v22","motohud_drive_v23","motohud_drive_v231","motohud_explore_v31","motohud_explore_v32","motohud_explore_v33","motohud_explore_v40")
found=[root/n for n in names if (root/n).is_dir() and not (root/n).is_symlink()]
if not found:raise SystemExit("No matching old releases.")
print("Legacy releases (move only, not delete):")
for f in found:
    subprocess.run(["du","-sh",str(f)],check=False)
if not a.apply:
    print("After both new builds, hardware testing and a verified GitHub backup: run with --apply.")
    raise SystemExit(0)
if not (repo/"android/app/src/main").is_dir() or not (repo/"firmware/platformio.ini").is_file():
    raise SystemExit("New repo missing; refusing archive.")
if subprocess.run(["git","-C",str(repo),"rev-parse","--verify","HEAD"],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL).returncode:
    raise SystemExit("Commit the new repo first.")
if subprocess.run(["git","-C",str(repo),"remote","get-url","origin"],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL).returncode:
    raise SystemExit("Publish the new repo and verify the GitHub copy first.")
answer=input("Have you tested both builds/device and verified the GitHub copy? Type ARCHIVE: ")
if answer!="ARCHIVE":raise SystemExit("Cancelled.")
dest=Path.home()/"MotoHUD-archive"/datetime.datetime.now().strftime("%Y%m%d-%H%M%S-%f")
dest.mkdir(parents=True)
for f in found:
    shutil.move(str(f),str(dest/f.name))
print("Moved to:",dest)
print("No files deleted. Review before using the file manager's Trash to recover disk space.")
