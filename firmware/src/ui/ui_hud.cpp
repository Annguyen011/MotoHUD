/**
 * ui_hud.cpp — navigation HUD drawing (ui_hud.h).
 * Split out of ui_controls.cpp (2026-08-15 refactor, behavior-preserving).
 */
#include "ui_hud.h"
#include "ui_icon_cache.h"   /* ui_icon_push, ui_draw_arrow_icon */
#include "ui_settings.h"     /* ui_nav_mode, ui_nav_mode_label, UI_MODE_* */
#include "app_config.h"      /* SCREEN_W/H, NAV_MAX_* */
#include "display_panel.h"   /* display (font selftest sprite parent) */
#include "mercator.h"        /* lon2wx / lat2wy */
#include "ble_nav.h"         /* navGet* navigation state */
#include "map_view.h"        /* map_rotation(), map_ref_lon/lat() */
#include "nav_font_vn.h"     /* FontVN (Vietnamese unifont) — only TU with the font data */
#include <Arduino.h>
#include <string.h>
#include <math.h>
#include "esp_log.h"

/* Smooth arrow heading: the GPS POS frame arrives ~1 Hz, so drawing the arrow
 * at the raw heading each time makes it JUMP between fixes. Instead we keep the
 * currently-drawn heading and ease it toward the target every redraw (the loop
 * redraws far faster than GPS), so the arrow glides smoothly like a real car.
 * Angles are kept in [0,360); s_arrowValid guards the very first fix. */
static float  s_arrowHdg   = 0.0f;
static bool   s_arrowValid = false;
#define ARROW_EASE_FACTOR  0.22f   /* per-redraw fraction toward the target */
#define ARROW_DEADBAND_DEG 3.0f    /* ignore heading wobble < 3deg (no arrow jitter while the map holds) */

/* ================= next-movement banner arrow =================
 * Green rounded badge with a white turn arrow (like the navbridge back-arrow):
 * straight up for straight/arrive, bent left/right for turns, left for u-turn.
 */
static void drawBannerArrow(LGFX_Sprite &dst, int cx, int cy, const char *man, float scale = 0.7f) {
  /* White Material turn arrow (banner uses 0.7f; the 2-step HUD passes bigger). */
  const char *icon = "straight";
  if      (!strcmp(man, "left"))         icon = "turn_left";
  else if (!strcmp(man, "slight-left"))  icon = "turn_slight_left";
  else if (!strcmp(man, "right"))        icon = "turn_right";
  else if (!strcmp(man, "slight-right")) icon = "turn_slight_right";
  else if (!strcmp(man, "u-turn"))       icon = "u_turn";
  ui_icon_push(icon, &dst, cx, cy, scale);
}

/* Build the guidance line: show the FULL street name. The turn arrow badge
 * already shows the maneuver, so the verbose "Turn left onto" / "Stay on"
 * prefixes are dropped — they were eating the banner width and forcing the
 * street name to be truncated. */
static void buildInstruction(const NavManeuver *man, char *out, size_t n) {
  const char *street = man->street; /* raw UTF-8 — rendered by FontVN */
  const char *m = man->maneuver;
  if (street[0]) {
    snprintf(out, n, "%s", street);
    return;
  }
  /* no street info — fall back to a short maneuver label */
  const char *lbl = "Straight";
  if      (!strcmp(m, "left"))         lbl = "Turn left";
  else if (!strcmp(m, "right"))        lbl = "Turn right";
  else if (!strcmp(m, "slight-left"))  lbl = "Slight left";
  else if (!strcmp(m, "slight-right")) lbl = "Slight right";
  else if (!strcmp(m, "u-turn"))       lbl = "U-turn";
  else if (!strcmp(m, "roundabout"))   lbl = "Roundabout";
  else if (!strcmp(m, "arrive"))       lbl = "Arrive";
  snprintf(out, n, "%s", lbl);
}

/* ---- weather: procedural icon + compact widget in its own box (top-right,
 *      below the 100px guidance panel, so it never overlaps the guidance) ---- */
static void drawWeatherIcon(LGFX_Sprite &spr, int cx, int cy, int code)
{
  const uint16_t SUN   = spr.color565(255, 214, 70);
  const uint16_t CLOUD = spr.color565(214, 218, 224);
  const uint16_t RAIN  = spr.color565(120, 180, 255);
  const uint16_t BOLT  = spr.color565(255, 200, 40);

  int type;   /* classify WMO weather code -> icon type */
  if (code == 0) type = 0;                                      /* clear */
  else if (code <= 2) type = 1;                                 /* partly cloudy */
  else if (code <= 3) type = 2;                                 /* overcast */
  else if (code <= 48) type = 3;                                /* fog */
  else if (code <= 67 || (code >= 80 && code <= 82)) type = 4;  /* rain */
  else if (code <= 77) type = 5;                                /* snow */
  else type = 6;                                                /* thunderstorm */

  if (type == 0 || type == 1) {                                 /* sun */
    spr.fillCircle(cx, cy, 7, SUN);
    for (int a = 0; a < 8; a++) {
      float r = a * M_PI / 4.0f;
      int x0 = cx + (int)roundf(11.0f * cosf(r));
      int y0 = cy + (int)roundf(11.0f * sinf(r));
      int x1 = cx + (int)roundf(16.0f * cosf(r));
      int y1 = cy + (int)roundf(16.0f * sinf(r));
      spr.drawLine(x0, y0, x1, y1, SUN);
    }
  }
  if (type >= 1) {                                              /* cloud */
    spr.fillCircle(cx - 1, cy + 1, 8, CLOUD);
    spr.fillCircle(cx - 6, cy + 3, 6, CLOUD);
    spr.fillCircle(cx + 5, cy + 3, 6, CLOUD);
    spr.fillRect(cx - 10, cy + 2, 21, 6, CLOUD);
    if (type == 1) spr.fillCircle(cx - 1, cy + 1, 6, SUN);      /* sun peeking */
  }
  if (type == 4) {                                              /* rain */
    for (int i = 0; i < 3; i++) {
      int dx = cx - 5 + i * 5;
      spr.drawLine(dx, cy + 9, dx - 2, cy + 14, RAIN);
    }
  } else if (type == 5) {                                       /* snow */
    for (int i = 0; i < 3; i++) spr.fillCircle(cx - 5 + i * 5, cy + 11, 2, TFT_WHITE);
  } else if (type == 6) {                                       /* thunderstorm */
    spr.fillTriangle(cx, cy + 8, cx + 7, cy + 8, cx + 2, cy + 14, BOLT);
    spr.fillTriangle(cx + 3, cy + 10, cx + 9, cy + 10, cx + 6, cy + 16, BOLT);
  } else if (type == 3) {                                       /* fog */
    spr.drawLine(cx - 8, cy + 9, cx + 8, cy + 9, CLOUD);
    spr.drawLine(cx - 6, cy + 12, cx + 6, cy + 12, CLOUD);
  }
}

static void drawWeatherWidget(LGFX_Sprite &spr)
{
  const NavWeather *wx = navGetWeather();
  if (!wx || !wx->valid) return;

  const uint16_t BG = 0x2104;                  /* dark graphite (matches banner) */
  const int w = 98, h = 40;
  const int bx = SCREEN_W - w - 6;
  const int by = 50;                           /* below the 46px guidance strip */
  spr.fillRoundRect(bx, by, w, h, 10, BG);
  spr.drawRoundRect(bx, by, w, h, 10, 0x39E7); /* subtle border */

  drawWeatherIcon(spr, bx + 18, by + 18, wx->code);

  spr.setTextColor(TFT_WHITE, BG);
  spr.setTextFont(2);
  spr.setCursor(bx + 36, by + 7);
  spr.print(wx->tempC);
  spr.print("C");
  spr.setTextFont(1);
  spr.setTextColor(0xCED8, BG);
  spr.setCursor(bx + 36, by + 27);
  spr.print(wx->humidity);
  spr.print("%");
}

/* ---- speed-camera alert: amber badge with a camera glyph + distance.
 *      Drawn when the phone app announces a camera ahead (BLE 0x09). ---- */
static void drawCameraWidget(LGFX_Sprite &spr, int cx, int cy)
{
  const NavCamera *cam = navGetCamera();
  if (!cam || !cam->valid) return;

  const uint16_t AMBER = spr.color565(255, 176, 0);
  const uint16_t DARK  = 0x2104;

  char label[16];
  snprintf(label, sizeof label, "%s", cam->type == 1 ? "MOBILE CAM" : "CAMERA");
  char dist[16];
  snprintf(dist, sizeof dist, "%d m", cam->dist);

  spr.setFont(&FontVN);
  spr.setTextSize(1);
  int wl = spr.textWidth(label);
  int wd = spr.textWidth(dist);
  int w  = wl + wd + 34;                 /* glyph + paddings */
  int x0 = cx - w / 2, y0 = cy - 13;
  if (x0 < 4) x0 = 4;

  /* amber warning badge */
  spr.fillRoundRect(x0, y0, w, 26, 6, AMBER);
  spr.drawRoundRect(x0, y0, w, 26, 6, TFT_WHITE);

  /* camera glyph: dark body + viewfinder + lens */
  int gx = x0 + 14, gy = y0 + 13;
  spr.fillRoundRect(gx - 7, gy - 4, 14, 9, 2, DARK);
  spr.fillRect(gx - 1, gy - 6, 2, 2, DARK);        /* viewfinder */
  spr.fillCircle(gx + 1, gy, 3, DARK);             /* lens body */
  spr.drawCircle(gx + 1, gy, 3, TFT_WHITE);        /* lens ring */

  spr.setTextColor(TFT_BLACK, AMBER);
  spr.setCursor(x0 + 24, y0 + 7);
  spr.print(label);
  spr.setTextColor(0x5A3800, AMBER);
  spr.setCursor(x0 + w - 4 - wd, y0 + 7);
  spr.print(dist);
  spr.setTextFont(1);
}

/* ---- bottom bar: speed / time / ETA strip ---- */
static void drawBottomBar(LGFX_Sprite &spr) {
    const NavPos *pos=navGetPos();
    const NavEta *eta=navGetEta();
    bool fixed=pos && pos->valid;
    uint16_t bg=spr.color565(12,22,33);
    int x=64,y=SCREEN_H-44,w=192,h=33;
    spr.fillRoundRect(x,y,w,h,9,bg);
    spr.drawRoundRect(x,y,w,h,9,spr.color565(67,101,120));
    spr.setTextFont(2); spr.setTextSize(1.35f);
    spr.setTextColor(TFT_WHITE,bg);
    spr.setCursor(x+10,y+4);
    if (fixed) spr.print(pos->spd);
    else spr.print("--");
    spr.setTextFont(1); spr.setTextSize(1);
    spr.setCursor(x+59,y+8); spr.print("km/h");
    spr.drawLine(x+96,y+6,x+96,y+26,spr.color565(67,101,120));
    spr.setTextColor(spr.color565(161,190,203),bg);
    spr.setCursor(x+105,y+6);
    if (fixed && pos->limit>0) {
        spr.print("LIMIT "); spr.print(pos->limit);
    } else if (fixed) {
        spr.print("GPS OK");
    } else {
        spr.print("NO GPS FIX");
    }
    spr.setCursor(x+105,y+18);
    if (eta && eta->valid) {
        char t[16]; snprintf(t,sizeof t,"ETA %02d:%02d",eta->hour,eta->minute);
        spr.print(t);
    } else {
        spr.print("ZOOM "); spr.print(ZOOM);
    }
    spr.setTextSize(1);
    spr.setTextFont(1);
}


/* Draw the full route the client sends (matches firmware NAV_MAX_ROUTE_POINTS
 * = 256). A plain loop of bounded-per-call wide-line segments is fine on the
 * 8KB loopTask stack; keep an eye on the stack-high-water log if routes get
 * much longer. */
#define MAX_ROUTE_DRAW_PTS 256

/* ---- nav route: drawn on the NORTH-UP world sprite so it rotates with the
 *      map. `spr` (mapWorld) is centered on (refLon,refLat) — the point the
 *      world was last composed at (map_ref_lon/lat) — so the route aligns with
 *      the tiles even while the view scrolls via the blit offset. Called only
 *      when the world is recomposed so the route can't ghost. The car marker
 *      is drawn separately, screen-fixed (ui_draw_nav_marker). ---- */
void ui_draw_nav_route(LGFX_Sprite &spr, double refLon, double refLat, int zoom)
{
  const NavRoute *rt   = navGetRoute();

  double tlX = lon2wx(refLon, zoom) - spr.width() / 2.0;
  double tlY = lat2wy(refLat, zoom) - spr.height() / 2.0;

  /* helper: draw a route polyline as a thick lane. */
  auto drawPoly = [&](const NavRoute *r, float casing, float coreW,
                      uint16_t coreCol, uint16_t casingCol) {
    if (!r || r->count < 2) return;
    int px = 0, py = 0;
    int n = r->count;
    if (n > MAX_ROUTE_DRAW_PTS) n = MAX_ROUTE_DRAW_PTS;
    for (int i = 0; i < n; i++) {
      int sx = (int)lround(lon2wx(r->pts[i].lon, zoom) - tlX);
      int sy = (int)lround(lat2wy(r->pts[i].lat, zoom) - tlY);
      if (i > 0) {
        spr.drawWideLine(px, py, sx, sy, casing, casingCol);
        spr.drawWideLine(px, py, sx, sy, coreW, coreCol);
      }
      px = sx; py = sy;
    }
  };

  /* 0) route CONTINUATION drawn first (faint grey) — where the road goes next,
   *    beyond the near path-ahead. The bright near route draws over it. */
  const NavRoute *rtc = navGetRouteCont();
  if (rtc && rtc->count >= 2) {
    ESP_LOGI("ui", "route-cont draw: %d pts", rtc->count);
    drawPoly(rtc, 2.0f, 1.2f, spr.color565(0xB0, 0xB8, 0xC4),
             spr.color565(0x80, 0x88, 0x94));
  }

  /* 1) route as a thick "lane" (navy casing + bright blue core), ~street width */
  if (rt && rt->count >= 2) {
    uint16_t core = spr.color565(0x38, 0xCB, 0xED);   /* bright Google blue */
    int px = 0, py = 0;
    int n = rt->count;
    if (n > MAX_ROUTE_DRAW_PTS) n = MAX_ROUTE_DRAW_PTS;   /* small path ahead only */
    ESP_LOGI("ui", "route draw: %d pts, first screen=(%d,%d) zoom=%d", n,
             (int)lround(lon2wx(rt->pts[0].lon, zoom) - tlX),
             (int)lround(lat2wy(rt->pts[0].lat, zoom) - tlY), zoom);
    for (int i = 0; i < n; i++) {
      int sx = (int)lround(lon2wx(rt->pts[i].lon, zoom) - tlX);
      int sy = (int)lround(lat2wy(rt->pts[i].lat, zoom) - tlY);
      if (i > 0) {
        /* Thick lane via wide lines: casing (5 px) then core (3 px). One call
         * per segment instead of the old 18 drawLine offset-loop -> far less
         * PSRAM traffic during the redraw burst, so core 0's BLE controller
         * ISR isn't starved (was tripping "Interrupt wdt timeout on CPU0"). */
        spr.drawWideLine(px, py, sx, sy, 4.5f, spr.color565(12,65,108));
        spr.drawWideLine(px, py, sx, sy, 2.8f, core);
      }
      px = sx; py = sy;
    }
  }

}

/* ---- car marker: screen-fixed, drawn AFTER map_render() ----
 * The view is always centered on the car, so the arrow goes at the sprite
 * center. Its screen rotation = eased GPS heading + the map's own rotation
 * (up in heading-up mode, along the road in north-up — same as drawing it on
 * the world then rotating). map_render() fully overwrites mapSprite each
 * frame, so this never leaves a ghost. */
void ui_draw_nav_marker(LGFX_Sprite &spr)
{
  const NavPos *pos = navGetPos();
  if (!pos || !pos->valid) return;

  int sx = spr.width() / 2, sy = spr.height() / 2;
  /* LCD147_NIGHT_NAV_V1: marker uses a solid contrast disc below. */
  /* Ease the drawn heading toward the target GPS heading (shortest-path
   * wrap) so the arrow rotates smoothly instead of jumping every fix. */
  float target = (float)pos->hdg;
  if (!s_arrowValid) {
    s_arrowHdg   = target;
    s_arrowValid = true;
  } else {
    float d = (float)fmod((double)(target - s_arrowHdg + 540.0f), 360.0f) - 180.0f;
    /* deadband: hold the arrow still for small heading wobble so it doesn't
     * shimmer while the map is otherwise static */
    if (fabsf(d) > ARROW_DEADBAND_DEG)
      s_arrowHdg = fmod((double)(s_arrowHdg + d * ARROW_EASE_FACTOR + 360.0f), 360.0f);
  }
  float a=(s_arrowHdg+map_rotation())*M_PI/180.0f;
  auto xx=[&](float f,float side){return sx+(int)lroundf(sinf(a)*f+cosf(a)*side);};
  auto yy=[&](float f,float side){return sy+(int)lroundf(-cosf(a)*f+sinf(a)*side);};
  uint16_t bg=spr.color565(11,23,31), mint=spr.color565(72,236,175);
  spr.fillCircle(sx,sy,16,bg);
  spr.drawCircle(sx,sy,16,spr.color565(63,145,155));
  spr.fillTriangle(xx(12,0),yy(12,0),xx(-8,-8),yy(-8,-8),xx(-8,8),yy(-8,8),mint);
  spr.fillTriangle(xx(-3,0),yy(-3,0),xx(-8,-8),yy(-8,-8),xx(-8,8),yy(-8,8),bg);
}

/* compact text label for a maneuver — used in SIMPLE (text-only) mode so the
 * turn is clear without the arrow icon */
static const char *maneuverText(const char *m) {
  if      (!strcmp(m, "left"))         return "Turn left";
  else if (!strcmp(m, "right"))        return "Turn right";
  else if (!strcmp(m, "slight-left"))  return "Slight left";
  else if (!strcmp(m, "slight-right")) return "Slight right";
  else if (!strcmp(m, "u-turn"))       return "U-turn";
  else if (!strcmp(m, "roundabout"))   return "Roundabout";
  else if (!strcmp(m, "arrive"))       return "Arrive";
  return "Go straight";
}

/* ---- next + next-next guidance, drawn over the FULL map ----
 * A THIN top strip (like a classic nav banner) so it barely covers the map:
 * the next-maneuver arrow badge on the LEFT, the street on the top line and
 * "dist - then <next-next>" on the bottom line. Both lines use the Vietnamese
 * font so accents render correctly (Font1 is ASCII-only). Uses
 * navGetManeuver() / navGetManeuver2() (BLE 0x03/0x08). */
// LCD147_NIGHT_NAV_V1: compact original navigation card for 320x172.
static void nightTurnGlyph(LGFX_Sprite &spr,int x,int y,const char *m) {
    uint16_t white=TFT_WHITE;
    if (!strcmp(m,"left") || !strcmp(m,"slight-left") ||
        !strcmp(m,"right") || !strcmp(m,"slight-right")) {
        int d=strstr(m,"left")?-1:1;
        bool slight=strstr(m,"slight")!=nullptr;
        if (slight) {
            spr.drawWideLine(x,y+12,x,y+3,4.0f,white);
            spr.drawWideLine(x,y+3,x+d*9,y-8,4.0f,white);
            spr.fillTriangle(x+d*13,y-13,x+d*13,y-2,x+d*2,y-12,white);
        } else {
            spr.drawWideLine(x-d*5,y+12,x-d*5,y-4,4.0f,white);
            spr.drawWideLine(x-d*5,y-4,x+d*8,y-4,4.0f,white);
            spr.fillTriangle(x+d*14,y-4,x+d*5,y-11,x+d*5,y+3,white);
        }
    } else if (!strcmp(m,"straight")) {
        spr.fillRect(x-2,y-5,5,18,white);
        spr.fillTriangle(x,y-14,x-8,y-3,x+8,y-3,white);
    } else if (!strcmp(m,"u-turn")) {
        spr.drawWideLine(x+7,y+12,x+7,y-5,4.0f,white);
        spr.drawWideLine(x+7,y-5,x-7,y-5,4.0f,white);
        spr.drawWideLine(x-7,y-5,x-7,y+6,4.0f,white);
        spr.fillTriangle(x-7,y+13,x-13,y+4,x-1,y+4,white);
    } else if (!strcmp(m,"roundabout")) {
        spr.drawCircle(x,y,10,white);
        spr.drawCircle(x,y,9,white);
        spr.fillTriangle(x+11,y-5,x+4,y-9,x+4,y-1,white);
    } else if (!strcmp(m,"arrive")) {
        spr.fillRect(x-7,y-12,2,25,white);
        spr.fillTriangle(x-5,y-12,x+10,y-7,x-5,y-2,white);
    } else {
        spr.setTextFont(2); spr.setTextSize(1);
        spr.setTextColor(white); spr.setCursor(x-4,y-8); spr.print("?");
    }
}

static void drawTwoStepHUD(LGFX_Sprite &spr)
{
    const NavManeuver *n1=navGetManeuver();
    uint16_t bg=spr.color565(12,22,33);
    uint16_t accent=spr.color565(67,211,197);
    if (!n1 || !n1->valid) {
        spr.fillRoundRect(57,4,206,24,8,bg);
        spr.setTextFont(1); spr.setTextSize(1);
        spr.setTextColor(accent,bg);
        spr.setCursor(69,12); spr.print("OFFLINE MAP");
        spr.setTextColor(TFT_WHITE,bg);
        spr.setCursor(222,12); spr.print("Z"); spr.print(ZOOM);
        return;
    }

    spr.fillRoundRect(5,3,SCREEN_W-10,44,9,bg);
    spr.drawRoundRect(5,3,SCREEN_W-10,44,9,spr.color565(67,101,120));
    spr.fillRoundRect(10,7,33,35,7,spr.color565(21,82,83));
    nightTurnGlyph(spr,26,24,n1->maneuver);
    char dist[20];
    if (n1->dist>=1000) snprintf(dist,sizeof dist,"%.1f km",n1->dist/1000.0);
    else if (n1->dist>=0) snprintf(dist,sizeof dist,"%d m",n1->dist);
    else snprintf(dist,sizeof dist,"-- m");
    spr.setTextFont(2); spr.setTextSize(1.45f);
    spr.setTextColor(TFT_WHITE,bg);
    spr.setCursor(51,4); spr.print(dist);
    char street[NAV_MAX_STREET+24];
    buildInstruction(n1,street,sizeof street);
    spr.setFont(&FontVN); spr.setTextSize(1);
    // UTF-8 safe truncation, never write beyond right edge of display.
    bool trunc=false;
    while (street[0] && spr.textWidth(street)>SCREEN_W-68) {
        size_t k=strlen(street)-1;
        while(k>0 && ((unsigned char)street[k]&0xC0)==0x80) --k;
        street[k]=0;
        trunc=true;
    }
    if (trunc) {
        while(street[0] && spr.textWidth(street)>SCREEN_W-86) {
            size_t k=strlen(street)-1;
            while(k>0 && ((unsigned char)street[k]&0xC0)==0x80) --k;
            street[k]=0;
        }
        strncat(street,"...",sizeof street-strlen(street)-1);
    }
    spr.setTextColor(accent,bg);
    spr.setCursor(52,28); spr.print(street);
    spr.setTextFont(1); spr.setTextSize(1);
}


/* ---- screen-fixed HUD: maneuver banner + weather + bottom bar.
 *      Drawn onto the visible sprite AFTER map_render() so these stay upright
 *      while the map turns beneath them. ---- */
/* ---- SIMPLE mode: text-only navigation screen (NO map) ----
 * Fills the whole screen: time/ETA up top, a BIG turn arrow in the middle
 * (same Material icons as the FULL banner — "arrow in the middle" the user
 * asked for), the maneuver + street, distance, next-next, and speed. EVERY
 * line uses FontVN so Vietnamese accents render (Font1/Font2 are ASCII-only).
 * drawMap() does NOT fetch or render the map in this mode — the route is
 * still cached. */
static void drawTextOnlyHUD(LGFX_Sprite &spr)
{
  const uint16_t bg = 0x2104;
  spr.fillScreen(bg);
  spr.setTextWrap(false);
  spr.setFont(&FontVN);
  spr.setTextSize(1);
  spr.setTextColor(TFT_WHITE, bg);

  const NavManeuver *n1 = navGetManeuver();
  if (n1 && n1->valid) {
    char instr[NAV_MAX_STREET + 24];
    buildInstruction(n1, instr, sizeof instr);
    spr.setClipRect(12, 0, SCREEN_W - 24, 46);
    spr.setCursor(12, 9);
    spr.print(instr);
    spr.clearClipRect();

    drawBannerArrow(spr, 100, 77, n1->maneuver, 1.4f);
    spr.setTextFont(4);
    spr.setTextColor(TFT_WHITE, bg);
    spr.setCursor(145, 53);
    if (n1->dist > 0) {
      spr.print(n1->dist);
      spr.print(" m");
    } else {
      spr.print("--");
    }

    const NavManeuver *n2 = navGetManeuver2();
    if (n2 && n2->valid) {
      spr.setFont(&FontVN);
      spr.setTextColor(0xCED8, bg);
      spr.setClipRect(56, 104, SCREEN_W - 112, 24);
      spr.setCursor(56, 107);
      spr.print("then ");
      spr.print(n2->street[0] ? n2->street : n2->maneuver);
      spr.clearClipRect();
    }
  } else {
    spr.setCursor(60, 18);
    spr.print("NAV-OSM");
    spr.setCursor(60, 66);
    spr.print("Waiting for phone");
  }
  drawBottomBar(spr);
  spr.setTextFont(1);
}

void ui_draw_nav_hud(LGFX_Sprite &spr)
{
    if (ui_nav_mode() == UI_MODE_SIMPLE) {
        drawTextOnlyHUD(spr);
        return;
    }

    drawTwoStepHUD(spr);
    drawBottomBar(spr);

    drawCameraWidget(
        spr, SCREEN_W / 2, 63
    );
}


/* ===== DEBUG (temp): verify FontVN glyph coverage. Renders each Vietnamese
 * char + the em-dash separator individually and reports ink + bounding box:
 * ink≈0 => glyph missing from the font. NOTE: uses ESP_LOGI (Serial.* does not
 * reach the host on this USB-Serial/JTAG board). Kept here (ui_hud) so the
 * embedded font data lives in only one translation unit. ===== */
void ui_font_selftest(void)
{
    static const char *chars = "ệộạồừĐễợưươớáéíóúýàèìòùâêôơậặằẵăń–—·Ag";
    LGFX_Sprite spr(&display);
    spr.setPsram(true);
    spr.setColorDepth(16);
    spr.createSprite(48, 32);   /* taller + wider: unifont is 16px, don't clip */
    spr.setFont(&FontVN);
    spr.setTextSize(1);
    spr.setTextColor(0xFFFF, 0x0000);
    ESP_LOGI("font", "SELFTEST start (48x32, cursor 2,26)");
    for (const char *p = chars; *p; ) {
        /* decode one UTF-8 char */
        uint8_t c = (uint8_t)*p;
        int len = 1;
        if      (c >= 0xF0) { len = 4; }
        else if (c >= 0xE0) { len = 3; }
        else if (c >= 0xC0) { len = 2; }
        char one[8] = {0};
        memcpy(one, p, len);
        p += len;

        spr.fillSprite(0x0000);
        spr.setCursor(2, 26);
        spr.print(one);
        uint32_t ink = 0; int minx = 99, miny = 99, maxx = -1, maxy = -1;
        for (int y = 0; y < 32; y++)
            for (int x = 0; x < 48; x++)
                if (spr.readPixelValue(x, y) != 0x0000) {
                    ink++;
                    if (x < minx) { minx = x; }
                    if (x > maxx) { maxx = x; }
                    if (y < miny) { miny = y; }
                    if (y > maxy) { maxy = y; }
                }
        ESP_LOGI("font", "SELFTEST %s ink=%u box=(%d,%d)-(%d,%d)",
                 one, (unsigned)ink, minx, miny, maxx, maxy);
        /* ASCII-art shape dump for a few key chars so we can SEE the glyph */
        if (!strcmp(one, "ệ") || !strcmp(one, "ạ") || !strcmp(one, "A")) {
            for (int y = 0; y < 32; y++) {
                char row[49];
                for (int x = 0; x < 48; x++)
                    row[x] = (spr.readPixelValue(x, y) != 0x0000) ? '#' : '.';
                row[48] = 0;
                ESP_LOGI("font", "SHAPE %s |%s|", one, row);
            }
        }
    }
    spr.deleteSprite();
    ESP_LOGI("font", "SELFTEST end");
}


// MOTOHUD_NATIVE_V1: original high contrast 320x172 guidance screen.
static void motoArrow(LGFX_Sprite &s, int x, int y, const char *m, uint16_t c) {
    if (!strcmp(m,"left") || !strcmp(m,"right")) {
        int d = !strcmp(m,"left") ? -1 : 1;
        s.drawWideLine(x-d*12,y+24,x-d*12,y-9,8,c);
        s.drawWideLine(x-d*12,y-9,x+d*17,y-9,8,c);
        s.fillTriangle(x+d*30,y-9,x+d*9,y-24,x+d*9,y+6,c);
    } else if (!strcmp(m,"slight-left") || !strcmp(m,"slight-right")) {
        int d = strstr(m,"left") ? -1 : 1;
        s.drawWideLine(x,y+26,x,y+4,8,c);
        s.drawWideLine(x,y+4,x+d*20,y-16,8,c);
        s.fillTriangle(x+d*29,y-25,x+d*25,y-4,x+d*7,y-23,c);
    } else if (!strcmp(m,"u-turn")) {
        s.drawWideLine(x+15,y+25,x+15,y-16,8,c);
        s.drawWideLine(x+15,y-16,x-15,y-16,8,c);
        s.drawWideLine(x-15,y-16,x-15,y+7,8,c);
        s.fillTriangle(x-15,y+24,x-31,y+3,x+1,y+3,c);
    } else if (!strcmp(m,"roundabout")) {
        for(int i=0;i<7;++i) s.drawCircle(x,y,18+i,c);
        s.fillTriangle(x+27,y-13,x+10,y-25,x+12,y-4,c);
    } else if (!strcmp(m,"arrive")) {
        s.fillRect(x-17,y-25,5,53,c);
        s.fillTriangle(x-12,y-25,x+26,y-11,x-12,y+3,c);
    } else {
        s.fillRoundRect(x-5,y-6,10,33,4,c);
        s.fillTriangle(x,y-29,x-22,y-3,x+22,y-3,c);
    }
}
static const char *motoAction(const char *m) {
    if(!strcmp(m,"left")) return "Rẽ trái";
    if(!strcmp(m,"right")) return "Rẽ phải";
    if(!strcmp(m,"slight-left")) return "Chếch trái";
    if(!strcmp(m,"slight-right")) return "Chếch phải";
    if(!strcmp(m,"u-turn")) return "Quay đầu";
    if(!strcmp(m,"roundabout")) return "Vòng xuyến";
    if(!strcmp(m,"arrive")) return "Đến đích";
    return "Đi thẳng";
}
static void motoFitVN(LGFX_Sprite &s, const char *src, int x, int y, int maxw,uint16_t fg,uint16_t bg) {
    char b[NAV_MAX_STREET+16]; snprintf(b,sizeof b,"%s",src?src:"");
    s.setFont(&FontVN); s.setTextSize(1);
    bool cropped=false;
    while(b[0] && s.textWidth(b)>maxw-20) {
        size_t n=strlen(b)-1; while(n>0 && ((unsigned char)b[n]&0xc0)==0x80)--n;
        b[n]=0;cropped=true;
    }
    if(cropped) strncat(b,"...",sizeof b-strlen(b)-1);
    s.setTextColor(fg,bg);s.setCursor(x,y);s.print(b);
    s.setTextFont(1);s.setTextSize(1);
}
// Clip real route segments to the tiny route viewport (Liang-Barsky).
// MOTOHUD_VECTOR_V2: clip line centers to a viewport with padded edges.
static void motoClippedLine(LGFX_Sprite &s,float x1,float y1,float x2,float y2,
                            int l,int t,int r,int b,uint16_t color,float width=3.0f) {
    float dx=x2-x1,dy=y2-y1,lo=0,hi=1;
    float ps[4]={-dx,dx,-dy,dy}, qs[4]={x1-l,r-x1,y1-t,b-y1};
    for(int i=0;i<4;++i) {
        if(ps[i]==0){if(qs[i]<0)return;continue;}
        float q=qs[i]/ps[i];
        if(ps[i]<0){if(q>hi)return;if(q>lo)lo=q;}
        else {if(q<lo)return;if(q<hi)hi=q;}
    }
    s.drawWideLine(x1+dx*lo,y1+dy*lo,x1+dx*hi,y1+dy*hi,width,color);
}

static void motoRoutePreview(LGFX_Sprite &s, const NavPos *p, uint16_t bg, uint16_t accent) {
    // Heading-up real road geometry. No JPEG scaling or invented roads.
    const int x0=124,y0=5,w=191,h=133,cx=x0+w/2,cy=109;
    const uint16_t roadBg=s.color565(227,235,240);
    const uint16_t casing=s.color565(179,192,203);
    const uint16_t major=s.color565(255,220,155);
    const uint16_t blue=s.color565(32,108,241), border=s.color565(21,64,134);
    const uint16_t label=s.color565(41,64,84);
    s.fillRoundRect(x0,y0,w,h,9,roadBg);
    if(!p || !p->valid)return;
    const double a=p->hdg*3.141592653589793/180.0,co=cos(a),si=sin(a);
    const double cl=cos(p->lat*3.141592653589793/180.0);
    const NavManeuver *m=navGetManeuver();
    const double scale=(m && m->dist<250)?0.48:0.33;
    const int l=x0+6,t=y0+17,r=x0+w-6,b=y0+h-6;
    auto project=[&](double east,double north,float &x,float &y){
        x=(float)(cx+(east*co-north*si)*scale);
        y=(float)(cy-(north*co+east*si)*scale);
    };
    static MotoRoadScene scene;
    bool have=navRoadSceneCopy(scene);
    if(have){
        double e=(scene.lonE7/1e7-p->lon)*111320.0*cl;
        double n=(scene.latE7/1e7-p->lat)*110540.0;
        if(fabs(e)>550 || fabs(n)>550)have=false;
        if(have){
            // All road casings first, then center fills keep joins clear.
            for(int pass=0;pass<2;++pass){
                for(int k=1;k<=2;++k){
                    for(unsigned i=0;i<scene.count;++i){
                        const MotoRoadEdge &v=scene.roads[i];
                        if(v.kind!=k)continue;
                        float ax,ay,bx,by;
                        project(e+v.x1,n+v.y1,ax,ay);
                        project(e+v.x2,n+v.y2,bx,by);
                        const float wide=(k==2?6.0f:4.0f)-(pass?2.0f:0.0f);
                        motoClippedLine(s,ax,ay,bx,by,l,t,r,b,pass?(k==2?major:TFT_WHITE):casing,wide);
                    }
                }
            }
        }
    }
    const NavRoute *route=navGetRoute();
    if(m && m->valid && route && route->count>=2){
        const int count=route->count<NAV_MAX_ROUTE_POINTS?route->count:NAV_MAX_ROUTE_POINTS;
        // Draw route contour, then vivid blue core. Projection uses same
        // origin and scale as the surrounding roads.
        for(int pass=0;pass<2;++pass){
            float px=0,py=0;
            for(int i=0;i<count;++i){
                float x,y;
                project((route->pts[i].lon-p->lon)*111320.0*cl,
                        (route->pts[i].lat-p->lat)*110540.0,x,y);
                if(i>0)motoClippedLine(s,px,py,x,y,l,t,r,b,pass?blue:border,pass?6.0f:9.0f);
                px=x;py=y;
            }
        }
    }
    s.fillCircle(cx,cy,12,TFT_WHITE);
    s.fillTriangle(cx,cy-10,cx-8,cy+8,cx,cy+4,blue);
    s.fillTriangle(cx,cy-10,cx,cy+4,cx+8,cy+8,blue);
    s.setTextFont(1);s.setTextSize(1);s.setTextColor(label,roadBg);
    s.setCursor(x0+8,y0+5);s.print(have?"MAP VECTOR":(m&&m->valid?"CHI TUYEN":"CHO MAP"));
    s.setCursor(x0+w-26,y0+5);s.print("OSM");
}

void ui_draw_moto_hud(LGFX_Sprite &s, bool fresh) {
    // Modern original layout for 320x172: a 191px vector map and a dedicated
    // glanceable maneuver column, not the old 81px mini-map.
    const uint16_t BG=s.color565(9,20,34), CARD=s.color565(20,38,55);
    const uint16_t ACC=s.color565(95,182,255), MUT=s.color565(173,196,216);
    s.fillScreen(BG);
    const NavManeuver *n=navGetManeuver();
    const NavPos *p0=navGetPos();
    const NavEta *e=navGetEta();
    NavPos p={};if(p0)p=*p0;
    const bool valid=p.valid&&fresh;
    s.setTextFont(1);s.setTextSize(1);
    if(!valid) {
        s.setTextColor(s.color565(255,185,75),BG);s.setCursor(15,15);s.print("NAV-OSM");
        s.setTextSize(3);s.setTextColor(TFT_WHITE,BG);
        s.setCursor(13,61);s.print("CHO GPS");
        s.setTextSize(1);s.setTextColor(MUT,BG);
        s.setCursor(14,106);s.print("Kiem tra dien thoai va GPS");
        return;
    }
    s.fillRoundRect(5,5,114,133,9,CARD);
    if(!n || !n->valid) {
        s.setTextFont(1);s.setTextSize(2);s.setTextColor(ACC,CARD);
        s.setCursor(14,17);s.print("GPS OK");
        s.setTextSize(1);s.setTextColor(MUT,CARD);
        s.setCursor(14,46);s.print("CHON DIEM");
        s.setCursor(14,58);s.print("DEN TREN APP");
        s.setTextSize(3);s.setTextColor(TFT_WHITE,CARD);
        s.setCursor(14,88);s.print(p.spd);
        s.setTextSize(1);s.setTextColor(MUT,CARD);
        s.setCursor(14,118);s.print("km/h");
        motoRoutePreview(s,&p,CARD,ACC);
        s.fillRoundRect(5,143,310,24,7,CARD);
        motoFitVN(s,"Chưa chọn điểm đến",12,147,295,TFT_WHITE,CARD);
        return;
    }
    motoArrow(s,62,32,n->maneuver,ACC);
    motoFitVN(s,motoAction(n->maneuver),13,61,104,TFT_WHITE,CARD);
    char number[16],unit[5];
    if(n->dist>=1000){snprintf(number,sizeof number,"%.1f",n->dist/1000.0);strcpy(unit,"km");}
    else {snprintf(number,sizeof number,"%d",n->dist<0?0:n->dist);strcpy(unit,"m");}
    s.setTextFont(1);s.setTextSize(strlen(number)>4?2:3);
    s.setTextColor(TFT_WHITE,CARD);s.setCursor(12,79);s.print(number);
    int unitX=15+s.textWidth(number);
    s.setTextSize(1);s.setTextColor(ACC,CARD);s.setCursor(unitX,92);s.print(unit);
    s.drawFastHLine(13,107,98,s.color565(64,83,104));
    s.setTextSize(2);s.setTextColor(TFT_WHITE,CARD);s.setCursor(12,116);s.print(p.spd);
    s.setTextSize(1);s.setTextColor(MUT,CARD);s.setCursor(57,123);s.print("km/h");
    motoRoutePreview(s,&p,CARD,ACC);
    // One full-width street strip; never overlap the arrow or the map.
    s.fillRoundRect(5,143,310,24,7,CARD);
    bool demo=strstr(n->street,"MO PHONG")!=nullptr;
    motoFitVN(s,demo?"MÔ PHỎNG":(n->street[0]?n->street:motoAction(n->maneuver)),
                12,147,236,TFT_WHITE,CARD);
    s.setTextSize(1);s.setTextColor(MUT,CARD);s.setCursor(263,152);
    if(demo)s.print("DEMO");
    else if(e&&e->valid){char eta[8];snprintf(eta,sizeof eta,"%02d:%02d",e->hour,e->minute);s.print(eta);}
    else s.print("--:--");
}


// MOTOHUD_PORTRAIT_V21 -- upgraded by MOTOHUD_SCREENSHOT_V22 / MOTOHUD_DRIVE_V23
// Generated grayscale glyph masks from DejaVu Sans Bold (license in package).
static const uint8_t driveDigits30[11][252] = {
    {0,0,0,56,206,254,200,32,0,0,0,0,1,175,255,255,255,255,128,0,0,0,1,207,255,255,255,255,255,160,0,0,0,175,255,255,255,255,255,255,128,0,0,79,255,255,178,3,207,255,255,32,0,10,255,255,209,0,1,239,255,248,0,0,255,255,248,0,0,10,255,255,208,0,63,255,255,80,0,0,127,255,255,16,6,255,255,243,0,0,5,255,255,244,0,127,255,255,32,0,0,79,255,255,80,8,255,255,241,0,0,3,255,255,246,0,143,255,255,16,0,0,63,255,255,96,7,255,255,242,0,0,4,255,255,245,0,111,255,255,48,0,0,95,255,255,64,3,255,255,245,0,0,7,255,255,241,0,15,255,255,128,0,0,175,255,253,0,0,175,255,253,16,0,30,255,255,128,0,4,255,255,251,32,60,255,255,242,0,0,10,255,255,255,255,255,255,248,0,0,0,28,255,255,255,255,255,250,0,0,0,0,26,255,255,255,255,248,0,0,0,0,0,3,140,239,236,130,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,1,54,156,255,255,252,0,0,0,0,0,159,255,255,255,255,192,0,0,0,0,9,255,255,255,255,252,0,0,0,0,0,159,255,255,255,255,192,0,0,0,0,9,201,99,143,255,252,0,0,0,0,0,0,0,8,255,255,192,0,0,0,0,0,0,0,143,255,252,0,0,0,0,0,0,0,8,255,255,192,0,0,0,0,0,0,0,143,255,252,0,0,0,0,0,0,0,8,255,255,192,0,0,0,0,0,0,0,143,255,252,0,0,0,0,0,0,0,8,255,255,192,0,0,0,0,0,0,0,143,255,252,0,0,0,0,0,0,0,8,255,255,192,0,0,0,0,0,0,0,143,255,252,0,0,0,0,0,0,0,8,255,255,192,0,0,0,0,0,0,0,143,255,252,0,0,0,0,0,0,0,8,255,255,192,0,0,0,0,7,255,255,255,255,255,255,255,192,0,0,127,255,255,255,255,255,255,252,0,0,7,255,255,255,255,255,255,255,192,0,0,127,255,255,255,255,255,255,252,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,3,105,189,239,237,183,32,0,0,0,8,255,255,255,255,255,255,128,0,0,0,143,255,255,255,255,255,255,176,0,0,8,255,255,255,255,255,255,255,96,0,0,143,233,82,2,110,255,255,252,0,0,7,113,0,0,0,46,255,255,240,0,0,0,0,0,0,0,175,255,255,16,0,0,0,0,0,0,9,255,255,240,0,0,0,0,0,0,0,207,255,251,0,0,0,0,0,0,0,95,255,255,80,0,0,0,0,0,0,62,255,255,160,0,0,0,0,0,0,78,255,255,193,0,0,0,0,0,0,111,255,255,193,0,0,0,0,0,0,143,255,255,177,0,0,0,0,0,0,159,255,255,144,0,0,0,0,0,1,191,255,255,112,0,0,0,0,0,2,207,255,255,96,0,0,0,0,0,3,223,255,254,64,0,0,0,0,0,0,159,255,255,255,255,255,255,255,64,0,9,255,255,255,255,255,255,255,244,0,0,159,255,255,255,255,255,255,255,64,0,9,255,255,255,255,255,255,255,244,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,2,89,189,239,237,184,64,0,0,0,1,255,255,255,255,255,255,194,0,0,0,31,255,255,255,255,255,255,225,0,0,1,255,255,255,255,255,255,255,128,0,0,29,149,49,2,92,255,255,253,0,0,0,0,0,0,0,29,255,255,224,0,0,0,0,0,0,0,191,255,253,0,0,0,0,0,0,0,29,255,255,144,0,0,0,0,0,1,92,255,255,226,0,0,0,0,79,255,255,255,255,194,0,0,0,0,4,255,255,255,255,145,0,0,0,0,0,79,255,255,255,255,230,0,0,0,0,4,255,255,255,255,255,247,0,0,0,0,0,0,20,159,255,255,225,0,0,0,0,0,0,0,127,255,255,80,0,0,0,0,0,0,3,255,255,247,0,0,179,0,0,0,0,127,255,255,96,0,15,251,99,16,20,159,255,255,243,0,0,255,255,255,255,255,255,255,252,0,0,15,255,255,255,255,255,255,253,32,0,0,76,255,255,255,255,255,250,16,0,0,0,3,139,239,254,202,114,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,0,0,0,3,255,255,255,96,0,0,0,0,0,1,223,255,255,246,0,0,0,0,0,0,143,255,255,255,96,0,0,0,0,0,79,255,255,255,246,0,0,0,0,0,29,255,255,255,255,96,0,0,0,0,8,255,248,239,255,246,0,0,0,0,4,255,252,14,255,255,96,0,0,0,1,223,255,48,239,255,246,0,0,0,0,143,255,128,14,255,255,96,0,0,0,79,255,192,0,239,255,246,0,0,0,29,255,243,0,14,255,255,96,0,0,8,255,248,0,0,239,255,246,0,0,4,255,252,0,0,14,255,255,96,0,0,175,255,48,0,0,239,255,246,0,0,10,255,255,255,255,255,255,255,255,248,0,175,255,255,255,255,255,255,255,255,128,10,255,255,255,255,255,255,255,255,248,0,175,255,255,255,255,255,255,255,255,128,0,0,0,0,0,14,255,255,96,0,0,0,0,0,0,0,239,255,246,0,0,0,0,0,0,0,14,255,255,96,0,0,0,0,0,0,0,239,255,246,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,12,255,255,255,255,255,255,243,0,0,0,207,255,255,255,255,255,255,48,0,0,12,255,255,255,255,255,255,243,0,0,0,207,255,255,255,255,255,255,48,0,0,12,255,250,0,0,0,0,0,0,0,0,207,255,160,0,0,0,0,0,0,0,12,255,250,0,0,0,0,0,0,0,0,207,255,220,239,236,148,0,0,0,0,12,255,255,255,255,255,251,32,0,0,0,207,255,255,255,255,255,253,32,0,0,12,255,255,255,255,255,255,251,0,0,0,207,198,32,20,191,255,255,244,0,0,9,64,0,0,0,143,255,255,128,0,0,0,0,0,0,1,255,255,250,0,0,0,0,0,0,0,13,255,255,176,0,0,0,0,0,0,1,255,255,250,0,0,150,0,0,0,0,143,255,255,128,0,10,254,149,32,20,191,255,255,243,0,0,175,255,255,255,255,255,255,250,0,0,10,255,255,255,255,255,255,252,16,0,0,41,255,255,255,255,255,249,16,0,0,0,1,89,206,254,219,114,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,0,0,1,123,222,237,164,0,0,0,0,0,8,239,255,255,255,252,48,0,0,0,27,255,255,255,255,255,252,0,0,0,11,255,255,255,255,255,255,192,0,0,7,255,255,251,82,1,74,252,0,0,1,239,255,248,0,0,0,2,144,0,0,111,255,252,0,0,0,0,0,0,0,10,255,255,115,157,254,201,48,0,0,0,239,255,252,255,255,255,255,128,0,0,15,255,255,255,255,255,255,255,160,0,1,255,255,255,255,255,255,255,255,80,0,47,255,255,254,81,39,255,255,252,0,1,255,255,255,80,0,9,255,255,241,0,15,255,255,240,0,0,79,255,255,48,0,223,255,254,0,0,3,255,255,243,0,9,255,255,240,0,0,79,255,255,32,0,79,255,255,80,0,9,255,255,224,0,0,223,255,254,81,39,255,255,249,0,0,4,255,255,255,255,255,255,254,32,0,0,7,255,255,255,255,255,255,64,0,0,0,6,239,255,255,255,253,48,0,0,0,0,1,123,223,237,165,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,255,255,255,255,255,255,255,255,112,0,15,255,255,255,255,255,255,255,247,0,0,255,255,255,255,255,255,255,255,112,0,15,255,255,255,255,255,255,255,245,0,0,0,0,0,0,0,175,255,253,0,0,0,0,0,0,0,47,255,255,112,0,0,0,0,0,0,9,255,255,225,0,0,0,0,0,0,1,239,255,248,0,0,0,0,0,0,0,127,255,255,32,0,0,0,0,0,0,13,255,255,144,0,0,0,0,0,0,6,255,255,243,0,0,0,0,0,0,0,207,255,251,0,0,0,0,0,0,0,79,255,255,64,0,0,0,0,0,0,11,255,255,192,0,0,0,0,0,0,3,255,255,245,0,0,0,0,0,0,0,159,255,253,0,0,0,0,0,0,0,31,255,255,112,0,0,0,0,0,0,8,255,255,225,0,0,0,0,0,0,1,239,255,248,0,0,0,0,0,0,0,111,255,255,32,0,0,0,0,0,0,13,255,255,160,0,0,0,0,0,0,5,255,255,243,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,0,3,139,222,254,219,114,0,0,0,0,26,255,255,255,255,255,249,0,0,0,12,255,255,255,255,255,255,250,0,0,5,255,255,255,255,255,255,255,243,0,0,159,255,255,130,2,159,255,255,112,0,10,255,255,176,0,0,239,255,248,0,0,127,255,251,0,0,14,255,255,96,0,2,239,255,248,32,41,255,255,225,0,0,5,239,255,255,255,255,255,211,0,0,0,2,142,255,255,255,254,113,0,0,0,0,92,255,255,255,255,251,64,0,0,0,159,255,255,255,255,255,255,112,0,0,111,255,255,130,18,159,255,255,64,0,13,255,255,128,0,0,175,255,251,0,1,255,255,244,0,0,6,255,255,224,0,47,255,255,64,0,0,111,255,255,0,1,255,255,248,0,0,10,255,255,224,0,13,255,255,247,32,41,255,255,251,0,0,127,255,255,255,255,255,255,255,80,0,0,207,255,255,255,255,255,255,160,0,0,1,159,255,255,255,255,255,128,0,0,0,0,40,189,239,237,183,32,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,0,1,107,222,237,166,0,0,0,0,0,5,239,255,255,255,253,64,0,0,0,7,255,255,255,255,255,255,80,0,0,4,255,255,255,255,255,255,254,32,0,0,207,255,254,97,22,239,255,250,0,0,47,255,255,96,0,7,255,255,242,0,5,255,255,242,0,0,63,255,255,96,0,111,255,255,0,0,1,255,255,250,0,6,255,255,242,0,0,63,255,255,192,0,79,255,255,96,0,7,255,255,253,0,1,239,255,254,81,22,239,255,255,224,0,8,255,255,255,255,255,255,255,254,0,0,28,255,255,255,255,255,255,255,192,0,0,27,255,255,255,255,207,255,251,0,0,0,4,173,238,217,42,255,255,112,0,0,0,0,0,0,1,239,255,243,0,0,10,16,0,0,0,191,255,252,0,0,0,254,131,16,38,223,255,255,64,0,0,15,255,255,255,255,255,255,144,0,0,0,255,255,255,255,255,255,144,0,0,0,5,223,255,255,255,254,96,0,0,0,0,0,106,239,237,166,16,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,14,255,255,80,0,0,0,0,0,0,0,239,255,245,0,0,0,0,0,0,0,14,255,255,80,0,0,0,0,0,0,0,239,255,245,0,0,0,0,0,0,0,14,255,255,80,0,0,0,0,0,0,0,239,255,245,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
};
static const uint8_t driveDigits24[11][170] = {
    {0,0,23,206,253,165,0,0,0,0,61,255,255,255,251,16,0,0,46,255,255,255,255,251,0,0,10,255,253,48,95,255,246,0,2,255,255,64,0,143,255,192,0,127,255,224,0,4,255,255,32,10,255,252,0,0,31,255,245,0,191,255,176,0,0,255,255,112,12,255,250,0,0,15,255,248,0,207,255,160,0,0,255,255,128,11,255,251,0,0,15,255,247,0,175,255,192,0,1,255,255,80,7,255,254,0,0,79,255,242,0,47,255,244,0,8,255,252,0,0,175,255,211,5,255,255,96,0,2,239,255,255,255,255,176,0,0,3,223,255,255,255,177,0,0,0,1,124,239,234,80,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,3,122,239,255,241,0,0,0,4,255,255,255,255,16,0,0,0,79,255,255,255,241,0,0,0,4,200,84,255,255,16,0,0,0,0,0,63,255,241,0,0,0,0,0,3,255,255,16,0,0,0,0,0,63,255,241,0,0,0,0,0,3,255,255,16,0,0,0,0,0,63,255,241,0,0,0,0,0,3,255,255,16,0,0,0,0,0,63,255,241,0,0,0,0,0,3,255,255,16,0,0,0,0,0,63,255,241,0,0,0,0,0,3,255,255,16,0,0,0,0,0,63,255,241,0,0,0,3,255,255,255,255,255,255,16,0,63,255,255,255,255,255,241,0,3,255,255,255,255,255,255,16,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,38,156,239,237,165,0,0,0,31,255,255,255,255,251,16,0,1,255,255,255,255,255,250,0,0,31,233,65,22,239,255,243,0,1,161,0,0,6,255,255,96,0,0,0,0,0,47,255,247,0,0,0,0,0,2,255,255,80,0,0,0,0,0,127,255,241,0,0,0,0,0,62,255,248,0,0,0,0,0,62,255,251,0,0,0,0,0,78,255,251,16,0,0,0,0,95,255,251,16,0,0,0,0,111,255,250,0,0,0,0,0,127,255,248,0,0,0,0,0,143,255,247,0,0,0,0,0,31,255,255,255,255,255,249,0,1,255,255,255,255,255,255,144,0,31,255,255,255,255,255,249,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,21,156,223,237,183,16,0,0,10,255,255,255,255,254,64,0,0,175,255,255,255,255,254,0,0,9,148,33,20,223,255,244,0,0,0,0,0,4,255,255,80,0,0,0,0,0,79,255,243,0,0,0,0,1,93,255,250,0,0,0,6,255,255,255,232,0,0,0,0,111,255,255,252,96,0,0,0,6,255,255,255,255,144,0,0,0,0,2,92,255,255,80,0,0,0,0,0,30,255,250,0,0,0,0,0,0,207,255,176,0,0,0,0,0,30,255,251,0,6,183,50,1,92,255,255,112,0,111,255,255,255,255,255,209,0,6,255,255,255,255,255,194,0,0,4,139,222,254,201,64,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,0,0,3,255,255,242,0,0,0,0,0,223,255,255,32,0,0,0,0,143,255,255,242,0,0,0,0,63,255,255,255,32,0,0,0,12,255,191,255,242,0,0,0,6,255,211,255,255,32,0,0,2,239,245,47,255,242,0,0,0,191,250,2,255,255,32,0,0,95,254,32,47,255,242,0,0,30,255,112,2,255,255,32,0,9,255,192,0,47,255,242,0,0,239,243,0,2,255,255,32,0,14,255,255,255,255,255,255,249,0,239,255,255,255,255,255,255,144,14,255,255,255,255,255,255,249,0,0,0,0,2,255,255,32,0,0,0,0,0,47,255,242,0,0,0,0,0,2,255,255,32,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,127,255,255,255,255,252,0,0,7,255,255,255,255,255,192,0,0,127,255,255,255,255,252,0,0,7,255,242,0,0,0,0,0,0,127,255,32,0,0,0,0,0,7,255,242,0,0,0,0,0,0,127,255,206,254,182,16,0,0,7,255,255,255,255,253,48,0,0,127,255,255,255,255,254,16,0,6,165,49,20,207,255,248,0,0,0,0,0,1,223,255,208,0,0,0,0,0,9,255,255,0,0,0,0,0,0,159,255,240,0,0,0,0,0,29,255,253,0,2,200,66,17,76,255,255,128,0,47,255,255,255,255,255,209,0,2,255,255,255,255,255,194,0,0,3,106,206,254,218,80,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,0,1,123,223,236,148,0,0,0,4,239,255,255,255,244,0,0,5,255,255,255,255,255,64,0,2,239,255,196,17,37,164,0,0,159,255,176,0,0,0,0,0,14,255,243,0,0,0,0,0,3,255,254,74,239,234,64,0,0,111,255,255,255,255,255,144,0,7,255,255,255,255,255,255,112,0,127,255,254,81,60,255,254,16,7,255,255,128,0,63,255,244,0,95,255,246,0,0,255,255,96,2,255,255,80,0,15,255,245,0,13,255,248,0,3,255,255,48,0,111,255,229,18,207,255,192,0,0,207,255,255,255,255,244,0,0,1,191,255,255,255,229,0,0,0,0,91,239,236,129,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {6,255,255,255,255,255,255,192,0,111,255,255,255,255,255,252,0,6,255,255,255,255,255,255,176,0,0,0,0,0,63,255,246,0,0,0,0,0,9,255,254,16,0,0,0,0,1,255,255,128,0,0,0,0,0,127,255,241,0,0,0,0,0,13,255,249,0,0,0,0,0,5,255,255,48,0,0,0,0,0,207,255,176,0,0,0,0,0,63,255,244,0,0,0,0,0,9,255,253,0,0,0,0,0,1,255,255,96,0,0,0,0,0,127,255,225,0,0,0,0,0,13,255,248,0,0,0,0,0,5,255,255,16,0,0,0,0,0,207,255,160,0,0,0,0,0,63,255,243,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,0,90,222,254,201,48,0,0,1,207,255,255,255,255,144,0,0,175,255,255,255,255,255,80,0,31,255,251,33,78,255,251,0,2,255,255,48,0,143,255,192,0,15,255,243,0,8,255,250,0,0,159,255,178,20,239,255,64,0,1,175,255,255,255,255,96,0,0,0,143,255,255,254,64,0,0,2,223,255,255,255,255,160,0,0,223,255,162,19,223,255,128,0,95,255,224,0,4,255,255,0,7,255,252,0,0,31,255,243,0,127,255,224,0,4,255,255,32,4,255,255,162,19,223,255,224,0,12,255,255,255,255,255,248,0,0,45,255,255,255,255,249,0,0,0,6,173,239,236,148,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,0,57,222,237,147,0,0,0,0,159,255,255,255,247,0,0,0,159,255,255,255,255,246,0,0,63,255,248,17,159,255,225,0,8,255,253,0,0,223,255,112,0,175,255,160,0,11,255,252,0,11,255,250,0,0,191,255,240,0,159,255,208,0,13,255,255,16,5,255,255,129,25,255,255,242,0,12,255,255,255,255,255,255,32,0,45,255,255,255,255,255,241,0,0,23,206,253,133,255,253,0,0,0,0,0,0,143,255,144,0,0,0,0,0,46,255,244,0,0,137,66,2,110,255,251,0,0,9,255,255,255,255,253,16,0,0,159,255,255,255,251,16,0,0,1,106,222,237,165,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
    {0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,8,255,250,0,0,0,0,0,0,143,255,160,0,0,0,0,0,8,255,250,0,0,0,0,0,0,143,255,160,0,0,0,0,0,8,255,250,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0},
};

// MOTOHUD_DRIVE_V23 -- original vertical high contrast dashboard.
// Render the actual received route, never draw a fake road or turn.
static uint16_t driveBlend(uint16_t fg,uint16_t bg,int a){
    int z=15-a;
    int r=(((fg>>11)&31)*a+((bg>>11)&31)*z+7)/15;
    int g=(((fg>>5)&63)*a+((bg>>5)&63)*z+7)/15;
    int b=((fg&31)*a+(bg&31)*z+7)/15;
    return (uint16_t)((r<<11)|(g<<5)|b);
}
static int driveDigitsWidth(const char *str,bool large){
    int w=0;for(;*str;str++)w+=*str=='.'?(large?12:9):(large?21:17);
    return w;
}
static void driveNumber(LGFX_Sprite &s,const char *str,int x,int y,bool large,uint16_t fg,uint16_t bg){
    const int w=large?21:17,h=large?24:20;
    uint16_t palette[16];for(int i=0;i<16;i++)palette[i]=driveBlend(fg,bg,i);
    for(;*str;str++){
        int k=*str=='.'?10:*str-'0';if(k<0||k>10)continue;
        const uint8_t *data=large?driveDigits30[k]:driveDigits24[k];
        int adv=k==10?(large?12:9):w;
        for(int j=0;j<h;j++)for(int i=0;i<adv;i++){
            int n=j*w+i;
            int a=(n&1)?data[n/2]&15:data[n/2]>>4;
            if(a)s.drawPixel(x+i,y+j,palette[a]);
        }
        x+=adv;
    }
}
static void driveText(LGFX_Sprite &s,const char *str,int x,int y,int font,uint16_t fg,uint16_t bg){
    s.setTextFont(font);s.setTextSize(1);s.setTextColor(fg,bg);s.setCursor(x,y);s.print(str);
}
static void driveCenter(LGFX_Sprite &s,const char *str,int y,int font,uint16_t fg,uint16_t bg){
    s.setTextFont(font);s.setTextSize(1);driveText(s,str,(172-s.textWidth(str))/2,y,font,fg,bg);
}
static void driveFitVN(LGFX_Sprite &s,const char *str,int x,int y,int width,uint16_t fg,uint16_t bg){
    char b[NAV_MAX_STREET+8];snprintf(b,sizeof b,"%s",str?str:"");
    s.setFont(&FontVN);s.setTextSize(1);
    bool cropped=false;
    int allowance=width;
    while(b[0] && s.textWidth(b)>allowance){
        size_t n=strlen(b)-1;while(n>0&&((unsigned char)b[n]&0xc0)==0x80)--n;
        b[n]=0;cropped=true;allowance=width-s.textWidth("...");
    }
    if(cropped)strncat(b,"...",sizeof b-strlen(b)-1);
    s.setTextColor(fg,bg);s.setCursor(x,y);s.print(b);
}
static void driveStreet(LGFX_Sprite &s,const char *str,uint16_t fg,uint16_t bg){
    char b[NAV_MAX_STREET+8];snprintf(b,sizeof b,"%s",str?str:"");
    s.setFont(&FontVN);s.setTextSize(1);
    if(s.textWidth(b)<=156){driveFitVN(s,b,8,70,156,fg,bg);return;}
    size_t n=strlen(b),cut=n;
    while(cut>0){
        --cut;while(cut>0&&((unsigned char)b[cut]&0xc0)==0x80)--cut;
        char old=b[cut];b[cut]=0;int w=s.textWidth(b);b[cut]=old;
        if(w<=156)break;
    }
    size_t word=cut;while(word>0 && b[word]!=' ')--word;if(word>cut/2)cut=word;
    if(cut==0){driveFitVN(s,b,8,70,156,fg,bg);return;}
    char tail[NAV_MAX_STREET+8];snprintf(tail,sizeof tail,"%s",b+cut);b[cut]=0;
    const char *q=tail;while(*q==' ')++q;
    driveFitVN(s,b,8,62,156,fg,bg);driveFitVN(s,q,8,78,156,fg,bg);
}
static void driveArrow(LGFX_Sprite &s,const char *m,int x,int y,uint16_t c){
    if(!strcmp(m,"arrive")){
        s.fillRoundRect(x-13,y-15,4,31,1,c);
        s.fillTriangle(x-7,y-16,x+17,y-5,x-7,y+5,c);
    }else if(!strcmp(m,"left")||!strcmp(m,"right")){
        int d=!strcmp(m,"left")?-1:1;
        s.drawWideLine(x-d*9,y+15,x-d*9,y-6,6,c);
        s.drawWideLine(x-d*9,y-6,x+d*12,y-6,6,c);
        s.fillTriangle(x+d*22,y-6,x+d*7,y-16,x+d*7,y+4,c);
    }else if(!strcmp(m,"slight-left")||!strcmp(m,"slight-right")){
        int d=strstr(m,"left")?-1:1;
        s.drawWideLine(x,y+15,x,y+1,6,c);s.drawWideLine(x,y+1,x+d*14,y-12,6,c);
        s.fillTriangle(x+d*21,y-19,x+d*19,y-2,x+d*4,y-16,c);
    }else if(!strcmp(m,"u-turn")){
        s.drawWideLine(x+12,y+15,x+12,y-10,6,c);
        s.drawWideLine(x+12,y-10,x-12,y-10,6,c);s.drawWideLine(x-12,y-10,x-12,y+5,6,c);
        s.fillTriangle(x-12,y+15,x-22,y+1,x-2,y+1,c);
    }else if(!strcmp(m,"roundabout")){
        for(int i=0;i<4;i++)s.drawCircle(x,y-1,11+i,c);
        s.fillTriangle(x+18,y-12,x+3,y-17,x+9,y+1,c);
    }else{
        s.fillRoundRect(x-3,y-2,7,18,2,c);
        s.fillTriangle(x,y-17,x-12,y,x+12,y,c);
    }
}
// MOTOHUD_LOOKAHEAD_V31
// Scale to include the upcoming turn whenever it is within about 1 km.
// Do not jump the zoom immediately after a maneuver changes.
static double driveZoomValue=0;
static uint32_t driveZoomAt=0;
static bool driveZoomMoving=false;
static void driveZoomReset(){driveZoomValue=0;driveZoomMoving=false;}
static double driveZoom(bool active,int dist,uint32_t now){
    const double target=active?fmax(0.12,fmin(0.36,132.0/(fmax(0.0,(double)dist)+130.0))):0.30;
    if(driveZoomValue<=0){driveZoomValue=target;driveZoomAt=now;driveZoomMoving=false;return target;}
    double alpha=fmin(1.0,(double)(uint32_t)(now-driveZoomAt)/300.0);
    driveZoomAt=now;driveZoomValue+=(target-driveZoomValue)*alpha;
    driveZoomMoving=fabs(target-driveZoomValue)>0.0005;
    if(!driveZoomMoving)driveZoomValue=target;
    return driveZoomValue;
}
static void driveMap(LGFX_Sprite &s,const NavPos &p,const NavManeuver &m,const NavRoute &route,
                     uint16_t bg,uint16_t cyan,uint16_t muted){
    // Heading-up during navigation and north-up at idle (same as phone).
    const int cx=86,cy=244,l=3,t=101,r=168,b=272;
    const double rad=3.141592653589793/180.0;
    const double a=p.hdg*rad,co=cos(a),si=sin(a),cl=cos(p.lat*rad);
    // Stable scale changes only across useful distance ranges.
    const double scale=driveZoom(m.valid,m.dist,millis());
    const uint16_t minor=s.color565(124,153,169),major=s.color565(255,195,92);
    const uint16_t routeEdge=s.color565(16,89,154);
    auto project=[&](double e,double n,float &x,float &y){
        x=cx+(e*co-n*si)*scale;y=cy-(n*co+e*si)*scale;
    };
    static MotoRoadScene scene;bool have=navRoadSceneCopy(scene);
    if(have){
        double e=(fmod(scene.lonE7/1e7-p.lon+540.0,360.0)-180.0)*111320.0*cl,n=(scene.latE7/1e7-p.lat)*110540.0;
        if(fabs(e)>350||fabs(n)>350)have=false;
        if(have){
            // Thin side streets, amber main roads. Road widths are a visual
            // hierarchy, not a measurement of the physical road.
            // Draw casings before road interiors, then overlay route.
            for(int pass=0;pass<4;pass++)for(unsigned i=0;i<scene.count;i++){
                const MotoRoadEdge &v=scene.roads[i];
                const bool mainRoad=(pass%2)==1;
                if((v.kind==2)!=mainRoad)continue;
                float ax,ay,bx,by;project(e+v.x1,n+v.y1,ax,ay);project(e+v.x2,n+v.y2,bx,by);
                const float core=mainRoad?(scale<0.20?2.8f:4.3f):(scale<0.20?1.0f:2.1f);
                const uint16_t color=pass<2?s.color565(31,49,63):(mainRoad?major:minor);
                motoClippedLine(s,ax,ay,bx,by,l,t,r,b,color,core+(pass<2?2.0f:0.0f));
            }
        }
    }
    bool routeOK=m.valid&&route.count>=2,visible=false;
    if(routeOK){
        int n=route.count<NAV_MAX_ROUTE_POINTS?route.count:NAV_MAX_ROUTE_POINTS;
        for(int pass=0;pass<2;pass++){
            float px=0,py=0;
            for(int i=0;i<n;i++){
                float x,y;
                project((fmod(route.pts[i].lon-p.lon+540.0,360.0)-180.0)*111320.0*cl,(route.pts[i].lat-p.lat)*110540.0,x,y);
                if(i>0 && (fabs(x-px)>0.02 || fabs(y-py)>0.02)){
                    if(fmaxf(x,px)>=l && fminf(x,px)<=r && fmaxf(y,py)>=t && fminf(y,py)<=b)visible=true;
                    motoClippedLine(s,px,py,x,y,l,t,r,b,pass==0?routeEdge:cyan,
                                    pass==0?(scale<0.20?7.5f:9.5f):(scale<0.20?4.5f:5.5f));
                }
                px=x;py=y;
            }
        }
    }
    if(!have){
        const char *txt=routeOK?"THIEU DUONG":"CHO BAN DO";
        driveCenter(s,txt,112,2,muted,bg);
    }else if(m.valid&&!visible){
        driveCenter(s,"CHO TUYEN",112,2,muted,bg);
    }
    // Position marker is distinct from the route, does not hide the junction.
    const uint16_t marker=s.color565(139,242,206),outline=s.color565(6,31,44);
    if(m.valid){
        s.fillTriangle(cx,cy-16,cx-14,cy+12,cx+14,cy+12,outline);
        s.fillTriangle(cx,cy-12,cx-10,cy+9,cx+10,cy+9,marker);
        s.fillTriangle(cx,cy+2,cx-4,cy+10,cx+4,cy+10,outline);
    }else{
        s.fillCircle(cx,cy,10,outline);s.fillCircle(cx,cy,7,cyan);
        s.drawCircle(cx,cy,8,TFT_WHITE);
    }
    // North arrow, not a confusing numeric heading readout.
    const int nx=15,ny=116;
    s.fillCircle(nx,ny,10,s.color565(19,33,45));
    float northX=-si,northY=-co;
    s.drawWideLine(nx-northX*4,ny-northY*4,nx+northX*7,ny+northY*7,2,muted);
    s.fillTriangle(nx+northX*8,ny+northY*8,
        nx+northY*3,ny-northX*3,nx-northY*3,ny+northX*3,TFT_WHITE);
    // The scale bar describes real map distance.
    const int metres=scale<0.20?200:scale<0.32?100:50;
    int scaleWidth=(int)lround(metres*scale);
    s.drawFastHLine(7,265,scaleWidth,muted);
    s.drawFastVLine(7,262,4,muted);s.drawFastVLine(7+scaleWidth-1,262,4,muted);
    driveText(s,metres==200?"200m":metres==100?"100m":"50m",7,253,1,muted,bg);
    driveText(s,"OSM",143,265,1,muted,bg);
}
// MOTOHUD_EXPLORE_V30 -- interpolation only between actual BLE fixes.
// A delayed visual pose is not a new GPS fix. Never extrapolate beyond it.
class MotoPoseSmoother {
    NavPos from={}, target={};
    uint32_t begun=0, lastSample=0, duration=1;
    bool initialized=false, moving=false;
    static double angleDelta(int a,int b) { return (b-a+540)%360-180; }
public:
    void reset() { initialized=false;moving=false; }
    bool animating() const { return moving; }
    NavPos sample(uint32_t now) {
        if(!moving)return target;
        double t=(double)(uint32_t)(now-begun)/duration;
        if(t>=1.0){moving=false;return target;}
        NavPos p=target;
        p.lat=from.lat+(target.lat-from.lat)*t;
        p.lon=from.lon+(target.lon-from.lon)*t;
        p.hdg=((int)lround(from.hdg+angleDelta(from.hdg,target.hdg)*t)+360)%360;
        return p;
    }
    NavPos update(NavPos p,uint32_t now) {
        if(!p.valid){reset();return p;}
        if(!initialized){from=target=p;begun=lastSample=now;initialized=true;return p;}
        NavPos current=sample(now);
        bool changed=fabs(p.lat-target.lat)>0.00000002 || fabs(p.lon-target.lon)>0.00000002 || p.hdg!=target.hdg;
        if(changed){
            const double rad=3.141592653589793/180.0;
            const double dy=(p.lat-current.lat)*110540.0;
            const double dx=(p.lon-current.lon)*111320.0*cos(p.lat*rad);
            uint32_t dt=(uint32_t)(now-lastSample);
            // Large GPS jumps/reroutes and old samples snap instead of gliding
            // across unrelated roads.
            if(hypot(dx,dy)>45 || dt>2500){
                from=target=p;moving=false;lastSample=now;return p;
            }
            duration=dt<120?120:dt>850?850:dt;
            from=current;target=p;begun=lastSample=now;moving=true;
        }else{
            // Speed and other telemetry update immediately.
            target.spd=p.spd;target.limit=p.limit;
        }
        return sample(now);
    }
};
static MotoPoseSmoother motoPose;
bool ui_moto_animating(){return motoPose.animating() || driveZoomMoving;}
void ui_moto_reset_motion(){motoPose.reset();driveZoomReset();}

void ui_draw_moto_portrait(LGFX_Sprite &s,bool fresh){
    const uint16_t BG=s.color565(9,17,25),CARD=s.color565(17,31,43);
    const uint16_t CYAN=s.color565(58,213,255),MUT=s.color565(163,183,199);
    const uint16_t GREEN=s.color565(139,242,206),AMBER=s.color565(255,194,91);
    NavPos p={};NavManeuver m={};static NavRoute route;
    bool demo=navPortraitCopy(p,m,route);
    // Legacy demo remains labelled if an older client writes its test frame.
    demo=demo||(m.valid&&strstr(m.street,"MO PHONG")!=nullptr);
    bool linked=navConnected(),valid=linked&&p.valid&&fresh;
    if(valid)p=motoPose.update(p,millis());else ui_moto_reset_motion();
    s.fillScreen(BG);
    s.fillCircle(11,10,3,linked?GREEN:MUT);
    driveText(s,demo?"DEMO":valid?"GPS":"MOTOHUD",20,3,2,demo?AMBER:MUT,BG);
    const NavClock *clock=navGetClock();
    if(clock&&clock->valid&&linked){char time[8];snprintf(time,sizeof time,"%02d:%02d",clock->hour,clock->minute);
        driveText(s,time,126,3,2,MUT,BG);}
    if(!valid){
        s.fillRoundRect(8,82,156,156,12,CARD);
        s.drawCircle(86,130,26,MUT);
        s.drawWideLine(86,111,86,148,4,CYAN);
        s.drawWideLine(86,111,100,123,4,CYAN);
        s.drawWideLine(100,123,72,141,4,CYAN);
        s.drawWideLine(72,119,100,136,4,CYAN);
        s.drawWideLine(100,136,86,148,4,CYAN);
        driveCenter(s,linked?"CHO GPS":"CHO BLE",165,4,TFT_WHITE,CARD);
        driveFitVN(s,linked?"Bật vị trí trên app":"Mở app MotoHUD",20,201,136,MUT,CARD);
        driveCenter(s,"NAV-OSM",280,2,MUT,BG);
        return;
    }
    // Navigation card at the top; 180px of unobstructed map below.
    s.fillRoundRect(4,20,164,76,9,CARD);
    if(m.valid){
        driveArrow(s,m.maneuver,31,41,CYAN);
        char number[12],unit[4];
        if(m.dist>=1000){snprintf(number,sizeof number,"%.1f",m.dist/1000.0);strcpy(unit,"km");}
        else{snprintf(number,sizeof number,"%d",m.dist<0?0:m.dist);strcpy(unit,"m");}
        bool large=driveDigitsWidth(number,true)+(m.dist>=1000?20:12)<=106;
        int w=driveDigitsWidth(number,large);
        driveNumber(s,number,57,large?27:30,large,TFT_WHITE,CARD);
        driveText(s,unit,57+w+2,38,2,CYAN,CARD);
        const char *street=m.street[0]?m.street:motoAction(m.maneuver);
        driveStreet(s,street,TFT_WHITE,CARD);
    }else{
        driveCenter(s,"BAN DO",28,4,TFT_WHITE,CARD);
        driveFitVN(s,"Chọn điểm đến",12,68,148,MUT,CARD);
    }
    driveMap(s,p,m,route,BG,CYAN,MUT);
    s.fillRect(0,278,172,42,CARD);
    s.drawFastHLine(0,278,172,s.color565(45,66,84));
    char speed[6];snprintf(speed,sizeof speed,"%d",p.spd);
    driveNumber(s,speed,9,289,false,TFT_WHITE,CARD);
    driveText(s,"km/h",10+driveDigitsWidth(speed,false)+2,295,2,MUT,CARD);
    s.drawFastVLine(91,285,28,s.color565(45,66,84));
    const NavEta *eta=navGetEta();
    if(m.valid&&m.dist<=8&&!strcmp(m.maneuver,"arrive")){
        driveText(s,"DEN DICH",100,292,2,GREEN,CARD);
    }else if(m.valid&&eta&&eta->valid){
        char t[8];snprintf(t,sizeof t,"%02d:%02d",eta->hour,eta->minute);
        driveText(s,"ETA",101,283,1,MUT,CARD);driveText(s,t,101,297,2,GREEN,CARD);
    }else{
        driveText(s,m.valid?"DAN DUONG":"GPS OK",100,292,2,GREEN,CARD);
    }
}

