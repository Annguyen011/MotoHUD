package vn.waydial.app;

/**
 * Interactive virtual motorcycle physics + live countdown speed/camera/hazard test alerts
 * for bench-testing MotoHUD & ESP32-S3 on the phone map like a driving game.
 * Always explicitly opt-in and flagged DEMO on BLE; never touches real GPS.
 */
final class SimDrive {
    static final double MAX_SPEED_MS = 27.8; // ~100 km/h
    private static final double ACCEL_MS2 = 6.2;
    private static final double BRAKE_MS2 = 12.0;
    private static final double DRAG_MS2 = 0.55; // gentle coasting so steering is effortless
    private static final double TURN_RATE_MOVING_DPS = 78.0;
    private static final double TURN_RATE_IDLE_DPS = 60.0;

    double lat, lon;
    double headingDeg;
    double speedMs;
    int speedLimitKmh = 50; // 0 = off, 50 or 60 = simulated test limit
    double cameraMeters;    // > 0 counts down in real time as virtual bike moves
    double hazardMeters;    // > 0 counts down in real time as virtual bike moves
    volatile boolean steerLeft, steerRight, throttle, brake;
    private long lastTickMs;

    SimDrive(double startLat, double startLon, double startHeadingDeg, long nowMs) {
        this.lat = startLat;
        this.lon = startLon;
        this.headingDeg = normalizeDeg(startHeadingDeg);
        this.speedMs = 0.0;
        this.lastTickMs = nowMs;
    }

    void setControls(boolean left, boolean right, boolean gas, boolean brk) {
        this.steerLeft = left;
        this.steerRight = right;
        this.throttle = gas;
        this.brake = brk;
    }

    void setSpeedKmh(int kmh) {
        this.speedMs = Math.max(0.0, Math.min(MAX_SPEED_MS, kmh / 3.6));
    }

    int cycleSpeedLimit() {
        speedLimitKmh = speedLimitKmh == 0 ? 50 : speedLimitKmh == 50 ? 60 : 0;
        return speedLimitKmh;
    }

    void triggerCamera(double meters) {
        cameraMeters = Math.max(0.0, meters);
    }

    void triggerHazard(double meters) {
        hazardMeters = Math.max(0.0, meters);
    }

    void step(long nowMs) {
        long dtMs = Math.max(0, Math.min(350, nowMs - lastTickMs));
        lastTickMs = nowMs;
        if (dtMs == 0) return;
        double dt = dtMs / 1000.0;

        if (brake) {
            speedMs = Math.max(0.0, speedMs - BRAKE_MS2 * dt);
        } else if (throttle) {
            speedMs = Math.min(MAX_SPEED_MS, speedMs + ACCEL_MS2 * dt);
        } else if (speedMs > 0.0) {
            speedMs = Math.max(0.0, speedMs - DRAG_MS2 * dt);
        }

        double turnRate = speedMs >= 1.0 ? TURN_RATE_MOVING_DPS : TURN_RATE_IDLE_DPS;
        if (steerLeft && !steerRight) {
            headingDeg = normalizeDeg(headingDeg - turnRate * dt);
        } else if (steerRight && !steerLeft) {
            headingDeg = normalizeDeg(headingDeg + turnRate * dt);
        }

        if (speedMs > 0.01) {
            double ds = speedMs * dt;
            double rad = Math.toRadians(headingDeg);
            double cosLat = Math.max(0.1, Math.cos(Math.toRadians(lat)));
            lat += (ds * Math.cos(rad)) / 111195.0;
            lon += (ds * Math.sin(rad)) / (111195.0 * cosLat);
            lat = Math.max(-84.0, Math.min(84.0, lat));
            if (lon > 180.0) lon -= 360.0;
            else if (lon < -180.0) lon += 360.0;

            if (cameraMeters > 0) cameraMeters = Math.max(0.0, cameraMeters - ds);
            if (hazardMeters > 0) hazardMeters = Math.max(0.0, hazardMeters - ds);
        }
    }

    NavEngine.Point pointAhead(double meters, double angleOffsetDeg) {
        double rad = Math.toRadians(normalizeDeg(headingDeg + angleOffsetDeg));
        double cosLat = Math.max(0.1, Math.cos(Math.toRadians(lat)));
        double dLat = (meters * Math.cos(rad)) / 111195.0;
        double dLon = (meters * Math.sin(rad)) / (111195.0 * cosLat);
        return new NavEngine.Point(Math.max(-84.0, Math.min(84.0, lat + dLat)), lon + dLon);
    }

    int roadAlerts() {
        return (cameraMeters > 0 ? NavPacket.ALERT_CAMERA : 0)
            | (hazardMeters > 0 ? NavPacket.ALERT_HAZARD : 0);
    }

    int signType() {
        if (cameraMeters > 0 && (hazardMeters <= 0 || cameraMeters <= hazardMeters)) return 6;
        if (hazardMeters > 0) return 0;
        return 0;
    }

    int signMeters() {
        if (cameraMeters > 0 && (hazardMeters <= 0 || cameraMeters <= hazardMeters)) {
            return (int) Math.ceil(cameraMeters);
        }
        if (hazardMeters > 0) return (int) Math.ceil(hazardMeters);
        return 0;
    }

    boolean isOverspeed() {
        return speedLimitKmh > 0 && speedKmh() > speedLimitKmh;
    }

    NavEngine.Fix toFix(long nowMs) {
        return new NavEngine.Fix(lat, lon, 5.0, speedMs, 0.4, headingDeg, nowMs);
    }

    NavEngine.Frame toFrame() {
        return new NavEngine.Frame(new NavEngine.Point(lat, lon), Math.toRadians(headingDeg));
    }

    int speedKmh() {
        return (int) Math.round(speedMs * 3.6);
    }

    int speedTenths() {
        return (int) Math.round(speedMs * 36.0);
    }

    String compassLabel() {
        String[] dirs = {"B", "ĐB", "Đ", "ĐN", "N", "TN", "T", "TB"};
        int idx = ((int) Math.round(headingDeg / 45.0)) & 7;
        return dirs[idx] + " " + String.format(java.util.Locale.US, "%03d°", (int) Math.round(headingDeg) % 360);
    }

    private static double normalizeDeg(double deg) {
        double v = deg % 360.0;
        return v < 0 ? v + 360.0 : v;
    }
}
