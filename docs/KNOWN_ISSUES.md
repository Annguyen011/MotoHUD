# Known issues and release gates

## BLE / GATT busy
Android 13 scanner previously found NAV-OSM2, connected, discovered services
and confirmed MTU 247, but returned write error 201 even for a 7-byte test
frame. Fedora Bleak and nRF Connect sometimes worked. The root cause has
not been proven. DualLink contains an authenticated Wi-Fi alternative, but AP startup is
now disabled by default after a hardware regression. It does not repair
Android's Bluetooth stack. Select Bluetooth-only in the current app.
The existing BLE address and UUIDs are retained. No phone reset required
for normal retry/fallback.

## BLE / connection establishment
After the AP crash hotfix, hardware telemetry reached about 470 seconds
with internal free heap 58,054 B and largest DMA block 30,720 B, with
no observed reboot. A separate Android trace still reported connectable
NAV-OSM2 advertisements at -74 to -76 dBm but no successful GATT
connection-state callback in three attempts. This is earlier than
service discovery, MTU or ATT writes. A visible advertisement alone
does not establish that the connection request reached the peripheral.

Android 4.1.1 releases each obsolete GATT client before retry, uses only
current connectable advertisements for initiation, prefers explicit
LE 1M for the first and last direct attempts, and waits 3/5 seconds
after failure. It never uses a cached MAC to initiate a blind attempt
or uses background autoConnect as a foreground retry. Android scan
throttling is reported separately. The new log includes observed RSSI,
advertisement age and whether connectGatt returned a client. A client
object is not a successful connection; readiness still requires the
existing acknowledged GATT write probe.

Firmware is intentionally unchanged in this patch. Rebuild the APK
first without reflashing the stable board. If the handshake still times
out, capture MotoHUD diagnostics and serial output during the same
attempt with other BLE clients disconnected. Look for
`[nav] GATTS CONNECT`, `[nav] GATTS DISCONNECT reason=` and
`GAP ADV_START`. If there is no connect event, compare with a single
independent BLE client, disconnecting it before retesting MotoHUD.
Do not reset/erase either device as routine troubleshooting. These
changes reduce stale-client and blind-retry risks; no RF/controller
root cause or hardware improvement is yet proven.

## DualLink implementation
The previously distributed v4 patch failed before installation because a
startup anchor was not present. The current implementation edits actual
repository files. Build APK and firmware together with the same private
pairing config if testing the optional AP. AP is disabled in normal builds.
On the real LCD147 with commit 6d89c86, AP startup at about 17.9 s produced
`wifi:alloc eb len=752 type=4 fail`, then LoadProhibited in
`ieee80211_hostap_attach`, repeatedly rebooting the device. This is
consistent with internal/driver buffer pressure, but the precise allocator
failure has not been measured. The previous `sram` heartbeat incorrectly
included non-internal heap; it is replaced by internal 8-bit free bytes
and largest internal DMA block. Normal builds never launch the AP task.
Advanced experimental builds require an explicit compiler definition
`MOTOHUD_ENABLE_EXPERIMENTAL_AP=1` and a provisional internal/DMA budget
gate (96 KiB total internal free and a 24 KiB largest DMA block); these
limits do not guarantee driver stability. Do not enable for daily use
before board-specific tests. The phone may have to approve Android's local network request. Mobile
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
- First confirm BLE-only firmware boots without reset for at least 10 min,
  then test BLE scan/connect/write and bounded retry, plus screenshot.
- Separately profile internal/DMA heap before enabling experimental AP.
  Test Wi-Fi direct and automatic fallback only on a controlled bench,
  including phone Internet, reconnect and one active transport.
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
