#!/usr/bin/env bash
# Read-only capability check of the documented Waze Mod Data API.
set -euo pipefail
export PATH="$HOME/Android/Sdk/platform-tools:$PATH"
command -v adb >/dev/null || { echo "ADB missing"; exit 1; }
adb get-state >/dev/null
echo "===== WAZE PACKAGES ====="
for package in com.waze com.chisadin.wazemod; do
    echo "$package"
    if adb shell pm path "$package" | grep -q '^package:'; then
        adb shell dumpsys package "$package" | grep -m 2 -E 'versionName=|versionCode=' || true
    else
        echo "Not installed / not visible to ADB"
    fi
done
echo "===== WAZE DATA API SERVICE ====="
adb shell cmd package query-services --brief --components -a com.wazemod.api.action.BIND
echo "===== WAZE ACCESS ACTIVITY ====="
adb shell cmd package query-activities --brief --components -a com.wazemod.api.action.REQUEST_ACCESS
echo "Both actions must resolve to the same Waze Mod package."
