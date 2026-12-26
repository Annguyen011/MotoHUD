#include "power_mgr.h"
#include "esp_log.h"

// The AXS5106L interrupt is GPIO48, not an RTC GPIO on the ESP32-S3.
// Do not reuse the old FT6336/ext0 wake configuration.
void power_mgr_init(void) {
    ESP_LOGI("power", "Touch deep-sleep disabled on LCD147 port");
}
void power_mgr_enter_sleep(void) {
    ESP_LOGW("power", "No validated wake source; ignoring sleep request");
}
