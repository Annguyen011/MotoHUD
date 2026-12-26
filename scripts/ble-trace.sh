#!/usr/bin/env bash
# Read-only, two-sided BLE trace. No reboot, erase, flash, pairing changes or uploads.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
export PATH="$HOME/.cargo/bin:$HOME/Android/Sdk/platform-tools:$ROOT/firmware/.build/rust-tools/bin:$PATH"
PORT="${1:-/dev/ttyACM0}"
SECONDS_TO_RUN="${2:-120}"
if [[ "$PORT" == "--help" ]]; then
    echo "Use: bash scripts/ble-trace.sh [/dev/ttyACM0] [seconds, 1-600]"
    exit 0
fi
[[ "$SECONDS_TO_RUN" =~ ^[1-9][0-9]{0,2}$ ]] && (( SECONDS_TO_RUN <= 600 )) || {
    echo "Duration must be 1-600 seconds."; exit 1;
}
for program in adb espflash timeout; do
    command -v "$program" >/dev/null || { echo "Missing tool: $program"; exit 1; }
done
[[ "$(adb get-state 2>/dev/null)" == device ]] || {
    echo "USB Android debugging not connected/authorized. Run adb devices."; exit 1;
}
[[ -c "$PORT" ]] || { echo "ESP32 serial port missing: $PORT"; exit 1; }
if command -v fuser >/dev/null && fuser "$PORT" >/dev/null 2>&1; then
    echo "Close the existing ESP32 serial monitor before tracing."; exit 1
fi
HELP=$(espflash monitor --help 2>&1)
if [[ "$HELP" != *--no-reset* || "$HELP" != *--non-interactive* ]]; then
    echo "espflash monitor must support --no-reset and --non-interactive to capture without resetting."
    exit 1
fi
umask 077
mkdir -p "$HOME/Downloads"
DIR=$(mktemp -d "$HOME/Downloads/motohud-ble-XXXXXX")
redact() {
    # Do not put Bluetooth device addresses, passkeys or navigation traces in the report.
    LC_ALL=C sed -E 's/([[:xdigit:]]{2}:){5}[[:xdigit:]]{2}/[MAC]/g; /[Pp][Aa][Ss][Ss][Kk][Ee][Yy]/d'
}
printf 'MotoHUD BLE trace (local) %s\n' "$(date -Is)" > "$DIR/summary.txt"
printf 'Git: %s\n' "$(git -C "$ROOT" rev-parse --short HEAD 2>/dev/null || true)" >> "$DIR/summary.txt"
for package in vn.waydial.app vn.motohud.waydial; do
    printf '\nPackage: %s\n' "$package" >> "$DIR/summary.txt"
    adb shell dumpsys package "$package" 2>/dev/null | grep -m2 -E 'versionCode=|versionName=' >> "$DIR/summary.txt" || true
done
echo "Trong $SECONDS_TO_RUN giay: mo MotoHUD, ket noi va chay demo. Cho loi mat ket noi xay ra."
echo "Khong rut cap USB. Khong reset ESP32 hoac dien thoai."
(
    # -T 1 follows new entries without clearing the device's log history.
    timeout --signal=INT --kill-after=3 "${SECONDS_TO_RUN}s" adb logcat -T 1 -v time -s WayDialBle BluetoothGatt 2>&1 || true
) | redact > "$DIR/android.log" &
android_pid=$!
(
    timeout --signal=INT --kill-after=3 "${SECONDS_TO_RUN}s" espflash monitor --no-reset --non-interactive --port "$PORT" --baud 115200 </dev/null 2>&1 || true
) | redact | grep --line-buffered -Ei 'BLE|WayDial session|Map patch|LCD147 alive|Guru Meditation|panic|Backtrace|Rebooting|rst:|brownout|watchdog|stack overflow|Error|failed|MotoHUD' > "$DIR/esp32.log" &
esp_pid=$!
cleanup() {
    kill "$android_pid" "$esp_pid" 2>/dev/null || true
}
trap cleanup INT TERM EXIT
wait "$android_pid" || true
wait "$esp_pid" || true
trap - INT TERM EXIT
{
    printf '\n===== ANDROID BLE =====\n'
    tail -n 100 "$DIR/android.log"
    printf '\n===== ESP32 BLE =====\n'
    tail -n 100 "$DIR/esp32.log"
} >> "$DIR/summary.txt"
cat "$DIR/summary.txt"
echo "Gui minh noi dung tren, hoac tep: $DIR/summary.txt"
