package vn.waydial.app;
import java.util.Arrays;

public final class DriveRouteTest {
    static void check(boolean ok) {if(!ok)throw new AssertionError();}
    public static void main(String[] args) {
        DriveRoute trip=new DriveRoute(new double[][]{{0,0},{.001,0},{.001,.001},{.002,.001}},
            Arrays.asList(new DriveRoute.Step(1,2,"A"),new DriveRoute.Step(2,1,"B")));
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
