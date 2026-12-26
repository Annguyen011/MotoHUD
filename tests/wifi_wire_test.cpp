#include <cassert>
#include <cstdio>
#include <vector>
#include "../firmware/src/ble/wifi_wire.h"
int main(){
    uint8_t clock[]={0xaa,0x55,5,2,0,9,10};
    assert(motoNetWire(clock,sizeof(clock)));
    assert(!motoNetWire(clock,4));
    assert(!motoNetWire(clock,6));
    clock[0]=0;assert(!motoNetWire(clock,sizeof(clock)));clock[0]=0xaa;
    clock[2]=0xff;assert(!motoNetWire(clock,sizeof(clock)));clock[2]=5;
    std::vector<uint8_t> road(1454);road[0]=0xaa;road[1]=0x55;road[2]=12;
    size_t n=road.size()-5;road[3]=n;road[4]=n>>8;road[13]=160;
    assert(motoNetWire(road.data(),road.size()));
    road[13]=159;assert(!motoNetWire(road.data(),road.size()));road[13]=160;
    road.resize(MOTO_TCP_MAX);assert(!motoNetWire(road.data(),road.size()));
    puts("WiFi TCP nav frame validation PASS");
}
