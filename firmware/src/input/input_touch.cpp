// AXS5106L input: taps, dragging, brightness slider.
#include "input_touch.h"
#include "app_config.h"
#include "display_panel.h"
#include "map_view.h"
#include "ui_controls.h"
#include "routing.h"
#include "power_mgr.h"
#include <Arduino.h>
#include "esp_log.h"


static int      s_lastTX = -1, s_lastTY = -1;
static bool     s_touching = false;
static bool     s_dragging = false;
static int      s_downX = 0, s_downY = 0;
static bool     s_sliderDrag = false;   /* current drag is on the brightness slider */
static const int DRAG_THRESHOLD = 12;   /* px; finger must move this far to pan */


// LCD147_RESPONSIVE_UI_V1: extended touch target without moving the visible icons.
void display_touch_feedback(int x, int y);
static bool lcd147_snap_button(int &x, int &y)
{
    const struct { int x,y,w,h; } rects[] = {
        {ROTATE_BTN_X,ROTATE_BTN_Y,ROTATE_BTN_W,ROTATE_BTN_H},
        {HDG_BTN_X,HDG_BTN_Y,HDG_BTN_W,HDG_BTN_H},
        {CENTER_BTN_X,CENTER_BTN_Y,CENTER_BTN_W,CENTER_BTN_H},
        {GEAR_BTN_X,GEAR_BTN_Y,GEAR_BTN_W,GEAR_BTN_H},
        {ZOOM_IN_X,ZOOM_IN_Y,ZOOM_BTN_W,ZOOM_BTN_H},
        {ZOOM_OUT_X,ZOOM_OUT_Y,ZOOM_BTN_W,ZOOM_BTN_H}
    };
    int best=-1, bestScore=100000000;
    for (int i=0;i<(int)(sizeof(rects)/sizeof(rects[0]));++i) {
        const auto &r=rects[i];
        if (x<r.x-9 || x>=r.x+r.w+9 || y<r.y-5 || y>=r.y+r.h+5)
            continue;
        int dx=x-(r.x+r.w/2),dy=y-(r.y+r.h/2);
        int score=dx*dx+dy*dy;
        // Prefer a point inside the actual button over a padded neighbor.
        if (x>=r.x && x<r.x+r.w && y>=r.y && y<r.y+r.h) score-=100000;
        if (score<bestScore) {best=i;bestScore=score;}
    }
    if (best<0) return false;
    x=rects[best].x+rects[best].w/2;
    y=rects[best].y+rects[best].h/2;
    return true;
}

/* hit-test buttons at tap position (x, y); returns true if consumed */
static bool handleTap(int x, int y)
{
    if (ui_settings_open())
        return ui_settings_tap(x, y);

    if (routing_handle_tap(x, y))
        return true;

    lcd147_snap_button(x,y);

    /* rotate button (left edge): turn the map ROTATE_STEP_DEG clockwise.
     * Manual rotation switches off heading-up mode. */
    if (x >= ROTATE_BTN_X && x < ROTATE_BTN_X + ROTATE_BTN_W &&
        y >= ROTATE_BTN_Y && y < ROTATE_BTN_Y + ROTATE_BTN_H)
    {
        map_rotate(ROTATE_STEP_DEG);
        return true;
    }
    /* heading-up toggle (left edge, under rotate): map follows GPS heading */
    if (x >= HDG_BTN_X && x < HDG_BTN_X + HDG_BTN_W &&
        y >= HDG_BTN_Y && y < HDG_BTN_Y + HDG_BTN_H)
    {
        map_set_heading_up(!map_heading_up());
        return true;
    }
    /* center button (left edge, under heading): snap the view onto the car */
    if (x >= CENTER_BTN_X && x < CENTER_BTN_X + CENTER_BTN_W &&
        y >= CENTER_BTN_Y && y < CENTER_BTN_Y + CENTER_BTN_H)
    {
        ui_recenter();
        return true;
    }

    /* top-right corner = settings (gear) */
    if (x >= GEAR_BTN_X && x < GEAR_BTN_X + GEAR_BTN_W &&
        y >= GEAR_BTN_Y && y < GEAR_BTN_Y + GEAR_BTN_H)
    {
        ui_toggle_settings();
        return true;
    }
    /* zoom-in "+" button (bottom-right) — disabled at ZOOM_MAX */
    if (x >= ZOOM_IN_X && x < ZOOM_IN_X + ZOOM_BTN_W &&
        y >= ZOOM_IN_Y && y < ZOOM_IN_Y + ZOOM_BTN_H)
    {
        if (ZOOM < ZOOM_MAX)
            map_zoom(+1);
        return true;
    }
    /* zoom-out "-" button (bottom-right) — disabled at ZOOM_MIN */
    if (x >= ZOOM_OUT_X && x < ZOOM_OUT_X + ZOOM_BTN_W &&
        y >= ZOOM_OUT_Y && y < ZOOM_OUT_Y + ZOOM_BTN_H)
    {
        if (ZOOM > ZOOM_MIN)
            map_zoom(-1);
        return true;
    }
    return false;
}

void input_touch_poll(void)
{
    static uint32_t s_bootMS=0, lastPoll=0, lastValid=0;
    static bool lockedButton=false;
    uint32_t now=millis();
    if (s_bootMS==0) s_bootMS=now;
    if (now-s_bootMS<500 || now-lastPoll<8) return;
    lastPoll=now;
    int x=0,y=0;
    if (!display_touch_read(x,y))
    {
        if (!s_touching) return;
        // One missed I2C sample is not a finger release.
        if (now-lastValid<35) return;
        bool wasTap=!s_dragging && !lockedButton;
        int downX=s_downX,downY=s_downY;
        s_touching=false;
        s_dragging=false;
        s_sliderDrag=false;
        lockedButton=false;
        s_lastTX=s_lastTY=-1;
        if (wasTap) {
            bool handled=handleTap(downX,downY);
            ESP_LOGI("touch","TAP (%d,%d) handled=%d",downX,downY,(int)handled);
        }
        // Remove the touch ring on release and show the latest UI state.
        ui_mark_redraw();
        return;
    }
    lastValid=now;
    if (!s_touching)
    {
        s_touching=true;
        s_dragging=false;
        s_sliderDrag=false;
        s_downX=x;
        s_downY=y;
        s_lastTX=x;
        s_lastTY=y;
        int bx=x,by=y;
        lockedButton=!ui_settings_open() && lcd147_snap_button(bx,by);
        ESP_LOGI("touch","DOWN (%d,%d) button=%d",x,y,(int)lockedButton);
        display_touch_feedback(x,y);
        // LCD147_FAST_BUTTON_V2
        if (lockedButton) {
            bool handled = handleTap(bx, by);
            ESP_LOGI("touch", "FAST PRESS handled=%d",
                     (int)handled);
        }

        return;
    }
    int dx=x-s_downX,dy=y-s_downY;
    // Lock a press that starts on a control; normal finger wobble is not panning.
    if (lockedButton) {
        if (abs(dx)>36 || abs(dy)>36) s_dragging=true; // cancel a deliberate swipe
        return;
    }
    if (!s_dragging)
    {
        if (abs(dx)<DRAG_THRESHOLD && abs(dy)<DRAG_THRESHOLD) {
            s_lastTX=x;s_lastTY=y;
            return;
        }
        s_dragging=true;
        s_sliderDrag=ui_settings_drag_started(s_downX,s_downY);
        s_lastTX=s_downX;s_lastTY=s_downY;
    }
    if (s_sliderDrag) ui_settings_slider_drag(x);
    else map_pan(x-s_lastTX,y-s_lastTY);
    s_lastTX=x;s_lastTY=y;
}

