#pragma once
#include <LovyanGFX.hpp>

// JD9853: use the ST7789-compatible SPI command interface.
// Adjust these switches if the particular LCD revision needs different polarity.
#define LCD147_RGB_ORDER true
#define LCD147_LCD_INVERT false
#define LCD147_BL_INVERT false
#define LCD147_TOUCH_FLIP_X false
#define LCD147_TOUCH_FLIP_Y true

class LGFX : public lgfx::LGFX_Device {
    lgfx::Panel_ST7789 panel;
    lgfx::Bus_SPI bus;
    lgfx::Light_PWM light;
public:
    LGFX() {
        auto b = bus.config();
        b.spi_host = SPI2_HOST;
        b.spi_mode = 3;
        b.freq_write = 40000000;
        b.freq_read = 10000000;
        b.spi_3wire = false;
        b.use_lock = true;
        b.dma_channel = SPI_DMA_CH_AUTO;
        b.pin_sclk = 38;
        b.pin_mosi = 39;
        b.pin_miso = -1;
        b.pin_dc = 45;
        bus.config(b);
        panel.setBus(&bus);

        auto p = panel.config();
        p.pin_cs = 21;
        p.pin_rst = 40;
        p.memory_width = 240;
        p.memory_height = 320;
        p.panel_width = 172;
        p.panel_height = 320;
        p.offset_x = 34;
        p.offset_y = 0;
        p.offset_rotation = 0;
        p.readable = false;
        p.invert = LCD147_LCD_INVERT;
        p.rgb_order = LCD147_RGB_ORDER;
        p.dlen_16bit = false;
        p.bus_shared = false;
        panel.config(p);

        auto l = light.config();
        l.pin_bl = 46;
        l.invert = LCD147_BL_INVERT;
        l.freq = 12000;
        l.pwm_channel = 7;
        light.config(l);
        panel.setLight(&light);
        setPanel(&panel);
    }
};
