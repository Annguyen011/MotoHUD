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
