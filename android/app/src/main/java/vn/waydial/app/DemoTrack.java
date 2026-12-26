package vn.waydial.app;

/** Pure math timeline for the fictional test course. No GPS, SDK or network. */
final class DemoTrack {
    static final float[][] COURSE = {{128,368},{128,260},{248,260},{248,116},{352,116}};
    static final double SPEED = 9.0;
    // Fictional roadside camera, 300 m from the start. Never used in live navigation.
    static final int SPEED_LIMIT = 50;
    static final double CAMERA_AT = 300.0;
    static int cameraDistance(double along) {
        return along < CAMERA_AT ? (int)Math.ceil(CAMERA_AT-along) : 0;
    }
    private DemoTrack() {}
    static int turnAt(int corner) {
        if(corner>=COURSE.length-1)return 0;
        float ax=COURSE[corner][0]-COURSE[corner-1][0];
        float ay=COURSE[corner][1]-COURSE[corner-1][1];
        float bx=COURSE[corner+1][0]-COURSE[corner][0];
        float by=COURSE[corner+1][1]-COURSE[corner][1];
        float cross=ax*by-ay*bx;
        return cross>0?2:cross<0?1:0;
    }
    static double along(long elapsedMillis,double length) {
        return Math.min(length, Math.max(0,elapsedMillis)*SPEED/1000.0);
    }
    static boolean done(long elapsedMillis,double length) {
        return elapsedMillis > (length/SPEED+4)*1000;
    }
}
