#include <cstdint>
#include <cstdio>
#include <cstring>
#include <cmath>
#include <cassert>
#include <vector>
#include <algorithm>
#include <string>
#define NAV_MAX_ROUTE_POINTS 256
#define NAV_MAX_STREET 64
#define TFT_WHITE 0xffff
#define portENTER_CRITICAL(p) ((void)(p))
#define portEXIT_CRITICAL(p) ((void)(p))
#define ESP_LOGI(...) ((void)0)
static int g_driveMux=0;
struct NavPos{bool valid;double lat,lon;int spd,hdg,limit;};
struct NavManeuver{bool valid;char maneuver[16];int dist;char street[64];};
struct NavPoint{double lat,lon;};
struct NavRoute{int count;NavPoint pts[256];int zoom;};
struct NavClock{bool valid;int hour,minute;};
struct NavEta{bool valid;int hour,minute;char arrive[64];};
struct MotoRoadEdge{int16_t x1,y1,x2,y2;uint8_t kind;};
struct MotoRoadScene{int32_t latE7,lonE7;uint8_t count;uint32_t tick;MotoRoadEdge roads[80];};
static NavPos g_pos;static NavManeuver g_man;static NavRoute g_route,g_routeCont;
static NavClock clockState{true,7,14};static NavEta etaState{true,7,18,""};
static bool g_driveDemo=false,g_posDirty=false,g_manDirty=false,g_routeDirty=false,g_contDirty=false;
static bool navConnected(){return true;}
static const NavClock *navGetClock(){return &clockState;}
static const NavEta *navGetEta(){return &etaState;}
static const char *navManeuverName(uint8_t i){
    static const char *names[]={"straight","left","right","slight-left","slight-right","u-turn","roundabout","arrive"};
    return names[i<8?i:0];
}
static int32_t sceneI32(const uint8_t *p){return int32_t(uint32_t(p[0])|(uint32_t(p[1])<<8)|(uint32_t(p[2])<<16)|(uint32_t(p[3])<<24));}
static int16_t sceneI16(const uint8_t *p){return int16_t(uint16_t(p[0])|(uint16_t(p[1])<<8));}
#include "baseline/drive_parser.inc"
static const char *motoAction(const char *m){return m;}
static bool navRoadSceneCopy(MotoRoadScene &v){
    // Synthetic geometry for rendering-only test, not real map data.
    v.latE7=107718590;v.lonE7=1066981630;v.count=6;
    v.roads[0]={0,-130,0,112,2};v.roads[1]={-150,112,0,112,2};
    v.roads[2]={-150,45,130,45,1};v.roads[3]={-85,-170,-85,250,1};
    v.roads[4]={95,-150,95,280,1};v.roads[5]={0,180,120,245,2};
    return true;
}
// Host command renderer; validates actual calls & numeric masks, but does not
// emulate physical LovyanGFX font rendering, clipping or panel color order.
static int FontVN=9;
struct LGFX_Sprite{
    FILE *out=nullptr;int font=1,sz=1,x=0,y=0;uint16_t fg=0xffff,bg=0;
    uint16_t color565(int r,int g,int b){return ((r>>3)<<11)|((g>>2)<<5)|(b>>3);}
    void fillScreen(uint16_t c){fillRect(0,0,172,320,c);}
    void fillRect(int x,int y,int w,int h,uint16_t c){if(out)fprintf(out,"R %d %d %d %d %u\n",x,y,w,h,c);}
    void fillRoundRect(int x,int y,int w,int h,int r,uint16_t c){if(out)fprintf(out,"B %d %d %d %d %d %u\n",x,y,w,h,r,c);}
    void fillCircle(int x,int y,int r,uint16_t c){if(out)fprintf(out,"C %d %d %d %u\n",x,y,r,c);}
    void drawCircle(int x,int y,int r,uint16_t c){if(out)fprintf(out,"O %d %d %d %u\n",x,y,r,c);}
    void drawWideLine(float x,float y,float a,float b,float w,uint16_t c){if(out)fprintf(out,"L %.2f %.2f %.2f %.2f %.2f %u\n",x,y,a,b,w,c);}
    void fillTriangle(int x,int y,int a,int b,int c,int d,uint16_t col){if(out)fprintf(out,"T %d %d %d %d %d %d %u\n",x,y,a,b,c,d,col);}
    void drawFastHLine(int x,int y,int n,uint16_t c){fillRect(x,y,n,1,c);}
    void drawFastVLine(int x,int y,int n,uint16_t c){fillRect(x,y,1,n,c);}
    void drawPixel(int x,int y,uint16_t c){assert(x>=0&&x<172&&y>=0&&y<320);if(out)fprintf(out,"P %d %d %u\n",x,y,c);}
    void setTextFont(int f){font=f;}
    void setFont(int *f){font=*f;}
    void setTextSize(int v){sz=v;}
    void setTextColor(uint16_t a,uint16_t b){fg=a;bg=b;}
    void setCursor(int a,int b){x=a;y=b;}
    int textWidth(const char *str){int n=0;for(;*str;str++)if((static_cast<unsigned char>(*str)&0xc0)!=0x80)n++;return n*(font==4?14:font==2?7:font==9?8:6)*sz;}
    void print(const char*str){if(out)fprintf(out,"X %d %d %d %d %u %u %s\n",x,y,font,sz,fg,bg,str);}
};
static void motoClippedLine(LGFX_Sprite &s,float x1,float y1,float x2,float y2,int l,int t,int r,int b,uint16_t color,float width){
    float dx=x2-x1,dy=y2-y1,lo=0,hi=1;
    float ps[4]={-dx,dx,-dy,dy},qs[4]={x1-l,r-x1,y1-t,b-y1};
    for(int i=0;i<4;++i){
        if(ps[i]==0){if(qs[i]<0)return;continue;}
        float q=qs[i]/ps[i];
        if(ps[i]<0){if(q>hi)return;if(q>lo)lo=q;}else{if(q<lo)return;if(q<hi)hi=q;}
    }
    s.drawWideLine(x1+dx*lo,y1+dy*lo,x1+dx*hi,y1+dy*hi,width,color);
}
#include "baseline/drive_digits.inc"
static uint32_t hostTime=100;
static uint32_t millis(){return hostTime;}
#include "explore_render_for_test.inc"
static void le16(std::vector<uint8_t> &v,uint16_t x){v.push_back(x);v.push_back(x>>8);}
static void le32(std::vector<uint8_t> &v,uint32_t x){for(int i=0;i<4;i++)v.push_back(x>>(8*i));}
static std::vector<uint8_t> packet(bool active,bool demo,int turn,int dist,const char *street,std::vector<std::pair<int16_t,int16_t>> path){
    std::vector<uint8_t> v{1,uint8_t((active?1:0)|(demo?2:0))};
    le32(v,107718590);le32(v,1066981630);v.push_back(active&&dist>0?42:0);le16(v,0);le16(v,dist);
    v.push_back(turn);v.push_back(strlen(street));v.push_back(path.size());
    v.insert(v.end(),street,street+strlen(street));
    for(auto [a,b]:path){le16(v,a);le16(v,b);}return v;
}
int main(int argc,char**argv){
    auto v=packet(true,true,1,120,"Đường thử nghiệm",{{-100,0},{0,0},{101,0},{101,-130}});
    parseDrive(v.data(),v.size());assert(g_pos.valid&&g_man.valid&&g_route.count==4&&g_driveDemo);
    assert(fabs(g_route.pts[0].lat-(10.771859-0.001))<1e-8);
    assert(fabs(g_route.pts[3].lon-(106.698163-0.0013))<1e-8);
    auto bad=v;bad[17]=81;parseDrive(bad.data(),bad.size());assert(g_route.count==4);
    bad=v;bad[11]=255;bad[12]=255;parseDrive(bad.data(),bad.size());assert(g_pos.hdg==0);
    bad=v;bad.pop_back();parseDrive(bad.data(),bad.size());assert(g_route.count==4);
    LGFX_Sprite s;
    if(argc>1){s.out=fopen(argv[1],"w");assert(s.out);ui_draw_moto_portrait(s,true);fclose(s.out);s.out=nullptr;}
    auto arrive=packet(true,true,7,0,"Điểm đến",{{-100,0},{-25,0},{0,0}});
    parseDrive(arrive.data(),arrive.size());assert(g_route.count==3&&g_man.dist==0);
    if(argc>2){s.out=fopen(argv[2],"w");assert(s.out);ui_draw_moto_portrait(s,true);fclose(s.out);s.out=nullptr;}
    auto idle=packet(false,false,0,0,"",{});parseDrive(idle.data(),idle.size());
    assert(!g_man.valid&&g_route.count==0&&!g_driveDemo);
    if(argc>3){s.out=fopen(argv[3],"w");assert(s.out);ui_draw_moto_portrait(s,true);fclose(s.out);s.out=nullptr;}
    for(int d:{0,99,999,1000,12345,65535}){
        v=packet(true,false,2,d,"Đường dài để kiểm tra chữ tiếng Việt",{{-100,0},{0,0},{100,0}});
        parseDrive(v.data(),v.size());assert(g_man.dist==d);ui_draw_moto_portrait(s,true);
    }
    ui_draw_moto_portrait(s,false);
    MotoPoseSmoother smooth;
    NavPos a={true,10.0,106.0,20,350,0},b=a;
    b.lat+=0.0001;b.hdg=10;
    auto v0=smooth.update(a,1000);assert(v0.hdg==350);
    auto v1=smooth.update(b,1250);assert(v1.hdg==350&&smooth.animating());
    auto mid=smooth.sample(1375);assert(fabs(mid.lat-(a.lat+b.lat)/2)<1e-9&&mid.hdg==0);
    auto end=smooth.sample(1500);assert(end.hdg==10&&fabs(end.lat-b.lat)<1e-9&&!smooth.animating());
    auto far=b;far.lat+=0.001;
    assert(smooth.update(far,1600).lat==far.lat&&!smooth.animating());
    smooth.reset();assert(smooth.update(a,1700).hdg==350);
    assert(smooth.sample(2000).lat==a.lat);
    driveZoomReset();
    double farScale=driveZoom(true,900,100);
    assert(143.0/farScale>900.0);
    double nearScale=driveZoom(true,30,101);
    assert(nearScale<0.2 && driveZoomMoving);
    nearScale=driveZoom(true,30,401);
    assert(fabs(nearScale-0.36)<1e-8 && !driveZoomMoving);
    driveZoomReset();
    assert(143.0/driveZoom(true,600,500)>600.0);
    puts("PASS drive parser, HUD bounds, GPS interpolation, heading wrap, long lookahead and smooth zoom");
}
