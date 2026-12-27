#!/bin/bash
set -euo pipefail

android_root=$(cd "$(dirname "$0")" && pwd)
sdk_dir=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-"$HOME/Android/Sdk"}}
jdk_dir=${MOTOHUD_JAVA_HOME:-${JAVA_HOME:-"$HOME/esp/jdk21"}}
[[ -x "$jdk_dir/bin/javac" ]] || { echo "Set MOTOHUD_JAVA_HOME or JAVA_HOME to JDK 21."; exit 1; }
platform_jar=""
for api in 34 36 35; do
    if [[ -f "$sdk_dir/platforms/android-$api/android.jar" ]]; then
        platform_jar="$sdk_dir/platforms/android-$api/android.jar"
        platform_dir="$sdk_dir/platforms/android-$api"
        break
    fi
done
[[ -n "$platform_jar" ]] || { echo "Android SDK platform 34 or newer is required."; exit 1; }
tools_dir=""
for v in 34.0.0 36.0.0 35.0.0 36.0.1; do
    candidate="$sdk_dir/build-tools/$v"
    if [[ -x "$candidate/aapt2" && -x "$candidate/aidl" && -x "$candidate/apksigner" && -x "$candidate/zipalign" ]]; then
        tools_dir="$candidate"; break
    fi
done
[[ -n "$tools_dir" ]] || { echo "Install Android SDK Build Tools 34/35/36."; exit 1; }
python3 "$android_root/../scripts/prepare_local.py" --android
versions="$android_root/.build"
source_root="$android_root/app/src/main"

mkdir -p "$versions"
staging=$(mktemp -d "$versions/package.XXXXXX")
trap 'rm -rf "$staging"' EXIT
mkdir -p "$staging/classes" "$staging/dex"

"$tools_dir/aapt2" compile --dir "$source_root/res" -o "$staging/resources.zip"
"$tools_dir/aapt2" link -I "$platform_jar" --manifest "$source_root/AndroidManifest.xml" \
    -o "$staging/unsigned.apk" "$staging/resources.zip"

# Use the same Android TLS provider as the Gradle variant.
aar="$versions/conscrypt-android-2.10.0.aar"
digest=ac0f6c1b6ae6625603b8f68bb1dd5b9120115d97f2428e98679bf97c3e520551
if [[ ! -s "$aar" || "$(sha256sum <"$aar" | cut -d' ' -f1)" != "$digest" ]]; then
    curl -fLsS --retry 2 "https://repo.maven.apache.org/maven2/org/conscrypt/conscrypt-android/2.10.0/conscrypt-android-2.10.0.aar" -o "$staging/tls.aar"
    echo "$digest  $staging/tls.aar" | sha256sum -c -
    mv "$staging/tls.aar" "$aar"
fi
(
    cd "$staging"
    unzip -q "$aar" classes.jar 'jni/*/*.so'
    mv classes.jar tls.jar
    mv jni lib
    zip -q unsigned.apk lib/*/*.so
)
for file in "$source_root/aidl/com/wazemod/api/"*.aidl; do
    "$tools_dir/aidl" "-p$platform_dir/framework.aidl" "-I$source_root/aidl" "-o$staging/generated" "$file"
done
"$jdk_dir/bin/javac" --release 8 -classpath "$platform_jar:$staging/tls.jar" -d "$staging/classes" \
    "$source_root/java/vn/waydial/app/"*.java "$staging/generated/com/wazemod/api/"*.java
"$jdk_dir/bin/jar" cf "$staging/classes.jar" -C "$staging/classes" .
r8_jar="$versions/r8-8.10.24.jar"
if [[ ! -s "$r8_jar" ]]; then
    curl -fLsS 'https://dl.google.com/dl/android/maven2/com/android/tools/r8/8.10.24/r8-8.10.24.jar' \
        -o "$staging/r8.jar"
    mv "$staging/r8.jar" "$r8_jar"
fi
"$jdk_dir/bin/java" -cp "$r8_jar" com.android.tools.r8.D8 --min-api 26 --lib "$platform_jar" \
    --output "$staging/dex" "$staging/classes.jar" "$staging/tls.jar"
zip -jq "$staging/unsigned.apk" "$staging/dex/classes.dex"
"$tools_dir/zipalign" -p -f 4 "$staging/unsigned.apk" "$staging/aligned.apk"

keystore="$versions/debug.keystore"
if [[ ! -f "$keystore" ]]; then
    "$jdk_dir/bin/keytool" -genkeypair -keystore "$keystore" -storepass android \
        -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
        -validity 10000 -dname 'CN=WayDial Android Debug,O=Android,C=US' >/dev/null
fi
JAVA_HOME="$jdk_dir" "$tools_dir/apksigner" sign --ks "$keystore" --ks-pass pass:android \
    --out "$staging/WayDial-LCD147-debug.apk" "$staging/aligned.apk"
JAVA_HOME="$jdk_dir" "$tools_dir/apksigner" verify --verbose "$staging/WayDial-LCD147-debug.apk"
mv "$staging/WayDial-LCD147-debug.apk" "$android_root/WayDial-LCD147-debug.apk"
printf '%s\n' "$android_root/WayDial-LCD147-debug.apk"
