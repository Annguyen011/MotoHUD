#!/usr/bin/env python3
"""Preserve existing private config. New clones get only empty placeholder Wi-Fi settings.
Generate a shared private local access-point credential for both builds."""
from pathlib import Path
import os
root=Path(__file__).resolve().parents[1]
secret=root/"firmware/src/secrets.h"
if secret.is_file():
    print("Existing local firmware configuration retained.")
elif not secret.exists():
    # Only required if source references secrets.h; do not guess other settings.
    if any(b'secrets.h' in p.read_bytes() for p in (root/"firmware/src").rglob("*") if p.is_file() and p.suffix in (".c",".cpp",".h",".hpp")):
        fd=os.open(secret,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600)
        with os.fdopen(fd,"w") as f:
            f.write('#pragma once\n#define WIFI_SSID ""\n#define WIFI_PASS ""\n')
        print("Created local empty secrets.h; set your own Wi-Fi configuration if needed.")
else:
    raise SystemExit("Unexpected local secrets.h type; inspect manually.")


# Retain the pairing from the earlier experiment, if present.
import json, re, secrets, tempfile

def private_write(path, data, create_only=False):
    path.parent.mkdir(parents=True, exist_ok=True)
    fd, name = tempfile.mkstemp(prefix=".moto_local_", dir=path.parent)
    try:
        with os.fdopen(fd, "w") as f:
            f.write(data)
        if create_only:
            try: os.link(name, path)
            except FileExistsError: pass
        else:
            os.replace(name, path)
    finally:
        if os.path.exists(name): os.unlink(name)

state = Path.home() / "esp/motohud_wifi_pairing.json"
if not state.exists():
    private_write(state, json.dumps({"ssid": "MotoHUD-" + secrets.token_hex(3).upper(),
                                     "key": secrets.token_hex(12)}), create_only=True)
if not state.is_file() or state.is_symlink():
    raise SystemExit("Invalid local pairing file; inspect it without sharing the key.")
os.chmod(state, 0o600)
cfg = json.loads(state.read_text())
ssid, key = cfg.get("ssid"), cfg.get("key")
if not isinstance(ssid, str) or not re.fullmatch(r"MotoHUD-[0-9A-F]{6}", ssid) or not isinstance(key, str) or not re.fullmatch(r"[0-9a-f]{24}", key):
    raise SystemExit("Invalid local pairing; refusing to replace it.")
private_write(root / "firmware/src/ble/motohud_wifi_pair.h",
              f'#pragma once\n#define MOTOHUD_AP_SSID "{ssid}"\n#define MOTOHUD_AP_KEY "{key}"\n')
private_write(root / "android/app/src/main/assets/motohud_pair.json", json.dumps(cfg))
print("Local Wi-Fi pairing prepared (key not printed).")
