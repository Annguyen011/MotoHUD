// MOTOHUD_DRIVE_V23 -- original vertical high contrast dashboard.
// Render the actual received route, never draw a fake road or turn.
static uint16_t driveBlend(uint16_t fg,uint16_t bg,int a){
    int z=15-a;
    int r=(((fg>>11)&31)*a+((bg>>11)&31)*z+7)/15;
    int g=(((fg>>5)&63)*a+((bg>>5)&63)*z+7)/15;
    int b=((fg&31)*a+(bg&31)*z+7)/15;
    return (uint16_t)((r<<11)|(g<<5)|b);
}
static int driveDigitsWidth(const char *str,bool large){
    int w=0;for(;*str;str++)w+=*str=='.'?(large?12:9):(large?21:17);
    return w;
}
static void driveNumber(LGFX_Sprite &s,const char *str,int x,int y,bool large,uint16_t fg,uint16_t bg){
    const int w=large?21:17,h=large?24:20;
    uint16_t palette[16];for(int i=0;i<16;i++)palette[i]=driveBlend(fg,bg,i);
    for(;*str;str++){
        int k=*str=='.'?10:*str-'0';if(k<0||k>10)continue;
        const uint8_t *data=large?driveDigits30[k]:driveDigits24[k];
        int adv=k==10?(large?12:9):w;
        for(int j=0;j<h;j++)for(int i=0;i<adv;i++){
            int n=j*w+i;
            int a=(n&1)?data[n/2]&15:data[n/2]>>4;
            if(a)s.drawPixel(x+i,y+j,palette[a]);
        }
        x+=adv;
    }
}
static void driveText(LGFX_Sprite &s,const char *str,int x,int y,int font,uint16_t fg,uint16_t bg){
    s.setTextFont(font);s.setTextSize(1);s.setTextColor(fg,bg);s.setCursor(x,y);s.print(str);
}
static void driveCenter(LGFX_Sprite &s,const char *str,int y,int font,uint16_t fg,uint16_t bg){
    s.setTextFont(font);s.setTextSize(1);driveText(s,str,(172-s.textWidth(str))/2,y,font,fg,bg);
}
static void driveFitVN(LGFX_Sprite &s,const char *str,int x,int y,int width,uint16_t fg,uint16_t bg){
    char b[NAV_MAX_STREET+8];snprintf(b,sizeof b,"%s",str?str:"");
    s.setFont(&FontVN);s.setTextSize(1);
    bool cropped=false;
    int allowance=width;
    while(b[0] && s.textWidth(b)>allowance){
        size_t n=strlen(b)-1;while(n>0&&((unsigned char)b[n]&0xc0)==0x80)--n;
        b[n]=0;cropped=true;allowance=width-s.textWidth("...");
    }
    if(cropped)strncat(b,"...",sizeof b-strlen(b)-1);
    s.setTextColor(fg,bg);s.setCursor(x,y);s.print(b);
}
static void driveStreet(LGFX_Sprite &s,const char *str,uint16_t fg,uint16_t bg){
    char b[NAV_MAX_STREET+8];snprintf(b,sizeof b,"%s",str?str:"");
    s.setFont(&FontVN);s.setTextSize(1);
    if(s.textWidth(b)<=156){driveFitVN(s,b,8,70,156,fg,bg);return;}
    size_t n=strlen(b),cut=n;
    while(cut>0){
        --cut;while(cut>0&&((unsigned char)b[cut]&0xc0)==0x80)--cut;
        char old=b[cut];b[cut]=0;int w=s.textWidth(b);b[cut]=old;
        if(w<=156)break;
    }
    size_t word=cut;while(word>0 && b[word]!=' ')--word;if(word>cut/2)cut=word;
    if(cut==0){driveFitVN(s,b,8,70,156,fg,bg);return;}
    char tail[NAV_MAX_STREET+8];snprintf(tail,sizeof tail,"%s",b+cut);b[cut]=0;
    const char *q=tail;while(*q==' ')++q;
    driveFitVN(s,b,8,62,156,fg,bg);driveFitVN(s,q,8,78,156,fg,bg);
}
static void driveArrow(LGFX_Sprite &s,const char *m,int x,int y,uint16_t c){
    if(!strcmp(m,"arrive")){
        s.fillRoundRect(x-13,y-15,4,31,1,c);
        s.fillTriangle(x-7,y-16,x+17,y-5,x-7,y+5,c);
    }else if(!strcmp(m,"left")||!strcmp(m,"right")){
        int d=!strcmp(m,"left")?-1:1;
        s.drawWideLine(x-d*9,y+15,x-d*9,y-6,6,c);
        s.drawWideLine(x-d*9,y-6,x+d*12,y-6,6,c);
        s.fillTriangle(x+d*22,y-6,x+d*7,y-16,x+d*7,y+4,c);
    }else if(!strcmp(m,"slight-left")||!strcmp(m,"slight-right")){
        int d=strstr(m,"left")?-1:1;
        s.drawWideLine(x,y+15,x,y+1,6,c);s.drawWideLine(x,y+1,x+d*14,y-12,6,c);
        s.fillTriangle(x+d*21,y-19,x+d*19,y-2,x+d*4,y-16,c);
    }else if(!strcmp(m,"u-turn")){
        s.drawWideLine(x+12,y+15,x+12,y-10,6,c);
        s.drawWideLine(x+12,y-10,x-12,y-10,6,c);s.drawWideLine(x-12,y-10,x-12,y+5,6,c);
        s.fillTriangle(x-12,y+15,x-22,y+1,x-2,y+1,c);
    }else if(!strcmp(m,"roundabout")){
        for(int i=0;i<4;i++)s.drawCircle(x,y-1,11+i,c);
        s.fillTriangle(x+18,y-12,x+3,y-17,x+9,y+1,c);
    }else{
        s.fillRoundRect(x-3,y-2,7,18,2,c);
        s.fillTriangle(x,y-17,x-12,y,x+12,y,c);
    }
}
static void driveMap(LGFX_Sprite &s,const NavPos &p,const NavManeuver &m,const NavRoute &route,
                     uint16_t bg,uint16_t cyan,uint16_t muted){
    // Heading-up during navigation and north-up at idle (same as phone).
    const int cx=86,cy=230,l=3,t=101,r=168,b=272;
    const double rad=3.141592653589793/180.0;
    const double a=p.hdg*rad,co=cos(a),si=sin(a),cl=cos(p.lat*rad);
    // Stable scale changes only across useful distance ranges.
    const double scale=!m.valid?0.55:(m.dist<120?0.70:(m.dist<350?0.52:0.38));
    const uint16_t minor=s.color565(58,79,94),major=s.color565(225,160,64),majorEdge=s.color565(92,73,52);
    const uint16_t shade=s.color565(9,41,69),routeEdge=s.color565(16,89,154);
    auto project=[&](double e,double n,float &x,float &y){
        x=cx+(e*co-n*si)*scale;y=cy-(n*co+e*si)*scale;
    };
    MotoRoadScene scene;bool have=navRoadSceneCopy(scene);
    if(have){
        double e=(scene.lonE7/1e7-p.lon)*111320.0*cl,n=(scene.latE7/1e7-p.lat)*110540.0;
        if(fabs(e)>200||fabs(n)>200)have=false;
        if(have){
            // Thin side streets, amber main roads. Road widths are a visual
            // hierarchy, not a measurement of the physical road.
            for(int pass=0;pass<3;pass++)for(unsigned i=0;i<scene.count;i++){
                const MotoRoadEdge &v=scene.roads[i];
                if((pass==0 && v.kind!=1)||(pass>0 && v.kind!=2))continue;
                float ax,ay,bx,by;project(e+v.x1,n+v.y1,ax,ay);project(e+v.x2,n+v.y2,bx,by);
                float w=pass==0?2.4f:pass==1?6.5f:4.5f;
                motoClippedLine(s,ax,ay,bx,by,l,t,r,b,pass==0?minor:pass==1?majorEdge:major,w);
            }
        }
    }
    bool routeOK=m.valid&&route.count>=2,visible=false;
    if(routeOK){
        int n=route.count<NAV_MAX_ROUTE_POINTS?route.count:NAV_MAX_ROUTE_POINTS;
        for(int pass=0;pass<3;pass++){
            float px=0,py=0;
            for(int i=0;i<n;i++){
                float x,y;
                project((route.pts[i].lon-p.lon)*111320.0*cl,(route.pts[i].lat-p.lat)*110540.0,x,y);
                if(i>0 && (fabs(x-px)>0.02 || fabs(y-py)>0.02)){
                    if(fmaxf(x,px)>=l && fminf(x,px)<=r && fmaxf(y,py)>=t && fminf(y,py)<=b)visible=true;
                    motoClippedLine(s,px,py,x,y,l,t,r,b,pass==0?shade:pass==1?routeEdge:cyan,
                                    pass==0?12.5f:pass==1?9.0f:5.5f);
                }
                px=x;py=y;
            }
        }
    }
    if(!have){
        const char *txt=routeOK?"THIEU DUONG":"CHO BAN DO";
        driveCenter(s,txt,112,2,muted,bg);
    }else if(m.valid&&!visible){
        driveCenter(s,"CHO TUYEN",112,2,muted,bg);
    }
    // Position marker is distinct from the route, does not hide the junction.
    const uint16_t marker=s.color565(139,242,206),outline=s.color565(6,31,44);
    if(m.valid){
        s.fillTriangle(cx,cy-16,cx-14,cy+12,cx+14,cy+12,outline);
        s.fillTriangle(cx,cy-12,cx-10,cy+9,cx+10,cy+9,marker);
        s.fillTriangle(cx,cy+2,cx-4,cy+10,cx+4,cy+10,outline);
    }else{
        s.fillCircle(cx,cy,10,outline);s.fillCircle(cx,cy,7,cyan);
        s.drawCircle(cx,cy,8,TFT_WHITE);
    }
    // Minimal compass: N visible for north-up, bearing numeric otherwise.
    s.fillRoundRect(5,105,31,18,5,s.color565(19,33,45));
    char hdg[8];snprintf(hdg,sizeof hdg,"%d",p.hdg);
    driveText(s,!m.valid?"N":hdg,9,106,2,muted,s.color565(19,33,45));
    driveText(s,"OSM",143,265,1,muted,bg);
}
void ui_draw_moto_portrait(LGFX_Sprite &s,bool fresh){
    const uint16_t BG=s.color565(9,17,25),CARD=s.color565(17,31,43);
    const uint16_t CYAN=s.color565(58,213,255),MUT=s.color565(163,183,199);
    const uint16_t GREEN=s.color565(139,242,206),AMBER=s.color565(255,194,91);
    NavPos p={};NavManeuver m={};static NavRoute route;
    bool demo=navPortraitCopy(p,m,route);
    // Legacy demo remains labelled if an older client writes its test frame.
    demo=demo||(m.valid&&strstr(m.street,"MO PHONG")!=nullptr);
    bool linked=navConnected(),valid=linked&&p.valid&&fresh;
    s.fillScreen(BG);
    s.fillCircle(11,10,3,linked?GREEN:MUT);
    driveText(s,demo?"DEMO":valid?"GPS":"MOTOHUD",20,3,2,demo?AMBER:MUT,BG);
    const NavClock *clock=navGetClock();
    if(clock&&clock->valid&&linked){char time[8];snprintf(time,sizeof time,"%02d:%02d",clock->hour,clock->minute);
        driveText(s,time,126,3,2,MUT,BG);}
    if(!valid){
        s.fillRoundRect(8,82,156,156,12,CARD);
        s.drawCircle(86,130,26,MUT);
        s.drawWideLine(86,111,86,148,4,CYAN);
        s.drawWideLine(86,111,100,123,4,CYAN);
        s.drawWideLine(100,123,72,141,4,CYAN);
        s.drawWideLine(72,119,100,136,4,CYAN);
        s.drawWideLine(100,136,86,148,4,CYAN);
        driveCenter(s,linked?"CHO GPS":"CHO BLE",165,4,TFT_WHITE,CARD);
        driveFitVN(s,linked?"Bật vị trí trên app":"Mở app MotoHUD",20,201,136,MUT,CARD);
        driveCenter(s,"NAV-OSM",280,2,MUT,BG);
        return;
    }
    // Navigation card at the top; 180px of unobstructed map below.
    s.fillRoundRect(4,20,164,76,9,CARD);
    if(m.valid){
        driveArrow(s,m.maneuver,31,41,CYAN);
        char number[12],unit[4];
        if(m.dist>=1000){snprintf(number,sizeof number,"%.1f",m.dist/1000.0);strcpy(unit,"km");}
        else{snprintf(number,sizeof number,"%d",m.dist<0?0:m.dist);strcpy(unit,"m");}
        bool large=driveDigitsWidth(number,true)+(m.dist>=1000?20:12)<=106;
        int w=driveDigitsWidth(number,large);
        driveNumber(s,number,57,large?27:30,large,TFT_WHITE,CARD);
        driveText(s,unit,57+w+2,38,2,CYAN,CARD);
        const char *street=m.street[0]?m.street:motoAction(m.maneuver);
        driveStreet(s,street,TFT_WHITE,CARD);
    }else{
        driveCenter(s,"BAN DO",28,4,TFT_WHITE,CARD);
        driveFitVN(s,"Chọn điểm đến",12,68,148,MUT,CARD);
    }
    driveMap(s,p,m,route,BG,CYAN,MUT);
    s.fillRect(0,278,172,42,CARD);
    s.drawFastHLine(0,278,172,s.color565(45,66,84));
    char speed[6];snprintf(speed,sizeof speed,"%d",p.spd);
    driveNumber(s,speed,9,289,false,TFT_WHITE,CARD);
    driveText(s,"km/h",10+driveDigitsWidth(speed,false)+2,295,2,MUT,CARD);
    s.drawFastVLine(91,285,28,s.color565(45,66,84));
    const NavEta *eta=navGetEta();
    if(m.valid&&m.dist<=8&&!strcmp(m.maneuver,"arrive")){
        driveText(s,"DEN DICH",100,292,2,GREEN,CARD);
    }else if(m.valid&&eta&&eta->valid){
        char t[8];snprintf(t,sizeof t,"%02d:%02d",eta->hour,eta->minute);
        driveText(s,"ETA",101,283,1,MUT,CARD);driveText(s,t,101,297,2,GREEN,CARD);
    }else{
        driveText(s,m.valid?"DAN DUONG":"GPS OK",100,292,2,GREEN,CARD);
    }
}
