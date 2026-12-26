# Architecture (baseline)
Android handles search, routes, GPS, map rendering and demo (MapLibre / OpenFreeMap / OSM / OSRM in current app). ESP32 draws the compact independent HUD using real positions/routes/road segments. Android and ESP use a binary BLE protocol, with AA 55 header, type and little-endian payload length. Read actual Protocol.kt, DriveWire.kt, RoadScene.kt, Screenshot.kt and firmware/src/ble/ble_nav.cpp before changing either side. Existing services: 5a7e1000-2b2f-4f66-9f9a-5c0f8e1a2b3c and 5a7e2000-2b2f-4f66-9f9a-5c0f8e1a2b3c. Existing navigation characteristic: 5a7e1001-2b2f-4f66-9f9a-5c0f8e1a2b3c. Treat actual source as primary.
 
DualLink was attempted but the v4 firmware patch failed preflight on real code. The baseline is not guaranteed to support TCP. Plan, implement, and review DualLink on its own branch. No automatic mutation of the imported firmware.
 
SD map datasets live outside Git. Preserve existing app identity, port, hardware configuration and licenses. Keep runtime credentials local. For future clone, local empty secrets.h is generated if referenced; re-enter own network config if needed.

## DualLink and dense road scenes (preview branch)
The AP is disabled by default following the observed beacon allocation
failure and driver crash. Its protocol remains implemented for later
controlled experiments; normal firmware is BLE-only.
The AA55 navigation payloads are unchanged. TCP port 42424 on the private
ESP access point (192.168.4.1) adds a little-endian 16-bit packet length
including one opcode byte. Auth opcode 1 checks the generated local key;
2 delivers a complete AA55 frame; 3 reads the existing screenshot stream;
4 is a heartbeat. ACK opcode is request | 0x80. TCP packet max 1536 bytes.
Only one transport owns the navigation decoder while an authenticated
TCP session is active. Connection state, screenshot data and parser are
not advanced by stale BLE traffic. Apps must use socket-local network
binding, not override process Internet routing.

The road scene retains type 0x0C with an E7 origin, byte count and 9-byte
records. Up to 160 records (1454-byte frame) are carried by Wi-Fi; BLE
uses its current single-ATT budget. The actual OSRM polyline samples at
180, 420, 700 and 950 m prioritize roads and tiles after curves. Bounds
and source attribution remain unchanged; missing map geometry is not
invented. The old SD mode remains accessible. No backward incompatibility
for existing BLE clients using the existing smaller packets.
