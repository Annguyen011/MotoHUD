// MOTOHUD_EXPLORE_V30 -- interpolation only between actual BLE fixes.
// A delayed visual pose is not a new GPS fix. Never extrapolate beyond it.
class MotoPoseSmoother {
    NavPos from={}, target={};
    uint32_t begun=0, lastSample=0, duration=1;
    bool initialized=false, moving=false;
    static double angleDelta(int a,int b) { return (b-a+540)%360-180; }
public:
    void reset() { initialized=false;moving=false; }
    bool animating() const { return moving; }
    NavPos sample(uint32_t now) {
        if(!moving)return target;
        double t=(double)(uint32_t)(now-begun)/duration;
        if(t>=1.0){moving=false;return target;}
        NavPos p=target;
        p.lat=from.lat+(target.lat-from.lat)*t;
        p.lon=from.lon+(target.lon-from.lon)*t;
        p.hdg=((int)lround(from.hdg+angleDelta(from.hdg,target.hdg)*t)+360)%360;
        return p;
    }
    NavPos update(NavPos p,uint32_t now) {
        if(!p.valid){reset();return p;}
        if(!initialized){from=target=p;begun=lastSample=now;initialized=true;return p;}
        NavPos current=sample(now);
        bool changed=fabs(p.lat-target.lat)>0.00000002 || fabs(p.lon-target.lon)>0.00000002 || p.hdg!=target.hdg;
        if(changed){
            const double rad=3.141592653589793/180.0;
            const double dy=(p.lat-current.lat)*110540.0;
            const double dx=(p.lon-current.lon)*111320.0*cos(p.lat*rad);
            uint32_t dt=(uint32_t)(now-lastSample);
            // Large GPS jumps/reroutes and old samples snap instead of gliding
            // across unrelated roads.
            if(hypot(dx,dy)>45 || dt>2500){
                from=target=p;moving=false;lastSample=now;return p;
            }
            duration=dt<120?120:dt>850?850:dt;
            from=current;target=p;begun=lastSample=now;moving=true;
        }else{
            // Speed and other telemetry update immediately.
            target.spd=p.spd;target.limit=p.limit;
        }
        return sample(now);
    }
};
static MotoPoseSmoother motoPose;
bool ui_moto_animating(){return motoPose.animating();}
void ui_moto_reset_motion(){motoPose.reset();}
