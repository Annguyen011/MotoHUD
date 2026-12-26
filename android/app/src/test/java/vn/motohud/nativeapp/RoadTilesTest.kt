package vn.motohud.nativeapp

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class RoadTilesTest {
    // Tiny real MVT format fixture: transportation/class=primary,
    // MoveTo(2048,2048), LineTo(3072,2048). Not production map data.
    private fun v(x:Int):ByteArray{
        var a=x.toLong() and 0xffffffffL
        val b=ByteArrayOutputStream()
        while(a>=128){b.write(((a and 127) or 128).toInt());a=a ushr 7}
        b.write(a.toInt());return b.toByteArray()
    }
    private fun field(id:Int,b:ByteArray)=v(id*8+2)+v(b.size)+b
    private fun scalar(id:Int,x:Int)=v(id*8)+v(x)
    private fun text(id:Int,s:String)=field(id,s.toByteArray())
    private fun packed(vararg a:Int)=a.fold(byteArrayOf()){buf,x->buf+v(x)}
    @Test fun decodesCoordinatesAndRoadClass(){
        val f=field(2,packed(0,0))+scalar(3,2)+field(4,packed(9,4096,4096,10,2048,0))
        val layer=text(1,"transportation")+field(2,f)+text(3,"class")+field(4,text(1,"primary"))+
            scalar(5,4096)+scalar(15,2)
        val roads=MvtRoadDecoder.decode(field(3,layer),RoadTile(2,3,2))
        assertEquals(1,roads.size)
        assertEquals(2,roads.first().kind)
        val a=roads.first().points[0];val b=roads.first().points[1]
        assertEquals(135.0,a.lon,0.000001)
        assertEquals(157.5,b.lon,0.000001)
        assertEquals(a.lat,b.lat,0.000001);assertTrue(a.lat<0)
    }
    @Test fun skipsNonRoadLayer(){
        assertTrue(MvtRoadDecoder.decode(field(3,text(1,"water")),RoadTile(14,1,1)).isEmpty())
    }
    @Test fun boundedMalformedInput(){
        assertTrue(runCatching{MvtRoadDecoder.decode(byteArrayOf(26,127),RoadTile(14,1,1))}.isFailure)
    }
    @Test fun tileSelectionIsBounded(){
        for(p in listOf(Geo(16.0,108.2),Geo(0.0,179.999),Geo(80.0,-170.0))){
            val tiles=roadTileKeys(p,90.0)
            assertTrue(tiles.isNotEmpty() && tiles.size<=9)
            assertEquals(tiles.size,tiles.distinct().size)
            assertTrue(tiles.all{it.x in 0 until (1 shl it.z) && it.y in 0 until (1 shl it.z)})
        }
    }
}
