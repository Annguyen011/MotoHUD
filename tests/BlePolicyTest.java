package vn.waydial.app;

final class BlePolicyTest {
    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
    public static void main(String[] args) {
        byte[] phone=BlePolicy.phone("OPPO","CPH2083",2);
        if(phone[0]!=9 || phone[1]!=2 || !new String(phone,2,phone.length-2,java.nio.charset.StandardCharsets.UTF_8).equals("OPPO CPH2083"))throw new AssertionError();
        byte[] longName=BlePolicy.phone("abc","Điện thoại Việt Hàn",3);
        if(longName.length>20 || new String(longName,java.nio.charset.StandardCharsets.UTF_8).contains("�"))throw new AssertionError();
        for(int kind:new int[]{2,3}){
            int h=kind==2?15:11;
            byte[] raw=new byte[h+242];raw[0]=(byte)kind;
            byte[] utf="Đà Nẵng ".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            for(int start:new int[]{h,h+121}){
                raw[start]=120;
                java.util.Arrays.fill(raw,start+1,start+121,(byte)65);
                for(int i=0;i+utf.length<=120;i+=utf.length)System.arraycopy(utf,0,raw,start+1+i,utf.length);
            }
            for(int mtu=23;mtu<=270;mtu++){
                byte[] out=BlePolicy.compact(raw,mtu);
                check(out.length<=mtu-3 && out[0]==kind,"ATT size");
                int at=h;
                for(int field=0;field<2;field++){
                    int len=out[at++]&255;
                    String value=new String(out,at,len,java.nio.charset.StandardCharsets.UTF_8);
                    check(!value.contains("�"),"UTF-8 boundary");at+=len;
                }
                check(at==out.length,"lengths");
            }
        }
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
