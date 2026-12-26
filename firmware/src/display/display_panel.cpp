#include <cmath>
#include <cstdlib>
#include "nvs.h"
#include "nvs_flash.h"
#include "display_panel.h"
#include "app_config.h"
#include <Arduino.h>
#include <Wire.h>
#include "esp_log.h"

static const char *TAG = "lcd147";
static constexpr uint8_t TOUCH_ADDR = 0x63;
static bool touch_ready = false;
LGFX display;

static void lcd147_cal_start();

bool display_panel_init(void) {
    if (!display.init()) {
        ESP_LOGE(TAG, "LCD initialization failed");
        return false;
    }
    display.setRotation(5);
    display.setBrightness(BRIGHTNESS_DEFAULT);
    if (display.width() != SCREEN_W || display.height() != SCREEN_H) {
        ESP_LOGE(TAG, "Wrong LCD geometry: %d x %d",
                 display.width(), display.height());
        return false;
    }

    // RGB test at boot; useful for detecting RGB order/inversion problems.
    display.fillScreen(TFT_RED);
    delay(180);
    display.fillScreen(TFT_GREEN);
    delay(180);
    display.fillScreen(TFT_BLUE);
    delay(180);
    display.fillScreen(TFT_BLACK);

    pinMode(TOUCH_RST, OUTPUT);
    digitalWrite(TOUCH_RST, LOW);
    delay(200);
    digitalWrite(TOUCH_RST, HIGH);
    delay(300);
    pinMode(TOUCH_INT_GPIO, INPUT_PULLUP);
    if (Wire.begin(TOUCH_SDA, TOUCH_SCL, 400000)) {
        Wire.beginTransmission(TOUCH_ADDR);
        touch_ready = (Wire.endTransmission() == 0);
    }
    ESP_LOGI(TAG, "LCD 320x172; AXS5106L at 0x63: %s",
             touch_ready ? "found" : "NOT FOUND");
    if (touch_ready) lcd147_cal_start();
    return true;
}

// AXS5106L report: register 0x01, 14 bytes, first contact in bytes 2..5.
static bool lcd147_touch_raw(int &x, int &y) {
    if (!touch_ready) return false;
    Wire.beginTransmission(TOUCH_ADDR);
    Wire.write((uint8_t)0x01);
    if (Wire.endTransmission(true) != 0) return false;
    delayMicroseconds(50);
    uint8_t report[14];
    size_t got = Wire.requestFrom((uint8_t)TOUCH_ADDR, (uint8_t)sizeof(report));
    if (got != sizeof(report)) {
        while (Wire.available()) Wire.read();
        return false;
    }
    for (size_t i = 0; i < sizeof(report); ++i) {
        if (!Wire.available()) return false;
        report[i] = (uint8_t)Wire.read();
    }
    if ((report[1] & 0x0F) == 0) return false;
    const int raw_x = ((report[2] & 0x0F) << 8) | report[3];
    const int raw_y = ((report[4] & 0x0F) << 8) | report[5];
    x = raw_x;
    y = raw_y;
    return true;
}

// LCD147_TOUCH_CALIBRATION_V1
struct LCD147Cal {
    uint32_t magic;
    float ax, bx, cx, ay, by, cy;
};
static constexpr uint32_t LCD147_CAL_MAGIC = 0x147CA101u;
static LCD147Cal lcd147_cal = {};
static bool lcd147_cal_ok = false;

static bool lcd147_valid_cal(const LCD147Cal &c) {
    return c.magic == LCD147_CAL_MAGIC &&
           std::isfinite(c.ax) && std::isfinite(c.bx) && std::isfinite(c.cx) &&
           std::isfinite(c.ay) && std::isfinite(c.by) && std::isfinite(c.cy) &&
           std::fabs(c.ax*c.by-c.bx*c.ay) > 0.005f &&
           std::fabs(c.ax) < 20 && std::fabs(c.bx) < 20 &&
           std::fabs(c.ay) < 20 && std::fabs(c.by) < 20;
}

static esp_err_t lcd147_cal_open(nvs_handle_t *h) {
    esp_err_t err = nvs_open("lcd147_touch", NVS_READWRITE, h);
    if (err == ESP_ERR_NVS_NOT_INITIALIZED) {
        err = nvs_flash_init(); // Do not erase NVS on any error.
        if (err == ESP_OK) err = nvs_open("lcd147_touch", NVS_READWRITE, h);
    }
    return err;
}

static bool lcd147_load_cal() {
    nvs_handle_t h;
    if (lcd147_cal_open(&h) != ESP_OK) return false;
    size_t size = sizeof(lcd147_cal);
    esp_err_t err = nvs_get_blob(h, "cal_v1", &lcd147_cal, &size);
    nvs_close(h);
    return err == ESP_OK && size == sizeof(lcd147_cal) && lcd147_valid_cal(lcd147_cal);
}

static void lcd147_save_cal() {
    nvs_handle_t h;
    esp_err_t err = lcd147_cal_open(&h);
    if (err == ESP_OK) {
        err = nvs_set_blob(h, "cal_v1", &lcd147_cal, sizeof(lcd147_cal));
        if (err == ESP_OK) err = nvs_commit(h);
        nvs_close(h);
    }
    if (err == ESP_OK) ESP_LOGI(TAG, "Touch calibration saved to NVS");
    else ESP_LOGW(TAG, "Touch calibration works for this boot; NVS save failed: %d", (int)err);
}

static bool lcd147_wait_release(uint32_t ms) {
    uint32_t start = millis();
    int rx, ry, released = 0;
    while ((uint32_t)(millis() - start) < ms) {
        if (!lcd147_touch_raw(rx, ry)) {
            if (++released >= 4) return true;
        } else {
            released = 0;
        }
        delay(20);
    }
    return false;
}

// Require several consistent samples from one intentional contact.
static bool lcd147_sample(int &outx, int &outy) {
    uint32_t start = millis();
    int rx, ry, firstx=0, firsty=0, sx=0, sy=0, count=0;
    while ((uint32_t)(millis() - start) < 30000) {
        if (lcd147_touch_raw(rx, ry)) {
            if (!count || std::abs(rx-firstx)>18 || std::abs(ry-firsty)>18) {
                firstx=rx; firsty=ry; sx=0; sy=0; count=0;
            }
            sx += rx; sy += ry;
            if (++count >= 3) {
                outx = sx/count; outy = sy/count;
                return true;
            }
        } else {
            sx=0; sy=0; count=0;
        }
        delay(20);
    }
    return false;
}

static bool lcd147_run_cal() {
    constexpr int MX=72;
    constexpr int MY=43;
    const int tx[4]={MX,SCREEN_W-1-MX,MX,SCREEN_W-1-MX};
    const int ty[4]={MY,MY,SCREEN_H-1-MY,SCREEN_H-1-MY};
    int rx[4], ry[4];
    display.setTextSize(1);
    for (int i=0; i<4; ++i) {
        display.fillScreen(TFT_BLACK);
        display.setTextColor(TFT_WHITE,TFT_BLACK);
        display.setCursor(8, i<2 ? SCREEN_H-32 : 8);
        display.printf("Touch calibration %d/4", i+1);
        display.setCursor(8, i<2 ? SCREEN_H-20 : 20);
        display.print("Hold center of cross; then lift.");
        display.drawCircle(tx[i],ty[i],10,TFT_WHITE);
        display.drawFastHLine(tx[i]-14,ty[i],29,TFT_GREEN);
        display.drawFastVLine(tx[i],ty[i]-14,29,TFT_GREEN);
        if (!lcd147_wait_release(7000) || !lcd147_sample(rx[i],ry[i])) {
            ESP_LOGW(TAG, "Touch calibration timeout at point %d", i+1);
            return false;
        }
        ESP_LOGI(TAG, "Touch point %d raw=(%d,%d)", i+1,rx[i],ry[i]);
        display.fillCircle(tx[i],ty[i],7,TFT_GREEN);
        if (!lcd147_wait_release(7000)) return false;
        delay(140);
    }

    // Affine transform of the four measured corners; supports swapped axes,
    // either reflection, scale, translation and a small amount of skew.
    float ux=((rx[1]-rx[0])+(rx[3]-rx[2]))/2.0f;
    float uy=((ry[1]-ry[0])+(ry[3]-ry[2]))/2.0f;
    float vx=((rx[2]-rx[0])+(rx[3]-rx[1]))/2.0f;
    float vy=((ry[2]-ry[0])+(ry[3]-ry[1]))/2.0f;
    float det=ux*vy-uy*vx;
    if (std::fabs(det)<1000.0f || ux*ux+uy*uy<1600.0f || vx*vx+vy*vy<1600.0f) {
        ESP_LOGW(TAG, "Touch calibration rejected: points too close");
        return false;
    }
    const float w=tx[1]-tx[0], h=ty[2]-ty[0];
    const float mx=(rx[0]+rx[1]+rx[2]+rx[3])/4.0f;
    const float my=(ry[0]+ry[1]+ry[2]+ry[3])/4.0f;
    LCD147Cal c={};
    c.magic=LCD147_CAL_MAGIC;
    c.ax=w*vy/det; c.bx=-w*vx/det;
    c.ay=-h*uy/det; c.by=h*ux/det;
    c.cx=(tx[0]+tx[1])/2.0f-c.ax*mx-c.bx*my;
    c.cy=(ty[0]+ty[2])/2.0f-c.ay*mx-c.by*my;
    if (!lcd147_valid_cal(c)) return false;
    for (int i=0;i<4;++i) {
        float xx=c.ax*rx[i]+c.bx*ry[i]+c.cx;
        float yy=c.ay*rx[i]+c.by*ry[i]+c.cy;
        if (std::fabs(xx-tx[i])>22 || std::fabs(yy-ty[i])>22) {
            ESP_LOGW(TAG, "Touch calibration rejected: inconsistent point %d", i+1);
            return false;
        }
    }
    lcd147_cal=c;
    lcd147_cal_ok=true;
    lcd147_save_cal();
    ESP_LOGI(TAG, "Touch calibration OK");
    return true;
}

static void lcd147_cal_start() {
    lcd147_cal_ok = lcd147_load_cal();
    bool recalibrate=!lcd147_cal_ok;
    if (lcd147_cal_ok) {
        display.fillScreen(TFT_BLACK);
        display.setTextSize(1);
        display.setTextColor(TFT_WHITE,TFT_BLACK);
        display.setCursor(12,SCREEN_H/2-8);
        display.print("Hold touch to recalibrate");
        uint32_t start=millis(), held=0;
        int x,y;
        while ((uint32_t)(millis()-start)<1600) {
            if (lcd147_touch_raw(x,y)) {
                if (++held>=30) {recalibrate=true;break;}
            } else held=0;
            delay(20);
        }
    }
    if (recalibrate) {
        bool success=lcd147_run_cal();
        display.fillScreen(TFT_BLACK);
        display.setTextColor(success?TFT_GREEN:TFT_WHITE,TFT_BLACK);
        display.setCursor(12,SCREEN_H/2-5);
        display.print(success?"Touch calibrated!":"Skipped - retry on next reset");
        delay(900);
        if (!success) ESP_LOGW(TAG, "Touch calibration skipped; using last/default transform");
    }
    display.fillScreen(TFT_BLACK);
    display.setTextSize(1);
    display.setTextColor(TFT_WHITE,TFT_BLACK);
}

bool display_touch_read(int &x, int &y) {
    int raw_x,raw_y;
    if (!lcd147_touch_raw(raw_x,raw_y)) return false;
    if (lcd147_cal_ok) {
        x=(int)std::lround(lcd147_cal.ax*raw_x+lcd147_cal.bx*raw_y+lcd147_cal.cx);
        y=(int)std::lround(lcd147_cal.ay*raw_x+lcd147_cal.by*raw_y+lcd147_cal.cy);
        if (x<-25 || y<-25 || x>SCREEN_W+25 || y>SCREEN_H+25) return false;
        if (x<0) x=0; if (x>=SCREEN_W) x=SCREEN_W-1;
        if (y<0) y=0; if (y>=SCREEN_H) y=SCREEN_H-1;
    } else {
        // Original mapping retained as a fallback.
        if (raw_x>=SCREEN_H || raw_y>=SCREEN_W) return false;
        x=SCREEN_W-1-raw_y;
        y=raw_x;
        if (LCD147_TOUCH_FLIP_X) x=SCREEN_W-1-x;
        if (LCD147_TOUCH_FLIP_Y) y=SCREEN_H-1-y;
    }
    static uint32_t lastlog=0;
    uint32_t now=millis();
    if (now-lastlog>=250) {
        lastlog=now;
        ESP_LOGI(TAG, "Touch raw=(%d,%d) screen=(%d,%d)",raw_x,raw_y,x,y);
    }
    return true;
}


void display_panel_sleep(void) {
    display.setBrightness(0);
    display.sleep();
}

void display_panel_wake(void) {
    display.wakeup();
    display.setBrightness(BRIGHTNESS_DEFAULT);
}

// Visible contact feedback independent of whether map tiles have loaded.
void display_touch_feedback(int x, int y) {
    display.drawCircle(x,y,7,TFT_GREEN);
    display.drawCircle(x,y,8,TFT_GREEN);
}
