// MOTOHUD_SCREENSHOT_V22 -- capture requested on BLE, pixels copied by UI loop.
// Existing characteristic/UUID and BLE advertising are unchanged.
static portMUX_TYPE shotMux=portMUX_INITIALIZER_UNLOCKED;
static uint8_t *shotData=nullptr;
static uint16_t *shotRaw=nullptr;
static constexpr uint32_t SHOT_PIXELS=172u*320u;
static constexpr uint32_t SHOT_CAP=SHOT_PIXELS*3u;
static uint8_t shotPhase=0; // idle=0, pending=1, rendering=2, ready=3, error=4
static uint16_t shotId=0,shotW=0,shotH=0,shotMax=20;
static uint32_t shotEpoch=0,shotLast=0,shotSize=0,shotOffset=0,shotCrc=0;
static bool shotMeta=false;
static void shotLE16(uint8_t *p,uint16_t v){p[0]=v;p[1]=v>>8;}
static void shotLE32(uint8_t *p,uint32_t v){for(int i=0;i<4;i++)p[i]=v>>(8*i);}
static void shotReset(){
    portENTER_CRITICAL(&shotMux);
    ++shotEpoch;shotPhase=0;shotOffset=0;
    portEXIT_CRITICAL(&shotMux);
}
static bool shotActive(){
    uint32_t now=millis();
    portENTER_CRITICAL(&shotMux);
    if(shotPhase && (uint32_t)(now-shotLast)>180000u){
        ++shotEpoch;shotPhase=0;
    }
    bool active=shotPhase!=0;
    portEXIT_CRITICAL(&shotMux);
    return active;
}
static void shotCommand(const uint8_t *p,int len){
    if(len<3)return;
    uint16_t id=(uint16_t)p[1]|((uint16_t)p[2]<<8);
    if(p[0]==2){
        portENTER_CRITICAL(&shotMux);
        if(shotId==id){++shotEpoch;shotPhase=0;shotOffset=0;}
        portEXIT_CRITICAL(&shotMux);
        return;
    }
    if(p[0]!=1 || len!=5)return;
    uint16_t limit=(uint16_t)p[3]|((uint16_t)p[4]<<8);
    uint32_t now=millis();
    portENTER_CRITICAL(&shotMux);
    ++shotEpoch;shotId=id;shotMax=limit<20?20:(limit>244?244:limit);
    shotPhase=1;shotLast=now;shotMeta=false;shotOffset=0;
    portEXIT_CRITICAL(&shotMux);
    ESP_LOGI(TAG,"[nav] screenshot requested id=%u max=%u",(unsigned)id,(unsigned)limit);
}
// UI loop only: take consistent copy of the last composited display sprite.
void navScreenshotPoll(LGFX_Sprite &spr){
    uint32_t epoch;
    portENTER_CRITICAL(&shotMux);
    if(shotPhase!=1){portEXIT_CRITICAL(&shotMux);return;}
    epoch=shotEpoch;shotPhase=2;
    portEXIT_CRITICAL(&shotMux);
    const int w=spr.width(),h=spr.height();
    if(!shotRaw)shotRaw=(uint16_t*)heap_caps_malloc(SHOT_PIXELS*2u,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT);
    if(!shotData)shotData=(uint8_t*)heap_caps_malloc(SHOT_CAP,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT);
    const bool ok=shotRaw && shotData && spr.getBuffer() &&
        ((w==172 && h==320)||(w==320 && h==172));
    uint32_t size=0,crc=0;
    if(ok){
        for(int y=0;y<h;y++){
            for(int x=0;x<w;x++)shotRaw[y*w+x]=spr.readPixel(x,y);
            if((y&31)==31)delay(1);
        }
        size=(uint32_t)shotEncode(shotRaw,SHOT_PIXELS,shotData);
        crc=shotCRC(shotData,size);
    }
    portENTER_CRITICAL(&shotMux);
    if(epoch==shotEpoch && shotPhase==2){
        if(ok){shotW=w;shotH=h;shotSize=size;shotCrc=crc;shotPhase=3;}
        else shotPhase=4;
    }
    portEXIT_CRITICAL(&shotMux);
    ESP_LOGI(TAG,"[nav] screenshot %s %dx%d %lu bytes",ok?"ready":"failed",w,h,(unsigned long)size);
}
// Read response length always below ATT MTU-1, preventing long read offsets.
// Only Android's next GATT read advances the stream; no notification bursts.
static void shotRead(BLECharacteristic *c){
    uint8_t pkt[244];size_t n=6;
    uint32_t now=millis();
    portENTER_CRITICAL(&shotMux);
    if(!shotPhase){
        portEXIT_CRITICAL(&shotMux);
        c->setValue("NAV-OSM ready");return;
    }
    shotLast=now;
    pkt[0]='M';pkt[1]='H';pkt[2]=1;pkt[3]=0;shotLE16(pkt+4,shotId);
    if(shotPhase==4){pkt[3]=3;}
    else if(shotPhase==3){
        if(!shotMeta){
            pkt[3]=1;shotLE16(pkt+6,shotW);shotLE16(pkt+8,shotH);
            shotLE32(pkt+10,shotSize);shotLE32(pkt+14,shotCrc);n=18;shotMeta=true;
        }else if(shotOffset<shotSize){
            pkt[3]=2;shotLE32(pkt+6,shotOffset);
            uint32_t take=shotSize-shotOffset;
            if(take>(uint32_t)(shotMax-10))take=shotMax-10;
            memcpy(pkt+10,shotData+shotOffset,take);n=10+take;shotOffset+=take;
        }else pkt[3]=4;
    }
    portEXIT_CRITICAL(&shotMux);
    c->setValue(pkt,n);
}
