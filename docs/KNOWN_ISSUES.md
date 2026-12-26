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
