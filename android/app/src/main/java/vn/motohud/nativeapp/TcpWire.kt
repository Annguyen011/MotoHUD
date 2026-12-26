package vn.motohud.nativeapp

import java.io.InputStream
import java.io.OutputStream
import java.io.EOFException

internal object TcpWire {
    const val MAX=1536
    const val PORT=42424
    fun write(out:OutputStream,op:Int,body:ByteArray=ByteArray(0)){
        require(op in 1..255 && body.size<MAX)
        val n=body.size+1
        out.write(byteArrayOf(n.toByte(),(n shr 8).toByte(),op.toByte()))
        out.write(body);out.flush()
    }
    fun read(input:InputStream):ByteArray{
        val lo=input.read();val hi=input.read()
        if(lo<0 || hi<0)throw EOFException("ESP đã đóng TCP")
        val n=lo or (hi shl 8)
        require(n in 1..MAX){"Gói TCP không hợp lệ"}
        val data=ByteArray(n)
        var offset=0
        while(offset<n){
            val count=input.read(data,offset,n-offset)
            if(count<=0)throw EOFException("Gói TCP bị ngắt")
            offset+=count
        }
        return data
    }
    fun exchange(input:InputStream,out:OutputStream,op:Int,body:ByteArray=ByteArray(0)):ByteArray{
        write(out,op,body)
        val reply=read(input)
        require((reply[0].toInt() and 255)==(op or 0x80)){"ESP từ chối gói TCP"}
        return reply.copyOfRange(1,reply.size)
    }
}
