# Known issues and release gates

## BLE / GATT busy
Android 13 scanner previously found NAV-OSM2, connected, discovered services
and confirmed MTU 247, but returned write error 201 even for a 7-byte test
frame. Fedora Bleak and nRF Connect sometimes worked. The root cause has
not been proven. DualLink now offers authenticated local Wi-Fi as an
alternative; it does not claim to repair Android's Bluetooth stack.
Keep BLE as a low-power option; use Wi-Fi direct if BLE cannot transmit.
The existing BLE address and UUIDs are retained. No phone reset required
for normal retry/fallback.

## DualLink implementation
The previously distributed v4 patch failed before installation because a
startup anchor was not present. The current implementation edits actual
repository files. Build APK and firmware together with the same private
pairing config. AP starts after roughly 12 s if BLE has no recent writes.
The phone may have to approve Android's local network request. Mobile
data or another usable default internet network is needed for online map
and route services. Some OEMs may route traffic differently; test on the
target phone. The Wi-Fi task has additional RAM and power cost. AP is
not a replacement for Internet and is not a hotspot router.

## Map / UI
Real road geometry is still vector-only on ESP32, not a phone screenshot.
A local Wi-Fi scene can contain up to 160 road segments (BLE MTU 247:
25 segments). Current GPS and actual upcoming route points drive the
tile/segment prioritization. Two-pass road casings and a high-contrast
route retain the original portrait design. Missing or stale coverage
is explicitly shown. Dense areas can still exceed the segment budget;
buildings, water, parks and street labels are not rasterized on ESP32
in this branch. The physical 172×320 LCD cannot display phone resolution.
MapLibre on Android remains a GPU vector map, with direct pin/camera search
and a map expansion control. Online route/search providers are prototypes,
not guaranteed commercial navigation or motorcycle routing services.

## Release verification (not yet performed on device)
- Build Android (including JUnit) and ESP32 with the pinned toolchains.
- Test BLE scan/connect/write and bounded retry. Select Wi-Fi direct; then
  test automatic fallback following a BLE failure. Check phone Internet,
  reconnect, one active transport, no NVS erase, and screenshot on both.
- Test route and road coverage 900 m, 400 m, 100 m before real turns and
  during demo. Verify current position, direction, route and destination.
- Test >10 minutes with serial logging, measure FPS, free internal heap,
  stack high-water mark, and check resets including screenshot and zoom.
- Test search/pins, app lifecycle, offline SD mode, day/night, and errors.
- Do not test while driving. Collect panic/backtrace if ESP32 resets.

Host tests in this branch include actual TCP framing and Wi-Fi session code
with mocks; they do NOT exercise the radio, screen, or hardware. Kotlin tests
are included and must be run on Fedora; the local review environment lacks
the Android SDK and PlatformIO toolchain.
