/**
 * ui_buttons.cpp — corner buttons + settings panel composition (ui_buttons.h).
 * Split out of ui_controls.cpp (2026-08-15 refactor, behavior-preserving).
 */
#include "ui_buttons.h"
#include "ui_icon_cache.h"   /* ui_icon_push */
#include "ui_settings.h"     /* ui_nav_mode_label, ui_settings_open, ui_brightness */
#include "app_config.h"      /* button geometry */
#include "map_view.h"        /* map_heading_up, map_aa_enabled, map_center_on, ZOOM */
#include "ble_nav.h"         /* navGpsBroadcast, navGetPos */
#include "wifi_net.h"        /* wifi_net_connected/pending/label */
#include <Arduino.h>

/* ---- corner settings (gear) button ---- */
// LCD147_NIGHT_NAV_V1 — existing hitboxes, redesigned high-contrast buttons.
static uint16_t nightButton(LovyanGFX *d, int x, int y, int w, int h, bool on = false) {
    uint16_t bg = on ? d->color565(24,85,86) : d->color565(20,31,43);
    d->fillRoundRect(x,y,w,h,7,bg);
    d->drawRoundRect(x,y,w,h,7,d->color565(77,105,125));
    return bg;
}
static void drawGearButton(LovyanGFX *dst) {
    nightButton(dst,GEAR_BTN_X,GEAR_BTN_Y,GEAR_BTN_W,GEAR_BTN_H);
    int cx=GEAR_BTN_X+GEAR_BTN_W/2, cy=GEAR_BTN_Y+GEAR_BTN_H/2;
    ui_icon_push("gear",dst,cx,cy,0.5f);
}
static void drawRotateButton(LovyanGFX *dst) {
    nightButton(dst,ROTATE_BTN_X,ROTATE_BTN_Y,ROTATE_BTN_W,ROTATE_BTN_H);
    int x=ROTATE_BTN_X+ROTATE_BTN_W/2, y=ROTATE_BTN_Y+ROTATE_BTN_H/2;
    dst->drawCircle(x,y,6,TFT_WHITE);
    dst->fillTriangle(x+6,y-7,x+1,y-7,x+6,y-2,TFT_WHITE);
}
static void drawHeadingButton(LovyanGFX *dst) {
    bool on=map_heading_up();
    uint16_t bg=nightButton(dst,HDG_BTN_X,HDG_BTN_Y,HDG_BTN_W,HDG_BTN_H,on);
    int x=HDG_BTN_X+HDG_BTN_W/2, y=HDG_BTN_Y+HDG_BTN_H/2;
    dst->fillTriangle(x-8,y-6,x-12,y+3,x-4,y+3,TFT_WHITE);
    dst->setTextFont(1); dst->setTextSize(1);
    dst->setTextColor(TFT_WHITE,bg); dst->setCursor(x+1,y-4);
    dst->print(on?"H":"N");
}
static void drawCenterButton(LovyanGFX *dst) {
    nightButton(dst,CENTER_BTN_X,CENTER_BTN_Y,CENTER_BTN_W,CENTER_BTN_H);
    int x=CENTER_BTN_X+CENTER_BTN_W/2, y=CENTER_BTN_Y+CENTER_BTN_H/2;
    dst->drawCircle(x,y,6,TFT_WHITE);
    dst->drawLine(x-9,y,x-6,y,TFT_WHITE);
    dst->drawLine(x+6,y,x+9,y,TFT_WHITE);
    dst->drawLine(x,y-9,x,y-6,TFT_WHITE);
    dst->drawLine(x,y+6,x,y+9,TFT_WHITE);
    dst->fillCircle(x,y,2,TFT_WHITE);
}
static void drawZoomButtons(LovyanGFX *dst) {
    nightButton(dst,ZOOM_IN_X,ZOOM_IN_Y,ZOOM_BTN_W,ZOOM_BTN_H);
    nightButton(dst,ZOOM_OUT_X,ZOOM_OUT_Y,ZOOM_BTN_W,ZOOM_BTN_H);
    uint16_t dim=dst->color565(75,92,105);
    int x=ZOOM_IN_X+ZOOM_BTN_W/2, y=ZOOM_IN_Y+ZOOM_BTN_H/2;
    uint16_t plus=ZOOM<ZOOM_MAX ? TFT_WHITE : dim;
    dst->fillRoundRect(x-10,y-2,20,4,2,plus);
    dst->fillRoundRect(x-2,y-10,4,20,2,plus);
    x=ZOOM_OUT_X+ZOOM_BTN_W/2; y=ZOOM_OUT_Y+ZOOM_BTN_H/2;
    dst->fillRoundRect(x-10,y-2,20,4,2,ZOOM>ZOOM_MIN?TFT_WHITE:dim);
}



/* ---- settings panel: WiFi + brightness (drawn over the bottom strip) ---- */
static void ui_draw_settings_panel(LovyanGFX *dst)
{
    const uint16_t panelBG = dst->color565(22, 24, 30);
    dst->fillRect(0, SETTINGS_PANEL_Y, SCREEN_W, SETTINGS_PANEL_H, panelBG);
    dst->drawRect(0, SETTINGS_PANEL_Y, SCREEN_W - 1, SETTINGS_PANEL_H - 1, TFT_WHITE);

    /* WiFi button: green=on, amber=connecting, grey=off */
    bool on      = wifi_net_connected();
    bool pending = wifi_net_pending();
    uint16_t wbg = on      ? dst->color565(40, 150, 70)
                 : pending ? dst->color565(200, 140, 20)
                           : dst->color565(70, 74, 82);
    dst->fillRect(WIFI_BTN_X, WIFI_BTN_Y, WIFI_BTN_W, WIFI_BTN_H, wbg);
    dst->drawRect(WIFI_BTN_X, WIFI_BTN_Y, WIFI_BTN_W - 1, WIFI_BTN_H - 1, TFT_BLACK);
    dst->setTextColor(TFT_WHITE, wbg);
    dst->setTextFont(1);
    dst->setCursor(WIFI_BTN_X + 6, WIFI_BTN_Y + 6);
    dst->print(wifi_net_label());

    /* GPS broadcast toggle (green when broadcasting) */
    bool gpsOn = navGpsBroadcast();
    uint16_t gbg = gpsOn ? dst->color565(40, 150, 70) : dst->color565(70, 74, 82);
    dst->fillRect(GPS_BTN_X, GPS_BTN_Y, GPS_BTN_W, GPS_BTN_H, gbg);
    dst->drawRect(GPS_BTN_X, GPS_BTN_Y, GPS_BTN_W - 1, GPS_BTN_H - 1, TFT_BLACK);
    dst->setTextColor(TFT_WHITE, gbg);
    dst->setTextFont(1);
    dst->setCursor(GPS_BTN_X + 6, GPS_BTN_Y + 6);
    dst->print(gpsOn ? "GPS BCAST" : "GPS off");

    /* nav HUD mode cycle (2-STEP / FULL / SIMPLE) */
    uint16_t mbg = dst->color565(70, 74, 82);
    dst->fillRect(MODE_BTN_X, MODE_BTN_Y, MODE_BTN_W, MODE_BTN_H, mbg);
    dst->drawRect(MODE_BTN_X, MODE_BTN_Y, MODE_BTN_W - 1, MODE_BTN_H - 1, TFT_BLACK);
    dst->setTextColor(TFT_WHITE, mbg);
    dst->setTextFont(1);
    dst->setCursor(MODE_BTN_X + 4, MODE_BTN_Y + 6);
    dst->print("NAV ");
    dst->print(ui_nav_mode_label());

    /* rotation quality: AA (crisp) vs fast (nearest-neighbour) */
    bool aa = map_aa_enabled();
    uint16_t abg = aa ? dst->color565(40, 150, 70) : dst->color565(70, 74, 82);
    dst->fillRect(AA_BTN_X, AA_BTN_Y, AA_BTN_W, AA_BTN_H, abg);
    dst->drawRect(AA_BTN_X, AA_BTN_Y, AA_BTN_W - 1, AA_BTN_H - 1, TFT_BLACK);
    dst->setTextColor(TFT_WHITE, abg);
    dst->setTextFont(1);
    dst->setCursor(AA_BTN_X + 6, AA_BTN_Y + 6);
    dst->print(aa ? "ROT: CRISP" : "ROT: FAST");

    /* offline-routing toggle (green = loads the real road graph from SD) */
    bool orOn = ui_offline_route_enabled();
    uint16_t obg = orOn ? dst->color565(40, 150, 70) : dst->color565(70, 74, 82);
    dst->fillRect(OR_BTN_X, OR_BTN_Y, OR_BTN_W, OR_BTN_H, obg);
    dst->drawRect(OR_BTN_X, OR_BTN_Y, OR_BTN_W - 1, OR_BTN_H - 1, TFT_BLACK);
    dst->setTextColor(TFT_WHITE, obg);
    dst->setTextFont(1);
    dst->setCursor(OR_BTN_X + 6, OR_BTN_Y + 6);
    dst->print(orOn ? "OFFLINE RTE: ON" : "OFFLINE RTE: OFF");

    /* brightness slider */
    dst->setTextColor(TFT_WHITE, panelBG);
    dst->setCursor(SLIDER_X, SLIDER_Y - 12);
    dst->print("Brightness");
    dst->fillRect(SLIDER_X, SLIDER_Y, SLIDER_W, SLIDER_H,
                  dst->color565(60, 62, 70));
    int thumbX = SLIDER_X + (SLIDER_W - 6) * ui_brightness() / 255;
    dst->fillRect(thumbX, SLIDER_Y - 2, 6, SLIDER_H + 4, TFT_WHITE);
}

void ui_draw_buttons(LovyanGFX *dst)
{
    drawRotateButton(dst);
    drawHeadingButton(dst);
    drawCenterButton(dst);
    drawGearButton(dst);
    if (ui_settings_open())
        ui_draw_settings_panel(dst);   /* bottom overlay covers the zoom column */
    else
        drawZoomButtons(dst);
}

/* Snap the view back onto the car (center button). */
void ui_recenter(void)
{
    const NavPos *p = navGetPos();
    if (p && p->valid)
    {
        map_center_on(p->lat, p->lon);
        Serial.println("[ui] recenter on car");
    }
}
