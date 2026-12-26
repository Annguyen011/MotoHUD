#!/usr/bin/env bash
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"
PORT="${2:-/dev/ttyACM0}"
export PATH="$HOME/.platformio/penv/bin:$HOME/Android/Sdk/platform-tools:$PATH"
case "${1:-}" in
  setup-local) python3 scripts/prepare_local.py ;;
  android-build)
    python3 scripts/prepare_local.py
    export JAVA_HOME="${MOTOHUD_JAVA_HOME:-$HOME/esp/jdk21}"
    export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
    export ANDROID_SDK_ROOT="$ANDROID_HOME"
    export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
    [[ -x "$JAVA_HOME/bin/javac" ]] || { echo "Set MOTOHUD_JAVA_HOME to a JDK 21 installation."; exit 1; }
    [[ -f "$ANDROID_HOME/platforms/android-36/android.jar" ]] || { echo "Need Android SDK 36."; exit 1; }
    cd android
    [[ -f gradle/wrapper/gradle-wrapper.jar && -f gradle/wrapper/gradle-wrapper.properties && -f gradlew ]] || { echo "Gradle wrapper missing; see README.md."; exit 1; }
    printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties
    bash ./gradlew -Dorg.gradle.java.home="$JAVA_HOME" :app:testDebugUnitTest :app:assembleDebug --console=plain
    mkdir -p "$HOME/Downloads"
    cp app/build/outputs/apk/debug/app-debug.apk "$HOME/Downloads/MotoHUD-debug.apk"
    echo "APK: $HOME/Downloads/MotoHUD-debug.apk" ;;
  android-install)
    APK="$ROOT/android/app/build/outputs/apk/debug/app-debug.apk"
    [[ -f "$APK" ]] || { echo "Build Android first."; exit 1; }
    adb devices
    adb install -r "$APK" ;;
  esp-build|esp-upload|esp-monitor|esp-demo-log)
    [[ -f firmware/platformio.ini ]] || { echo "Missing firmware/platformio.ini"; exit 1; }
    if [[ "$1" == esp-build || "$1" == esp-upload ]]; then
      python3 scripts/prepare_local.py
    fi
    if [[ "$1" != esp-build ]]; then
      [[ -c "$PORT" ]] || { echo "ESP32 USB port not found: $PORT"; exit 1; }
      if command -v fuser >/dev/null && fuser "$PORT" >/dev/null 2>&1; then
        fuser -v "$PORT" || true
        echo "Close other serial monitor first."; exit 1
      fi
    fi
    cd firmware
    case "$1" in
      esp-build) pio run -e esp32s3_lcd147 ;;
      esp-upload) pio run -e esp32s3_lcd147 -t upload --upload-port "$PORT" ;;
      esp-monitor) pio device monitor --port "$PORT" --baud 115200 ;;
      esp-demo-log) bash "$ROOT/scripts/diagnose_demo.sh" "$PORT" ;;
    esac ;;
  host-tests)
    TEMP=$(mktemp -d)
    trap 'rm -rf -- "$TEMP"' EXIT
    for f in tests/*test.cpp; do
      echo "===== $f ====="
      g++ -std=c++17 "$f" -o "$TEMP/test"
      "$TEMP/test"
    done ;;
  *) echo "Use scripts/dev.sh setup-local|android-build|android-install|esp-build|esp-upload|esp-monitor|esp-demo-log|host-tests"; exit 2 ;;
esac
