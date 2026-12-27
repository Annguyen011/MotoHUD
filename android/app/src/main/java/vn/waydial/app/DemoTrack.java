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
    // Quadratic fillets at intersections. Keep the street grid and turn signs
    // anchored to the original corners, and drive the same curve on both screens.
    static float[][] rounded(){
        java.util.ArrayList<float[]> path=new java.util.ArrayList<>();
        path.add(COURSE[0]);
        for(int i=1;i<COURSE.length-1;i++){
            float[] a=COURSE[i-1],b=COURSE[i],c=COURSE[i+1];
            for(int j=0;j<=8;j++){
                float t=j/8f,u=1-t;
                float[] point=new float[2];
                for(int k=0;k<2;k++)point[k]=b[k]+14*(u*u*Math.signum(a[k]-b[k])+t*t*Math.signum(c[k]-b[k]));
                path.add(point);
            }
        }
        path.add(COURSE[COURSE.length-1]);
        return path.toArray(new float[0][]);
    }
    static int cornerIndex(int i){return 5+9*(i-1);}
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
