#!/usr/bin/env bash
set -euo pipefail
PORT="${1:-/dev/ttyACM0}"
PY="$HOME/.platformio/penv/bin/python"
[[ -x "$PY" ]] || { echo "Khong tim thay Python PlatformIO"; exit 1; }
if command -v fuser >/dev/null && fuser "$PORT" >/dev/null 2>&1; then
    echo "Dong Serial Monitor truoc khi chay."
    fuser -v "$PORT" || true
    exit 1
fi
mkdir -p "$HOME/Downloads"
"$PY" -u - "$PORT" <<'PY' | tee "$HOME/Downloads/MotoHUD-Demo-reset.log"
import datetime, os, serial, sys, time
name=sys.argv[1]
def log(s):
    print(datetime.datetime.now().strftime("%H:%M:%S.%f")[:-3],s,flush=True)
log("Ket noi ESP tu Android, chay Demo. Khong reset thu cong trong khi test.")
log("Ghi TOAN BO serial 180 giay (gom backtrace); Ctrl+C de dung.")
end=time.monotonic()+180
port=None
next_open=0
try:
    while time.monotonic()<end:
        if port is None:
            now=time.monotonic()
            if now<next_open:
                time.sleep(.25);continue
            next_open=now+1
            try:
                p=serial.Serial()
                p.port=name;p.baudrate=115200;p.timeout=.35;p.dtr=False;p.rts=False
                p.open()
                port=p;log("SERIAL OPEN "+name)
            except (serial.SerialException,OSError):
                try:p.close()
                except Exception:pass
                continue
        try:
            line=port.readline()
            if line:log(line.decode("utf-8","replace").rstrip())
        except (serial.SerialException,OSError) as exc:
            log("SERIAL DISCONNECT (USB may re-enumerate): "+str(exc))
            try:port.close()
            except Exception:pass
            port=None
finally:
    if port is not None:port.close()
    log("KET THUC")
PY
