package vn.waydial.app;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
public final class NavPacketTest {
    static void require(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        byte[] base=NavPacket.encode(5,9,true,2,261,540,60,0);
        ByteBuffer b=ByteBuffer.wrap(base).order(ByteOrder.LITTLE_ENDIAN);
        require(base.length==20 && (base[1]&255)==131 && base[2]==2 && base[3]==60);
        require(b.getInt(12)==261 && b.getShort(16)==540);
        byte[] shape=NavPacket.withShape(base,new short[]{0,0,40,100});
        require(shape.length==29 && shape[20]==2);
        require(NavPacket.withSign(base,1,100,23)==base);
        require(NavPacket.withSign(base,1,100,247).length==25);
        byte[] noGps=NavPacket.encode(1,2,false,0,0,-1,0,0);
        require(noGps[1]==0);
        System.out.println("WayDial upstream navigation wire tests PASS");
    }
}
