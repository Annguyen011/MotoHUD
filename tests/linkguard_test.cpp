// Host-only simulation of state transitions, not a test of the real BLE radio.
#include <cstdint>
#include <cstring>
#include <cassert>
#include <cstdio>
using TickType_t=uint32_t;
using esp_err_t=int;
using esp_gatt_if_t=int;
using portMUX_TYPE=int;
#define portMUX_INITIALIZER_UNLOCKED 0
#define portENTER_CRITICAL(x) ((void)(x))
#define portEXIT_CRITICAL(x) ((void)(x))
#define pdMS_TO_TICKS(x) (x)
#define ESP_LOGI(...) ((void)0)
#define ESP_LOGW(...) ((void)0)
#define ESP_LOGE(...) ((void)0)
static volatile bool g_connected=false;
static TickType_t tick=100;
static int started=0,disconnected=0,delays=0;
static TickType_t xTaskGetTickCount(){return tick;}
static void vTaskDelay(TickType_t n){if(delays++>0)throw 1;tick+=n;}
enum esp_gap_ble_cb_event_t {ESP_GAP_BLE_ADV_START_COMPLETE_EVT,ESP_GAP_BLE_ADV_STOP_COMPLETE_EVT};
enum esp_gatts_cb_event_t {ESP_GATTS_CONNECT_EVT,ESP_GATTS_DISCONNECT_EVT};
struct esp_ble_gap_cb_param_t{
    struct {int status;} adv_start_cmpl,adv_stop_cmpl;
};
struct esp_ble_gatts_cb_param_t{
    struct {uint8_t remote_bda[6];uint16_t conn_id;} connect;
    struct {int reason;} disconnect;
};
constexpr int ESP_BT_STATUS_SUCCESS=0;
static int esp_ble_gap_disconnect(uint8_t*){++disconnected;return 0;}
struct BLEAdvertising{void reset(){}};
struct BLEDevice{static BLEAdvertising* getAdvertising(){static BLEAdvertising a;return &a;}static void startAdvertising(){++started;}};
#include "baseline/linkguard.inc"
static void cycle(TickType_t advance){tick+=advance;delays=0;try{link_guard_task(nullptr);}catch(int){}}
int main(){
    navStartAdvertising();assert(started==1&&g_advAwait);
    esp_ble_gap_cb_param_t a{};a.adv_start_cmpl.status=0;navGapObserver(ESP_GAP_BLE_ADV_START_COMPLETE_EVT,&a);
    cycle(10000);assert(started==1&&!g_advPending);
    linkOnConnect();esp_ble_gatts_cb_param_t p{};navGattObserver(ESP_GATTS_CONNECT_EVT,0,&p);
    linkUsed();cycle(70000);assert(disconnected==0);
    linkOnDisconnect();cycle(1400);assert(started==2&&g_advAwait);
    a.adv_start_cmpl.status=1;navGapObserver(ESP_GAP_BLE_ADV_START_COMPLETE_EVT,&a);cycle(1400);assert(started==3);
    a.adv_start_cmpl.status=0;navGapObserver(ESP_GAP_BLE_ADV_START_COMPLETE_EVT,&a);
    linkOnConnect();navGattObserver(ESP_GATTS_CONNECT_EVT,0,&p);
    cycle(61000);assert(disconnected==1);cycle(61000);assert(disconnected==1);
    linkOnDisconnect();cycle(1400);assert(started==4);
    // No repeated restart of healthy advertising, bounded missing callback.
    for(int i=0;i<4;i++){cycle(6000);cycle(1400);}
    assert(started==7&&!g_advPending&&!g_advAwait);
    puts("linkguard state simulation PASS");
}
