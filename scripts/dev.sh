#!/usr/bin/env bash
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"
export PATH="$HOME/.cargo/bin:$HOME/Android/Sdk/platform-tools:$PATH"
if [[ -f "${WAYDIAL_ESP_ENV:-$HOME/export-esp.sh}" ]]; then
    source "${WAYDIAL_ESP_ENV:-$HOME/export-esp.sh}"
fi
PORT="${2:-/dev/ttyACM0}"
port_free(){
    [[ -c "$PORT" ]] || { echo "USB ESP32 not found: $PORT"; exit 1; }
    if command -v fuser >/dev/null && fuser "$PORT" >/dev/null 2>&1; then
        echo "Close serial monitor first."; fuser -v "$PORT" || true; exit 1
    fi
}
case "${1:-}" in
  setup-local) python3 scripts/prepare_local.py "${@:2}" ;;
  android-build)
    bash android/build-apk.sh
    mkdir -p "$HOME/Downloads"
    cp android/WayDial-LCD147-debug.apk "$HOME/Downloads/MotoHUD-debug.apk"
    echo "APK: $HOME/Downloads/MotoHUD-debug.apk" ;;
  android-build-gradle) bash android/build-gradle.sh ;;
  android-install)
    [[ -f android/WayDial-LCD147-debug.apk ]] || { echo "Build the app first."; exit 1; }
    adb install -r android/WayDial-LCD147-debug.apk ;;
  waze-install)
    apk="${2:-}"
    [[ -n "$apk" && -f "$apk" && "$apk" == *.apk ]] || {
        echo "Use: bash scripts/dev.sh waze-install /absolute/path/to/WazeMod.apk"
        echo "Choose a trusted V14+ APK yourself; this script does not download or replace any other app."
        exit 2
    }
    command -v adb >/dev/null || { echo "ADB missing."; exit 1; }
    if ! adb -d get-state | grep -qx device; then
        echo "Connect one Android phone by USB, enable USB debugging and authorize this computer."
        adb devices
        exit 1
    fi
    serial=$(adb -d get-serialno)
    adb -d install -r "$apk"
    ANDROID_SERIAL="$serial" bash scripts/waze-check.sh ;;
  waze-check) bash scripts/waze-check.sh ;;
  esp-build) bash firmware/build-ble.sh ;;
  host-tests)
    bash scripts/test-host.sh
    python3 scripts/prepare_local.py --firmware
    command -v cargo >/dev/null || { echo "Rust missing; install toolchain first."; exit 1; }
    cd firmware
    cargo +stable test --locked --target "$(rustc +stable -vV | sed -n 's/^host: //p')" --lib ;;
  esp-upload)
    port_free
    [[ -s firmware/.build/last-elf ]] || { echo "Build the new firmware first."; exit 1; }
    elf=$(cat firmware/.build/last-elf)
    [[ -f "$elf" && -f "$(dirname "$elf")/bootloader.bin" ]] || { echo "Build output missing."; exit 1; }
    # The explicit esp-upload command is the user's confirmation. Build does not flash.
    echo "Uploading firmware/partition layout to $PORT (NVS and microSD are not erased)."
    espflash flash --skip-update-check --port "$PORT" --chip esp32s3 --flash-size 16mb --flash-mode dio --flash-freq 80mhz \
        --partition-table firmware/partitions.csv --target-app-partition app0 \
        --bootloader "$(dirname "$elf")/bootloader.bin" "$elf" ;;
  esp-monitor) port_free; espflash monitor --no-reset --non-interactive --port "$PORT" --baud 115200 ;;
  *) echo "Use: scripts/dev.sh setup-local|android-build|android-build-gradle|android-install|waze-install|waze-check|host-tests|esp-build|esp-upload|esp-monitor"; exit 2 ;;
esac
