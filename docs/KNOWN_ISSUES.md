# Open issues at import
These are user-reported symptoms, NOT verified fixed.

## BLE / GATT busy
On Android 13, scanner finds NAV-OSM2, connection state CONNECTED, service discovery OK, MTU 247 confirmed. Then Android API returns 201 write request busy, even for a 7-byte clock/test frame. Earlier failures also occurred at GATT connect and MTU timeout. Fedora Bleak connected in previous tests. Don't assume radio hardware is broken or cured. Inspect BleLink.kt and firmware/src/ble/ble_nav.cpp, add bounded instrumentation and review ordering/callback state. Collect Android log and ESP32 serial log for exact attempt. Demo reset needs serial panic/backtrace; never guess the cause.

## v4 DualLink experiment not installed
`prepare_dev.sh` returned:
```
ERROR: Cannot locate disabled-WiFi configuration; do not overwrite custom WiFi setup
```
The patch preflight stopped. The existing real firmware is the baseline; no blind replacement. Next feature branch can implement alternative local Wi-Fi after inspecting actual startup, Wi-Fi mode, BLE co-existence, ownership, PSRAM, and parser, retaining legacy SD/Wi-Fi behavior. Use private local credentials only. No reset phone requirement.

## Map / UI
Reports: ESP32 viewport doesn't match phone; detail appears only nearby; poor readability, stutter, or earlier reset after zoom. Keep actual route geometry, coordinate/heading tests and lookahead. Physical LCD has 172×320 pixels; don't promise HD. Keep native font/contrast and avoid unnecessary SD tile reads.

## Verification
Build Android and ESP32 on Fedora. Then test BLE scan/connection/write, no route, demo, true GPS, repeated reconnect, screenshot, zoom and crash logging. Do not test while driving.
