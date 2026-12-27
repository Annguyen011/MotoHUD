package vn.waydial.app;

/** Fictional closed test course, never passed to any location/network provider. */
final class DemoRide {
    static final float[][] COURSE = DemoTrack.rounded();
    static final NavEngine.Point CENTER = new NavEngine.Point(0,0);
    private static final double DEG_PER_METER = 180.0 / (Math.PI * 6378137);
    private final NavEngine.Route route;
    private final long start;
    final MapPatch patch;

    DemoRide(long now, int id) {
        start = now;
        double[][] coordinates = new double[COURSE.length][2];
        for (int i=0;i<COURSE.length;i++) {
            coordinates[i][0] = (224-COURSE[i][1])*DEG_PER_METER;
            coordinates[i][1] = (COURSE[i][0]-224)*DEG_PER_METER;
        }
        route = new NavEngine.Route(coordinates);
        patch = MapPatch.demo(id, CENTER, COURSE);
    }

    static final class Frame {
        final NavEngine.Frame place;
        final short[] shape;
        final int maneuver, meters, speedTenths, speedLimit, cameraMeters;
        final boolean done;
        Frame(NavEngine.Frame place, short[] shape, int maneuver, int meters, int speedTenths, int speedLimit, int cameraMeters, boolean done) {
            this.place=place; this.shape=shape; this.maneuver=maneuver; this.meters=meters;
            this.speedTenths=speedTenths; this.speedLimit=speedLimit; this.cameraMeters=cameraMeters; this.done=done;
        }
    }

    Frame at(long now) {
        long elapsed = Math.max(0, now-start);
        double along = DemoTrack.along(elapsed, route.meters);
        NavEngine.Frame place = route.frame(along);
        boolean arrived = along >= route.meters-1;
        int turn=0, meters=0;
        if (arrived) turn=4;
        else {
            meters=(int)Math.ceil(route.meters-along);
            for(int i=1;i<DemoTrack.COURSE.length-1;i++){
                double gap=route.cumulative[DemoTrack.cornerIndex(i)]-along;
                if(gap<=-6)continue;
                meters=Math.max(0,(int)Math.ceil(gap));
                turn=DemoTrack.turnAt(i);break;
            }
        }
        return new Frame(place, route.shape(along, place), turn, meters, arrived?0:324, arrived?0:DemoTrack.SPEED_LIMIT, DemoTrack.cameraDistance(along),
            DemoTrack.done(elapsed,route.meters));
    }
}
