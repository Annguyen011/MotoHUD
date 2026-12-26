/**
 * display_panel.h — JD9853 display + AXS5106L touch panel module.
 * Owns the global `LGFX display` object and the low-power helpers.
 */
#ifndef DISPLAY_PANEL_H_
#define DISPLAY_PANEL_H_

#include <stdbool.h>
#include "LGFX_LCD147.h"

extern LGFX display;              /* global display + touch object */

bool display_panel_init(void);    /* init panel, landscape rotation, backlight */
void display_panel_sleep(void);   /* backlight off + panel SLEEP IN (low power) */
void display_panel_wake(void);    /* panel wake + backlight on */
bool display_touch_read(int &x, int &y);

#endif // DISPLAY_PANEL_H_
