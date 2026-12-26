#include <cstdint>
#include <cstddef>
#include <cstring>
#include <cstdlib>
#include <cstdio>
#include <vector>
#include <cassert>
#include <algorithm>
#include <random>
typedef int portMUX_TYPE;
#define portMUX_INITIALIZER_UNLOCKED 0
#define portENTER_CRITICAL(p) ((void)(p))
#define portEXIT_CRITICAL(p) ((void)(p))
#define MALLOC_CAP_SPIRAM 1
#define MALLOC_CAP_8BIT 2
#define ESP_LOGI(...) ((void)0)
static void *heap_caps_malloc(size_t n,int){return malloc(n);}
static uint32_t millis(){return 100;}
static void delay(int){}
class BLECharacteristic {
public:
    std::vector<uint8_t> value;
    void setValue(const char *s){value.assign(s,s+strlen(s));}
    void setValue(uint8_t *p,size_t n){value.assign(p,p+n);}
};
class LGFX_Sprite {
public:
    int width(){return 172;} int height(){return 320;}
    void* getBuffer(){return this;}
    uint16_t readPixel(int x,int y){return y<100?0xf800:x<50?0x001f:y<200?0x07e0:0xffff;}
};
#include "baseline/shot_codec.h"
#include "baseline/shot_ble.inc"
uint32_t le32(const uint8_t *p){return p[0]|(uint32_t(p[1])<<8)|(uint32_t(p[2])<<16)|(uint32_t(p[3])<<24);}
std::vector<uint16_t> decode(const uint8_t *p,size_t n){
    std::vector<uint16_t> out;size_t i=0;
    while(i<n){uint8_t t=p[i++];unsigned r=(t&127)+1;
        auto pixel=[&](){assert(i+2<=n);uint16_t v=p[i]|(uint16_t(p[i+1])<<8);i+=2;return v;};
        if(t&128){auto v=pixel();out.insert(out.end(),r,v);}else while(r--)out.push_back(pixel());
    }return out;
}
int main(int argc,char**argv){
    std::mt19937 rand(44);std::vector<uint16_t> pixels(SHOT_PIXELS);
    std::vector<uint8_t> buffer(SHOT_CAP);
    for(int mode=0;mode<4;++mode){
        for(size_t i=0;i<pixels.size();++i)pixels[i]=mode==0?0xffff:mode==1?rand():mode==2?i%251:(i%3?0:1);
        size_t n=shotEncode(pixels.data(),pixels.size(),buffer.data());
        assert(n<=buffer.size()&&decode(buffer.data(),n)==pixels);
    }
    assert(shotCRC((const uint8_t*)"123456789",9)==0xcbf43926);
    LGFX_Sprite spr;BLECharacteristic chr;
    for(uint16_t limit:{20,244}){
        uint8_t req[]={1,44,0,uint8_t(limit),uint8_t(limit>>8)};
        shotCommand(req,5);assert(shotActive());shotRead(&chr);assert(chr.value[3]==0);
        navScreenshotPoll(spr);shotRead(&chr);
        assert(chr.value.size()==18&&chr.value[3]==1);
        uint32_t len=le32(chr.value.data()+10),crc=le32(chr.value.data()+14);
        std::vector<uint8_t> all;
        while(all.size()<len){shotRead(&chr);assert(chr.value[3]==2&&chr.value.size()<=limit);
            assert(le32(chr.value.data()+6)==all.size());all.insert(all.end(),chr.value.begin()+10,chr.value.end());}
        assert(all.size()==len&&shotCRC(all.data(),all.size())==crc);
        auto out=decode(all.data(),all.size());
        assert(out.size()==SHOT_PIXELS);
        for(int y=0;y<320;y++)for(int x=0;x<172;x++)assert(out[y*172+x]==spr.readPixel(x,y));
        uint8_t cancel[]={2,44,0};shotCommand(cancel,3);assert(!shotActive());
        if(argc>1){FILE *f=fopen(argv[1],"wb");assert(f);fwrite(all.data(),1,all.size(),f);fclose(f);}
        printf("PASS MTU-value=%u, encoded=%u bytes\n",(unsigned)limit,(unsigned)len);
    }
    free(shotData);free(shotRaw);
    puts("PASS codec/CRC/session/offset checks");
}
