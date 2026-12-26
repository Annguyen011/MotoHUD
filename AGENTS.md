# MotoHUD coding guide (all AI agents)
This repository is the single source of truth; do not generate versioned project copies or ZIP-based patches for normal development.

## Structure
- android/: Kotlin native application, Gradle. Sources in android/app/src/main/java/vn/motohud/nativeapp/.
- firmware/: ESP32-S3 actual PlatformIO / ESP-IDF project. Target esp32s3_lcd147, LCD portrait 172×320, 16 MB flash, 8 MB PSRAM, AXS5106L touch.
- scripts/: dev.sh (build/install/upload/monitor), prepare_local.py (placeholder config), check_publish.py (preflight).
- docs/: architecture, known issues, AI workflow.
- tests/: host baseline reference fixtures from v3.3. These exercise snapshots, not full current device code. Add tests against real functions when refactoring.

## Rules
1. Read the real files and git state before editing. Firmware from user's Fedora checkout is authoritative; do NOT assume a patch's string anchors or the existence of a function.
2. One focused issue/branch at a time. Describe root cause, uncertainty, files to change, test plan, and risks. Never apply broad regex replacement to unverified code.
3. Keep existing applicationId, BLE service/characteristic UUIDs, binary wire compatibility, portrait layout, SD map support, and screenshot feature unless the issue explicitly changes them.
4. For GATT, serialize Android ATT operations, use callbacks with connection generation checks and bounded timeouts; do not repeatedly request MTU after confirmation; don't use phone reset as a routine solution.
5. Preserve routing/GPS truth: clearly label Demo; no invented roads or position. Don't block render or BLE callback with network or disk operations. Do not claim a GPS fix, route, or hardware test that was not measured.
6. Do not auto flash, erase NVS, reset phone, format SD, change MAC or delete local files. Build/test first; user controls actual upload and install.
7. Never add or reveal credentials, tokens, keystores, private network configuration, log coordinates, sdcard tiles, firmware binaries, SDKs or caches. Use local ignored config; run check_publish.py before first commit. Preserve upstream licenses and attribution.
8. Update docs/KNOWN_ISSUES.md and tests when behavior changes. Report builds/tests actually run, failed tests, and which hardware checks remain. Avoid claiming all errors fixed.
9. Don't force-push or rewrite history. Use normal small commits and a reviewable PR; ask before changing protocol or architecture.
10. User prefers Vietnamese explanations, practical concise workflows, and source edited in place.

## Build/test commands (repo root)
- bash scripts/dev.sh android-build
- bash scripts/dev.sh esp-build
- bash scripts/dev.sh host-tests (reference simulation only)
- bash scripts/dev.sh esp-monitor /dev/ttyACM0 (user action)
- bash scripts/dev.sh esp-upload /dev/ttyACM0 (user action after review)
- bash scripts/dev.sh android-install (user action after review)
