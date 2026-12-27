package vn.waydial.app;

import java.util.List;
import java.util.Locale;

/** Match ordered OSRM steps to the same geometry sent to the HUD. */
final class DriveRoute {
    static final class Step {
        final int index, turn;
        final String street;
        final String instruction;
        final double durationSec;

        Step(int index, int turn, String street) {
            this(index, turn, street, defaultInstruction(turn, street), 0);
        }

        Step(int index, int turn, String street, String instruction, double durationSec) {
            this.index = index;
            this.turn = turn;
            this.street = street == null ? "" : street;
            this.instruction = (instruction == null || instruction.isEmpty())
                ? defaultInstruction(turn, this.street) : instruction;
            this.durationSec = Math.max(0, durationSec);
        }
    }

    final NavEngine.Route road;
    final List<Step> steps;
    final double durationSec;
    final double startSnapMeters, endSnapMeters;
    final String serverLabel;
    final NavEngine.Point goal;
    private final double[] stepEndAlong;
    private final double[] stepCumDuration;

    private long matchedAt = -1;
    private double lastSpeed;
    private NavEngine.Fix accepted;
    private NavEngine.Frame frame;
    private short[] geometry;

    NavEngine.Frame guidanceFrame() {
        if (frame == null) frame = road.frame(along);
        return frame;
    }

    short[] guidanceShape() {
        if (arrived) return null;
        if (geometry == null) geometry = road.shape(along, guidanceFrame());
        return geometry;
    }
    int maneuverIndex;
    double along, error;
    boolean headingDiverged;

    void restart() {
        along = error = 0;
        headingDiverged = false;
        arrived = false;
        remainingSec = durationSec;
        matchedAt = -1;
        accepted = null; frame = null; geometry = null;
        lastSpeed = 0;
    }

    /**
     * Snap onto this route from anywhere along its length (used for instant 0ms alternate-route
     * adoption when the rider deliberately turns onto another fetched route, or right after a
     * dynamic reroute arrives while moving). Requires same-direction heading when moving.
     */
    boolean adoptFrom(NavEngine.Fix sample, long now) {
        if (!sample.guidance(now)) return false;
        double speed = Double.isFinite(sample.kmh(now)) ? sample.speed : Double.NaN;
        boolean useHeading = speed >= 2.2 && Double.isFinite(sample.bearing);
        double headingRad = useHeading ? Math.toRadians(sample.bearing) : 0;
        double best = Double.POSITIVE_INFINITY, bestLat = Double.POSITIVE_INFINITY, bestPos = -1;
        double bestDiff = 0;
        double sy = 111195, sx = sy * Math.cos(Math.toRadians(sample.lat));
        for (int i = 1; i < road.points.length; i++) {
            NavEngine.Point a = road.points[i - 1], b = road.points[i];
            double x = (a.lon - sample.lon) * sx, y = (a.lat - sample.lat) * sy;
            double dx = (b.lon - a.lon) * sx, dy = (b.lat - a.lat) * sy;
            double segLenSq = dx * dx + dy * dy;
            double t = Math.max(0, Math.min(1, -(x * dx + y * dy) / Math.max(.001, segLenSq)));
            double lateral = Math.hypot(x + t * dx, y + t * dy);
            if (lateral > 40.0) continue;
            double diff = 0, penalty = 0;
            if (useHeading && segLenSq > 4.0) {
                double segHeading = Math.atan2(dx, dy);
                diff = Math.abs(NavEngine.shortArc(segHeading - headingRad));
                if (diff > Math.toRadians(60.0)) continue;
                penalty = (1.0 - Math.cos(diff)) * 18.0;
            }
            double score = lateral + penalty;
            if (score < best) {
                best = score;
                bestLat = lateral;
                bestPos = road.cumulative[i - 1] + t * (road.cumulative[i] - road.cumulative[i - 1]);
                bestDiff = diff;
            }
        }
        if (bestPos < 0 || bestLat > Math.max(22.0, sample.accuracy * 1.4)) return false;
        if (road.meters - bestPos <= 20.0) return false;
        if (useHeading && bestDiff > Math.toRadians(55.0)) return false;
        along = bestPos;
        frame = null;
        geometry = null;
        matchedAt = -1;
        accepted = null;
        if (!match(sample, sample.accuracy, speed, sample.bearing, 85)) return false;
        accepted = sample;
        matchedAt = sample.time;
        lastSpeed = Double.isFinite(speed) ? speed : 0;
        return true;
    }

    // Reject implausible shortcuts across switchbacks, including on the first fix.
    boolean track(NavEngine.Fix sample, long now) {
        if (!sample.guidance(now) || sample.time < matchedAt) return false;
        if (sample == accepted) return true;
        double speed = Double.isFinite(sample.kmh(now)) ? sample.speed : Double.NaN;
        double seconds = matchedAt < 0 ? 0 : (sample.time - matchedAt) / 1000.0;
        double pace = Double.isFinite(speed) ? Math.max(lastSpeed, speed) : Math.max(18, lastSpeed);
        double reach = matchedAt < 0 ? 85 : Math.max(22, sample.accuracy * 1.5)
            + seconds * Math.min(75, pace + 8);
        if (!match(sample, sample.accuracy, speed, sample.bearing, reach)) return false;
        accepted = sample;
        matchedAt = sample.time;
        lastSpeed = Double.isFinite(speed) ? speed : 0;
        return true;
    }

    String finishLabel() {
        return endSnapMeters > 60 ? "Cuối tuyến · Cách đích " + Math.round(endSnapMeters) + " m"
            : "Đã đến điểm cuối tuyến";
    }
    int turn, meters;
    int nextTurn = -1, nextMeters;
    String street = "";
    String instruction = "";
    String nextInstruction = "";
    double remainingSec;
    boolean arrived;

    DriveRoute(double[][] points, List<Step> steps) {
        this(points, steps, 0, 0, 0, "OSRM", null);
    }

    DriveRoute(double[][] points, List<Step> steps, double durationSec,
               double startSnapMeters, double endSnapMeters, String serverLabel, NavEngine.Point goal) {
        if (points.length < 2 || points.length > 40000) throw new IllegalArgumentException();
        road = new NavEngine.Route(points);
        if (road.meters < 1) throw new IllegalArgumentException();
        this.steps = steps;
        this.startSnapMeters = Math.max(0, startSnapMeters);
        this.endSnapMeters = Math.max(0, endSnapMeters);
        this.serverLabel = (serverLabel == null || serverLabel.isEmpty()) ? "OSRM" : serverLabel;
        this.goal = goal == null ? road.points[road.points.length - 1] : goal;

        int n = steps.size();
        stepEndAlong = new double[n];
        stepCumDuration = new double[n];
        double total = 0;
        for (int i = 0; i < n; i++) {
            int nextIdx = (i + 1 < n) ? steps.get(i + 1).index : road.points.length - 1;
            nextIdx = Math.max(0, Math.min(road.points.length - 1, nextIdx));
            stepEndAlong[i] = road.cumulative[nextIdx];
            total += steps.get(i).durationSec;
            stepCumDuration[i] = total;
        }
        this.durationSec = durationSec > 0 ? durationSec : total;
        this.remainingSec = this.durationSec;
    }

    static String address(NavEngine.Point from, NavEngine.Point to, boolean alternate) {
        return address(from, to, alternate, Double.NaN, false);
    }

    static String address(NavEngine.Point from, NavEngine.Point to, boolean alternate,
                          double bearingDeg, boolean alternatives) {
        String base = alternate ? "https://routing.openstreetmap.de/routed-car" : "https://router.project-osrm.org";
        StringBuilder url = new StringBuilder(base).append(String.format(Locale.US,
            "/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=false&steps=true&geometries=geojson&generate_hints=false",
            from.lon, from.lat, to.lon, to.lat));
        if (alternatives) url.append("&alternatives=true");
        if (Double.isFinite(bearingDeg)) {
            int deg = (int) Math.round(((bearingDeg % 360.0) + 360.0) % 360.0) % 360;
            // One angle,tolerance per waypoint. Leave the destination unconstrained.
            url.append("&bearings=").append(deg).append(",60;");
        }
        return url.toString();
    }

    static int maneuver(String type, String modifier) {
        String t = type == null ? "" : type;
        String m = modifier == null ? "" : modifier;
        if ("roundabout".equals(t) || "rotary".equals(t) || "roundabout turn".equals(t)) return 3;
        if ("uturn".equals(m)) return 5;
        // Avoid triggering a full turn arrow for gentle road continuation bends.
        if (("continue".equals(t) || "new name".equals(t)) && (m.startsWith("slight") || "straight".equals(m) || m.isEmpty())) {
            return 0;
        }
        if (m.endsWith("left")) return 1;
        if (m.endsWith("right")) return 2;
        return 0;
    }

    static String instruction(String type, String modifier, int exit, String street) {
        String t = type == null ? "" : type;
        String m = modifier == null ? "" : modifier;
        String onto = (street == null || street.trim().isEmpty()) ? "" : " vào " + street.trim();
        if ("roundabout".equals(t) || "rotary".equals(t) || "roundabout turn".equals(t)) {
            if (exit > 0) return "Vòng xuyến · Lối ra " + exit + onto;
            return "Vào vòng xuyến" + onto;
        }
        if ("exit roundabout".equals(t) || "exit rotary".equals(t)) {
            return (exit > 0 ? "Ra lối " + exit : "Ra khỏi vòng xuyến") + onto;
        }
        if ("uturn".equals(m)) return "Quay đầu" + onto;
        if ("fork".equals(t)) {
            if (m.contains("left")) return "Đi nhánh trái" + onto;
            if (m.contains("right")) return "Đi nhánh phải" + onto;
            return "Đi theo nhánh" + onto;
        }
        if ("merge".equals(t)) {
            if (m.contains("left")) return "Nhập làn trái" + onto;
            if (m.contains("right")) return "Nhập làn phải" + onto;
            return "Nhập làn" + onto;
        }
        if ("on ramp".equals(t) || "off ramp".equals(t)) {
            if (m.contains("left")) return "Lên/xuống nhánh trái" + onto;
            if (m.contains("right")) return "Lên/xuống nhánh phải" + onto;
            return "Đi theo nhánh" + onto;
        }
        if ("sharp left".equals(m)) return "Rẽ gắt trái" + onto;
        if ("slight left".equals(m)) return "Chếch trái" + onto;
        if (m.endsWith("left")) return "Rẽ trái" + onto;
        if ("sharp right".equals(m)) return "Rẽ gắt phải" + onto;
        if ("slight right".equals(m)) return "Chếch phải" + onto;
        if (m.endsWith("right")) return "Rẽ phải" + onto;
        return (street == null || street.trim().isEmpty()) ? "Đi thẳng" : "Tiếp tục " + street.trim();
    }

    private static String defaultInstruction(int turn, String street) {
        String onto = (street == null || street.trim().isEmpty()) ? "" : " · " + street.trim();
        switch (turn) {
            case 1: return "Rẽ trái" + onto;
            case 2: return "Rẽ phải" + onto;
            case 3: return "Vòng xuyến" + onto;
            case 4: return "Đã đến điểm cuối tuyến";
            case 5: return "Quay đầu" + onto;
            case 6: return "Quay phải" + onto;
            default: return "Đi thẳng" + onto;
        }
    }

    String snapWarning() {
        if (endSnapMeters > 60 && startSnapMeters > 35) {
            return String.format(Locale.US, "Đầu cách đường %.0f m · Đích cách đường %.0f m", startSnapMeters, endSnapMeters);
        }
        if (endSnapMeters > 60) {
            return String.format(Locale.US, "Đích cách đường %.0f m · Dừng ở lối vào gần nhất", endSnapMeters);
        }
        if (startSnapMeters > 35) {
            return String.format(Locale.US, "Vị trí đầu cách đường %.0f m", startSnapMeters);
        }
        return "";
    }

    double remainingSecondsAt(double pos) {
        if (durationSec <= 0 || road.meters <= 0) return 0;
        double clamped = Math.max(0, Math.min(road.meters, pos));
        double totalStepDur = stepCumDuration.length == 0 ? 0 : stepCumDuration[stepCumDuration.length - 1];
        if (totalStepDur <= 0 || (steps.get(0).index > 0 && durationSec <= totalStepDur)) return durationSec * (1.0 - clamped / road.meters);
        double firstStart = road.cumulative[Math.max(0, Math.min(road.points.length - 1, steps.get(0).index))];
        if (clamped < firstStart && firstStart > 0.001) {
            double departDur = Math.max(0, durationSec - totalStepDur);
            if (departDur > 0) {
                return totalStepDur + departDur * ((firstStart - clamped) / firstStart);
            }
            return durationSec * (1.0 - clamped / road.meters);
        }
        for (int i = 0; i < steps.size(); i++) {
            double start = road.cumulative[Math.max(0, Math.min(road.points.length - 1, steps.get(i).index))];
            double end = stepEndAlong[i];
            if (clamped <= end || i == steps.size() - 1) {
                double span = Math.max(0.001, end - start);
                double frac = Math.max(0, Math.min(1, (end - clamped) / span));
                double tail = totalStepDur - stepCumDuration[i];
                double raw = tail + frac * steps.get(i).durationSec;
                return raw * (durationSec <= totalStepDur ? durationSec / totalStepDur : 1.0);
            }
        }
        return 0;
    }

    boolean match(NavEngine.Point fix, double accuracy) {
        return match(fix, accuracy, Double.NaN, Double.NaN);
    }

    boolean match(NavEngine.Point fix, double accuracy, double speedMs, double bearingDeg) {
        return match(fix, accuracy, speedMs, bearingDeg, 500);
    }

    private boolean match(NavEngine.Point fix, double accuracy, double speedMs, double bearingDeg, double reach) {
        if (!(accuracy > 0 && accuracy <= 35)) return false;
        boolean useHeading = speedMs >= 2.0 && Double.isFinite(bearingDeg);
        double headingRad = useHeading ? Math.toRadians(bearingDeg) : 0;

        double best = Double.POSITIVE_INFINITY, pos = along, bestLateral = Double.POSITIVE_INFINITY;
        double bestHeadingDiff = 0;
        double sy = 111195, sx = sy * Math.cos(Math.toRadians(fix.lat));
        for (int i = Math.max(1, road.lowerBound(along - 35)); i < road.points.length; i++) {
            if (road.cumulative[i - 1] > along + reach) break;
            NavEngine.Point a = road.points[i - 1], b = road.points[i];
            double x = (a.lon - fix.lon) * sx, y = (a.lat - fix.lat) * sy;
            double dx = (b.lon - a.lon) * sx, dy = (b.lat - a.lat) * sy;
            double segLenSq = dx * dx + dy * dy;
            double t = Math.max(0, Math.min(1, -(x * dx + y * dy) / Math.max(.001, segLenSq)));
            double at = road.cumulative[i - 1] + t * (road.cumulative[i] - road.cumulative[i - 1]);
            if (at > along + reach || at < along - 35) continue;
            double lateral = Math.hypot(x + t * dx, y + t * dy);
            double penalty = 0;
            double absDiff = 0;
            if (useHeading && segLenSq > 4.0) {
                double segHeading = Math.atan2(dx, dy);
                double diff = NavEngine.shortArc(segHeading - headingRad);
                absDiff = Math.abs(diff);
                // Penalize opposite-direction carriageways (up to 28 m) and cross streets (14 m).
                penalty = (1.0 - Math.cos(diff)) * 14.0;
            }
            double score = lateral + penalty + Math.abs(at - along) * .035;
            if (score < best) {
                best = score;
                bestLateral = lateral;
                bestHeadingDiff = absDiff;
                pos = at;
            }
        }
        error = bestLateral;
        headingDiverged = false;
        if (!Double.isFinite(best) || bestLateral > Math.max(25, accuracy * 1.6)) return false;
        // Detect deliberate turn-off or U-turn while riding so rerouting triggers quickly
        // instead of clinging to Route 1 for 40+ meters.
        if (useHeading && speedMs >= 2.2) {
            boolean nearPlannedTurn = turn != 0 && meters <= 25;
            if (!nearPlannedTurn && bestLateral >= 14.0 && bestHeadingDiff > Math.toRadians(68.0)) {
                headingDiverged = true;
                return false;
            }
            if (speedMs >= 3.0 && bestHeadingDiff > Math.toRadians(125.0) && bestLateral >= 6.0) {
                headingDiverged = true;
                return false;
            }
        }
        if (pos > along) { frame = null; geometry = null; along = pos; }
        double left = road.meters - along;
        remainingSec = remainingSecondsAt(along);
        arrived = left <= 15 && accuracy <= 20 && NavEngine.distance(fix, road.points[road.points.length - 1]) <= 20;
        turn = arrived ? 4 : 0;
        meters = arrived ? 0 : (int) Math.ceil(left);
        maneuverIndex = steps.size();
        street = arrived ? finishLabel() : "Đi tiếp đến đích";
        instruction = street;
        nextTurn = -1;
        nextMeters = 0;
        nextInstruction = "";
        if (!arrived) {
            int firstFound = -1;
            for (int i = 0; i < steps.size(); i++) {
                Step step = steps.get(i);
                double gap = road.cumulative[step.index] - along;
                // Keep a turn through the actual junction, even if GPS jumps
                // from just before to a few metres beyond it.
                if (gap <= -5 || (step.turn == 0 && gap <= 2)) continue;
                if (firstFound < 0) {
                    maneuverIndex = firstFound = i;
                    turn = step.turn;
                    meters = Math.max(0, (int) Math.ceil(gap));
                    street = step.street;
                    instruction = step.instruction;
                } else if (step.turn != 0) {
                    double nextGap = gap - (road.cumulative[steps.get(firstFound).index] - along);
                    if (nextGap >= 5 && nextGap <= 150) {
                        nextTurn = step.turn;
                        nextMeters = (int) Math.ceil(nextGap);
                        nextInstruction = step.instruction;
                    }
                    break;
                }
            }
        }
        return true;
    }
}
