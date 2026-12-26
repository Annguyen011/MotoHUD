package vn.motohud.nativeapp

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

class ScreenshotTest {
    private fun packet(kind:Int,id:Int,payload:ByteArray)=ByteBuffer.allocate(6+payload.size)
        .order(ByteOrder.LITTLE_ENDIAN).put(77).put(72).put(1).put(kind.toByte()).putShort(id.toShort()).put(payload).array()
    @Test fun colorsAndBounds(){
        val n=172*320
        val a=ByteArray(n/128*3+3)
        var k=0;var left=n
        while(left>0){
            val take=minOf(left,128)
            a[k++]=(0x80 or (take-1)).toByte();a[k++]=0;a[k++]=0xF8.toByte()
            left-=take
        }
        val data=a.copyOf(k)
        val p=ScreenshotWire.unpack(172,320,data)
        assertEquals(n,p.argb.size);assertTrue(p.argb.all{it==0xffff0000.toInt()})
        val id=8;val s=ScreenshotAssembler(id)
        val meta=ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putShort(172).putShort(320)
            .putInt(data.size).putInt(CRC32().apply{update(data)}.value.toInt()).array()
        assertNull(s.accept(packet(0,id,byteArrayOf())))
        assertNull(s.accept(packet(1,id,meta)))
        var i=0;var result:ScreenPixels?=null
        while(i<data.size){
            val end=minOf(data.size,i+10)
            result=s.accept(packet(2,id,ByteBuffer.allocate(4+end-i).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(i).put(data,i,end-i).array()))
            i=end
        }
        assertEquals(100,s.percent);assertArrayEquals(p.argb,result!!.argb)
    }
    @Test(expected=IllegalArgumentException::class)
    fun invalidDimensions(){ScreenshotWire.unpack(2,2,byteArrayOf(0x83.toByte(),0,0))}
    @Test(expected=IllegalArgumentException::class)
    fun wrongId(){ScreenshotAssembler(3).accept(packet(0,4,byteArrayOf()))}
    @Test(expected=IllegalArgumentException::class)
    fun truncated(){ScreenshotWire.unpack(172,320,byteArrayOf(0xff.toByte(),0,0))}
    @Test(expected=IllegalArgumentException::class)
    fun badOffset(){
        val s=ScreenshotAssembler(3)
        val meta=ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putShort(172).putShort(320).putInt(10).putInt(0).array()
        s.accept(packet(1,3,meta))
        s.accept(packet(2,3,ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN).putInt(1).put(0).array()))
    }
}
