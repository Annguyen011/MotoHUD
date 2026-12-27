package vn.waydial.app;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class NavPacket {
    static final int SIZE = 20, DEMO = 8;
    // Road alert flags and sign detail identifiers understood by the ESP32.
    static final int ALERT_CAMERA = 1, ALERT_HAZARD = 2;

    private NavPacket() {}

    // Appended only for firmware advertising sign detail. End marker also works without a route.
    static byte[] withSign(byte[] packet, int type, int meters, int mtu) {
        if (packet.length + 5 > mtu - 3 || type < 0 || type > 22 || meters < 0 || meters > 9999 ||
            (type == 0 && meters == 0)) return packet;
        return ByteBuffer.allocate(packet.length + 5).order(ByteOrder.LITTLE_ENDIAN)
            .put(packet).put((byte)0x57).put((byte)0x53).put((byte)type).putShort((short)meters).array();
    }

    // Keep the nearest continuous part rather than dropping the whole line on a small MTU.
    static byte[] fitRoute(byte[] base, short[] shape, int mtu) {
        if (shape==null || shape.length%2!=0 || shape.length<4 || shape.length>32) return base;
        int pairs=Math.min(shape.length/2,(mtu-3-base.length-1)/4);
        if(pairs<2)return base;
        int start=0;
        // Skip points already passed, but retain the segment containing the rider.
        while(start+pairs<shape.length/2 && shape[2*start+3]<=0) start++;
        return withShape(base, java.util.Arrays.copyOfRange(shape,2*start,2*(start+pairs)));
    }

    /** Appends a route shape (count, then i16 right/forward pairs in half metres) to a packet. */
    static byte[] withShape(byte[] packet, short[] shape) {
        if (shape == null || shape.length < 4 || shape.length % 2 != 0 || shape.length > 32) return packet;
        ByteBuffer buffer = ByteBuffer.allocate(packet.length + 1 + shape.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put(packet).put((byte) (shape.length / 2));
        for (short value : shape) buffer.putShort(value);
        return buffer.array();
    }

    /** Appends the rider's place on the map patch, after the route shape or a zero point count. */
    static byte[] withPose(byte[] packet, byte[] pose) {
        if (pose == null) return packet;
        int from = Math.max(packet.length, SIZE + 1);
        byte[] joined = java.util.Arrays.copyOf(packet, from + pose.length);
        System.arraycopy(pose, 0, joined, from, pose.length);
        return joined;
    }

    // LCD147 authenticated extras type 7. No GPS coordinates in this status.
    static byte[] destination(String name,int stage,int mapId,int mtu) {
        if(stage==0)return new byte[]{7,0};
        if(stage<1 || stage>5 || name==null)throw new IllegalArgumentException();
        byte[] text=name.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int n=Math.min(text.length,Math.min(240,Math.max(23,mtu)-7));
        while(n>0 && n<text.length && (text[n]&0xc0)==0x80)n--;
        return ByteBuffer.allocate(4+n).put((byte)7).put((byte)stage)
            .put((byte)(mapId<0?0:1)).put((byte)Math.max(0,mapId)).put(text,0,n).array();
    }

    /**
     * LCD147 authenticated extras type 10: live street name, ETA text and fine arrow code
     * from Google Maps notification bridge (source=1) or internal MotoHUD routing (source=2).
     * Clear with source=0 -> [10, 0].
     */
    static byte[] guideInfo(int source, int detailTurn, String street, String eta, int mtu) {
        if (source == 0) return new byte[]{10, 0};
        if (source < 1 || source > 2) throw new IllegalArgumentException();
        int detail = (detailTurn >= 1 && detailTurn <= 20) ? detailTurn : 0;
        int maxPayload = Math.max(0, Math.min(210, Math.max(23, mtu) - 3) - 5);
        byte[] etaBytes = utf8Trim(eta, Math.min(48, Math.max(0, maxPayload / 3)));
        int streetBudget = Math.min(160, Math.max(0, maxPayload - etaBytes.length));
        byte[] streetBytes = utf8Trim(street, streetBudget);
        return ByteBuffer.allocate(5 + streetBytes.length + etaBytes.length)
            .put((byte) 10).put((byte) source).put((byte) detail)
            .put((byte) streetBytes.length).put(streetBytes)
            .put((byte) etaBytes.length).put(etaBytes)
            .array();
    }

    private static byte[] utf8Trim(String raw, int maxBytes) {
        if (raw == null || maxBytes <= 0) return new byte[0];
        String clean = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFC)
            .replaceAll("[\\p{Cntrl}]+", " ").trim();
        if (clean.isEmpty()) return new byte[0];
        byte[] bytes = clean.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int n = Math.min(bytes.length, maxBytes);
        while (n > 0 && n < bytes.length && (bytes[n] & 0xc0) == 0x80) n--;
        return java.util.Arrays.copyOf(bytes, n);
    }

    /**
     * LCD147 authenticated extras type 12: deep ESP32-S3 customization profile
     * (6 themes, 4 portrait clock styles, 3 speed gauge styles, unit, pulse, ceiling, rider tag).
     */
    static byte[] customHud(int theme, int clockStyle, int gaugeStyle, boolean unitMph,
                            boolean overspeedPulse, boolean showClockHud, boolean autoBright,
                            boolean rainLock, int speedWarnKmh, String riderTag) {
        int t = ((theme % 6) + 6) % 6;
        int clk = ((clockStyle % 4) + 4) % 4;
        int gau = ((gaugeStyle % 3) + 3) % 3;
        int flags = (unitMph ? 1 : 0)
            | (overspeedPulse ? 2 : 0)
            | (showClockHud ? 4 : 0)
            | (autoBright ? 8 : 0)
            | (rainLock ? 16 : 0);
        int warn = speedWarnKmh <= 0 ? 0 : Math.max(30, Math.min(150, speedWarnKmh));
        byte[] tagBytes = utf8Trim(riderTag, 24);
        return ByteBuffer.allocate(8 + tagBytes.length)
            .put((byte) 12)
            .put((byte) 1)
            .put((byte) t)
            .put((byte) clk)
            .put((byte) gau)
            .put((byte) flags)
            .put((byte) warn)
            .put((byte) tagBytes.length)
            .put(tagBytes)
            .array();
    }

    static byte[] demo(byte[] packet) {
        // A copy protects queued real navigation packets from being relabelled.
        byte[] labelled = packet.clone();
        labelled[1] |= DEMO;
        return labelled;
    }

    static byte[] encode(int session, int sequence, boolean guidance, int maneuver, int meters,
                         int speedTenths, int speedLimitKmh, int roadAlerts) {
        boolean speed = speedTenths >= 0 && speedTenths <= 2700;
        boolean hasLimit = speedLimitKmh >= 10 && speedLimitKmh <= 150;
        int excess = (speed && hasLimit && speedTenths > speedLimitKmh * 10)
            ? Math.min(270, Math.max(1, (speedTenths - speedLimitKmh * 10 + 5) / 10))
            : 0;
        boolean warn = excess > 0;
        boolean camera = (roadAlerts & ALERT_CAMERA) != 0;
        boolean hazard = (roadAlerts & ALERT_HAZARD) != 0;
        int turn = guidance && maneuver >= 0 && maneuver <= 6 ? maneuver : 0;
        int distance = guidance && turn != 4 ? Math.max(0, Math.min(meters, 2000000)) : 0;
        int flags = (guidance ? 1 : 0) | (speed ? 2 : 0) | (warn ? 4 : 0) | (camera ? 32 : 0) | (hazard ? 64 : 0) | (hasLimit ? 128 : 0);
        return ByteBuffer.allocate(SIZE).order(ByteOrder.LITTLE_ENDIAN)
            .put((byte) 1).put((byte) flags).put((byte) turn).put((byte) (hasLimit ? speedLimitKmh : 0))
            .putInt(session).putInt(sequence).putInt(distance)
            .putShort((short) (speed ? speedTenths : 0))
            .putShort((short) excess).array();
    }
}
