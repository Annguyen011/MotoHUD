package vn.waydial.app;

/** Timing and MTU limits for one serialized ATT writer. No Android dependencies. */
final class BlePolicy {
    static final long WRITE_TIMEOUT_MS = 10000, BUSY_BUDGET_MS = 12000;
    static final long BULK_GAP_MS = 10, STABLE_MS = 60000;
    private static final long[] RECONNECT = {1000, 2000, 4000, 8000, 15000, 30000};
    static final int MAX_RETRY_LEVEL = RECONNECT.length - 1;
    private BlePolicy() {}

    // Both payloads contain a fixed header followed by two length-prefixed UTF-8 strings.
    static byte[] phone(String brand,String model,int transport){
        String name=model.toLowerCase(java.util.Locale.ROOT).startsWith(brand.toLowerCase(java.util.Locale.ROOT))
                ?model:brand+" "+model;
        byte[] text=name.trim().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int n=prefix(text,0,text.length,18);
        byte[] result=new byte[2+n];result[0]=9;result[1]=(byte)transport;
        System.arraycopy(text,0,result,2,n);return result;
    }
    static byte[] compact(byte[] msg,int mtu) {
        int limit=Math.max(23,mtu)-3;
        if(msg.length<=limit || (msg[0]!=2 && msg[0]!=3))return msg;
        int header=msg[0]==2?15:11;
        int first=msg[header]&255, secondAt=header+1+first;
        int second=msg[secondAt]&255;
        int budget=limit-header-2;
        int n=prefix(msg,header+1,first,budget-Math.min(second,budget/3));
        int m=prefix(msg,secondAt+1,second,budget-n);
        n=prefix(msg,header+1,first,budget-m);
        byte[] out=java.util.Arrays.copyOf(msg,header+2+n+m);
        out[header]=(byte)n;
        out[header+1+n]=(byte)m;
        System.arraycopy(msg,secondAt+1,out,header+2+n,m);
        return out;
    }
    private static int prefix(byte[] data,int at,int length,int budget) {
        int n=Math.min(length,budget);
        while(n>0 && n<length && (data[at+n]&192)==128)n--;
        return n;
    }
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
