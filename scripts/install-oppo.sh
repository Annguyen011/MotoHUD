#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
export MOTOHUD_JAVA_HOME="${MOTOHUD_JAVA_HOME:-$HOME/esp/jdk21}"
export PATH="$MOTOHUD_JAVA_HOME/bin:$HOME/Android/Sdk/platform-tools:$PATH"
adb -d get-state | grep -qx device || { echo 'Cần kết nối một điện thoại và cấp quyền ADB.'; exit 1; }
serial=$(adb -d get-serialno)
sdk=$(adb -s "$serial" shell getprop ro.build.version.sdk | tr -d '\r')
[[ "$sdk" =~ ^[0-9]+$ && "$sdk" -ge 26 ]] || { echo 'Cần Android 8 trở lên.'; exit 1; }
adb -s "$serial" shell getprop ro.product.model
bash scripts/test-host.sh
bash scripts/dev.sh android-build
apk="$HOME/Downloads/MotoHUD-debug.apk"
python3 scripts/verify_apk.py "$apk"
adb -s "$serial" install -r "$apk"
adb -s "$serial" shell am start -n vn.waydial.app/.MainActivity
