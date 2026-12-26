// MOTOHUD_DUAL_V40 -- private local AP, alternate TCP path; never joins the
// user's home network or changes existing BLE MAC, UUID, MTU or SD data.
// Hardware regression (6d89c86): AP beacon allocation failed, then the
// closed-source Wi-Fi driver dereferenced a null pointer and rebooted.
// Keep this opt-in until BLE + AP is profiled on the LCD147 board.
#ifndef MOTOHUD_ENABLE_EXPERIMENTAL_AP
#define MOTOHUD_ENABLE_EXPERIMENTAL_AP 0
#endif
static SemaphoreHandle_t g_transportLock=nullptr;
static std::atomic<bool> g_wifiLinked{false};
static std::atomic<bool> g_bleWrote{false};
static std::atomic<TickType_t> g_bleWriteAt{0};
static bool navTransportTake(){
    return !g_transportLock || xSemaphoreTake(g_transportLock,pdMS_TO_TICKS(40))==pdTRUE;
}
static void navTransportGive(){if(g_transportLock)xSemaphoreGive(g_transportLock);}
static bool bleRecentWrite(){
    return g_connected && g_bleWrote &&
           (TickType_t)(xTaskGetTickCount()-g_bleWriteAt.load())<pdMS_TO_TICKS(30000);
}
static bool netReadExact(WiFiClient &client,uint8_t *out,size_t n,uint32_t timeout){
    uint32_t since=millis();size_t done=0;
    while(done<n && (uint32_t)(millis()-since)<timeout){
        int a=client.available();
        if(a>0){
            size_t take=n-done;if(take>(size_t)a)take=(size_t)a;
            int r=client.read(out+done,take);
            if(r>0)done+=(size_t)r;
            else if(!client.connected())break;
        }else if(!client.connected())break;
        else vTaskDelay(pdMS_TO_TICKS(10));
    }
    return done==n;
}
static bool netReadPacket(WiFiClient &client,uint8_t *data,size_t &n,uint32_t idle){
    uint8_t h[2];
    if(!netReadExact(client,h,2,idle))return false;
    n=(size_t)h[0]|((size_t)h[1]<<8);
    return n>0 && n<=MOTO_TCP_MAX && netReadExact(client,data,n,3500);
}
static bool netSend(WiFiClient &client,uint8_t op,const uint8_t *data,size_t n){
    if(n>244)return false;
    uint16_t len=(uint16_t)(n+1);
    uint8_t out[247];out[0]=len;out[1]=len>>8;out[2]=op;
    if(n)memcpy(out+3,data,n);
    return client.write(out,n+3)==n+3;
}
static bool netReply(WiFiClient &client,uint8_t op,uint8_t result){
    return netSend(client,op,&result,1);
}
static void navWifiSession(WiFiClient &client){
    uint8_t packet[MOTO_TCP_MAX];size_t n=0;
    // WPA2 AP and a second application-level check of the same private key.
    if(!netReadPacket(client,packet,n,5000))return;
    if(n!=sizeof(MOTOHUD_AP_KEY) || packet[0]!=1 ||
       memcmp(packet+1,MOTOHUD_AP_KEY,sizeof(MOTOHUD_AP_KEY)-1)!=0){
        netReply(client,0x81,1);return;
    }
    if(!navTransportTake()){netReply(client,0x81,2);return;}
    if(bleRecentWrite()){navTransportGive();netReply(client,0x81,2);return;}
    // Acquire exclusive navigation ownership; stale BLE callbacks cannot clear it.
    g_wifiLinked=true;rx_len=0;rx_buf[0]=0;motoClearNav();shotReset();
    navTransportGive();
    ESP_LOGI(TAG,"[nav] WiFi session authenticated");
    bool ok=netReply(client,0x81,0);
    while(ok && netReadPacket(client,packet,n,25000)){
        const uint8_t op=packet[0];
        if(op==2 && motoNetWire(packet+1,n-1)){
            if(!navTransportTake()){ok=false;break;}
            dispatchBinary(packet[3],packet+6,(int)n-6);
            navTransportGive();
            ok=netReply(client,0x82,0);
        }else if(op==3 && n==1){
            uint8_t shot[244];size_t size=0;
            if(!navTransportTake()){ok=false;break;}
            size=shotPacket(shot);navTransportGive();
            if(size==0)ok=false;
            else ok=netSend(client,0x83,shot,size);
        }else if(op==4 && n==1)ok=netReply(client,0x84,0);
        else {netReply(client,0xFF,1);ok=false;}
    }
    // Parser work is bounded. Do not let BLE own the state before cleanup.
    while(!navTransportTake())vTaskDelay(pdMS_TO_TICKS(10));
    shotReset();motoClearNav();rx_len=0;rx_buf[0]=0;g_wifiLinked=false;
    navTransportGive();
    ESP_LOGI(TAG,"[nav] WiFi session closed");
}
// Conservative experimental admission check, NOT proof the driver can start.
// PSRAM is not counted: Wi-Fi also needs internal/DMA-capable allocations.
static bool navWifiHeapReady(){
    const size_t freeInternal=heap_caps_get_free_size(MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
    const size_t largestDma=heap_caps_get_largest_free_block(MALLOC_CAP_INTERNAL | MALLOC_CAP_DMA);
    const bool ok=freeInternal>=96u*1024u && largestDma>=24u*1024u;
    if(!ok)ESP_LOGW(TAG,"[nav] Experimental AP blocked: internal=%u largest DMA=%u",
                    (unsigned)freeInternal,(unsigned)largestDma);
    return ok;
}
[[maybe_unused]] static void navWifiTask(void *arg){
    (void)arg;
    // Wait for map/display startup. Open the AP only while BLE has no
    // recent successful writes. Stop it when BLE is healthy and no station.
    vTaskDelay(pdMS_TO_TICKS(12000));
    WiFiServer server(MOTO_TCP_PORT);
    bool ap=false;
    for(;;){
        if(!ap && !bleRecentWrite()){
            if(!navWifiHeapReady()){
                vTaskDelay(pdMS_TO_TICKS(30000));
                continue;
            }
            if(WiFi.softAP(MOTOHUD_AP_SSID,MOTOHUD_AP_KEY,6,0,1)){
                const IPAddress ip(192,168,4,1),mask(255,255,255,0);
                if(!WiFi.softAPConfig(ip,ip,mask)){
                    ESP_LOGW(TAG,"[nav] AP address configuration failed");
                    WiFi.softAPdisconnect(true);vTaskDelay(pdMS_TO_TICKS(10000));continue;
                }
                server.begin();ap=true;
                ESP_LOGI(TAG,"[nav] WiFi fallback AP ready: %s %s:%u",MOTOHUD_AP_SSID,
                         WiFi.softAPIP().toString().c_str(),(unsigned)MOTO_TCP_PORT);
            }else{
                ESP_LOGW(TAG,"[nav] WiFi fallback AP start failed");
                vTaskDelay(pdMS_TO_TICKS(10000));
            }
        }
        if(ap){
            WiFiClient client=server.available();
            if(client){
                client.setNoDelay(true);
                navWifiSession(client);client.stop();
            }
            if(bleRecentWrite() && WiFi.softAPgetStationNum()==0){
                server.end();WiFi.softAPdisconnect(true);ap=false;
                ESP_LOGI(TAG,"[nav] BLE active; WiFi fallback AP stopped");
            }
        }
        vTaskDelay(pdMS_TO_TICKS(100));
    }
}
void navWifiBegin(){
#if MOTOHUD_ENABLE_EXPERIMENTAL_AP
    if(!g_transportLock || !navWifiHeapReady())return;
    if(xTaskCreate(navWifiTask,"moto_wifi",8192,nullptr,3,nullptr)!=pdPASS)
        ESP_LOGE(TAG,"[nav] WiFi task allocation failed");
#else
    // Do not allocate an AP task or invoke the failing radio path in normal builds.
    ESP_LOGI(TAG,"[nav] WiFi AP disabled (boot-loop mitigation); BLE only");
#endif
}
