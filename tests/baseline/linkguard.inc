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
    /* LINKGUARD_ADV_CONFIG */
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
