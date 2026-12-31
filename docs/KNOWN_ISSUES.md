## Android 0.20 & LCD147 0.8.4 • Refined Settings Hub, Per-Screen Live Mirror & BLE MicroSD Screenshot Gallery

- **Per-Screen ESP32-S3 Settings Studio & 2-Way Real-Time Live Screen Mirror (`bluetooth.rs`, `WayDialBle.java`, `HudPreviewCard.java`, `MainActivity.java`):**
  - Zero new GATT UUIDs (`GATT_REVISION = 4` unchanged). When the user swipes/taps between screens on the ESP32-S3 touchscreen (`HudInput::Swiped(view)`), firmware pushes a 2-byte `[0x52, view]` notification on the existing `TAPS` characteristic (`9e4d000c-4c6b-4f74-901a-e9bb870d2fc2`, `view = 0..5`) so the Android app immediately tracks and mirrors the active ESP32 screen in real time.
  - Writing `Message::Prefs`, `Message::Custom`, `Message::Dial`, or `Message::View` over `EXTRAS` (`9e4d000b`) wakes the ESP32-S3 out of sleep and extends parked preview hold to `20 s` so live setting changes from Android appear on the display immediately.
  - Android Settings → **Tùy biến ESP32-S3** now renders a live 1:1 `172×320` 6-screen `HudPreviewCard` mirror (`0=Bản đồ`, `1=Chỉ dẫn`, `2=Xe 3D`, `3=Đồng hồ` 4 styles, `4=Thời tiết`, `5=Nhạc`) paired with a 6-screen selector and per-screen tailored controls (speed gauge/warning/unit/pulse/clock bar for driving views; 3D vehicle selector for Bike view; 4 portrait clock styles & Rider Tag for Clock view; Weather/Music quick sync actions). Physical 2-way swipe sync and 20 s wake hold still require on-device verification.
- **Unified Lucian Labs Visual Design System (`firmware/src/custom.rs`, `HudPreviewCard.java`, `MainActivity.java`):**
  - Applied the `lucianlabs.dev` Day/Night token palette across both Android (`#131621` / `#FFFFFF` paper, `#1F2533` / `#F4F7FC` soft surfaces, `#303648` / `#E2E6ED` 1 px hairline rules, `#214DF2` cobalt primary, `#202C4A` panel, `#D7FA68` signature lime brand mark, `12 dp` / `20 dp` radii, and tactile `110 ms / 150 ms` spring press micro-interactions) and ESP32-S3 Theme 0 (`Lucian Labs` RGB565 exact palette matching Android 1:1). On-device visual legibility under direct sunlight/night riding remains to be verified on hardware.

- **BLE MicroSD Photo Gallery (opcode `13` on `EXTRAS 9e4d000b`, chunked replies `0x60`/`0x61`/`0x62` on `TAPS 9e4d000c`):** Zero new GATT UUIDs (`GATT_REVISION = 4` unchanged) and no Wi-Fi AP. Allows listing up to 40 newest `.bmp` screenshots + MicroSD stats (`mb`, `odo`, `oil`, `trips`, `best`, `faces`), triggering a remote live capture from the phone, downloading screenshots as zlib-compressed `172×320` RGB565 frames over BLE (~8–25 KB), caching decoded PNG thumbnails on the phone, saving to `Pictures/MotoHUD` via `MediaStore` (API 29+) or app-scoped external pictures (API 28), and deleting individual confirmed `.bmp` files under `/sdcard/motohud/shots/` (strict ASCII filename allowlist preventing path traversal; never formats SD or touches `stats.json`/`trips/`).
- **ESP32-S3 SDMMC native VFS mount, direct POSIX I/O, low-stack zlib encoder & BLE DLE chunking fix:**
  - Bypassed an upstream bug in `esp-idf-svc 0.54.2` (`Fatfs::drive_path_from(0)` passed `[0, 0]` (`""`) instead of `"0:"` to VFS FatFs and `MountedFatfs::mount` ignored the `f_mount` return code). `firmware/src/sdcard.rs` now calls ESP-IDF's `esp_vfs_fat_sdmmc_mount` / `esp_vfs_fat_sdcard_unmount` directly on verified LCD147 pins (`CLK=16, CMD=15, D0=17, D1=18, D2=13, D3=14`, `format_if_mount_failed: false`) with 4-bit 20/10 MHz → 1-bit 20/10 MHz fallback, a 512-byte pure-8.3 write probe (`probe.tmp`), direct ESP-IDF `sys::mkdir`/`sys::open`/`sys::write`/`sys::read`/`sys::opendir` POSIX VFS calls (avoiding `std::fs::create_dir_all` recursion quirks), automatic `/sdcard/shotXXXX.bmp` root fallback if `/sdcard/motohud/shots` cannot be created, 4 KB internal DMA SRAM bounce buffer, and automatic 3 s rate-limited remount retries.
  - Replaced `miniz_oxide::deflate::compress_to_vec_zlib` in `firmware/src/trip.rs` (`CompressorOxide` allocated ~150 KB inline on the stack, overflowing the 16 KB `sd-worker` stack and crashing/rebooting ESP32 on every screenshot capture or BLE download) with a pure-Rust RFC 1950/1951 low-stack Fixed-Huffman LZ77 zlib encoder (`compress_zlib_low_stack`, < 1 KB stack, 16 KB heap hash table), bumped `sd-worker` stack to 24 KB, and capped BLE `TAPS` screenshot chunks at 244 bytes (single BLE 4.2 DLE PDU) with 12 ms pacing for reliable delivery on Android 9.
- **ESP32-S3 Battery-Saving Sleep Mode & Double-Tap Wake (`touch.rs`, `bluetooth.rs`, `main.rs`, `portrait.rs`):**
  - Turns off PWM backlight (`GPIO46 = 0`), puts JD9853/ST7789 panel into hardware sleep (`display.sleep()` = `DISPOFF` + `SLPIN`), halts display rendering/SPI DMA (`80 ms` idle loop), and throttles AXS5106L I2C polling (`42 ms` idle → `10 ms` after tap 1) while keeping BLE paired/alive with zero reconnect penalty.
  - Enter sleep manually in 1 tap from Control Center Page 0 (`TRẠNG THÁI` → `Ngủ`), or automatically after idle parked timeout (`60s` default; cycle `60s / 2p / Tắt / 30s` on Control Center Page 3 `HỆ THỐNG · PRO`, persisted in NVS `sleep_s`).
  - Wake anytime by **double-tapping anywhere on the ESP32 touchscreen** (`DoubleTapWake`: 2 taps within `40..=650 ms` and `<= 76` logical px; single taps and swipes while asleep are ignored, and a `450 ms` post-wake guard prevents accidental dial/button triggers). Also auto-wakes on active navigation, riding `>= 6 km/h`, BLE pairing passkey, OTA, or remote screenshot capture.
- **Refined Settings Hub (`MainActivity.java`):** Reorganized the Android `Cài đặt` tab into a compact hub with tinted icon navigation rows and live subtitles drilling into 4 animated sub-pages (`Tùy biến ESP32-S3` with live miniature `HudPreviewCard`, `Thẻ nhớ ESP32-S3` 2-column photo gallery + lightbox viewer, `Tiện ích HUD`, and `Nâng cao & Bảo trì`) plus `Phòng Demo & Lái thử`.
- **Verification scope:** Host tests (80 Rust lib unit tests including `DoubleTapWake` double-tap/bounce/distance/timeout logic, filename allowlist, BMP→zlib RGB565 compression, low-stack RFC 1950/1951 zlib roundtrip across edge/entropy cases, and BLE chunk encoding; 4 Java suites including `NavPacket.sdRequest`, `BleChunkAssembler`, and `decodeZlibRgb565ToArgb`; 13 Python packaging/security tests), release ESP32-S3 Xtensa firmware build (`3,308,624 / 4,194,304 bytes`, `78.88%`), and signed debug APK build (`verify_apk.py`) all passed on host. Physical BLE screenshot capture/download via direct POSIX VFS I/O, root `/sdcard/` fallback, JD9853 `SLPIN`/`SLPOUT` display sleep, battery draw, and AXS5106L double-tap wake remain to be verified on device.

## Android 0.19 & LCD147 0.8.3 • Hyper-Speed Engine & ESP32 Pro Customizer

- **Android networking & map speed:** Preserved HTTP/1.1 TLS keep-alive sockets across `DriveApi`, `MapSource`, and `Extras` (avoiding per-request `disconnect()` on healthy HTTP 200 responses), cached the OpenFreeMap tile URL template in `SharedPreferences` (6 h TTL) + background DNS pre-warmup on service start, added a 64-entry 5-minute LRU search cache + 150 ms live autocomplete debounce + instant 0 ms local `Nhà` / `Công ty` / recent matching, pre-indexed `MapTile` shape kind slices, expanded `PhoneMap` to 4 workers / 36-tile LRU / 1-ring neighbor prefetch, and added a 1-tap **OLED Dark / Light** phone map palette toggle (`MapPreview.PALETTE_DARK`).
- **Dual-engine route racing (`DriveApi.raceRoutes`):** Motorcycle/Valhalla routes launch Valhalla immediately and start a hedged OSRM/OSM DE backup after 700 ms; if Valhalla fails or stalls past 1.9 s, the backup route returns immediately labeled with its actual server (`OSRM` / `OSM DE`, clearly distinguishing non-Valhalla car fallback).
- **ESP32-S3 Pro Customizer (`firmware/src/custom.rs`, Extras opcode `12`):** Keeps all upstream WayDial GATT UUIDs and `GATT_REVISION = 4` unchanged. Adds 6 OLED color themes (`Emerald Pro`, `Cyber Neon`, `Ducati Corsa`, `Porsche Amber`, `Ice Titanium`, `Stealth Ghost`), 4 native 172×320 portrait clock styles (`Số lớn Pro`, `Tua máy Moto`, `Tối giản Ultra`, `Thể thao ODO`), 3 speed-bar gauge styles (`16 vạch Sport`, `Thanh Neon`, `Tối giản`), `km/h`/`mph` toggle, personal speed alert ceiling, overspeed edge pulse toggle, 24-byte UTF-8 rider tag, real-time 0–60 km/h sprint timer (real PRs isolated from `DEMO` packets), and a 4th swipe-down Control Center page (`TÙY BIẾN · PRO`) editable directly on the ESP32 touchscreen and live-synced to NVS via the Android Customizer Studio.
- **Firmware build cache (`firmware/build-ble.sh`):** Prefers persistent `~/.cache/waydial-esp-build` over `/tmp` tmpfs when `$HOME` contains no spaces, preventing small `/tmp` RAM-disk exhaustion during ESP-IDF builds.
- **Verification scope:** Host tests (79 Rust lib unit tests + 4 Java suites + 13 Python packaging/security tests), release ESP32-S3 Xtensa firmware build (`3,278,320 / 4,194,304 bytes`, `78.16%`), and signed debug APK build (`verify_apk.py`) all passed on host. Live on-device Android runtime, BLE opcode 12 sync, OLED dark map legibility, 4-page AXS5106L touch zones, and real-road 0–60 km/h timing still require physical phone & board verification.

## Android 0.18 • navigation reliability (firmware unchanged)

- A fresh coarse location can load a route. Voice, progress and native HUD turn instructions wait for a fresh fix with reported accuracy ≤35 m. A timeout or implausible jump pauses maneuvers and leaves the route available for inspection. No simulated progress.
- Motorcycle mode requires Valhalla motorcycle routing. A provider error offers a retry, never a silent switch to car routing. Avoidance is a preference, not a guarantee. Select the profile before starting.
- The phone's miniature HUD now draws the same simplified local route shape prepared for BLE. It is not a mirrored LCD or proof of map delivery. Check the transfer status for the basemap.
- GPS projection limits forward jumps using elapsed sample time, speed and uncertainty. This heuristic can still pick a nearby road, especially after signal loss. At a road endpoint more than 60 m from the pin the voice reports the remaining straight-line gap.
- Host checks: scripts/test-host.sh and a separate tests/RouteTimingTest.java parser test with Android-compatible org.json. No physical testing implied.
- Device checklist while stationary or with a passenger: verify initial GPS acquisition, signal loss/recovery, route recalculation, a close parallel return leg, muted voice, and BLE basic/full map modes. Verify the phone and LCD together before relying on the ride UI.

## Background native routing, ESP32 map sync & GuideInfo

- MotoHUD keeps routing, GPS tracking, and OpenFreeMap patch streaming entirely inside the app's foreground `NavigationService` (Google Maps handoff and notification-bridge code removed).
- `NavigationService` now holds `PARTIAL_WAKE_LOCK` during active navigation, GPS wait, and connected moving map sessions, triggers immediate `tick` updates on GPS arrival, and runs at a `250 ms` active tick interval (`DRIVE_TICK_MS`) when the HUD is connected so map patches, pose updates (`NavPacket.withPose`), and route recalculations stay synchronized in the background even when the screen is off.
- `MainActivity` surfaces an ESP32 map readiness badge (`Bản đồ ESP32` / `BLE cơ bản`) and a 1-tap **"Bật bản đồ ESP32"** action when `basicMode()` is active, plus the battery-optimization exemption prompt on Android 8–15 (including Android 9 / API 28).
- Extras type `10` (`GuideInfo`, `source = 2` for native MotoHUD routes) continues to send detail turn (`1..20`), scrolling Vietnamese street name, and ETA footer to LCD147 over `9e4d000b`.
- Portrait LCD147 map rendering (`draw_portrait_map`) trims passed route segments behind the rider chevron, and ESP32 seeds its standalone clock on boot from `max(NVS saved clock_s, build local epoch UTC+7)` so date/time works immediately without BLE (ESP32-S3 has no coin-cell RTC, so a cold power loss resumes from the last saved/build time until BLE syncs exact time).
- Added motorcycle routing (Valhalla `motorcycle` costing with avoid-highways/tolls option without automatic car fallback as of 0.18), route corridor tile prefetching (up to 256 cached disk tiles) + speed-adaptive map lead, Vietnamese `TextToSpeech` voice guidance (`VoiceCoach`), Extras type `11` (`Prefs`: Rain Lock touch lock + Auto Day/Night Brightness persisted in NVS), and native 1:1 `172×320` renderers for Digital Clock, Weather, and Music.
- Host tests verify `NavPacket.guideInfo`, firmware `Message::Guide` & `Message::Prefs` decoding, and `Portrait` continuous street scrolling + ETA footer. Live on-road motorcycle routing, Vietnamese TTS audio routing over Bluetooth intercoms, Rain Lock, Auto Brightness, and ESP32 LCD147 map rendering still require physical device testing.

## Android 0.17 and LCD147 destination marquee

- Supersedes 0.16. Search, preview and navigation stay inside MotoHUD. No Google Maps handoff. The online OSRM and optional Valhalla car profiles still require network access. For a TLS failure during search, routing or tile fetch the app retries once with Conscrypt Android 2.10.0 (Apache 2.0, https://github.com/google/conscrypt), retaining system trust checks and hostname verification. No cleartext fallback. The SDK build verifies the Maven Central AAR digest before packaging its native libraries.
- Update both ends. Type 7 destination labels now use up to min(MTU - 7, 240) UTF-8 bytes. Older firmware rejects labels above 60 bytes. Very long labels or a small negotiated MTU can still truncate the end. On LCD147 the destination scrolls left after 900 ms, pauses at the end for 1300 ms, then repeats. Label changes restart the animation. Scroll windows clip glyphs and redraw while text overflows even with no active navigation.
- Device checks pending. Try a long Vietnamese campus label with and without GPS, a short name, Wi-Fi and cellular routing, and a full drive including BLE reconnection. Mock interface compilation and host tests do not verify the real Android and ESP-IDF builds or server availability.

## Android 0.16 – Direct directions

- Tap Google Maps after choosing a destination, or enter a name/address in search and tap Chỉ đường bằng Google Maps. The latter works even when local geocoding fails. This is an explicit handoff to Google Maps, then the system HTTPS handler if the app is unavailable. A link can be copied manually if neither opens.
- A selected pin sends the destination to Google. A manual origin is included for route preview only. Otherwise Maps uses its own location permissions. The driving profile is for cars. Maps calculates and displays the trip on the phone, with no turn feed to the ESP32. Đi với HUD retains native navigation with verified HTTPS. Handoff pauses pending native guidance and retains the selected pin in memory.
- Test on Android with and without Maps installed, location denied, manual origin, returning from Maps, and while a routing request is in flight. Host tests only check link generation. Device and live routing remain unverified.

## Android 0.15.0 – TLS and alternative routing

- Android 8–13 uses the system CA store plus six public Mozilla CA roots from Debian ca-certificates (ISRG X1/X2, GTS R1/R4 and Sectigo public server E46/R46) only for the three exact HTTPS route hosts. Android 14+ retains system trust. Review root removals when updating. Certificate, hostname and date checks stay enabled. No private keys or user CAs. The old generic TLS message did not establish a clock error.
- On failed preview choose **Thử Valhalla**, or after a failed trip start choose **Chọn dịch vụ**, then **Dùng Valhalla**. This explicitly opts the current trip into the FOSSGIS Valhalla demo API (auto profile, OSRM output, GeoJSON steps). Origin and goal go to valhalla1.openstreetmap.de during preview, navigation and recalculation. Cancelling the trip resets selection. The two engines may share infrastructure and public services have no uptime guarantee.
- Test on the device with Wi-Fi and mobile data separately. Report only the short TLS error and provider. No phone, board, live trip or signed APK was tested in this environment.

## MotoHUD Android 0.14.0 – GPS acquisition and route start

- After selecting a destination, use **Chọn điểm đi** to search for a starting point and preview a driving route without GPS. Choosing this action pauses pending auto-start. **Đi đến đây** always uses the current phone position. A manually chosen point never substitutes for a GPS sample on the HUD.
- While waiting, show the reported accuracy, satellite count when available and location settings shortcut. Listen for GPS/network/fused fixes with a 500 ms minimum interval. A precise fix up to 2 s behind a coarse sample can win. A new sample within 150 m can trigger a missing preview, while actual guidance requires a fresh fix within 35 m. After 60 s, retry explicitly. Nearby device permission is only needed for HUD functions on Android 12+.
- Corrected malformed OSRM bearing syntax. Retry without heading on rejected bearings and use a separate heading-free backup. Both route preview and active route requests have a 16 s UI deadline with 2.8/4.5 s connect/read limits per attempt. Preview and live routing send both endpoints to the public car routing services listed below.
- On-device checks still needed on OPPO Android 9 and Android 13. Test selecting a destination indoors before the first fix, manual start, cancellation and outdoor acquisition. Confirm that no simulated turn is sent during GPS wait. No ESP firmware change.

## MotoHUD 0.13 / search & routing redesign

- Search now runs locally first (persistent 12-item history in SharedPreferences, coordinate and Google Maps link parsing, exact VKU campus aliases), with debounced Photon live suggestions (420 ms, Photon only, cancellable HTTP connections). Location bias defaults on when a recent or GPS location is available (rounded to 0.01 deg) and can be toggled off. Queries like "Cà phê gần VKU" still search Photon biased around VKU instead of returning only the campus centroid.
- Explicit search ("Tìm") or category chips (Trạm xăng, Cà phê, Sửa xe, Nhà thuốc, Bãi đỗ xe, Bệnh viện, ATM) search Photon with tight local bias and fall back to Nominatim (rate-limited >= 1.1 s, explicit submit only, never live autocomplete) when Photon fails or returns insufficient matches. Results are re-ranked by Vietnamese diacritic-insensitive text match + proximity and deduplicated within 40 m.
- Routing requests `alternatives=true` and optional `bearings=<deg>,60;` when moving >= 2.5 m/s (retrying without bearing on `NoSegment`), and automatically fails over between `router.project-osrm.org` and `routing.openstreetmap.de/routed-car` with bounded 4.5 s/6.5 s per-attempt timeouts and a 16 s deadline. Both public endpoints use car profiles and may receive the trip origin and destination during routing/failover. Neither guarantees uptime or motorcycle restrictions.
- Selecting a destination prefetches route preview(s) from the best recent/GPS origin (marked as estimated when not a fresh <=35 m fix) and renders full-precision route polylines, alternative route pills, snap connectors when off-road, and a fit-route button on the phone map. Tapping "Đi đến đây" adopts the matching preview instantly when a fresh <=35 m fix agrees with its start. Off-route detection uses heading-aware segment matching and requires movement or sustained high-accuracy drift before recalculating, while keeping the last route dimmed on the phone (never sending stale turns to the HUD).
- Host tests verify pure-Java search parsing, normalization, ranking/deduplication, URL construction, heading-aware matching, secondary maneuver hints, ETA interpolation, and snap warnings using synthetic coordinates only. Android build, live Photon/Nominatim/OSRM/OSM DE behavior, OPPO Android 9 runtime, GPS handover, and BLE HUD interoperability remain unverified on hardware until tested on device.

## MotoHUD 0.13 / LCD147 0.8

- OSRM requests use fixed decimal longitude,latitude. The app separates HTTP, DNS, TLS, timeout, no segment and no route errors. On failure choose the alternative server in the retry dialog. This sends the same location and destination to routing.openstreetmap.de for this trip. Both public endpoints use car profiles and can share infrastructure. Neither guarantees availability. No real coordinates in test requests.
- Select a driving mode in Settings for an explicit demo prompt when idle. Tap the bottom edge of the parked clock to open the 2×3 HUD launcher. Driving selections preview for 10 s then return to clock when parked. Active navigation takes priority. Weather and music still require their data sources.
- In full BLE guidance the phone follows the same transmitted 448 m patch and course as the HUD. Phone view is top-down and HUD perspective. Outside the patch the phone uses the normal browsing map. The HUD reports decode via TAPS [0x51,id,ok]. With no observed decode support a 1.8 s legacy fallback applies. A missing or negative confirmation on a supporting connection permits one resend. Basic mode cannot share textures.
- Check RSSI, BLE status, repeated turns, Wi-Fi handoff, the six touch cells and outdoor routing before use. Host tests do not verify radio, server availability or physical orientation.

## MotoHUD 0.12.0 / LCD147 0.7.0

- GPS, network and fused providers are registered independently where available. Start requires a fix at most 5 seconds old within 35 m. GPS wait ends after 30 s. OSRM has a 20 s deadline with late result rejection. Failed network requests can retry on validated connectivity with a fresh fix. Test Android 9 indoors, outdoors, after Wi-Fi handover and with data disabled. Opening external Google Maps passes the destination and exits MotoHUD navigation. The external app does not supply its route to this HUD.
- Swipe down outside brightness mode for the phone panel. It closes after five seconds or a tap/swipe. Encrypted extras type 9 carries transport state and a short manufacturer/model label, not a unique ID, SSID or phone number. The phone supplies internet over its own connection. ESP Wi-Fi remains disabled. While following an active route on unmetered validated phone Wi-Fi, the phone map can fetch one tile up to 900 m ahead after visible requests. OpenFreeMap sees the requested tile area. A download in progress may finish after network handover.
- Centered route tangents span up to 18 m either side of the rider. Firmware blends larger position corrections and turns over the measured packet cadence. No change to the safety cues. Check 90-degree turns, new patches, interrupted updates and BLE reconnect on hardware. No FPS or field results yet.

## MotoHUD 0.11.0 / LCD147 0.6.0

- Online OpenFreeMap viewport, temporary tile cache, explicit Photon search with optional rounded 0.01-degree location bias, and OSRM driving routes. Demo stays synthetic. No Hanoi road pack, inferred Waze road line, local speed limit or sign fallback. Existing files on the PC are left untouched.
- VKU campus search aliases and labels use OpenStreetMap contributors (ODbL) at https://www.openstreetmap.org/#map=17/15.97504/108.25236 and https://www.openstreetmap.org/#map=17/15.97256/108.24884 . These are campus centers. Long-press an access road for a specific entrance. Coverage depends on tile data and label collisions.
- Weather uses rounded coordinates via Open-Meteo. The selected place lasts for this service session. Music controls require notification access and an Android media session. Phone battery is separate from HUD power. In basic BLE mode, maps remain disabled and strings may be shortened.
- On-device check pending. Test both campuses, pan across tile boundaries, inspect online route, cancel, refresh weather from the HUD, play/pause and reconnect with a long UTF-8 title. Check GPS and BLE permissions and compare reported phone battery. No APK or board test implied by host tests.

# Known issues / release gates

- This is the first LCD147 candidate from WayDial; the development environment
  does not include ESP Rust or Android SDK. A source/host check is not proof
  of target compilation, panel orientation, BLE handshake, or touch.
- Previous MotoHUD Wi-Fi AP boot loop was linked to internal heap pressure.
  WayDial uses BLE with NimBLE, not Wi-Fi AP; real stability and pairing
  must be measured (10 min idle and 10 min map navigation, reconnect several
  times, no phone reboot as a normal recovery procedure).
- Upstream map is an indexed rendered patch, not actual Waze route imagery.
  The phone sends a fresh map and HLP guidance comes from Waze Mod.
  RoadPath offline geometry only exists in optional Hanoi WDH; no line in
  other regions until a genuine routing source is integrated.
- Original 240×240 face is scaled uniformly to 172×172; resolution is still
  physical 172×320. Portrait strips display navigation and speed; test
  contrast and legibility. Verify the AXS mapping by swiping and tapping.
- HLP/Waze Mod/API and artwork are pinned local dependencies per upstream
  notices, not additionally sublicensed. No Waze APK is distributed.
- App does not yet port MotoHUD's destination search, SD offline tiles
  or remote screen capture. The original WayDial functions are kept.
- Inspect serial logs `LCD147 alive`, `BLE peer connected` and
  `BLE peer disconnected`. Test with other BLE clients closed.
- Build app and firmware together; do not mix old NAV-OSM2 wire with WayDial.
- Never test experimental navigation while driving. Verify signage/speed
  against real road signs.

Local verification: the three Python tests (partition alignment/NVS preservation, asset manifest, generated font ABI) passed. Bash syntax and Python compile checks passed. Java test is supplied but not executed here because the JDK compiler is absent; Rust and Android SDK are also absent.

The user's Fedora log confirms the original SDK APK, Java wire test, 48 Rust
tests (4 ignored), and ESP32 target build/flash completed. Android installation
and target runtime still need confirmation. The separate Gradle APK
(`vn.motohud.waydial`) is a packaging alternative with unchanged protocol and
permissions, not a verified fix for an unknown installation error. The new
host-side manifest/ZIP checks can run without the Android SDK; Gradle APK
compilation and installation must be verified on the user's system.

## MotoHUD 0.8 dashboard / demo candidate

The user confirmed BLE pairing and ESP32 boot on the LCD147 (photos and
serial log); no reset for about 166 seconds. Touch still needs hardware
debugging (AXS5106L no response); the new UI does not depend on touch.

MotoHUD now offers a front-page phone map, based on the same 448-pixel
OpenFreeMap/OSM patch used by the ESP32. It is a local-area map with
pinch/drag/recenter; not a full map-search/routing engine or a copy of Google
Maps. Real route geometry is subject to the previously documented data limits.

Demo is a fictional fixed course, with explicitly flagged wire packets. It
does not use GPS or submit its synthetic position to any service. The app
stops simulation on exit/background and the firmware temporarily prioritizes
the demo map, hiding Waze overlays. No real speed limit or camera alerts are
invented. OTA remains signed and opt-in, in a collapsed maintenance section.
No radio UUID, BLE pairing identity, installed Android package ID or signing
key is changed. Device may still advertise as WayDial S3 for compatibility.

The brand, dashboard and demo source are not yet target-built or tested on a
phone here; run host tests and both target builds before flashing. APK
manifest checks now print diagnostic output, including aapt2 key spelling.

## MotoHUD 0.8.1 BLE stability candidate

Reported symptom: connects then reconnects repeatedly. Source inspection found
the previous app declared readiness before the MTU exchange, allowed optional
transfers immediately, and disconnected after a few busy write starts.
The replacement waits for the initial MTU callback (or a bounded fallback to
23), fits route extensions to the known MTU, verifies the first authenticated
navigation write, serializes writes, slows bulk chunks, backs off on congestion
and retains reconnect backoff across brief successful sessions. Two repeated
lost connections during bulk writes pause bulk transfer until the user selects
the device again; basic navigation remains enabled. This does not weaken BLE
authentication or signed OTA verification, or change the firmware.

Two APK package IDs may be installed from previous builds. Stop the unused
WayDial/MotoHUD variants and other BLE scanners before a test; they can compete
for the single ESP32 connection. No phone restart, unbond or flash is required
for this APK-only test. Use `adb logcat -v time -s WayDialBle WayDial` plus
ESP32 serial logs to identify remaining GATT errors, authentication problems,
or controller-initiated disconnects. Test idle for 2 minutes, demo for 5 minutes,
and reconnection after ESP32 power loss. Test only while stationary.
The exact physical disconnect reason is not yet confirmed by device logs.

## MotoHUD 0.8.2: 25–35 second BLE disconnect candidate

The user measured a 25–35 s connection lifetime, consistent with an unacknowledged
GATT Service Changed indication. The project pins ESP-IDF v5.5.3, whose NimBLE
`ble_gattc_timer` terminates a link when an indication transaction times out.
The timer resemblance is not a confirmed disconnect cause until logs show it.

The firmware now announces an actual GATT revision before advertising, instead
of injecting Service Changed from the LCD render loop after authentication.
It observes the actual Service Changed indication status, reports disconnect
reason, connection age and accepted navigation frame count, and clears only
the pending value-changed bit of that indication's CCCD for the appropriate
peer after a timeout or a usable authenticated navigation session. If the
timed-out peer reconnects, it retries that scoped repair before restoring the
bonded subscriptions. A duplicate CONNECT for the identical handle is ignored.
The service layout and revision, identity, authenticated characteristic
permissions, bond keys, subscription flags, other CCCDs and signed OTA are
unchanged. A previously persisted indication might still cause one initial
disconnect before the repair; an unconfirmed service timeout is logged.
The source-level GAP/CCCD calls were checked against the pinned esp-nimble
submodule (039d2d62ed97fed632827fd51294f04068b2ca60) and
esp32-nimble v0.14.0; target build/runtime remain unverified here.

Android 0.8.2 has an optional **BLE cơ bản** mode: 20-byte authenticated
navigation only, with map/route extensions, pictures and optional writes
paused. Phone preview still works. There is an explicit reconnect action
which retains the saved bond, and link failures include connection age.
The normal default is full navigation. Reconnect backoff is no longer reset
by a session that only survives the reported 25–35 second window.

Use `bash scripts/ble-trace.sh /dev/ttyACM0 120` on Fedora with USB debugging
authorized, ESP32 connected over USB, and the previous serial monitor closed.
Reproduce while stationary. The script requires espflash monitor's
`--no-reset` and `--non-interactive`, and captures both link logs into a
private local Downloads folder (no upload, reboot, flash or logcat clear).
Review summary.txt before sharing. If a 30 s timeout persists, look for
`BLE Service Changed confirmation timeout`, `duration=...ms`,
`service_timeout=true`, and the Android GATT status; if no such timeout is
logged, investigate controller supervision, task starvation, or process
lifecycle using the actual reason instead. Test BLE basic and full-map modes.

## MotoHUD 0.8.3 Waze Data API discovery

The reported V14+ toast was triggered by an empty service query, not by a
measured version number. Waze Mod's documented Data API requires both the
BIND service and REQUEST_ACCESS activity in the same package. Ordinary
official Waze does not provide this Waze Mod API. A package name (including
com.waze) alone does not establish which build is installed.

MotoHUD queries both actions, including queries targeted at the documented
regular and Dual package IDs (explicit visibility, no QUERY_ALL_PACKAGES).
The selection lists only packages with both enabled/exported endpoints,
and the diagnostic shows detected names, version names and endpoint checks.
The permission result is distinct from a live Binder connection.
User consent and getApiVersion >= 1 are still required; there is no fallback
that bypasses or emulates the Waze Mod API. Preview can link without a HUD
while MotoHUD is visible and not in demo mode. The device tab offers grant,
reselect and disconnect controls. A rejected request does not silently discard
a previous grant, and failed binds are rate-limited. No firmware change.

Official integration: https://wazemod.io.vn/tai-lieu/lien-ket-ung-dung
Run `bash scripts/waze-check.sh` with authorized Android USB debugging to read
the installed providers and available actions, without modifying the phone.
If both endpoints are absent, install/enable a compatible Waze Mod through
its own official channels in the same Android profile; the normal Waze cannot
be made compatible simply by changing the version check.

## MotoHUD 0.8.4 / LCD147 firmware 0.4.4: native portrait perspective

The 0.8.3 Android installation log confirms the APK installed successfully,
but neither documented Waze package nor either Data API endpoint was found.
Waze is not required for the demo or real OSM ground map. A real guidance
line still requires actual geometry, not just a maneuver or a GPS location.

The 172x320 LCD147 Map and Bike views now render a rectangular ground plane
directly into the display buffer. They share the existing perspective,
texture sampler, route casing, rider marker and antialiased Vietnamese font.
Bike reserves a separate bottom viewport for the original 3D vehicle frames;
other screens keep their undistorted legacy faces. No new large framebuffer
or GATT service, address, pairing, OTA or signing changes. Map rendering
does not duplicate the square view. The ground palette emphasizes streets,
main roads and cyan route geometry. Text indicates unavailable map data,
rather than drawing an invented route from turn distance alone. The vehicle
frame animation is stopped at zero/unknown speed.

The Android Device tab has explicit view requests (existing authenticated
Extras write, kind 6 with one validated view byte, v0.4.4 firmware required).
The board persists the chosen screen using its existing settings path.
A request is not a confirmation from the board; inspect the actual display.
Demo allows Map/Bike/Turn, temporarily selecting Map if a non-driving face
is selected. Basic BLE remains opt-in and view/map writes remain suppressed
in that mode. Map status now distinguishes missing MTU/channel, suspended
bulk transfer, waiting data and phone-side transfer completion. The last
state and map ID both trigger redraw so a newly decoded patch is visible.

Host tests cover rectangular rendering, missing/mismatched patches, real
geometry only, Bike scene bounds, valid/invalid view bytes and demo view
selection. Set WAYDIAL_PREVIEW to an existing folder to export the actual
host framebuffer as PPM during tests. Source changes need Rust/ESP-IDF and
Android builds and actual hardware verification. The native palette,
perspective, rendering time, panel colors and vehicle crop are not yet
verified on LCD147. Do not test while riding; test on the bench.


## MotoHUD 0.8.5 / LCD147 firmware 0.4.5: driving dashboard redesign

All three driving views now use the full 172x320 display at native size:
- Map: full-height perspective ground and routed line, prominent speed-limit
  and alert signs, a dark circular speedometer, next-turn and street strip.
- Turn: black high-contrast layout with large arrow/distance, separate speed
  and sign fields, a secondary alert strip when the data actually includes one.
- Bike: the original moving road and vehicle scene blends into the perspective
  map; the left signs and right green speed/turn panels leave the central view
  open. The map-only variant remains useful when no vehicle scene is available.

All three reuse existing upstream sign artwork, turn paths, font masks and
warning priority; no new framebuffer, GATT service, radio identity changes,
board pin changes, signing changes, or Wi-Fi AP. Missing live road data is
not synthesized. Waze street labels and speed alerts are only visible when
provided by the corresponding real data source. Demo intentionally sends
a fictional 50 km/h limit and a single fictional camera 300 m into its closed
course, clearly marked DEMO on the HUD and isolated from GPS/network data.
A passed demo camera disappears. The BLE mode still limits data to what the
connected firmware and negotiated MTU support.

Run host-tests, android-build, and esp-build before the user-confirmed upload.
To inspect the native RGB565 output on a PC before flashing, set WAYDIAL_PREVIEW
to an existing directory when running host-tests; the Rust test exports
lcd147-map.ppm, lcd147-turn.ppm, lcd147-bike.ppm and lcd147-no-map.ppm.
These are generated from the firmware renderer, not mockups. They are synthetic
test scenes, not real GPS. All six Python packaging/config tests and three Java host test suites passed
in the editing environment (Java compiler invoked via its JDK module). Rust/ESP-IDF,
the Android SDK and the actual ESP32 hardware were not available there. Device
rendering, frame rate, and end-to-end BLE still need verification on the LCD147.


## USB development workflow (explicit upload, Waze Mod installation)

On the user's request, the explicit esp-upload command now starts without a
second type-FLASH prompt. It still rejects an absent/busy serial port or missing
ELF/bootloader, uses the existing ESP32-S3 upload options, does not erase NVS or
microSD, and is never invoked by esp-build. The VS Code task remains a separate
manually selected command. Agents must not flash hardware without authorization.

waze-install accepts a user-selected local APK, requires a USB-authorized ADB
device, uses install -r (not uninstall/erase/downgrade), and checks both Data API
endpoints on that same handset. It does not fetch, bundle, re-sign or modify
Waze Mod. V14+ with Data API on Android 10+ is required; choose a DUAL build
compatible with the phone to preserve official Waze. User authorization inside
Waze Mod and HUD Link setup are still manual. A successful APK install is not
proof of Data API compatibility. This workflow has been tested with mock ADB
and espflash, not real hardware.

## 0.9.0 independent navigation
Android 9 (API 28) can use the existing minSdk 26 build without Waze. Search
and automotive routing use public Photon and OSRM HTTPS demo servers. No API
key, no traffic service, no motorcycle restrictions, no offline recalculation.
OpenFreeMap is still required for the background. Search pins use a separate
cache and do not change the rider pose. Results are displayed as a local
viewport, not a full journey overview. Stops and process death discard routes.
GPS must be fresh and accurate to 35 m. Three distinct off-route fixes trigger
recalculation with a 30 s cooldown. The projection uses a local forward window,
so parallel roads, loops and reversing can cause mismatches. Arrival refers to
the routed road endpoint, which may differ from the pin by up to 100 m.
No new camera feed or limit database. No firmware changes. Avoid simultaneous
HLP input, which has priority on the board. BLE basic mode omits geometry.
Java host tests cover synthetic route progress, invalid fixes, turn codes,
arrival and wire shape encoding. Android build, live APIs, OPPO installation,
background GPS and HUD behavior require device verification.

## LCD147 firmware 0.4.6 — portrait motion and SPI
- Map samples motion at render time (1.5 s maximum prediction). The 33 ms frame budget includes compose and SPI. It is a target, not measured throughput. Static content intentionally sends no frames.
- Map and Turn reuse the inactive 240-square canvas to compare RGB565 rows. Other views invalidate that cache. Bike reuses the decoded scene until its vehicle or frame changes.
- The 172×230 map projects a straight 320 m approach to about row 6 within the viewport. Actual coverage depends on phone geometry, GPS and map patches. No alerts are synthesized outside demo.
- Run host-tests with WAYDIAL_PREVIEW set to an existing directory. Inspect lcd147-map.ppm. On hardware, run a moving demo for 60 seconds and switch Map → Bike → Turn → Map. Check for stale rows, clipped turns and disconnects. In LCD147 alive, sent × 1000 / window_ms gives LCD writes per second, rows / sent gives average transferred height when sent > 0. render_ms and spi_ms are totals per window. Verify with a live route separately.

## LCD147 0.4.7 and MotoHUD 0.9.1
- Leave the HUD on Map, Bike or Turn. While idle it uses the selected clock dial without altering the saved driving view. Sync time after power-up via the connected app with basic BLE off. A manually selected Clock, Music or Weather remains selectable.
- Test Map in Demo with basic BLE both off and on. With a 20-byte demo packet the display can illustrate the upcoming demo turn locally. No synthetic route is used for real rides. With no usable map or geometry a real instruction uses the turn panel. Basic mode disables map patches and clock settings. Full map transfer requires MTU >= 100, available map data and an unpaused map channel.
- Check the search sheet with a single location, multiple matches and failed searches. Long-press within a loaded real map to place a marker. Recheck after panning and zooming. Routing is still OSRM driving.
- esp-monitor now requests --no-reset --non-interactive. A black screen after USB activity still needs a boot log to diagnose. A successful flash does not prove runtime stability.

## LCD147 0.4.8 / Android 0.9.2
- Choose a search result or long-press on a loaded map. The dedicated Đi đến đây action remains visible next to Hủy even before permissions are available. Grant location and nearby-device permissions, enable GPS and tap again. With access and GPS on, the app waits for accuracy <=35 m, then requests OSRM driving directions. Cancel clears pending GPS and route work. A confirmed arrival at <4 km/h for eight seconds ends the trip when valid speed is available.
- Cài đặt offers four phone accent/route colours and four existing idle dial choices. Use full BLE for dial and time sync. GPS fluctuations below 4 km/h alone no longer wake driving views. Guidance temporarily takes Clock to Map. Music and Weather can still be opened manually.
- Map now keeps the instruction and distance in a fixed strip. A centred 24 m direction estimate preserves the rider position. With consecutive pose packets the LCD eases the ground and route together across the shortest heading arc. Basic BLE and missing pose cannot provide that rotation. Demo updates every 350 ms. Test on a parked bike before riding. Check demo corners, stopping, receiving a new session, clock selection and GPS cancellation. No FPS or hardware results are implied.

## LCD147 0.4.9 and Android 0.9.3

- Install both halves for destination preview. Authenticated extras type 7 carries stage, map-present byte, map ID and up to 60 UTF-8 bytes. A one-byte zero payload clears it. The card expires after 12 s without refresh. Only a matching texture is drawn. The red pin marks the target, never the current GPS fix.
- With BLE connected, select a search result while indoors. Check for the destination label before GPS lock. Tap Đi đến đây and verify the waiting state until accuracy reaches 35 m or better. Routing needs a network connection. Stop guidance to test the idle face.
- In Cài đặt, try manual time, another dial and phone time again. The BLE status confirms a write, not the LCD pixels. After a power cut reconnect to restore time. Basic BLE allows time, dial and pin text but excludes map textures and photos.
- Compare a turn during Demo and real guidance on a stationary test bench. Position corrections up to 12 m ease over 400 ms on the same map. Larger relocations are immediate. No measured FPS guarantee.

## LCD147 0.5.0 and MotoHUD 0.10.0

- A short center tap cycles available dials on the idle clock, or switches between turns and the map in navigation. Edge contacts and repeated taps within 450 ms are ignored for these actions. Pairing, updates, destination preview, music and brightness keep their own handling. Taps 0x40–0x43 report a locally selected dial. Full BLE with tap notifications is required for phone sync. Otherwise the phone preference may be restored on reconnect.
- With the HUD on the bench check left/right swipe, swipe up, tap brighter/dimmer, swipe down, then try a center tap. Do not adjust the HUD while riding. Run Demo, compare consecutive corners and stop to see the clock. Record sent * 1000 / window_ms from LCD147 alive while moving. A 25 ms target includes render and transfer, and is not a guaranteed frame rate.
- Search sends a query only on explicit submit. Recent picks (6) and cached results (12 queries) are in memory for the activity. Xóa gần đây clears both. Category buttons prefill the query. Nearest sorts returned candidates locally by straight-line distance, not road distance. Test a slow query followed by a faster query, and rapid destination swaps during map loading.
- Keep-screen-on is opt-in and applies to an active route in the foreground. Check an Android 9 phone with large fonts and the keyboard open. Online routing remains the OSRM driving profile.

### Android search build fix after 630d02a

The search and nested sort click listeners need distinct Java parameter names.
After pulling this Android-only fix, run scripts/install-oppo.sh again. If the
0.5.0 release build completed on this checkout, reuse firmware/.build/last-elf
with the explicit esp-upload command. No firmware or partition changes.

### LCD147 0.5.1 touch check

Clock header shows HUD 0.5.1. Disconnect the phone if desired. A valid
single contact flashes a short green bar at the top for 420 ms. Tap and
release in the middle of the clock to change dial. Swipe up through the
center for brightness, tap above/below center, swipe down to close.
While parked, horizontal gestures cycle clock, weather and music. During
Demo they cycle map, turn and bike. The destination preview locks view
changes. Pairing and firmware updates take priority.

The polling task tries STOP between register selection and read, switching
to repeated START after consecutive errors. TOUCH I2C means failed bus
transactions. TOUCH XY means the controller reported an invalid contact
or multiple fingers. Inspect AXS5106L lines with the no-reset monitor.
Panel orientation and bus behavior still require physical verification.

### LCD147 0.5.1 target build correction

Commit d298271 passed host library tests but failed the ESP32 build with E0061
and E0624. esp-idf-hal 0.48 requires Pull::Up in PinDriver::input for GPIO48.
Rebuild before upload. The earlier 0.5.0 ELF can still exist after a failed build.

### LCD147 MicroSD trip computer, blackbox CSV, wallpapers & screenshots

- Host-tested (`cargo test`, 71 passed) and cross-compiled (`esp-build`, 77.00% of 4 MiB OTA slot), not yet physically verified with a live FAT32 MicroSD card on the board.
- Uses verified LCD147 SDMMC slot 1 pins (`CLK=16, CMD=15, D0=17, D1=18, D2=13, D3=14`) with 4-bit → 1-bit fallback and `CONFIG_FATFS_LFN_HEAP=y`. Never auto-formats the card; requires a FAT32 partition.
- Bench check after flashing: insert a FAT32 card, swipe down to open Status → tap `Hành trình ›` to confirm capacity (`SD XXGB`), test `Chụp SD` and verify `/sdcard/motohud/shots/shot_0001.bmp`, and drop a 24-bit `.bmp` into `/sdcard/motohud/faces/` to test clock wallpaper cycling.

### LCD147 Dual-Core SPI DMA pipeline, die temp sensor & thermal guard

- Host-tested (`cargo test`, 72 passed) and cross-compiled (`esp-build`, 77.59% of 4 MiB OTA slot), not yet physically verified on the board.
- Keeps SPI2 safely at 40 MHz (`Dma::Auto(16384)`) with a dedicated `lcd-dma` flush thread and ping-pong framebuffer so rendering and SPI TX overlap without overclocking the JD9853 panel.
- Bench check after flashing: swipe down → navigate to Page 3 (`HỆ THỐNG · PRO`) to confirm live FPS, die temperature (°C), RAM/PSRAM readout, and smooth PWM backlight fading.
