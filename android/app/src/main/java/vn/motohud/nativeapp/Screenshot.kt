package vn.motohud.nativeapp

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

data class ScreenPixels(val width:Int,val height:Int,val argb:IntArray)

object ScreenshotWire {
    private fun buf(n:Int)=ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)
    fun start(id:Int,limit:Int)=Wire.frame(13,buf(5).apply{
        put(1);putShort(id.toShort());putShort(limit.coerceIn(20,244).toShort())
    }.array())
    fun stop(id:Int)=Wire.frame(13,buf(3).apply{put(2);putShort(id.toShort())}.array())
    fun unpack(w:Int,h:Int,bytes:ByteArray):ScreenPixels {
        require((w==172&&h==320)||(w==320&&h==172)){"Kich thuoc anh khong dung"}
        val out=IntArray(w*h)
        var i=0;var j=0
        fun pixel():Int{
            require(i+2<=bytes.size){"Anh thieu pixel"}
            val p=(bytes[i++].toInt() and 255) or ((bytes[i++].toInt() and 255) shl 8)
            val r=(p shr 11) and 31;val g=(p shr 5) and 63;val b=p and 31
            return 0xff000000.toInt() or (((r shl 3) or (r shr 2)) shl 16) or
                (((g shl 2) or (g shr 4)) shl 8) or ((b shl 3) or (b shr 2))
        }
        while(i<bytes.size){
            val t=bytes[i++].toInt() and 255
            val n=(t and 127)+1
            require(j+n<=out.size){"Anh vuot kich thuoc"}
            if(t and 128!=0){val v=pixel();out.fill(v,j,j+n);j+=n}
            else repeat(n){out[j++]=pixel()}
        }
        require(j==out.size){"Anh chua day du"}
        return ScreenPixels(w,h,out)
    }
}

// Assembles one read-at-a-time capture, validating identity, offsets and CRC.
class ScreenshotAssembler(private val id:Int){
    private var w=0;private var h=0
    private var received=0
    private var data:ByteArray?=null
    private var crc=0L
    val percent:Int get()=data?.let{received*100/it.size}?:0
    fun accept(p:ByteArray):ScreenPixels?{
        require(p.size>=6 && p[0]==77.toByte() && p[1]==72.toByte() && p[2]==1.toByte()){
            "Firmware ESP chưa hỗ trợ chụp ảnh v2.2"
        }
        val b=ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN)
        require((b.getShort(4).toInt() and 65535)==id){"Sai phiên chụp"}
        when(p[3].toInt()){
            0 -> require(data==null){"ESP mất ảnh đang truyền"}
            1 -> {
                require(p.size==18 && data==null){"Header ảnh không hợp lệ"}
                w=b.getShort(6).toInt() and 65535;h=b.getShort(8).toInt() and 65535
                val size=b.getInt(10)
                require((w==172&&h==320)||(w==320&&h==172)){"Kích thước ảnh không hợp lệ"}
                require(size in 1..(w*h*3)){"Dung lượng ảnh không hợp lệ"}
                crc=b.getInt(14).toLong() and 0xffffffffL
                data=ByteArray(size)
            }
            2 -> {
                val a=data?:error("Chưa nhận thông tin ảnh")
                require(p.size>10 && b.getInt(6)==received && received+p.size-10<=a.size){"Ảnh mất gói hoặc sai thứ tự"}
                p.copyInto(a,received,10);received+=p.size-10
                if(received==a.size){
                    require(CRC32().apply{update(a)}.value==crc){"Kiểm tra CRC ảnh thất bại"}
                    return ScreenshotWire.unpack(w,h,a)
                }
            }
            3 -> error("ESP32 không thể cấp bộ nhớ ảnh")
            else -> error("ESP32 kết thúc ảnh quá sớm")
        }
        return null
    }
}
