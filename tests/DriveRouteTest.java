package vn.waydial.app;
import java.util.Arrays;

public final class DriveRouteTest {
    static void check(boolean ok) {if(!ok)throw new AssertionError();}
    public static void main(String[] args) {
        if(Campus.match("VKU")!=3 || Campus.match("ĐH Việt Hàn")!=3 ||
           Campus.match("470 Tran Dai Nghia")!=1 || Campus.match("vku khu V")!=2 ||
           Campus.match("Việt Nam")!=0) throw new AssertionError("VKU search");
        NavEngine.Fix weak=new NavEngine.Fix(0,0,42,0,0,0,10);
        NavEngine.Fix good=new NavEngine.Fix(0,0,12,0,0,0,11);
        check(good.preferOver(weak,11) && !weak.guidance(11));
        check(!good.guidance(5012) && !weak.preferOver(good,11));
        check(!new NavEngine.Fix(0,0,90,0,0,0,12).preferOver(good,12));
        DriveRoute trip=new DriveRoute(new double[][]{{0,0},{.001,0},{.001,.001},{.002,.001}},
            Arrays.asList(new DriveRoute.Step(1,2,"A"),new DriveRoute.Step(2,1,"B")));
        double corner=trip.road.cumulative[1];
        double[][] line=new double[40000][2];
        for(int i=0;i<line.length;i++)line[i][1]=i*.0001;
        DriveRoute longTrip=new DriveRoute(line,java.util.Collections.emptyList());
        NavEngine.Route r=longTrip.road;
        check(r.lowerBound(-1)==0 && r.lowerBound(r.meters+1)==line.length);
        check(r.lowerBound(r.cumulative[39000])==39000);
        longTrip.along=r.cumulative[39000];
        check(longTrip.match(r.points[39005],6));
        check(Math.abs(longTrip.along-r.cumulative[39005])<.1);
        check(r.shape(longTrip.along,r.frame(longTrip.along)).length<=32);
        NavEngine.Route dup=new NavEngine.Route(new double[][]{{0,0},{0,0},{0,.001}});
        check(dup.lowerBound(0)==0 && dup.lowerBound(.1)==2);
        check(Double.isFinite(dup.frame(0).heading));
        double previous=0;
        for(int i=-18;i<=18;i++){
            NavEngine.Frame frame=trip.road.frame(corner+i);
            check(frame.heading>=previous-1e-5 && frame.heading-previous<.10);
            if(i==0)check(Math.abs(frame.heading-Math.PI/4)<.01);
            previous=frame.heading;
        }
        check(Math.abs(previous-Math.PI/2)<.01);
        check(trip.match(new NavEngine.Point(.0005,0),8));
        check(trip.turn==2 && trip.meters==56 && trip.street.equals("A"));
        short[] shape=trip.road.shape(trip.along,trip.road.frame(trip.along));
        check(shape.length>=6 && shape.length<=32);
        byte[] packet=NavPacket.withShape(NavPacket.encode(1,1,true,trip.turn,trip.meters,320,0,0),shape);
        check(packet.length==21+shape.length*2 && (packet[1]&9)==1 && packet[2]==2);
        check(!trip.match(new NavEngine.Point(.0005,0),80));
        check(!trip.match(new NavEngine.Point(.01,.01),5));
        check(trip.match(new NavEngine.Point(.001,.0004),8) && trip.turn==1);
        check(trip.match(new NavEngine.Point(.002,.001),6) && trip.turn==4 && trip.arrived);
        check(DriveRoute.maneuver("roundabout","right")==3);
        check(DriveRoute.maneuver("turn","sharp left")==1);
        check(DriveRoute.maneuver("turn","slight right")==2);
        check(DriveRoute.maneuver("turn","uturn")==5);
        NavEngine.Fix f=new NavEngine.Fix(0,0,8,10,1,0,2000);
        check(f.kmh(3000)==36 && !f.usable(8000));
        System.out.println("Standalone route + BLE guidance tests passed");
    }
}
