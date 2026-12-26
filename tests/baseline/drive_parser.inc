// MOTOHUD_DRIVE_V23 -- one consistent pose, turn and route window.
static void parseDrive(const uint8_t *p,int len){
    if(len<18 || p[0]!=1 || (p[1]&~3u))return;
    const bool active=(p[1]&1)!=0,demo=(p[1]&2)!=0;
    const int32_t la=sceneI32(p+2),lo=sceneI32(p+6);
    const int speed=p[10],heading=p[11]|(p[12]<<8);
    const int dist=p[13]|(p[14]<<8),turn=p[15],slen=p[16],count=p[17];
    if(la < -850511000 || la > 850511000 || lo < -1800000000 || lo > 1800000000 ||
       heading>=360 || turn>7 || slen>=NAV_MAX_STREET || count>56 ||
       (!active && count!=0) || len!=18+slen+4*count) return;
    static NavRoute route;route.count=0;route.zoom=13;
    for(int i=0;i<count;i++){
        const uint8_t *v=p+18+slen+4*i;
        int64_t a=(int64_t)la+(int32_t)sceneI16(v)*100;
        int64_t b=(int64_t)lo+(int32_t)sceneI16(v+2)*100;
        if(a < -850511000 || a > 850511000 || b < -1800000000 || b > 1800000000)return;
        route.pts[route.count].lat=a/1e7;
        route.pts[route.count].lon=b/1e7;
        route.count++;
    }
    NavPos pos={};pos.valid=true;pos.lat=la/1e7;pos.lon=lo/1e7;pos.spd=speed;
    pos.hdg=heading;pos.limit=0;
    NavManeuver man={};man.valid=active;man.dist=dist;
    strncpy(man.maneuver,navManeuverName((uint8_t)turn),sizeof man.maneuver-1);
    memcpy(man.street,p+18,slen);man.street[slen]=0;
    portENTER_CRITICAL(&g_driveMux);
    const bool routeChanged=active || g_route.count!=0;
    g_pos=pos;g_man=man;g_route=route;g_driveDemo=demo;
    portEXIT_CRITICAL(&g_driveMux);
    g_posDirty=true;g_manDirty=true;if(routeChanged)g_routeDirty=true;
    // A stale continuation from a legacy client cannot appear on the new route.
    if(g_routeCont.count){g_routeCont.count=0;g_contDirty=true;}
    ESP_LOGI(TAG,"[nav] drive: %d pts hdg=%d d=%dm demo=%d",count,heading,dist,(int)demo);
}
bool navPortraitCopy(NavPos &pos,NavManeuver &man,NavRoute &route){
    portENTER_CRITICAL(&g_driveMux);
    pos=g_pos;man=g_man;route=g_route;bool demo=g_driveDemo;
    portEXIT_CRITICAL(&g_driveMux);
    return demo;
}
