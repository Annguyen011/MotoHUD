#!/usr/bin/env bash
set -euo pipefail
PORT="${1:-/dev/ttyACM0}"
PY="$HOME/.platformio/penv/bin/python"
[[ -c "$PORT" ]] || { echo "Khong nhan ESP32: $PORT"; lsusb; exit 1; }
[[ -x "$PY" ]] || { echo "Khong tim thay Python PlatformIO"; exit 1; }
if command -v fuser >/dev/null && fuser "$PORT" >/dev/null 2>&1; then
    echo "Dong Serial Monitor truoc khi chay."
    fuser -v "$PORT" || true
    exit 1
fi
mkdir -p "$HOME/Downloads"
"$PY" - "$PORT" <<'PY' | tee "$HOME/Downloads/MotoHUD-BLE-log.txt"
import re, serial, sys, time
port=serial.Serial()
port.port=sys.argv[1]
port.baudrate=115200
port.timeout=0.3
port.dtr=False
port.rts=False
port.open()
print("Nhan RESET ESP32 mot lan. Sau khi khoi dong, ket noi tu MotoHUD tren dien thoai.", flush=True)
print("Theo doi 140 giay; Ctrl+C de dung som. Khong ket noi BLE tu may tinh.", flush=True)
end=time.monotonic()+140
try:
    while time.monotonic()<end:
        line=port.readline().decode("utf-8", errors="replace").strip()
        if re.search(r"ESP-ROM|rst:|boot:|BLE|GATT|\[nav\]|advertis|bluetooth|BT_|MTU|Guru Meditation|watchdog|panic|abort|assert|backtrace|heap|memory allocation",line,re.I):
            print(line,flush=True)
except KeyboardInterrupt:
    pass
finally:
    port.close()
print("KET THUC")
PY
