#!/usr/bin/env bash
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"
python3 -m unittest discover -s tests -v
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
java_dir="${MOTOHUD_JAVA_HOME:-${JAVA_HOME:-$HOME/esp/jdk21}}"
if [[ -x "$java_dir/bin/javac" ]]; then export PATH="$java_dir/bin:$PATH"; fi
javac -d "$tmp" android/app/src/main/java/vn/waydial/app/NavPacket.java android/app/src/main/java/vn/waydial/app/DemoTrack.java tests/NavPacketTest.java android/app/src/main/java/vn/waydial/app/BlePolicy.java tests/BlePolicyTest.java android/app/src/main/java/vn/waydial/app/WazeHosts.java tests/WazeHostsTest.java
java -cp "$tmp" vn.waydial.app.NavPacketTest
java -cp "$tmp" vn.waydial.app.BlePolicyTest
java -cp "$tmp" vn.waydial.app.WazeHostsTest
src=android/app/src/main/java/vn/waydial/app
javac -source 8 -target 8 -cp "$tmp" -d "$tmp" "$src"/{NavEngine,DriveRoute,Campus,PlaceSearch,RouteTls,MapsDirections}.java tests/DriveRouteTest.java
java -cp "$tmp" vn.waydial.app.DriveRouteTest
