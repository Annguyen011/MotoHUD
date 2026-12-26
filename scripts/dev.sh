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
    cp android/WayDial-LCD147-debug.apk "$HOME/Downloads/WayDial-LCD147-debug.apk"
    echo "APK: $HOME/Downloads/WayDial-LCD147-debug.apk" ;;
  android-build-gradle) bash android/build-gradle.sh ;;
  android-install)
    [[ -f android/WayDial-LCD147-debug.apk ]] || { echo "Build the app first."; exit 1; }
    adb install -r android/WayDial-LCD147-debug.apk ;;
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
    echo "This replaces the firmware/partition layout; NVS and microSD are not erased."
    read -r -p "Type FLASH to continue: " confirm
    [[ "$confirm" == FLASH ]] || { echo "Cancelled."; exit 1; }
    espflash flash --skip-update-check --port "$PORT" --chip esp32s3 --flash-size 16mb --flash-mode dio --flash-freq 80mhz \
        --partition-table firmware/partitions.csv --target-app-partition app0 \
        --bootloader "$(dirname "$elf")/bootloader.bin" "$elf" ;;
  esp-monitor) port_free; espflash monitor --port "$PORT" --baud 115200 ;;
  *) echo "Use: scripts/dev.sh setup-local|android-build|android-build-gradle|android-install|host-tests|esp-build|esp-upload|esp-monitor"; exit 2 ;;
esac
