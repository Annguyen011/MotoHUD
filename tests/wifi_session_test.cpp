// Test actual transport handler against host mocks; not radio/hardware.
#include <cstdint>
#include <cstring>
#include <cstdio>
#include <cassert>
#include <string>
#include <vector>
#include <algorithm>
#include <atomic>
#include "../firmware/src/ble/wifi_wire.h"
#define MOTOHUD_AP_SSID "MotoHUD-TEST"
static constexpr char MOTOHUD_AP_KEY[] = "test_key_not_a_real_secret";
using TickType_t=uint32_t;
using SemaphoreHandle_t=void*;
#define pdTRUE 1
#define pdPASS 1
#define pdMS_TO_TICKS(x) (x)
#define ESP_LOGI(...) ((void)0)
#define ESP_LOGW(...) ((void)0)
#define ESP_LOGE(...) ((void)0)
static uint32_t tick=100;
static TickType_t xTaskGetTickCount(){return tick;}
static uint32_t millis(){return tick;}
static void vTaskDelay(uint32_t n){tick+=n;}
static int xSemaphoreTake(SemaphoreHandle_t,uint32_t){return pdTRUE;}
static void xSemaphoreGive(SemaphoreHandle_t){}
static int tasksCreated=0;
static int xTaskCreate(void(*)(void*),const char*,int,void*,int,void*){++tasksCreated;return pdPASS;}
#define MALLOC_CAP_INTERNAL 1
#define MALLOC_CAP_8BIT 2
#define MALLOC_CAP_DMA 4
static size_t internalFree=100*1024,largestDma=30*1024;
static size_t heap_caps_get_free_size(unsigned caps){assert(caps==(MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT));return internalFree;}
static size_t heap_caps_get_largest_free_block(unsigned caps){assert(caps==(MALLOC_CAP_INTERNAL | MALLOC_CAP_DMA));return largestDma;}
static bool g_connected=false;
static char rx_buf[100]={};
static int rx_len=0,dispatches=0,clears=0;
static uint8_t lastType=0;
static std::vector<uint8_t> data;
static void dispatchBinary(uint8_t type,const uint8_t *p,int n){dispatches++;lastType=type;data.assign(p,p+n);}
static void motoClearNav(){++clears;}
static void shotReset(){}
static size_t shotPacket(uint8_t *p){p[0]='M';p[1]='H';p[2]=1;p[3]=0;p[4]=1;p[5]=0;return 6;}
struct WiFiClient{
    std::vector<uint8_t> incoming,outgoing;
    size_t readAt=0;
    int available(){return (int)(incoming.size()-readAt);}
    bool connected(){return readAt<incoming.size();}
    int read(uint8_t *p,size_t n){n=std::min(n,incoming.size()-readAt);memcpy(p,incoming.data()+readAt,n);readAt+=n;return n;}
    size_t write(const uint8_t *p,size_t n){outgoing.insert(outgoing.end(),p,p+n);return n;}
    operator bool()const{return false;}
    void setNoDelay(bool){}
    void stop(){}
};
struct IPAddress{IPAddress(int,int,int,int){}std::string toString(){return "192.168.4.1";}};
struct WiFiServer{WiFiServer(uint16_t){}void begin(){}void end(){}WiFiClient available(){return {};}};
struct WifiMock{bool softAP(const char*,const char*,int,int,int){return true;}bool softAPConfig(IPAddress,IPAddress,IPAddress){return true;}IPAddress softAPIP(){return IPAddress(192,168,4,1);}int softAPgetStationNum(){return 0;}void softAPdisconnect(bool){}} WiFi;
#include "../firmware/src/ble/wifi_link.inc"
static void frame(WiFiClient &c,uint8_t op,const std::vector<uint8_t> &body){
    size_t n=body.size()+1;c.incoming.push_back(n);c.incoming.push_back(n>>8);c.incoming.push_back(op);
    c.incoming.insert(c.incoming.end(),body.begin(),body.end());
}
int main(){
    int fakeMutex=0;
    g_transportLock=&fakeMutex;
    assert(navWifiHeapReady());
    internalFree=47*1024;
    assert(!navWifiHeapReady());
    navWifiBegin();
    assert(tasksCreated==0);
    internalFree=100*1024;largestDma=16*1024;
    assert(!navWifiHeapReady());
    navWifiBegin();
    assert(tasksCreated==0);
    largestDma=30*1024;
    assert(navWifiHeapReady());
    navWifiBegin();
#if MOTOHUD_ENABLE_EXPERIMENTAL_AP
    assert(tasksCreated==1);
#else
    assert(tasksCreated==0);
#endif
    puts("AP boot guard + internal/DMA heap admission PASS");
    const std::string key=MOTOHUD_AP_KEY;
    WiFiClient c;
    frame(c,1,std::vector<uint8_t>(key.begin(),key.end()));
    frame(c,2,{0xaa,0x55,5,2,0,9,10});
    frame(c,3,{});frame(c,4,{});
    navWifiSession(c);
    assert(dispatches==1&&lastType==5&&data==std::vector<uint8_t>({9,10}));
    assert(!g_wifiLinked&&clears==2);
    assert(c.outgoing[2]==0x81&&c.outgoing[3]==0);
    assert(c.outgoing[6]==0x82&&c.outgoing[7]==0);
    assert(c.outgoing[10]==0x83&&c.outgoing[11]=='M');
    WiFiClient wrong;frame(wrong,1,{1,2});navWifiSession(wrong);
    assert(dispatches==1&&wrong.outgoing[3]==1);
    WiFiClient busy;g_connected=true;g_bleWrote=true;g_bleWriteAt=tick;
    frame(busy,1,std::vector<uint8_t>(key.begin(),key.end()));navWifiSession(busy);
    assert(dispatches==1&&busy.outgoing[3]==2);
    puts("WiFi auth + complete-frame ACK + screenshot + exclusive owner PASS");
}
