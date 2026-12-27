package vn.waydial.app;



/** Positions from GPS and the road line drawn on the round screen. */
final class NavEngine {
    static final long MAX_FIX_AGE = 5000;
    private static final double EARTH_METERS = 6371008.8;

    static double shortArc(double angle){return Math.atan2(Math.sin(angle),Math.cos(angle));}

    static class Point {
        final double lat, lon;

        Point(double lat, double lon) {
            if (!Double.isFinite(lat) || !Double.isFinite(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180) {
                throw new IllegalArgumentException("Invalid coordinates");
            }
            this.lat = lat;
            this.lon = lon;
        }
    }

    static final class Fix extends Point {
        final double accuracy, speed, speedAccuracy, bearing;
        final long time;

        Fix(double lat, double lon, double accuracy, double speed, double speedAccuracy, double bearing, long time) {
            super(lat,lon);
            this.accuracy=accuracy; this.speed=speed; this.speedAccuracy=speedAccuracy;
            this.bearing=bearing; this.time=time;
        }

        boolean fresh(long now) { return now >= time && now - time <= MAX_FIX_AGE; }
        boolean previewable(long now) { return fresh(now) && accuracy > 0 && accuracy <= 150; }
        boolean guidance(long now) {return fresh(now) && accuracy>0 && accuracy<=35;}
        boolean preferOver(Fix old,long now){
            if(!fresh(now) || !(accuracy>0))return false;
            if(old==null || !old.fresh(now))return true;
            // Network samples can arrive ahead of a slightly older, more precise satellite fix.
            if(time<old.time)return time+2000>=old.time && guidance(now) && !old.guidance(now);
            if(guidance(now)!=old.guidance(now))return guidance(now);
            if(time==old.time)return accuracy<old.accuracy;
            return now-old.time>=2200 || accuracy<=Math.max(12,old.accuracy*1.8);
        }
        boolean usable(long now) { return fresh(now) && accuracy > 0 && accuracy <= 45; }

        double kmh(long now) {
            if (!fresh(now) || !(accuracy > 0 && accuracy <= 35) || !(speed >= 0 && speed <= 75) ||
                (Double.isFinite(speedAccuracy) && (speedAccuracy < 0 || speedAccuracy > 2.5))) return Double.NaN;
            return speed * 3.6;
        }
    }

    static double distance(Point a, Point b) {
        double phi1 = Math.toRadians(a.lat), phi2 = Math.toRadians(b.lat);
        double dy = Math.sin((phi2 - phi1) / 2), dx = Math.sin(Math.toRadians(b.lon - a.lon) / 2);
        return 2 * EARTH_METERS * Math.asin(Math.sqrt(Math.min(1, dy * dy + Math.cos(phi1) * Math.cos(phi2) * dx * dx)));
    }

    /** The rider's place on the route and the route's heading there, in radians from north. */
    static final class Frame {
        final Point origin;
        final double heading;

        Frame(Point origin, double heading) {
            this.origin = origin;
            this.heading = heading;
        }

        Point ahead(double meters) {
            double degrees = meters / (EARTH_METERS * Math.PI / 180);
            return new Point(origin.lat + degrees * Math.cos(heading),
                origin.lon + degrees * Math.sin(heading) / Math.cos(Math.toRadians(origin.lat)));
        }
    }

    static final class Route {
        final Point[] points;
        final double[] cumulative;
        final double meters;

        Route(double[][] line) {
            points = new Point[line.length];
            cumulative = new double[line.length];
            for (int i = 0; i < line.length; i++) {
                points[i] = new Point(line[i][0], line[i][1]);
                if (i > 0) cumulative[i] = cumulative[i - 1] + distance(points[i - 1], points[i]);
            }
            meters = cumulative[line.length - 1];
        }

        static final int SHAPE_POINTS = 16;

        // First vertex at or beyond the requested distance, including repeated vertices.
        int lowerBound(double distance) {
            int lo=0, hi=cumulative.length;
            while(lo<hi) {
                int mid=(lo+hi)>>>1;
                if(cumulative[mid]<distance)lo=mid+1; else hi=mid;
            }
            return lo;
        }

        /** Point at a distance along the route. */
        Point at(double along) {
            along = Math.max(0, Math.min(meters, along));
            int i = Math.max(0,lowerBound(along)-1);
            double span = cumulative[i + 1] - cumulative[i];
            double t = span < .001 ? 0 : (along - cumulative[i]) / span;
            Point a = points[i], b = points[i + 1];
            return new Point(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t);
        }

        Frame frame(double along) {
            Point origin = at(along);
            // A centred tangent eases into and out of a corner. Keep the actual
            // rider on the polyline, including on a tight hairpin.
            Point a=at(along-12), b=at(along+12);
            // Blend three local tangents to reduce the angular jerk at a vertex.
            Point c=at(along-6), d=at(along+6);
            Point e=at(along-18), f=at(along+18);
            double x=(b.lon-a.lon)*2+(d.lon-c.lon)+(f.lon-e.lon);
            double y=(b.lat-a.lat)*2+(d.lat-c.lat)+(f.lat-e.lat);
            double sx=Math.cos(Math.toRadians(origin.lat));
            if(distance(a,b)>12 && Math.hypot(x*sx,y)*111195>45)
                return new Frame(origin,Math.atan2(x*sx,y));
            if(distance(a,b)<2) {
                a=origin; b=at(along+3);
                if(distance(a,b)<1){a=at(along-3); b=origin;}
            }
            return new Frame(origin, Math.atan2((b.lon - a.lon) * Math.cos(Math.toRadians(origin.lat)), b.lat - a.lat));
        }

        /**
         * The route around the rider for the round screen's tilted map: up to SHAPE_POINTS
         * (right, forward) pairs in half metres, from 25 m behind to 320 m ahead, turned so the
         * route heading points straight up. Sharp corners survive because points are dropped by
         * smallest triangle area rather than resampled.
         */
        short[] shape(double along, Frame frame) {
            double from = Math.max(0, along - 25), to = Math.min(meters, along + 320);
            if (to - from < 2) return null;
            java.util.ArrayList<Point> list = new java.util.ArrayList<>();
            list.add(at(from));
            for (int i=lowerBound(from); i<points.length && cumulative[i]<to; i++) {
                if(cumulative[i]>from) list.add(points[i]);
            }
            list.add(at(to));
            Point origin = frame.origin;
            double xScale = EARTH_METERS * Math.cos(Math.toRadians(origin.lat)) * Math.PI / 180;
            double yScale = EARTH_METERS * Math.PI / 180;
            double cos = Math.cos(frame.heading), sin = Math.sin(frame.heading);
            java.util.ArrayList<double[]> local = new java.util.ArrayList<>();
            for (Point p : list) {
                double x = (p.lon - origin.lon) * xScale, y = (p.lat - origin.lat) * yScale;
                local.add(new double[] { x * cos - y * sin, x * sin + y * cos });
            }
            while (local.size() > SHAPE_POINTS) {
                int drop = 1;
                double least = Double.MAX_VALUE;
                for (int i = 1; i < local.size() - 1; i++) {
                    double[] p = local.get(i - 1), q = local.get(i), r = local.get(i + 1);
                    double area = Math.abs((q[0] - p[0]) * (r[1] - p[1]) - (r[0] - p[0]) * (q[1] - p[1]));
                    if (area < least) { least = area; drop = i; }
                }
                local.remove(drop);
            }
            short[] shape = new short[local.size() * 2];
            for (int i = 0; i < local.size(); i++) {
                shape[2 * i] = (short) Math.max(-32000, Math.min(32000, Math.round(local.get(i)[0] * 2)));
                shape[2 * i + 1] = (short) Math.max(-32000, Math.min(32000, Math.round(local.get(i)[1] * 2)));
            }
            return shape;
        }
    }
}
