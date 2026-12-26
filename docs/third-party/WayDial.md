# WayDial reference

Reference: [trungtranchplay/waydial-source](https://github.com/trungtranchplay/waydial-source).
The MotoHUD owner reports permission from the project author. WayDial's source
is MIT-licensed (see the retained notice in WayDial-MIT.txt). Its architecture
uses a palette-indexed map patch produced on the phone and movement/rotation
on the microcontroller. This branch uses that separation of map production and
local rendering as design inspiration while retaining MotoHUD's existing
Kotlin/ESP-IDF wire protocol and real OSM vectors.

No Waze Mod, proprietary maps, Hanoi-only datasets, Arial assets, WayDial UI
artwork, or WayDial firmware binaries are included. The current branch is
not a WayDial port: it uses OpenFreeMap/OpenMapTiles/OpenStreetMap data,
with original MotoHUD rendering and OSRM routing. A future indexed raster
map experiment needs its own bandwidth, rotation, geographic bounds,
attribution and device profiling tests. WayDial's license does not extend
to separately licensed maps, fonts or third-party applications.
