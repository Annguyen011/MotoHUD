/**
 * ble_nav.cpp — BLE GATT server + compact XML nav parser.
 *
 * GATT layout (matches car_nav/src/ble_server.c so the navbridge app connects):
 *   Service 5a7e1000-2b2f-4f66-9f9a-5c0f8e1a2b3c
 *   Char    5a7e1001-2b2f-4f66-9f9a-5c0f8e1a2b3c  (READ | WRITE | WRITE_NR | NOTIFY)
 *
 * Code structure follows the manufacturer's Arduino demo
 * (Example_26_BLE_server/Blue_Server_test.ino): BLEDevice::init -> createServer
 * -> setCallbacks -> createService -> createCharacteristic -> BLE2902 -> start
 * -> advertise.
 */
#include "ble_nav.h"
#include "esp_mac.h"
#include "display_panel.h"
#include "esp_heap_caps.h"

#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLE2902.h>
#include <WiFi.h>
#include <atomic>
#include "freertos/semphr.h"
#include "motohud_wifi_pair.h"
#include "wifi_wire.h"
#include "esp_gap_ble_api.h"
#include "esp_gatts_api.h"
#include "esp_gatt_common_api.h"
#include "esp_log.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "gps_ublox.h"

static const char *TAG = "nav";

#define SERVICE_UUID "5a7e1000-2b2f-4f66-9f9a-5c0f8e1a2b3c"
#define CHAR_UUID    "5a7e1001-2b2f-4f66-9f9a-5c0f8e1a2b3c"
#define ADV_NAME     "NAV-OSM2"

/* ---- decoded state ---- */
// MOTOHUD_DRIVE_V23
static portMUX_TYPE g_driveMux=portMUX_INITIALIZER_UNLOCKED;
static bool g_driveDemo=false;
static NavRoute    g_route;
static NavRoute    g_routeCont;      // continuation polyline (type 0x06)
static NavManeuver g_man;
static NavManeuver g_man2;      // next-next maneuver (type 0x08)
static NavPos      g_pos;
static NavEta      g_eta;
static NavClock    g_clock;
static NavWeather  g_weather;
static NavCamera   g_camera;      // speed camera ahead (type 0x09)
static volatile bool g_routeDirty = false;
static volatile bool g_contDirty  = false;
static volatile bool g_manDirty   = false;
static volatile bool g_man2Dirty  = false;
static volatile bool g_posDirty   = false;
static volatile bool g_etaDirty   = false;
static volatile bool g_clockDirty = false;
static volatile bool g_weatherDirty = false;
static volatile bool g_cameraDirty = false;
static volatile bool g_connected  = false;
static BLECharacteristic *g_navChar = nullptr;   // NOTIFY out (GPS broadcast)
static BLECharacteristic *g_weatherChar = nullptr;

/* ---- RX accumulation (mirrors car_nav ble_server.c) ---- */
#define RX_BUF_MAX 16384
static char rx_buf[RX_BUF_MAX];
static int  rx_len = 0;

/* ================= attribute helpers ================= */

static bool attrStr(const char *buf, const char *name, char *out, size_t outsz) {
  char key[40];
  snprintf(key, sizeof key, "%s=\"", name);
  const char *p = strstr(buf, key);
  if (!p) return false;
  p += strlen(key);
  size_t n = 0;
  while (*p && *p != '"' && n < outsz - 1) out[n++] = *p++;
  out[n] = 0;
  return true;
}

static bool attrDouble(const char *buf, const char *name, double &out) {
  char key[40];
  snprintf(key, sizeof key, "%s=\"", name);
  const char *p = strstr(buf, key);
  if (!p) return false;
  out = strtod(p + strlen(key), NULL);
  return true;
}

static bool attrInt(const char *buf, const char *name, int &out) {
  char key[40];
  snprintf(key, sizeof key, "%s=\"", name);
  const char *p = strstr(buf, key);
  if (!p) return false;
  out = (int)strtol(p + strlen(key), NULL, 10);
  return true;
}

/* ================= packet parsing ================= */

static void parseRoute(const char *buf) {
  static NavRoute r;   /* NOT on the BLE-host-task stack (NavRoute is ~4KB at 256 pts) */
  r.count = 0;
  r.zoom  = 15;
  attrInt(buf, "z", r.zoom);

  const char *p = buf;
  while (r.count < NAV_MAX_ROUTE_POINTS) {
    p = strstr(p, "<p ");
    if (!p) break;
    double lat = 0, lon = 0;
    if (attrDouble(p, "lat", lat) && attrDouble(p, "lon", lon)) {
      r.pts[r.count].lat = lat;
      r.pts[r.count].lon = lon;
      r.count++;
    }
    p += 3; /* advance past "<p " */
  }
  if (r.count >= 2) {
    portENTER_CRITICAL(&g_driveMux); g_route      = r; portEXIT_CRITICAL(&g_driveMux);
    g_routeDirty = true;
    ESP_LOGI(TAG, "[nav] route: %d pts, zoom %d", r.count, r.zoom);
  } else {
    ESP_LOGI(TAG, "[nav] route: < 2 points, ignored");
  }
}

static void parseNav(const char *buf) {
  NavManeuver m;
  m.valid   = false;
  m.dist    = 0;
  m.maneuver[0] = 0;
  m.street[0]   = 0;
  if (attrInt(buf, "d", m.dist)) {
    attrStr(buf, "m", m.maneuver, sizeof m.maneuver);
    attrStr(buf, "s", m.street, sizeof m.street);
    m.valid   = true;
    portENTER_CRITICAL(&g_driveMux); g_man     = m; g_driveDemo=false; portEXIT_CRITICAL(&g_driveMux);
    g_manDirty = true;
    ESP_LOGI(TAG, "[nav] maneuver m=%s d=%dm s=%s", m.maneuver, m.dist, m.street);
  }
}

static void parsePos(const char *buf) {
  NavPos p;
  p.valid = false;
  p.spd = 0;
  p.hdg = 0;
  p.limit = 0;
  if (attrDouble(buf, "lat", p.lat) && attrDouble(buf, "lon", p.lon)) {
    attrInt(buf, "spd", p.spd);
    attrInt(buf, "hdg", p.hdg);
    attrInt(buf, "sl", p.limit);   /* optional speed limit km/h */
    p.valid   = true;
    portENTER_CRITICAL(&g_driveMux); g_pos     = p; portEXIT_CRITICAL(&g_driveMux);
    g_posDirty = true;
    ESP_LOGI(TAG, "[nav] pos %.5f,%.5f %dkm/h hdg=%d sl=%d", p.lat, p.lon, p.spd, p.hdg, p.limit);
  }
}

static void parseEta(const char *buf) {
  NavEta e;
  e.valid = false;
  e.hour = 0; e.minute = 0;
  e.arrive[0] = 0;
  if (attrInt(buf, "h", e.hour) && attrInt(buf, "m", e.minute)) {
    attrStr(buf, "a", e.arrive, sizeof e.arrive);
    e.valid = true;
    g_eta   = e;
    g_etaDirty = true;
    ESP_LOGI(TAG, "[nav] eta %02d:%02d a=%s", e.hour, e.minute, e.arrive);
  }
}

static void parseClock(const char *buf) {
  NavClock c;
  c.valid = false;
  c.hour = 0; c.minute = 0;
  if (attrInt(buf, "h", c.hour) && attrInt(buf, "m", c.minute)) {
    c.valid = true;
    g_clock = c;
    g_clockDirty = true;
    ESP_LOGI(TAG, "[nav] clock %02d:%02d", c.hour, c.minute);
  }
}

/* ================= binary protocol (compact, little-endian) =================
 * Frame : [0xAA 0x55] type len_lo len_hi payload
 *   type 0x01 ROUTE: zoom(u8) count(u16) lat0(i32 x1e7) lon0(i32 x1e7)
 *                    then (count-1) x [dlat(i16 x1e5) dlon(i16 x1e5)]
 *   type 0x02 POS  : lat(i32 x1e7) lon(i32 x1e7) spd(u8) hdg(u16) sl(u8)
 *   type 0x03 NAV  : dist(u16) modId(u8) slen(u8) street[slen]  (UTF-8)
 *   type 0x04 ETA  : h(u8) m(u8) alen(u8) arrive[alen]          (UTF-8)
 *   type 0x05 CLOCK: h(u8) m(u8)
 * Multiple frames may be packed into one write; frames may also span chunks.
 * XML is still accepted as a fallback (buffer not starting with the magic).
 */
#define BIN_MAGIC0 0xAA
#define BIN_MAGIC1 0x55

static const char *navManeuverName(uint8_t id) {
  static const char *names[] = {"straight","left","right","slight-left",
                                "slight-right","u-turn","roundabout","arrive"};
  return (id < 8) ? names[id] : names[0];
}

static bool decodeRouteBin(const uint8_t *p, int len, NavRoute *out) {
  if (len < 3) return false;
  int zoom  = p[0];
  int count = p[1] | (p[2] << 8);
  if (count < 2 || count > NAV_MAX_ROUTE_POINTS) return false;
  int need = 3 + 8 + (count - 1) * 4;
  if (len < need) return false;
  int32_t lat = (int32_t)((uint32_t)p[3] | ((uint32_t)p[4] << 8) | ((uint32_t)p[5] << 16) | ((uint32_t)p[6] << 24));
  int32_t lon = (int32_t)((uint32_t)p[7] | ((uint32_t)p[8] << 8) | ((uint32_t)p[9] << 16) | ((uint32_t)p[10] << 24));
  /* decode DIRECTLY into *out (no local NavRoute) so a 256-pt route (~4KB)
   * never sits on the small BLE host task stack */
  out->count = 0;
  out->zoom  = zoom;
  out->pts[0].lat = lat / 1e7;
  out->pts[0].lon = lon / 1e7;
  out->count = 1;
  for (int i = 1; i < count; i++) {
    int off = 11 + (i - 1) * 4;
    int16_t dl = (int16_t)((uint16_t)p[off] | ((uint16_t)p[off + 1] << 8));
    int16_t dn = (int16_t)((uint16_t)p[off + 2] | ((uint16_t)p[off + 3] << 8));
    lat += (int32_t)dl * 100;   /* delta x1e5 -> x1e7 */
    lon += (int32_t)dn * 100;
    out->pts[i].lat = lat / 1e7;
    out->pts[i].lon = lon / 1e7;
    out->count++;
  }
  return true;
}

static void parseRouteBin(const uint8_t *p, int len) {
  static NavRoute r;   /* static: keeps the 256-pt struct off the BLE task stack */
  if (!decodeRouteBin(p, len, &r)) return;
  portENTER_CRITICAL(&g_driveMux); g_route      = r; portEXIT_CRITICAL(&g_driveMux);
  g_routeDirty = true;
  ESP_LOGI(TAG, "[nav] route(bin): %d pts, zoom %d", r.count, r.zoom);
}

/* 0x06 — route continuation: same wire format as 0x01, drawn fainter behind
 * the near path-ahead so the driver can see where the road goes next. */
static void parseRouteContBin(const uint8_t *p, int len) {
  static NavRoute r;   /* static: keeps the 256-pt struct off the BLE task stack */
  if (!decodeRouteBin(p, len, &r)) return;
  g_routeCont  = r;
  g_contDirty  = true;
  ESP_LOGI(TAG, "[nav] route-cont(bin): %d pts, zoom %d", r.count, r.zoom);
}

/* 0x07 — weather: tempC(s8) humidity(u8) code(u8) slen(u8) text[UTF-8] */
static void parseWeatherBin(const uint8_t *p, int len) {
  NavWeather w;
  w.valid = false;
  w.tempC = 0; w.humidity = 0; w.code = 0; w.text[0] = 0;
  if (len < 4) return;
  w.tempC    = (int8_t)p[0];
  w.humidity = p[1];
  w.code     = p[2];
  int slen = p[3];
  if (slen > len - 4) slen = len - 4;
  if (slen > (int)sizeof w.text - 1) slen = sizeof w.text - 1;
  memcpy(w.text, p + 4, slen);
  w.text[slen] = 0;
  w.valid      = true;
  g_weather      = w;
  g_weatherDirty = true;
  ESP_LOGI(TAG, "[nav] weather(bin) %dC %d%% code=%d \"%s\"", w.tempC, w.humidity, w.code, w.text);
}

/* 0x09 — speed camera ahead: dist(u16) type(u8). dist=0 clears the alert. */
static void parseCameraBin(const uint8_t *p, int len) {
  NavCamera c;
  c.valid = false;
  c.dist = 0; c.type = 0;
  if (len < 3) return;
  c.dist = p[0] | (p[1] << 8);
  c.type = p[2];
  c.valid = (c.dist > 0);
  g_camera      = c;
  g_cameraDirty = true;
  ESP_LOGI(TAG, "[nav] camera(bin) d=%dm type=%d", c.dist, c.type);
}

static void parsePosBin(const uint8_t *p, int len) {
  if (len < 12) return;
  int32_t lat = (int32_t)((uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24));
  int32_t lon = (int32_t)((uint32_t)p[4] | ((uint32_t)p[5] << 8) | ((uint32_t)p[6] << 16) | ((uint32_t)p[7] << 24));
  uint8_t  spd = p[8];
  uint16_t hdg = (uint16_t)(p[9] | (p[10] << 8));
  uint8_t  sl  = p[11];
  NavPos pos;
  pos.valid = true;
  pos.lat   = lat / 1e7;
  pos.lon   = lon / 1e7;
  pos.spd   = spd;
  pos.hdg   = hdg;
  pos.limit = sl;
  portENTER_CRITICAL(&g_driveMux); g_pos      = pos; portEXIT_CRITICAL(&g_driveMux);
  g_posDirty = true;
  ESP_LOGI(TAG, "[nav] pos(bin) %.5f,%.5f %dkm/h hdg=%d sl=%d", pos.lat, pos.lon, pos.spd, pos.hdg, pos.limit);
}

static bool decodeNavBinPayload(const uint8_t *p, int len, NavManeuver &m) {
  m.valid = false;
  m.dist  = 0;
  m.maneuver[0] = 0;
  m.street[0]   = 0;
  if (len < 4) return false;
  m.dist = p[0] | (p[1] << 8);
  uint8_t mid = p[2];
  int slen = p[3];
  if (slen > len - 4) slen = len - 4;
  if (slen > (int)sizeof m.street - 1) slen = sizeof m.street - 1;
  memcpy(m.street, p + 4, slen);
  m.street[slen] = 0;
  strncpy(m.maneuver, navManeuverName(mid), sizeof m.maneuver - 1);
  m.maneuver[sizeof m.maneuver - 1] = 0;
  m.valid = true;
  return true;
}

static void parseNavBin(const uint8_t *p, int len) {
  NavManeuver m;
  if (!decodeNavBinPayload(p, len, m)) return;
  portENTER_CRITICAL(&g_driveMux); g_man      = m; g_driveDemo=false; portEXIT_CRITICAL(&g_driveMux);
  g_manDirty = true;
  ESP_LOGI(TAG, "[nav] maneuver(bin) m=%s d=%dm s=%s", m.maneuver, m.dist, m.street);
}

static void parseNav2Bin(const uint8_t *p, int len) {
  NavManeuver m;
  if (!decodeNavBinPayload(p, len, m)) return;
  g_man2      = m;
  g_man2Dirty = true;
  ESP_LOGI(TAG, "[nav] maneuver2(bin) m=%s d=%dm s=%s", m.maneuver, m.dist, m.street);
}

static void parseEtaBin(const uint8_t *p, int len) {
  NavEta e;
  e.valid = false;
  e.hour = 0; e.minute = 0;
  e.arrive[0] = 0;
  if (len < 2) return;
  e.hour   = p[0];
  e.minute = p[1];
  int slen = (len >= 3) ? p[2] : 0;
  if (slen > len - 3) slen = len - 3;
  if (slen > (int)sizeof e.arrive - 1) slen = sizeof e.arrive - 1;
  memcpy(e.arrive, p + 3, slen);
  e.arrive[slen] = 0;
  e.valid    = true;
  g_eta      = e;
  g_etaDirty = true;
  ESP_LOGI(TAG, "[nav] eta(bin) %02d:%02d a=%s", e.hour, e.minute, e.arrive);
}

static void parseClockBin(const uint8_t *p, int len) {
  NavClock c;
  c.valid = false;
  c.hour = 0; c.minute = 0;
  if (len < 2) return;
  c.hour   = p[0];
  c.minute = p[1];
  c.valid      = true;
  g_clock      = c;
  g_clockDirty = true;
  ESP_LOGI(TAG, "[nav] clock(bin) %02d:%02d", c.hour, c.minute);
}


// MOTOHUD_NATIVE_V1 extension; older NavBridge frames remain compatible.

// MOTOHUD_VECTOR_V2. Scene dataset is small and copied under a short lock.
static MotoRoadScene g_roadScene = {};
static portMUX_TYPE g_roadMux = portMUX_INITIALIZER_UNLOCKED;

static int32_t sceneI32(const uint8_t *p) {
    return (int32_t)((uint32_t)p[0] | ((uint32_t)p[1]<<8) |
                     ((uint32_t)p[2]<<16) | ((uint32_t)p[3]<<24));
}
static int16_t sceneI16(const uint8_t *p) {
    return (int16_t)((uint16_t)p[0] | ((uint16_t)p[1]<<8));
}
static void clearRoadScene() {
    portENTER_CRITICAL(&g_roadMux);
    g_roadScene.count=0;
    portEXIT_CRITICAL(&g_roadMux);
}
bool navRoadSceneCopy(MotoRoadScene &out) {
    portENTER_CRITICAL(&g_roadMux);
    out=g_roadScene;
    portEXIT_CRITICAL(&g_roadMux);
    return out.count>0 &&
        (uint32_t)(xTaskGetTickCount()-out.tick)<(uint32_t)pdMS_TO_TICKS(30000);
}
static void parseRoadScene(const uint8_t *p, int len) {
    if(len<9) return;
    unsigned n=p[8];
    if(n>MOTO_ROAD_MAX || len!=9+(int)n*9) return;
    // 48 small records fit comfortably in a static buffer, not the BLE stack.
    static MotoRoadScene next;
    next.latE7=sceneI32(p); next.lonE7=sceneI32(p+4);
    if(next.latE7 < -850511000 || next.latE7 > 850511000 ||
       next.lonE7 < -1800000000 || next.lonE7 > 1800000000) return;
    next.count=0;
    for(unsigned i=0;i<n;i++){
        const uint8_t *a=p+9+9*i;
        MotoRoadEdge v={sceneI16(a),sceneI16(a+2),sceneI16(a+4),sceneI16(a+6),a[8]};
        // MOTOHUD_LOOKAHEAD_V31: same int16 meter wire format, wider valid area.
        if(v.x1 < -1200 || v.x1 > 1200 || v.y1 < -1200 || v.y1 > 1200 ||
           v.x2 < -1200 || v.x2 > 1200 || v.y2 < -1200 || v.y2 > 1200 ||
           v.kind<1 || v.kind>2)continue;
        next.roads[next.count++]=v;
    }
    next.tick=xTaskGetTickCount();
    portENTER_CRITICAL(&g_roadMux);
    g_roadScene=next;
    portEXIT_CRITICAL(&g_roadMux);
    g_manDirty=true;
    ESP_LOGI(TAG,"[nav] vector roads: %u", (unsigned)next.count);
}

// MOTOHUD_PORTRAIT_V21
static volatile bool g_motoFlip=false;
bool navMotoPortraitFlip(void){return g_motoFlip;}
static volatile bool g_motoMap = false;
bool navMotoMapMode(void) { return g_motoMap; }
static void motoClearNav(void) {
    portENTER_CRITICAL(&g_driveMux);
    g_man.valid=false; g_pos.valid=false; g_route.count=0; g_driveDemo=false;
    portEXIT_CRITICAL(&g_driveMux);
    g_man2.valid=false; g_eta.valid=false; g_camera.valid=false; g_routeCont.count=0;
    g_manDirty=true; g_man2Dirty=true; g_posDirty=true; g_etaDirty=true;
    g_routeDirty=true; g_contDirty=true; g_cameraDirty=true;
    g_motoMap=false;
    clearRoadScene();
}

// RGB565 PackBits; each token has length-1 in low 7 bits.
// High bit = repeated 16-bit pixel, otherwise N literal LE pixels.
static size_t shotEncode(const uint16_t *raw, size_t n, uint8_t *out) {
    size_t i=0,k=0;
    auto run=[&](size_t pos)->size_t {
        size_t r=1;
        while(r<128 && pos+r<n && raw[pos+r]==raw[pos]) ++r;
        return r;
    };
    auto put=[&](uint16_t v){out[k++]=(uint8_t)v;out[k++]=(uint8_t)(v>>8);};
    while(i<n){
        size_t r=run(i);
        if(r>=2){
            out[k++]=0x80|(uint8_t)(r-1);put(raw[i]);i+=r;
        }else{
            size_t a=i++;
            while(i<n && i-a<128 && run(i)<2)++i;
            out[k++]=(uint8_t)(i-a-1);
            for(size_t j=a;j<i;++j)put(raw[j]);
        }
    }
    return k;
}
static uint32_t shotCRC(const uint8_t *p,size_t n){
    uint32_t crc=~0u;
    while(n--){
        crc^=*p++;
        for(int bit=0;bit<8;bit++)crc=(crc>>1)^((crc&1)?0xEDB88320u:0u);
    }
    return ~crc;
}

// MOTOHUD_SCREENSHOT_V22 -- capture requested on BLE, pixels copied by UI loop.
// Existing characteristic/UUID and BLE advertising are unchanged.
static portMUX_TYPE shotMux=portMUX_INITIALIZER_UNLOCKED;
static uint8_t *shotData=nullptr;
static uint16_t *shotRaw=nullptr;
static constexpr uint32_t SHOT_PIXELS=172u*320u;
static constexpr uint32_t SHOT_CAP=SHOT_PIXELS*3u;
static uint8_t shotPhase=0; // idle=0, pending=1, rendering=2, ready=3, error=4
static uint16_t shotId=0,shotW=0,shotH=0,shotMax=20;
static uint32_t shotEpoch=0,shotLast=0,shotSize=0,shotOffset=0,shotCrc=0;
static bool shotMeta=false;
static void shotLE16(uint8_t *p,uint16_t v){p[0]=v;p[1]=v>>8;}
static void shotLE32(uint8_t *p,uint32_t v){for(int i=0;i<4;i++)p[i]=v>>(8*i);}
static void shotReset(){
    portENTER_CRITICAL(&shotMux);
    ++shotEpoch;shotPhase=0;shotOffset=0;
    portEXIT_CRITICAL(&shotMux);
}
static bool shotActive(){
    uint32_t now=millis();
    portENTER_CRITICAL(&shotMux);
    if(shotPhase && (uint32_t)(now-shotLast)>180000u){
        ++shotEpoch;shotPhase=0;
    }
    bool active=shotPhase!=0;
    portEXIT_CRITICAL(&shotMux);
    return active;
}
static void shotCommand(const uint8_t *p,int len){
    if(len<3)return;
    uint16_t id=(uint16_t)p[1]|((uint16_t)p[2]<<8);
    if(p[0]==2){
        portENTER_CRITICAL(&shotMux);
        if(shotId==id){++shotEpoch;shotPhase=0;shotOffset=0;}
        portEXIT_CRITICAL(&shotMux);
        return;
    }
    if(p[0]!=1 || len!=5)return;
    uint16_t limit=(uint16_t)p[3]|((uint16_t)p[4]<<8);
    uint32_t now=millis();
    portENTER_CRITICAL(&shotMux);
    ++shotEpoch;shotId=id;shotMax=limit<20?20:(limit>244?244:limit);
    shotPhase=1;shotLast=now;shotMeta=false;shotOffset=0;
    portEXIT_CRITICAL(&shotMux);
    ESP_LOGI(TAG,"[nav] screenshot requested id=%u max=%u",(unsigned)id,(unsigned)limit);
}
// UI loop only: take consistent copy of the last composited display sprite.
void navScreenshotPoll(LGFX_Sprite &spr){
    uint32_t epoch;
    portENTER_CRITICAL(&shotMux);
    if(shotPhase!=1){portEXIT_CRITICAL(&shotMux);return;}
    epoch=shotEpoch;shotPhase=2;
    portEXIT_CRITICAL(&shotMux);
    const int w=spr.width(),h=spr.height();
    if(!shotRaw)shotRaw=(uint16_t*)heap_caps_malloc(SHOT_PIXELS*2u,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT);
    if(!shotData)shotData=(uint8_t*)heap_caps_malloc(SHOT_CAP,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT);
    const bool ok=shotRaw && shotData && spr.getBuffer() &&
        ((w==172 && h==320)||(w==320 && h==172));
    uint32_t size=0,crc=0;
    if(ok){
        for(int y=0;y<h;y++){
            for(int x=0;x<w;x++)shotRaw[y*w+x]=spr.readPixel(x,y);
            if((y&31)==31)delay(1);
        }
        size=(uint32_t)shotEncode(shotRaw,SHOT_PIXELS,shotData);
        crc=shotCRC(shotData,size);
    }
    portENTER_CRITICAL(&shotMux);
    if(epoch==shotEpoch && shotPhase==2){
        if(ok){shotW=w;shotH=h;shotSize=size;shotCrc=crc;shotPhase=3;}
        else shotPhase=4;
    }
    portEXIT_CRITICAL(&shotMux);
    ESP_LOGI(TAG,"[nav] screenshot %s %dx%d %lu bytes",ok?"ready":"failed",w,h,(unsigned long)size);
}
// Read response length always below ATT MTU-1, preventing long read offsets.
// Only Android's next GATT read advances the stream; no notification bursts.
static size_t shotPacket(uint8_t *pkt){
    size_t n=6;
    uint32_t now=millis();
    portENTER_CRITICAL(&shotMux);
    if(!shotPhase){
        portEXIT_CRITICAL(&shotMux);
        return 0;
    }
    shotLast=now;
    pkt[0]='M';pkt[1]='H';pkt[2]=1;pkt[3]=0;shotLE16(pkt+4,shotId);
    if(shotPhase==4){pkt[3]=3;}
    else if(shotPhase==3){
        if(!shotMeta){
            pkt[3]=1;shotLE16(pkt+6,shotW);shotLE16(pkt+8,shotH);
            shotLE32(pkt+10,shotSize);shotLE32(pkt+14,shotCrc);n=18;shotMeta=true;
        }else if(shotOffset<shotSize){
            pkt[3]=2;shotLE32(pkt+6,shotOffset);
            uint32_t take=shotSize-shotOffset;
            if(take>(uint32_t)(shotMax-10))take=shotMax-10;
            memcpy(pkt+10,shotData+shotOffset,take);n=10+take;shotOffset+=take;
        }else pkt[3]=4;
    }
    portEXIT_CRITICAL(&shotMux);
    return n;
}
static void shotRead(BLECharacteristic *c){
    uint8_t pkt[244];size_t n=shotPacket(pkt);
    if(n)c->setValue(pkt,n);else c->setValue("NAV-OSM ready");
}

// MOTOHUD_DRIVE_V23 -- one consistent pose, turn and route window.
static void parseDrive(const uint8_t *p,int len){
    if(len<18 || p[0]!=1 || (p[1]&~3u))return;
    const bool active=(p[1]&1)!=0,demo=(p[1]&2)!=0;
    const int32_t la=sceneI32(p+2),lo=sceneI32(p+6);
    const int speed=p[10],heading=p[11]|(p[12]<<8);
    const int dist=p[13]|(p[14]<<8),turn=p[15],slen=p[16],count=p[17];
    if(la < -850511000 || la > 850511000 || lo < -1800000000 || lo > 1800000000 ||
       heading>=360 || turn>7 || slen>=NAV_MAX_STREET || count>56 ||
       (!active && count!=0) || len!=18+slen+4*count) return;
    static NavRoute route;route.count=0;route.zoom=13;
    for(int i=0;i<count;i++){
        const uint8_t *v=p+18+slen+4*i;
        int64_t a=(int64_t)la+(int32_t)sceneI16(v)*100;
        int64_t b=(int64_t)lo+(int32_t)sceneI16(v+2)*100;
        if(a < -850511000 || a > 850511000 || b < -1800000000 || b > 1800000000)return;
        route.pts[route.count].lat=a/1e7;
        route.pts[route.count].lon=b/1e7;
        route.count++;
    }
    NavPos pos={};pos.valid=true;pos.lat=la/1e7;pos.lon=lo/1e7;pos.spd=speed;
    pos.hdg=heading;pos.limit=0;
    NavManeuver man={};man.valid=active;man.dist=dist;
    strncpy(man.maneuver,navManeuverName((uint8_t)turn),sizeof man.maneuver-1);
    memcpy(man.street,p+18,slen);man.street[slen]=0;
    portENTER_CRITICAL(&g_driveMux);
    const bool routeChanged=active || g_route.count!=0;
    g_pos=pos;g_man=man;g_route=route;g_driveDemo=demo;
    portEXIT_CRITICAL(&g_driveMux);
    g_posDirty=true;g_manDirty=true;if(routeChanged)g_routeDirty=true;
    // A stale continuation from a legacy client cannot appear on the new route.
    if(g_routeCont.count){g_routeCont.count=0;g_contDirty=true;}
    ESP_LOGI(TAG,"[nav] drive: %d pts hdg=%d d=%dm demo=%d",count,heading,dist,(int)demo);
}
bool navPortraitCopy(NavPos &pos,NavManeuver &man,NavRoute &route){
    portENTER_CRITICAL(&g_driveMux);
    pos=g_pos;man=g_man;route=g_route;bool demo=g_driveDemo;
    portEXIT_CRITICAL(&g_driveMux);
    return demo;
}

static void dispatchBinary(uint8_t type, const uint8_t *p, int len) {
  switch (type) {
    case 0x01: parseRouteBin(p, len);      break;
    case 0x02: parsePosBin(p, len);        break;
    case 0x03: parseNavBin(p, len);        break;
    case 0x04: parseEtaBin(p, len);        break;
    case 0x05: parseClockBin(p, len);      break;
    case 0x06: parseRouteContBin(p, len);  break;
    case 0x07: parseWeatherBin(p, len);    break;
    case 0x08: parseNav2Bin(p, len);       break;
    case 0x09: parseCameraBin(p, len);     break;
    case 0x0E: parseDrive(p,len); break;
    case 0x0D: shotCommand(p,len); break;
    case 0x0C: parseRoadScene(p, len); break;
    case 0x0B:
      if (len>=1) {
        if (p[0]==0) motoClearNav();
        else if (p[0]==1 || p[0]==2) { g_motoMap=(p[0]==2); g_manDirty=true; }
        else if (p[0]==3) { portENTER_CRITICAL(&g_driveMux);g_pos.valid=false;portEXIT_CRITICAL(&g_driveMux);g_posDirty=true; }
        else if (p[0]==4) { g_motoFlip=!g_motoFlip; g_manDirty=true; }
      }
      break;
    default:
      ESP_LOGI(TAG, "[nav] unknown binary type %d (%d bytes)", type, len);
      break;
  }
}

static void finalizePacket(void) {
  if (rx_len <= 0) return;
  rx_buf[rx_len] = 0;
  if (strstr(rx_buf, "<route")) parseRoute(rx_buf);
  else if (strstr(rx_buf, "<nav")) parseNav(rx_buf);
  else if (strstr(rx_buf, "<pos")) parsePos(rx_buf);
  else if (strstr(rx_buf, "<eta")) parseEta(rx_buf);
  else if (strstr(rx_buf, "<clock")) parseClock(rx_buf);
  else ESP_LOGI(TAG, "[nav] unknown packet (%d bytes)", rx_len);
  rx_len = 0;
}

static void rx_put(char b) {
  if (rx_len < RX_BUF_MAX - 1) rx_buf[rx_len++] = b;
  rx_buf[rx_len] = 0;

  /* binary frames — length-framed, may span multiple chunked writes */
  if (rx_len >= 2 && (uint8_t)rx_buf[0] == BIN_MAGIC0 && (uint8_t)rx_buf[1] == BIN_MAGIC1) {
    while (rx_len >= 5) {
      uint8_t type = (uint8_t)rx_buf[2];
      int len = (uint8_t)rx_buf[3] | ((uint8_t)rx_buf[4] << 8);
      if (len > RX_BUF_MAX - 8) { rx_len = 0; return; }   /* bogus frame, drop */
      if (rx_len < 5 + len) return;                        /* wait for more chunks */
      dispatchBinary(type, (const uint8_t *)rx_buf + 5, len);
      int total = 5 + len;
      memmove(rx_buf, rx_buf + total, rx_len - total);
      rx_len -= total;
      rx_buf[rx_len] = 0;
      if (rx_len < 2 || (uint8_t)rx_buf[0] != BIN_MAGIC0 || (uint8_t)rx_buf[1] != BIN_MAGIC1) break;
    }
    return;
  }

  /* legacy XML path (finalize on closing tag / 0x00) */
  if (b == 0) { finalizePacket(); return; }

  int n = rx_len;
  if (n >= 7 && strcmp(rx_buf + n - 7, "</route>") == 0) finalizePacket();
  else if (n >= 6 && strcmp(rx_buf + n - 6, "</nav>") == 0) finalizePacket();
  else if (n >= 6 && strcmp(rx_buf + n - 6, "</pos>") == 0) finalizePacket();
  else if (n >= 6 && strcmp(rx_buf + n - 6, "</eta>") == 0) finalizePacket();
  else if (n >= 8 && strcmp(rx_buf + n - 8, "</clock>") == 0) finalizePacket();
}

/* ================= GATT callbacks (vendor demo pattern) ================= */

// MOTOHUD_LINKGUARD_V32
// The GAP observer reports the real start result. Do not periodically stop a
// healthy advertiser: Android may be in the middle of creating a connection.
static portMUX_TYPE g_linkMux=portMUX_INITIALIZER_UNLOCKED;
static bool g_advPending=false,g_advAwait=false;
static unsigned g_advTries=0;
static TickType_t g_advSince=0,g_retrySince=0;
static bool g_peerValid=false,g_linkUsed=false,g_idleAttempted=false;
static TickType_t g_linkSince=0;
static uint8_t g_peerAddr[6]={};
static void linkUsed(){
    portENTER_CRITICAL(&g_linkMux);
    g_linkUsed=true;
    portEXIT_CRITICAL(&g_linkMux);
}
static void navGapObserver(esp_gap_ble_cb_event_t event,esp_ble_gap_cb_param_t *param){
    if(event==ESP_GAP_BLE_ADV_START_COMPLETE_EVT){
        int status=(int)param->adv_start_cmpl.status;
        TickType_t now=xTaskGetTickCount();
        portENTER_CRITICAL(&g_linkMux);
        g_advAwait=false;
        if(!g_connected){
            g_advPending=status!=ESP_BT_STATUS_SUCCESS;
            if(g_advPending)g_retrySince=now;
            else g_advTries=0;
        }
        portEXIT_CRITICAL(&g_linkMux);
        ESP_LOGI(TAG,"[nav] GAP ADV_START status=%d",status);
    }else if(event==ESP_GAP_BLE_ADV_STOP_COMPLETE_EVT){
        ESP_LOGI(TAG,"[nav] GAP ADV_STOP status=%d",(int)param->adv_stop_cmpl.status);
    }
}
static void navGattObserver(esp_gatts_cb_event_t event,esp_gatt_if_t iface,esp_ble_gatts_cb_param_t *param){
    (void)iface;
    if(event==ESP_GATTS_CONNECT_EVT){
        portENTER_CRITICAL(&g_linkMux);
        memcpy(g_peerAddr,param->connect.remote_bda,6);
        g_peerValid=true;
        portEXIT_CRITICAL(&g_linkMux);
        ESP_LOGI(TAG,"[nav] GATTS CONNECT conn=%u",(unsigned)param->connect.conn_id);
    }else if(event==ESP_GATTS_DISCONNECT_EVT){
        portENTER_CRITICAL(&g_linkMux);
        g_peerValid=false;
        portEXIT_CRITICAL(&g_linkMux);
        ESP_LOGI(TAG,"[nav] GATTS DISCONNECT reason=0x%02x",(unsigned)param->disconnect.reason);
    }
}
static void linkOnConnect(){
    TickType_t now=xTaskGetTickCount();
    portENTER_CRITICAL(&g_linkMux);
    g_connected=true;
    g_advAwait=false;g_advPending=false;g_advTries=0;
    g_linkUsed=false;g_idleAttempted=false;g_linkSince=now;
    portEXIT_CRITICAL(&g_linkMux);
}
static void linkOnDisconnect(){
    TickType_t now=xTaskGetTickCount();
    portENTER_CRITICAL(&g_linkMux);
    g_connected=false;
    g_advAwait=false;g_advPending=true;g_advTries=0;g_retrySince=now;
    g_peerValid=false;g_linkUsed=false;
    portEXIT_CRITICAL(&g_linkMux);
}
static void navStartAdvertising(){
    TickType_t now=xTaskGetTickCount();
    portENTER_CRITICAL(&g_linkMux);
    if(g_connected){portEXIT_CRITICAL(&g_linkMux);return;}
    g_advPending=false;g_advAwait=true;g_advSince=now;++g_advTries;
    unsigned attempt=g_advTries;
    portEXIT_CRITICAL(&g_linkMux);

    // The patch copies the initial, board-specific advertising settings here.
    BLEAdvertising *adv = BLEDevice::getAdvertising();
    adv->reset();
  adv->addServiceUUID(SERVICE_UUID);
  adv->setScanResponse(true);
    adv->setScanFilter(false, false);
    adv->setMinInterval(128);
    adv->setMaxInterval(192);
    adv->setMinPreferred(12);
    adv->setMaxPreferred(24);
    ESP_LOGI(TAG,"[nav] GAP start requested, attempt=%u",attempt);
    BLEDevice::startAdvertising();
}
static void link_guard_task(void *arg){
    (void)arg;
    for(;;){
        vTaskDelay(pdMS_TO_TICKS(250));
        TickType_t now=xTaskGetTickCount();
        bool restart=false,expired=false,exhausted=false,dropIdle=false;
        uint8_t peer[6]={};
        portENTER_CRITICAL(&g_linkMux);
        if(!g_connected){
            if(g_advAwait && now-g_advSince>=pdMS_TO_TICKS(5000)){
                g_advAwait=false;g_advPending=true;g_retrySince=now;expired=true;
            }
            if(g_advPending && now-g_retrySince>=pdMS_TO_TICKS(1200)){
                if(g_advTries<4)restart=true;
                else{g_advPending=false;exhausted=true;}
            }
        }else if(g_peerValid && !g_linkUsed && !g_idleAttempted &&
                 now-g_linkSince>=pdMS_TO_TICKS(60000)){
            // A GATT client that never reads/writes any nav/weather data
            // must not hold the board slot forever. Never drop an active link.
            g_idleAttempted=true;memcpy(peer,g_peerAddr,6);dropIdle=true;
        }
        portEXIT_CRITICAL(&g_linkMux);
        if(expired)ESP_LOGW(TAG,"[nav] GAP ADV_START callback timeout");
        if(exhausted)ESP_LOGE(TAG,"[nav] GAP retry limit; check controller log");
        if(restart)navStartAdvertising();
        if(dropIdle){
            // Recheck after leaving the lock, in case the client became active.
            portENTER_CRITICAL(&g_linkMux);
            bool stillIdle=g_connected && g_peerValid && !g_linkUsed &&
                           memcmp(peer,g_peerAddr,6)==0;
            portEXIT_CRITICAL(&g_linkMux);
            if(stillIdle){
                esp_err_t err=esp_ble_gap_disconnect(peer);
                ESP_LOGW(TAG,"[nav] idle GATT client released, result=%d",(int)err);
            }
        }
    }
}

#include "wifi_link.inc"

class NavCharCB : public BLECharacteristicCallbacks {
  void onRead(BLECharacteristic *c) override {
    if(!navTransportTake())return;
    if(g_wifiLinked)c->setValue("WIFI active");
    else {linkUsed();shotRead(c);}
    navTransportGive();
  }
  void onWrite(BLECharacteristic *c) override {
    if(!navTransportTake())return;
    if(g_wifiLinked){navTransportGive();return;}
    linkUsed();g_bleWrote=true;g_bleWriteAt=xTaskGetTickCount();
    /* Use the RAW value, NOT c_str(): binary frames contain 0x00 bytes in the
     * middle (length high-byte, distances, empty streets...), and c_str()
     * truncates at the first NUL — which made the parser wait forever.
     * getValue() returns an Arduino String built with an explicit length, so
     * length()/operator[] are NUL-safe. */
    String v = c->getValue();
    for (size_t i = 0; i < v.length(); i++) rx_put(v[i]);
    navTransportGive();
  }
};

/* Weather service: same binary framing (0xAA 0x55 type 0x07 ...) — reuse the
 * shared parser via rx_put so weather and nav share one code path. */
class WeatherCharCB : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic *c) override {
    if(!navTransportTake())return;
    if(g_wifiLinked){navTransportGive();return;}
    linkUsed();g_bleWrote=true;g_bleWriteAt=xTaskGetTickCount();
    String v = c->getValue();
    for (size_t i = 0; i < v.length(); i++) rx_put(v[i]);
    navTransportGive();
  }
};



class NavSrvCB : public BLEServerCallbacks {
  void onConnect(BLEServer *s) override {
    linkOnConnect();
    if(navTransportTake()){
        g_bleWrote=false;
        if(!g_wifiLinked)shotReset();
        navTransportGive();
    }
    g_manDirty=true;
    ESP_LOGI(TAG, "[nav] BLE connected (GATT link established)");
  }
  void onDisconnect(BLEServer *s) override {
    linkOnDisconnect();
    if(navTransportTake()){
        g_bleWrote=false;
        if(!g_wifiLinked){shotReset();motoClearNav();rx_len=0;rx_buf[0]=0;}
        navTransportGive();
    }
    ESP_LOGI(TAG, "[nav] BLE disconnected");
  }
};

/* ================= public API ================= */

static void gps_ble_task(void *arg);   /* defined after bleNavBegin */

void bleNavBegin(void) {
  g_transportLock=xSemaphoreCreateMutex();
  if(!g_transportLock)ESP_LOGE(TAG,"[nav] transport mutex failed; WiFi disabled");
  // MOTOHUD_ANDROID_COMPAT_V1

  uint8_t original[6] = {};
  uint8_t local[6] = {};

  esp_err_t err = esp_read_mac(original, ESP_MAC_BT);

  if (err == ESP_OK)
      err = esp_derive_local_mac(local, original);

  if (err == ESP_OK)
      err = esp_iface_mac_addr_set(local, ESP_MAC_BT);

  ESP_LOGI(TAG,
      "[nav] BLE identity result=%s, new MAC=" MACSTR,
      esp_err_to_name(err), MAC2STR(local));

  BLEDevice::init(ADV_NAME);

  /* Larger ATT MTU: the route (~44-100 B) then arrives as ONE ATT write instead
   * of several small packets, which avoids the intermittent multi-packet RX path
   * that asserts the BLE controller buffer pool (ble_util_buf.c / rwble.c) and
   * trips the interrupt WDT on this board. */
  esp_err_t mtuResult=esp_ble_gatt_set_local_mtu(247);
  ESP_LOGI(TAG,"[nav] local MTU 247, result=%d",(int)mtuResult);

  BLEServer *server = BLEDevice::createServer();
  server->setCallbacks(new NavSrvCB());

  BLEService *svc = server->createService(SERVICE_UUID);
  BLECharacteristic *chr = svc->createCharacteristic(
      CHAR_UUID,
      BLECharacteristic::PROPERTY_READ |
          BLECharacteristic::PROPERTY_WRITE |
          BLECharacteristic::PROPERTY_WRITE_NR |
          BLECharacteristic::PROPERTY_NOTIFY);
  chr->setCallbacks(new NavCharCB());
  chr->addDescriptor(new BLE2902());
  chr->setValue("NAV-OSM ready");
  g_navChar = chr;   /* used to push GPS NMEA to the phone (NOTIFY) */
  svc->start();

  /* --- second service: weather (phone -> ESP) --- */
  BLEService *wsvc = server->createService(WEATHER_SERVICE_UUID);
  BLECharacteristic *wchr = wsvc->createCharacteristic(
      WEATHER_CHAR_UUID,
      BLECharacteristic::PROPERTY_WRITE |
          BLECharacteristic::PROPERTY_WRITE_NR);
  wchr->setCallbacks(new WeatherCharCB());
  g_weatherChar = wchr;
  wsvc->start();

  BLEDevice::setCustomGapHandler(navGapObserver);
  BLEDevice::setCustomGattsHandler(navGattObserver);
  navStartAdvertising();
  if(xTaskCreate(link_guard_task, "link_guard", 4096, NULL, 4, NULL)!=pdPASS)
    ESP_LOGE(TAG,"[nav] link guard task allocation failed");

  /* GPS broadcast: when enabled + a phone is connected, push raw NMEA to the
   * phone on the nav char's NOTIFY (one line per ~1s when a fix is flowing). */
  xTaskCreate(gps_ble_task, "gps_ble", 4096, NULL, 4, NULL);

  ESP_LOGI(TAG, "[nav] BLE up, advertising as %s", ADV_NAME);
}

/* Push queued raw NMEA lines to the phone while broadcast is enabled.
 * notify() is a no-op when no client is subscribed, so the guard is just
 * connection + the user's broadcast toggle. Rate is 1 Hz — the user asked for
 * a 1 Hz GPS broadcast, not 10 Hz (was pdMS_TO_TICKS(100)). */
static void gps_ble_task(void *arg) {
  char line[128];
  for (;;) {
    if (g_connected && !g_wifiLinked && !shotActive() && gps_broadcast_enabled() && g_navChar) {
      int n = gps_read_nmea(line, sizeof line);
      if (n > 0) {
        g_navChar->setValue((uint8_t *)line, n);
        g_navChar->notify();
      }
    }
    vTaskDelay(pdMS_TO_TICKS(1000));   /* 1 Hz GPS broadcast */
  }
}

bool navConnected(void) { return g_connected || g_wifiLinked; }

bool navRouteDirty(void)   { return g_routeDirty; }
void navRouteClearDirty(void)   { g_routeDirty = false; }
bool navContDirty(void)   { return g_contDirty; }
void navContClearDirty(void)   { g_contDirty = false; }
bool navManeuverDirty(void) { return g_manDirty; }
void navManeuverClearDirty(void) { g_manDirty = false; }
bool navMan2Dirty(void) { return g_man2Dirty; }
void navMan2ClearDirty(void) { g_man2Dirty = false; }
bool navPosDirty(void)      { return g_posDirty; }
void navPosClearDirty(void)     { g_posDirty = false; }

const NavRoute*    navGetRoute(void)    { return &g_route; }
const NavRoute*    navGetRouteCont(void) { return &g_routeCont; }
const NavManeuver* navGetManeuver(void) { return &g_man; }
const NavManeuver* navGetManeuver2(void) { return &g_man2; }
const NavPos*      navGetPos(void)      { return &g_pos; }
const NavEta*      navGetEta(void)      { return &g_eta; }
const NavClock*    navGetClock(void)    { return &g_clock; }
const NavWeather*  navGetWeather(void)  { return &g_weather; }
const NavCamera*   navGetCamera(void)   { return &g_camera; }

bool navEtaDirty(void)   { return g_etaDirty; }
void navEtaClearDirty(void)   { g_etaDirty = false; }
bool navClockDirty(void) { return g_clockDirty; }
void navClockClearDirty(void) { g_clockDirty = false; }
bool navWeatherDirty(void) { return g_weatherDirty; }
void navWeatherClearDirty(void) { g_weatherDirty = false; }
bool navCameraDirty(void) { return g_cameraDirty; }
void navCameraClearDirty(void) { g_cameraDirty = false; }

void navSetGpsBroadcast(bool on) { gps_set_broadcast(on); }
bool navGpsBroadcast(void) { return gps_broadcast_enabled(); }
