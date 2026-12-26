package vn.waydial.app;

final class BlePolicyTest {
    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
    public static void main(String[] args) {
        byte[] base = new byte[20], shape = new byte[85];
        check(BlePolicy.fit(base, shape, 0) == base, "No MTU callback: stay at 20 bytes");
        check(BlePolicy.fit(base, shape, 23) == base, "Default MTU: stay at 20 bytes");
        check(BlePolicy.fit(base, shape, 247) == shape, "Negotiated MTU: send shape");
        check(BlePolicy.fit(base, shape, 88) == shape, "MTU minus ATT header");
        check(BlePolicy.fit(base, shape, 87) == base, "Reject one byte too large");
        check(BlePolicy.busyDelay(0) == 150, "Initial busy backoff");
        check(BlePolicy.busyDelay(1) > BlePolicy.busyDelay(0), "Backoff grows");
        check(BlePolicy.busyDelay(100) <= 1500, "Busy retry cap");
        check(BlePolicy.reconnectDelay(100) == 30000, "Reconnect bounded");
        check(BlePolicy.optionalDelay(3) > BlePolicy.optionalDelay(0), "Probation on repeated failure");
        check(BlePolicy.STABLE_MS > 35000, "Do not reset reconnect backoff during observed 30-second loop");
        System.out.println("BLE policy tests passed");
    }
}
