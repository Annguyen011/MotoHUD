package vn.waydial.app;

import java.util.List;

/** Match ordered OSRM steps to the same geometry sent to the HUD. */
final class DriveRoute {
    static final class Step {
        final int index, turn;
        final String street;
        Step(int index, int turn, String street) {
            this.index=index; this.turn=turn; this.street=street;
        }
    }
    final NavEngine.Route road;
    final List<Step> steps;
    double along, error;
    int turn, meters;
    String street="";
    boolean arrived;

    DriveRoute(double[][] points, List<Step> steps) {
        if(points.length<2 || points.length>40000) throw new IllegalArgumentException();
        road=new NavEngine.Route(points);
        if(road.meters<1) throw new IllegalArgumentException();
        this.steps=steps;
    }

    static int maneuver(String type,String modifier) {
        if(type.equals("roundabout") || type.equals("rotary") || type.equals("roundabout turn")) return 3;
        if(modifier.equals("uturn")) return 5;
        if(modifier.endsWith("left")) return 1;
        if(modifier.endsWith("right")) return 2;
        return 0;
    }

    boolean match(NavEngine.Point fix, double accuracy) {
        if(!(accuracy>0 && accuracy<=35)) return false;
        double best=Double.POSITIVE_INFINITY, pos=along;
        double sy=111195, sx=sy*Math.cos(Math.toRadians(fix.lat));
        for(int i=1;i<road.points.length;i++) {
            if(road.cumulative[i]<along-35) continue;
            if(road.cumulative[i-1]>along+500) break;
            NavEngine.Point a=road.points[i-1], b=road.points[i];
            double x=(a.lon-fix.lon)*sx, y=(a.lat-fix.lat)*sy;
            double dx=(b.lon-a.lon)*sx,dy=(b.lat-a.lat)*sy;
            double t=Math.max(0,Math.min(1,-(x*dx+y*dy)/Math.max(.001,dx*dx+dy*dy)));
            double at=road.cumulative[i-1]+t*(road.cumulative[i]-road.cumulative[i-1]);
            double lateral=Math.hypot(x+t*dx,y+t*dy);
            double score=lateral+Math.abs(at-along)*.035;
            if(score<best) {best=score;pos=at;error=lateral;}
        }
        if(!Double.isFinite(best) || error>Math.max(25,accuracy*1.6)) return false;
        along=Math.max(along,pos);
        double left=road.meters-along;
        arrived=left<=15 && accuracy<=20 && NavEngine.distance(fix,road.points[road.points.length-1])<=20;
        turn=arrived?4:0;
        meters=arrived?0:(int)Math.ceil(left);
        street=arrived?"Đã đến điểm cuối tuyến":"Đi tiếp đến đích";
        if(!arrived) for(Step step:steps) {
            double gap=road.cumulative[step.index]-along;
            if(gap<=2) continue;
            turn=step.turn; meters=(int)Math.ceil(gap); street=step.street; break;
        }
        return true;
    }
}
