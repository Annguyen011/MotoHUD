#!/usr/bin/env python3
"""Preserve existing private config. New clones get only empty placeholder Wi-Fi settings.
No changes to the radio implementation, identity, or credentials."""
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
