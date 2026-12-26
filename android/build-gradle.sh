#!/usr/bin/env bash
# Alternative standalone APK via Android Gradle Plugin; no changes to ESP32.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
export JAVA_HOME="${MOTOHUD_JAVA_HOME:-${JAVA_HOME:-$HOME/esp/jdk21}}"
export ANDROID_HOME="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
[[ -x "$JAVA_HOME/bin/javac" ]] || { echo "JDK 21 missing: $JAVA_HOME"; exit 1; }
[[ -f "$ANDROID_HOME/platforms/android-36/android.jar" ]] || { echo "Android SDK 36 missing: $ANDROID_HOME"; exit 1; }

# Reuse the Gradle 9.3.1 wrapper already installed for MotoHUD/NavBridge.
WRAPPER="${WAYDIAL_GRADLE_WRAPPER:-$HOME/esp/navbridge/android/gradlew}"
if [[ -f "$WRAPPER" ]]; then
    PROPERTIES="$(dirname "$WRAPPER")/gradle/wrapper/gradle-wrapper.properties"
    [[ -f "$PROPERTIES" ]] && grep -q 'gradle-9.3.1-' "$PROPERTIES" || {
        echo "The selected wrapper must use Gradle 9.3.1. Set WAYDIAL_GRADLE_WRAPPER to the correct gradlew."
        exit 1
    }
    GRADLE=(bash "$WRAPPER")
else
    GRADLE_BIN="$(find "$HOME/.gradle/wrapper/dists/gradle-9.3.1-bin" "$HOME/.gradle/wrapper/dists/gradle-9.3.1-all" -type f -path '*/gradle-9.3.1/bin/gradle' -print -quit 2>/dev/null || true)"
    [[ -n "$GRADLE_BIN" && -x "$GRADLE_BIN" ]] || {
        echo "Gradle 9.3.1 missing. Set WAYDIAL_GRADLE_WRAPPER to your existing gradlew."
        exit 1
    }
    GRADLE=("$GRADLE_BIN")
fi

python3 "$ROOT/scripts/prepare_local.py" --android
python3 "$ROOT/scripts/prepare_gradle_manifest.py"
"${GRADLE[@]}" -p "$HERE" -Dorg.gradle.java.home="$JAVA_HOME" :app:assembleDebug --console=plain
APK="$HERE/app/build/outputs/apk/debug/app-debug.apk"
[[ -f "$APK" ]] || { echo "Debug APK missing"; exit 1; }
python3 "$ROOT/scripts/verify_apk.py" "$APK"
BUILD_TOOLS=""
for v in 36.0.0 36.0.1 35.0.0 34.0.0; do
    if [[ -x "$ANDROID_HOME/build-tools/$v/apksigner" && -x "$ANDROID_HOME/build-tools/$v/aapt2" ]]; then
        BUILD_TOOLS="$ANDROID_HOME/build-tools/$v"
        break
    fi
done
[[ -n "$BUILD_TOOLS" ]] || { echo "Android build-tools apksigner/aapt2 missing"; exit 1; }
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs "$APK"
BADGING="$("$BUILD_TOOLS/aapt2" dump badging "$APK")"
printf '%s\n' "$BADGING"
grep -Eq "^package: name='vn.motohud.waydial'" <<< "$BADGING" || { echo "Unexpected application ID"; exit 1; }
grep -Eq "^(sdkVersion|minSdkVersion):[[:space:]]*'26'" <<< "$BADGING" || { echo "Unexpected min SDK"; exit 1; }
grep -Eq "^targetSdkVersion:[[:space:]]*'34'" <<< "$BADGING" || { echo "Unexpected target SDK"; exit 1; }
# Check the merged manifest for the launcher even if aapt2 omits its badging line.
if ! grep -Eq "^launchable-activity: name='vn.waydial.app.MainActivity'" <<< "$BADGING"; then
    "$BUILD_TOOLS/aapt2" dump xmltree "$APK" --file AndroidManifest.xml | grep -F 'vn.waydial.app.MainActivity' || {
        echo "Launcher activity missing"; exit 1;
    }
fi
mkdir -p "$HOME/Downloads"
cp "$APK" "$HOME/Downloads/MotoHUD-Gradle-debug.apk"
sha256sum "$HOME/Downloads/MotoHUD-Gradle-debug.apk"
ls -lh "$HOME/Downloads/MotoHUD-Gradle-debug.apk"
