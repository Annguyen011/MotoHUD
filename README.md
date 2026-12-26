# MotoHUD
One repository, two projects: Android Kotlin and ESP32 C++/ESP-IDF. Read docs/KNOWN_ISSUES.md for release gates and remaining issues.

## Open and build
On Fedora open this directory or MotoHUD.code-workspace with VS Code. Terminal → Run Task includes build Android / build ESP32 / flash / install / monitor. The tasks use scripts/dev.sh and relative project paths. The entire repo is visible to coding AI. PlatformIO's own extension may require opening firmware/ separately; workspace tasks work without that extension.

Requirements: JDK21 at ~/esp/jdk21 (or env MOTOHUD_JAVA_HOME), Android SDK 36 at ~/Android/Sdk (or env ANDROID_HOME), PlatformIO Core (existing ~/.platformio/penv), JDK/SDK/PlatformIO not stored in Git. The importer copies the existing Gradle wrapper, so NavBridge isn't needed for subsequent builds.

- bash scripts/dev.sh android-build → ~/Downloads/MotoHUD-debug.apk
- bash scripts/dev.sh esp-build → build without flashing
- bash scripts/dev.sh host-tests → C++ reference simulations plus current TCP transport tests, not proof of live firmware
- bash scripts/dev.sh esp-upload /dev/ttyACM0 → manually flash after build/review
- bash scripts/dev.sh android-install → USB debugging and ADB authorization required
- bash scripts/dev.sh esp-monitor /dev/ttyACM0 → close before upload

## Private configuration
No passwords or keys in Git. Original copied secrets.h stays local and ignored. Fresh clones generate an empty local header if referenced. Both build commands also generate or reuse one local pairing in ~/esp/motohud_wifi_pairing.json; the matching private ESP access-point header and APK asset are ignored by Git. Build both sides on the same machine with the same config. Do not commit local credentials or logs, and do not send private map coordinates or keys. Preserve upstream licenses and attribution. Check for additional secrets in source before publishing.

## Connect and navigate (preview)
1. Build both targets, flash ESP32 and install the new APK. If only applying the boot-loop hotfix, rebuild/flash ESP32; the existing APK can stay installed.
2. In the Android app choose Kết nối ESP → Chỉ Bluetooth (BLE). Scan/pick NAV-OSM2. The Wi-Fi AP experiment is disabled by default following a real-device crash (see docs/KNOWN_ISSUES.md); do not select Wi-Fi or automatic fallback for the hotfix.
3. Search a location. The first result is pinned immediately; choose another using Kết quả. Tap Chỉ đường then Bắt đầu. The map can expand while keeping driving instructions visible.
4. Use Demo and Chụp ESP32 to verify while stationary. No actual road navigation until device tests pass.

The ESP32 uses real road vectors, not the phone's HD map image. See
[WayDial reference](docs/third-party/WayDial.md) and [release gates](docs/KNOWN_ISSUES.md).

## Publish
`gh auth login` on your own machine. Review source and licenses. `bash scripts/publish_github.sh` runs a limited secret/size check, stages files and asks you to type PUBLISH before committing and pushing to a new PRIVATE repo named MotoHUD. If the repo or remote already exists, stop and use normal Git workflow after checking the remote. The script does not make repository public or overwrite a remote. Verify GitHub has both android/ and firmware/.
 
## Development
Read AGENTS.md. Work on feature branches, review diffs, run relevant tests, make small commits. See docs/AI_WORKFLOW.md for prompts and collaboration. 
 
## Cleanup
`python3 scripts/archive_legacy.py` previews known old MotoHUD version directories. After building and testing new repo and verifying its GitHub copy, `python3 scripts/archive_legacy.py --apply` moves those old directories into ~/MotoHUD-archive, asks for confirmation, does not permanently delete. SDKs, SD maps, original ESP32_OSM_NAV, NavBridge and backups are untouched. Archive move alone does not free disk space; inspect files and use Trash later if appropriate.
