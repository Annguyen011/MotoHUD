# Architecture (baseline)
Android handles search, routes, GPS, map rendering and demo (MapLibre / OpenFreeMap / OSM / OSRM in current app). ESP32 draws the compact independent HUD using real positions/routes/road segments. Android and ESP use a binary BLE protocol, with AA 55 header, type and little-endian payload length. Read actual Protocol.kt, DriveWire.kt, RoadScene.kt, Screenshot.kt and firmware/src/ble/ble_nav.cpp before changing either side. Existing services: 5a7e1000-2b2f-4f66-9f9a-5c0f8e1a2b3c and 5a7e2000-2b2f-4f66-9f9a-5c0f8e1a2b3c. Existing navigation characteristic: 5a7e1001-2b2f-4f66-9f9a-5c0f8e1a2b3c. Treat actual source as primary.
 
DualLink was attempted but the v4 firmware patch failed preflight on real code. The baseline is not guaranteed to support TCP. Plan, implement, and review DualLink on its own branch. No automatic mutation of the imported firmware.
 
SD map datasets live outside Git. Preserve existing app identity, port, hardware configuration and licenses. Keep runtime credentials local. For future clone, local empty secrets.h is generated if referenced; re-enter own network config if needed.
