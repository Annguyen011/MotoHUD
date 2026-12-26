package vn.waydial.app;

/** Timing and MTU limits for one serialized ATT writer. No Android dependencies. */
final class BlePolicy {
    static final long WRITE_TIMEOUT_MS = 10000, BUSY_BUDGET_MS = 12000;
    static final long BULK_GAP_MS = 45, STABLE_MS = 20000;
    private static final long[] RECONNECT = {1000, 2000, 4000, 8000, 15000, 30000};
    static final int MAX_RETRY_LEVEL = RECONNECT.length - 1;
    private BlePolicy() {}
    static long reconnectDelay(int level) {
        return RECONNECT[Math.max(0, Math.min(level, MAX_RETRY_LEVEL))];
    }
    static long optionalDelay(int retries) { return retries >= 3 ? 20000 : 1500; }
    static long busyDelay(int attempt) {
        return Math.min(1500L, 150L << Math.max(0, Math.min(attempt, 4)));
    }
    static byte[] fit(byte[] base, byte[] extended, int mtu) {
        return extended.length <= Math.max(23, mtu) - 3 ? extended : base;
    }
}
