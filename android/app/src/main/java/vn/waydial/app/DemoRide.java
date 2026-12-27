package vn.waydial.app;

/** Fictional closed test course with interactive speed, maneuver, alert & loop controls for ESP32 testing. */
final class DemoRide {
    static final float[][] COURSE = DemoTrack.rounded();
    static final NavEngine.Point CENTER = new NavEngine.Point(0, 0);
    private static final double DEG_PER_METER = 180.0 / (Math.PI * 6378137);

    // Alert simulation modes for the Demo Lab.
    static final int ALERT_AUTO = 0;
    static final int ALERT_NONE = 1;
    static final int ALERT_CAMERA = 2;
    static final int ALERT_HAZARD = 3;
    static final int ALERT_OVERSPEED = 4;

    private final NavEngine.Route route;
    private long lastTickMs;
    private double along;
    private long arrivedAt = -1;
    final MapPatch patch;

    // Interactive Demo Lab controls (never used in live navigation).
    boolean loop = true;
    int speedKmh = 32;        // 15..110 km/h
    int speedLimitKmh = DemoTrack.SPEED_LIMIT;
    int turnOverride = -1;    // -1 = auto from course, 0..6 = forced maneuver
    long turnOverrideUntil;
    int alertMode = ALERT_AUTO;
    String customStreet = "";

    DemoRide(long now, int id) {
        lastTickMs = now;
        double[][] coordinates = new double[COURSE.length][2];
        for (int i = 0; i < COURSE.length; i++) {
            coordinates[i][0] = (224 - COURSE[i][1]) * DEG_PER_METER;
            coordinates[i][1] = (COURSE[i][0] - 224) * DEG_PER_METER;
        }
        route = new NavEngine.Route(coordinates);
        patch = MapPatch.demo(id, CENTER, COURSE);
    }

    static final class Frame {
        final NavEngine.Frame place;
        final short[] shape;
        final int maneuver, meters, speedTenths, speedLimit, roadAlerts, signType, signMeters;
        final String street;
        final boolean done;

        Frame(NavEngine.Frame place, short[] shape, int maneuver, int meters, int speedTenths,
              int speedLimit, int roadAlerts, int signType, int signMeters, String street, boolean done) {
            this.place = place;
            this.shape = shape;
            this.maneuver = maneuver;
            this.meters = meters;
            this.speedTenths = speedTenths;
            this.speedLimit = speedLimit;
            this.roadAlerts = roadAlerts;
            this.signType = signType;
            this.signMeters = signMeters;
            this.street = street;
            this.done = done;
        }
    }

    void overrideTurn(int turn, long now, long durationMs) {
        turnOverride = turn;
        turnOverrideUntil = turn < 0 ? 0 : now + durationMs;
    }

    Frame at(long now) {
        long dtMs = Math.max(0, Math.min(1000, now - lastTickMs));
        lastTickMs = now;
        double speedMs = Math.max(2.0, speedKmh / 3.6);
        along += speedMs * (dtMs / 1000.0);

        boolean arrived = false;
        boolean done = false;
        if (along >= route.meters - 1.0) {
            if (loop) {
                along = along % Math.max(1.0, route.meters);
                arrivedAt = -1;
            } else {
                along = route.meters;
                arrived = true;
                if (arrivedAt < 0) arrivedAt = now;
                done = now - arrivedAt > 4000;
            }
        }

        NavEngine.Frame place = route.frame(along);
        int turn = 0;
        int meters = 0;
        if (arrived) {
            turn = 4;
        } else {
            meters = (int) Math.ceil(route.meters - along);
            for (int i = 1; i < DemoTrack.COURSE.length - 1; i++) {
                double gap = route.cumulative[DemoTrack.cornerIndex(i)] - along;
                if (gap <= -6) continue;
                meters = Math.max(0, (int) Math.ceil(gap));
                turn = DemoTrack.turnAt(i);
                break;
            }
        }

        if (turnOverride >= 0 && now < turnOverrideUntil) {
            turn = turnOverride;
            if (turn == 4) {
                meters = 0;
            } else {
                long leftMs = Math.max(0, turnOverrideUntil - now);
                meters = Math.max(15, (int) Math.round(leftMs * speedMs / 1000.0));
            }
        } else if (turnOverride >= 0 && now >= turnOverrideUntil) {
            turnOverride = -1;
        }

        int effectiveSpeedKmh = alertMode == ALERT_OVERSPEED ? Math.max(speedKmh, 68) : speedKmh;
        int speedTenths = arrived ? 0 : effectiveSpeedKmh * 10;
        int limit = arrived ? 0 : (alertMode == ALERT_OVERSPEED ? 50 : speedLimitKmh);

        int alerts = 0;
        int signType = 0;
        int signMeters = 0;
        if (!arrived) {
            switch (alertMode) {
                case ALERT_CAMERA:
                    alerts = NavPacket.ALERT_CAMERA;
                    signType = 6;
                    signMeters = 150;
                    break;
                case ALERT_HAZARD:
                    alerts = NavPacket.ALERT_HAZARD;
                    signType = 0;
                    signMeters = 120;
                    break;
                case ALERT_OVERSPEED:
                    alerts = NavPacket.ALERT_CAMERA;
                    signType = 6;
                    signMeters = 90;
                    break;
                case ALERT_NONE:
                    break;
                default: {
                    int cam = DemoTrack.cameraDistance(along);
                    if (cam > 0) {
                        alerts = NavPacket.ALERT_CAMERA;
                        signType = 6;
                        signMeters = cam;
                    }
                    break;
                }
            }
        }

        String street = !customStreet.isEmpty() ? customStreet : defaultDemoStreet(turn);
        return new Frame(place, route.shape(along, place), turn, meters, speedTenths, limit,
            alerts, signType, signMeters, street, done);
    }

    private static String defaultDemoStreet(int turn) {
        switch (turn) {
            case 1: return "Đường Lê Lợi (Mô phỏng)";
            case 2: return "Đường Nguyễn Huệ (Mô phỏng)";
            case 3: return "Vòng xuyến Quách Thị Trang";
            case 4: return "Điểm đích Mô phỏng";
            case 5: case 6: return "Đường Trần Hưng Đạo";
            default: return "Đại lộ Võ Văn Kiệt · Mô phỏng";
        }
    }
}
