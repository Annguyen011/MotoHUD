#!/usr/bin/env bash
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"

export MOTOHUD_JAVA_HOME="${MOTOHUD_JAVA_HOME:-$HOME/esp/jdk21}"
export WAYDIAL_RUST_BUILD_DIR="${WAYDIAL_RUST_BUILD_DIR:-$HOME/.cache/waydial-esp-build}"
export PATH="$MOTOHUD_JAVA_HOME/bin:$HOME/.cargo/bin:$HOME/Android/Sdk/platform-tools:$PATH"

run_in_terminal() {
    local cmd="$1"
    if command -v ptyxis >/dev/null 2>&1; then
        ptyxis -- bash -c "$cmd"
    elif command -v gnome-terminal >/dev/null 2>&1; then
        gnome-terminal --wait -- bash -c "$cmd"
    elif command -v xfce4-terminal >/dev/null 2>&1; then
        xfce4-terminal --disable-server -x bash -c "$cmd"
    elif command -v xterm >/dev/null 2>&1; then
        xterm -e bash -c "$cmd"
    else
        bash -c "$cmd"
    fi
}

if ! command -v zenity >/dev/null 2>&1; then
    exec bash "$ROOT/scripts/flash-menu.sh" "$@"
fi

while true; do
    STATUS_TEXT=$(bash "$ROOT/scripts/flash-menu.sh" status 2>&1 || true)

    CHOICE=$(zenity --list \
        --title="MotoHUD Flasher — Cài Android & Nạp ESP32" \
        --width=640 --height=470 \
        --text="$STATUS_TEXT" \
        --column="Mã" --column="Thao tác" --column="Mô tả" \
        --hide-column=1 --print-column=1 \
        "app" "1. Cài APK có sẵn lên điện thoại" "Nhanh (~3s), giữ nguyên dữ liệu app" \
        "esp" "2. Nạp Firmware có sẵn lên ESP32" "Nhanh (~10s), không xóa NVS/SD" \
        "all" "3. Cài APK + Nạp ESP32 có sẵn" "Chạy lần lượt cả điện thoại và ESP32" \
        "app-build" "4. Build lại APK rồi cài" "Dùng khi vừa sửa code Android" \
        "esp-build" "5. Build lại Firmware rồi nạp" "Dùng khi vừa sửa code ESP32" \
        "all-build" "6. Build lại cả hai rồi cài & nạp" "Build mới hoàn toàn cho cả hai" \
        "monitor" "7. Mở Serial Monitor ESP32" "Xem log ESP32 (không reset)" \
        2>/dev/null) || exit 0

    [[ -n "$CHOICE" ]] || exit 0

    CMD="cd '$ROOT' && bash '$ROOT/scripts/flash-menu.sh' '$CHOICE'; code=\$?; echo; if [ \$code -eq 0 ]; then echo '=== HOAN THANH ==='; else echo \"=== LOI (ma \$code) ===\"; fi; read -r -p 'Nhan Enter de quay lai menu...' _"
    run_in_terminal "$CMD"
done
