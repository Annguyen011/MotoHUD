package vn.waydial.app;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
public final class NavPacketTest {
    static void require(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        byte[] base=NavPacket.encode(5,9,true,2,261,540,60,0);
        ByteBuffer b=ByteBuffer.wrap(base).order(ByteOrder.LITTLE_ENDIAN);
        require(base.length==20 && (base[1]&255)==131 && base[2]==2 && base[3]==60);
        require(b.getInt(12)==261 && b.getShort(16)==540 && b.getShort(18)==0);
        byte[] over=NavPacket.encode(5,10,true,2,150,680,50,NavPacket.ALERT_CAMERA);
        ByteBuffer ob=ByteBuffer.wrap(over).order(ByteOrder.LITTLE_ENDIAN);
        require((over[1]&255)==(1|2|4|32|128) && over[3]==50 && ob.getShort(16)==680 && ob.getShort(18)==18);
        byte[] demo=NavPacket.demo(base);
        require((demo[1]&255)==139 && (base[1]&255)==131);
        require(NavPacket.withShape(demo,new short[]{0,0,40,100})[1]==demo[1]);
        byte[] shape=NavPacket.withShape(base,new short[]{0,0,40,100});
        require(shape.length==29 && shape[20]==2);
        require(NavPacket.withSign(base,1,100,23)==base);
        require(NavPacket.withSign(base,1,100,247).length==25);
        short[] road={0,-50,0,-10,0,30,40,30};
        require(NavPacket.fitRoute(base,road,23)==base);
        byte[] small=NavPacket.fitRoute(base,road,32);
        require(small.length==29 && small[20]==2 && small[23]==-10 && small[27]==30);
        require(NavPacket.fitRoute(base,road,100).length==37);
        String dest="Đường Nguyễn Huệ, Quận 1";
        String campus="VKU · 470 Trần Đại Nghĩa · Đại học Công nghệ Thông tin và Truyền thông Việt Hàn";
        byte[] full=NavPacket.destination(campus,1,-1,247);
        require(full.length>64 && campus.equals(new String(full,4,full.length-4,java.nio.charset.StandardCharsets.UTF_8)));
        for(int mtu:new int[]{23,64,100,247,517}){
            String longName=campus+campus+campus;
            byte[] capped=NavPacket.destination(longName,1,-1,mtu);
            require(capped.length<=Math.min(244,mtu-3));
            require(longName.startsWith(new String(capped,4,capped.length-4,java.nio.charset.StandardCharsets.UTF_8)));
        }
        byte[] pin=NavPacket.destination(dest,1,255,23);
        require(pin.length<=20 && pin[0]==7 && pin[1]==1 && pin[2]==1 && (pin[3]&255)==255);
        require(dest.startsWith(new String(pin,4,pin.length-4,java.nio.charset.StandardCharsets.UTF_8)));
        require(NavPacket.destination(null,0,-1,23).length==2);
        require(NavPacket.destination(dest,2,-1,100)[2]==0);
        byte[] noGps=NavPacket.encode(1,2,false,0,0,-1,0,0);
        require(noGps[1]==0);
        float[][] curve=DemoTrack.rounded();
        require(curve.length==29 && curve[0][1]==368 && curve[28][0]==352);
        for(int i=1;i<=3;i++){
            int at=DemoTrack.cornerIndex(i);
            require(Math.abs(curve[at][0]-DemoTrack.COURSE[i][0])<4);
            require(Math.abs(curve[at][1]-DemoTrack.COURSE[i][1])<4);
        }
        require(DemoTrack.turnAt(1)==2 && DemoTrack.turnAt(2)==1 && DemoTrack.turnAt(3)==2);
        require(DemoTrack.along(-5,476)==0);
        require(DemoTrack.SPEED_LIMIT==50 && DemoTrack.cameraDistance(0)==300);
        require(DemoTrack.cameraDistance(50.25)==250 && DemoTrack.cameraDistance(299.5)==1);
        require(DemoTrack.cameraDistance(300)==0 && DemoTrack.cameraDistance(476)==0);
        require(DemoTrack.along(1000,476)==9);
        require(DemoTrack.along(99999,476)==476);
        require(!DemoTrack.done(1000,476) && DemoTrack.done(99999,476));
        byte[] gClear=NavPacket.guideInfo(0,0,"","",23);
        require(gClear.length==2 && gClear[0]==10 && gClear[1]==0);
        byte[] gInfo=NavPacket.guideInfo(1,4,"Trần Đại Nghĩa","12p · 4,8km",200);
        require(gInfo[0]==10 && gInfo[1]==1 && gInfo[2]==4);
        int sLen=gInfo[3]&255;
        int eLen=gInfo[4+sLen]&255;
        require(gInfo.length==5+sLen+eLen);
        require(new String(gInfo,4,sLen,java.nio.charset.StandardCharsets.UTF_8).equals("Trần Đại Nghĩa"));
        require(new String(gInfo,5+sLen,eLen,java.nio.charset.StandardCharsets.UTF_8).equals("12p · 4,8km"));
        byte[] custom=NavPacket.customHud(2,3,1,true,false,true,true,false,70,"SH150i · 43-D1");
        require(custom[0]==12 && custom[1]==1 && custom[2]==2 && custom[3]==3 && custom[4]==1);
        require((custom[5]&255)==(1|4|8) && (custom[6]&255)==70);
        int tagLen=custom[7]&255;
        require(custom.length==8+tagLen && tagLen<=24);
        require(new String(custom,8,tagLen,java.nio.charset.StandardCharsets.UTF_8).equals("SH150i · 43-D1"));
        byte[] longCustom=NavPacket.customHud(99,-1,5,false,true,false,false,true,200,"Tên Rider siêu dài vượt quá giới hạn hai mươi bốn byte");
        require(longCustom[2]==3 && longCustom[3]==3 && longCustom[4]==2 && (longCustom[6]&255)==150 && (longCustom[7]&255)<=24);

        // MicroSD BLE gallery opcode 13 + chunk reassembler + zlib RGB565 decoder
        require(NavPacket.isSafeShotName("shot_0001.bmp"));
        require(!NavPacket.isSafeShotName("../stats.json"));
        require(!NavPacket.isSafeShotName("dir/shot.bmp"));
        byte[] sdListReq=NavPacket.sdRequest(1,null);
        require(sdListReq.length==2 && sdListReq[0]==13 && sdListReq[1]==1);
        byte[] sdDlReq=NavPacket.sdRequest(3,"shot_0007.bmp");
        require(sdDlReq[0]==13 && sdDlReq[1]==3 && sdDlReq[2]==13);

        // Compress a tiny 2x2 RGB565 frame (red, green, blue, white), split into 2 BLE chunks, reassemble & decode
        byte[] rgb565=new byte[]{0x00,(byte)0xf8, (byte)0xe0,0x07, 0x1f,0x00, (byte)0xff,(byte)0xff};
        java.io.ByteArrayOutputStream zOut=new java.io.ByteArrayOutputStream();
        try(java.util.zip.DeflaterOutputStream def=new java.util.zip.DeflaterOutputStream(zOut)){
            def.write(rgb565);
        }catch(Exception ex){throw new RuntimeException(ex);}
        byte[] zBytes=zOut.toByteArray();
        int mid=zBytes.length/2;
        byte[] p0=new byte[6+mid];
        p0[0]=0x61; p0[1]=9; p0[2]=0; p0[3]=0; p0[4]=2; p0[5]=0;
        System.arraycopy(zBytes,0,p0,6,mid);
        byte[] p1=new byte[6+(zBytes.length-mid)];
        p1[0]=0x61; p1[1]=9; p1[2]=1; p1[3]=0; p1[4]=2; p1[5]=0;
        System.arraycopy(zBytes,mid,p1,6,zBytes.length-mid);
        NavPacket.BleChunkAssembler asm=new NavPacket.BleChunkAssembler();
        require(asm.push(p1)==null && asm.percent()==50);
        byte[] joined=asm.push(p0);
        require(joined!=null && java.util.Arrays.equals(joined,zBytes));
        try{
            int[] argb=NavPacket.decodeZlibRgb565ToArgb(joined,4);
            require(argb[0]==0xffff0000 && argb[1]==0xff00ff00 && argb[2]==0xff0000ff && argb[3]==0xffffffff);
        }catch(Exception ex){throw new RuntimeException(ex);}

        // 2-way active ESP32 screen sync over TAPS [0x52, view]
        for(int v=0;v<=5;v++){
            require(NavPacket.decodeViewSync(new byte[]{0x52,(byte)v})==v);
        }
        require(NavPacket.decodeViewSync(new byte[]{0x52,6})==-1);
        require(NavPacket.decodeViewSync(new byte[]{0x52,(byte)255})==-1);
        require(NavPacket.decodeViewSync(new byte[]{0x51,2})==-1);
        require(NavPacket.decodeViewSync(new byte[]{0x52})==-1);
        require(NavPacket.decodeViewSync(new byte[]{0x52,2,0})==-1);
        require(NavPacket.decodeViewSync(null)==-1);
        System.out.println("WayDial upstream navigation wire tests PASS");
    }
}
