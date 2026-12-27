#!/usr/bin/env bash
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"

export MOTOHUD_JAVA_HOME="${MOTOHUD_JAVA_HOME:-$HOME/esp/jdk21}"
export WAYDIAL_RUST_BUILD_DIR="${WAYDIAL_RUST_BUILD_DIR:-$HOME/.cache/waydial-esp-build}"
export PATH="$MOTOHUD_JAVA_HOME/bin:$HOME/.cargo/bin:$HOME/Android/Sdk/platform-tools:$PATH"

APK="$HOME/Downloads/MotoHUD-debug.apk"
if [[ ! -f "$APK" && -f "$ROOT/android/WayDial-LCD147-debug.apk" ]]; then
    APK="$ROOT/android/WayDial-LCD147-debug.apk"
fi

detect_port() {
    if [[ -n "${PORT:-}" ]]; then
        printf '%s' "$PORT"
        return
    fi
    local p
    for p in /dev/ttyACM0 /dev/ttyACM* /dev/ttyUSB*; do
        if [[ -c "$p" ]]; then
            printf '%s' "$p"
            return
        fi
    done
    printf '/dev/ttyACM0'
}

SERIAL_PORT=$(detect_port)

phone_status() {
    if ! command -v adb >/dev/null; then
        echo "  Dien thoai : thieu adb ($HOME/Android/Sdk/platform-tools)"
        return
    fi
    if adb -d get-state >/dev/null 2>&1 && [[ "$(adb -d get-state 2>/dev/null)" == "device" ]]; then
        local model sdk serial
        serial=$(adb -d get-serialno 2>/dev/null || true)
        model=$(adb -s "$serial" shell getprop ro.product.model 2>/dev/null | tr -d '\r' || true)
        sdk=$(adb -s "$serial" shell getprop ro.build.version.sdk 2>/dev/null | tr -d '\r' || true)
        echo "  Dien thoai : DA KET NOI (${model:-?} / API ${sdk:-?} / $serial)"
    else
        echo "  Dien thoai : chua ket noi hoac chua bam Cho phep USB debugging"
    fi
}

esp_status() {
    if [[ -c "$SERIAL_PORT" ]]; then
        echo "  ESP32      : thay cong $SERIAL_PORT"
    else
        echo "  ESP32      : khong thay cong $SERIAL_PORT"
    fi
    if [[ -s "$ROOT/firmware/.build/last-elf" ]]; then
        local elf
        elf=$(cat "$ROOT/firmware/.build/last-elf")
        if [[ -f "$elf" && -f "$(dirname "$elf")/bootloader.bin" ]]; then
            echo "  Firmware   : san sang ($elf)"
        else
            echo "  Firmware   : THIEU file build trong /tmp (can chon build lai truoc khi nap)"
        fi
    else
        echo "  Firmware   : chua co last-elf (can build truoc khi nap)"
    fi
}

apk_status() {
    if [[ -f "$APK" ]]; then
        echo "  APK        : san sang ($APK, $(stat -c%s "$APK") bytes)"
    else
        echo "  APK        : chua co file APK (can build truoc khi cai)"
    fi
}

show_status() {
    echo "=== Trang thai MotoHUD USB ==="
    phone_status
    apk_status
    esp_status
    echo "=============================="
}

require_phone() {
    command -v adb >/dev/null || { echo "Khong tim thay adb."; exit 1; }
    adb -d get-state 2>/dev/null | grep -qx device || {
        echo "Hay cam dien thoai USB va bam Cho phep USB debugging."
        adb devices -l || true
        exit 1
    }
    local serial sdk
    serial=$(adb -d get-serialno)
    sdk=$(adb -s "$serial" shell getprop ro.build.version.sdk | tr -d '\r')
    [[ "$sdk" =~ ^[0-9]+$ && "$sdk" -ge 26 ]] || { echo "Can Android 8 (API 26) tro len."; exit 1; }
    printf '%s' "$serial"
}

install_app() {
    local rebuild="${1:-0}"
    if [[ "$rebuild" == "1" || ! -f "$APK" ]]; then
        echo "Dang build APK Android..."
        bash "$ROOT/scripts/dev.sh" android-build
        APK="$HOME/Downloads/MotoHUD-debug.apk"
    fi
    local serial
    serial=$(require_phone)
    python3 "$ROOT/scripts/verify_apk.py" "$APK"
    echo "Dang cai de APK len $serial (giu du lieu app)..."
    adb -s "$serial" install -r "$APK"
    adb -s "$serial" shell am start -n vn.waydial.app/.MainActivity >/dev/null
    echo "Xong! Da cai va mo MotoHUD tren dien thoai."
}

has_ready_elf() {
    [[ -s "$ROOT/firmware/.build/last-elf" ]] || return 1
    local elf
    elf=$(cat "$ROOT/firmware/.build/last-elf")
    [[ -f "$elf" && -f "$(dirname "$elf")/bootloader.bin" ]]
}

flash_esp() {
    local rebuild="${1:-0}"
    if [[ "$rebuild" == "1" ]]; then
        echo "Dang build firmware ESP32-S3..."
        bash "$ROOT/scripts/dev.sh" esp-build
    elif ! has_ready_elf; then
        echo "Khong thay file firmware ELF / bootloader.bin da build."
        echo "Chay lua chon 'build va nap ESP32' (hoac: bash scripts/flash-menu.sh esp-build)."
        exit 1
    fi
    echo "Dang nap ESP32 qua $SERIAL_PORT (khong xoa NVS / microSD)..."
    bash "$ROOT/scripts/dev.sh" esp-upload "$SERIAL_PORT"
    echo "Xong! Da nap firmware len ESP32."
}

run_action() {
    case "$1" in
        status) show_status ;;
        app) install_app 0 ;;
        app-build) install_app 1 ;;
        esp) flash_esp 0 ;;
        esp-build) flash_esp 1 ;;
        all)
            install_app 0
            flash_esp 0 ;;
        all-build)
            install_app 1
            flash_esp 1 ;;
        monitor)
            bash "$ROOT/scripts/dev.sh" esp-monitor "$SERIAL_PORT" ;;
        *)
            echo "Cach dung: bash scripts/flash-menu.sh [status|app|app-build|esp|esp-build|all|all-build|monitor]"
            exit 2 ;;
    esac
}

if [[ $# -gt 0 ]]; then
    run_action "$1"
    exit 0
fi

show_status
echo
echo "Chon thao tac (chi chay khi ban chon so):"
echo "  1) Cai APK co san len dien thoai (nhanh, giu du lieu)"
echo "  2) Build lai APK roi cai len dien thoai"
echo "  3) Nap firmware co san len ESP32 ($SERIAL_PORT, khong xoa NVS/SD)"
echo "  4) Build lai firmware roi nap len ESP32 ($SERIAL_PORT, khong xoa NVS/SD)"
echo "  5) Cai APK co san + nap firmware co san"
echo "  6) Build lai APK + firmware roi nap ca hai"
echo "  7) Mo serial monitor ESP32 (khong reset)"
echo "  0) Thoat"
read -r -p "Nhap so [0-7]: " choice
case "$choice" in
    1) run_action app ;;
    2) run_action app-build ;;
    3) run_action esp ;;
    4) run_action esp-build ;;
    5) run_action all ;;
    6) run_action all-build ;;
    7) run_action monitor ;;
    0|"") echo "Da thoat." ;;
    *) echo "Lua chon khong hop le."; exit 2 ;;
esac
