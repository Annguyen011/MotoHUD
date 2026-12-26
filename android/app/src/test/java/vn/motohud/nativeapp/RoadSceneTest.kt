package vn.motohud.nativeapp

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RoadSceneTest {
    @Test fun clipAndReject(){
        assertEquals(RoadEdge(-1200,0,1200,0,2),clipRoad(-1600.0,0.0,1600.0,0.0,2))
        assertNull(clipRoad(-1600.0,1500.0,1600.0,1500.0,2))
    }
    @Test fun dedupAndLimit(){
        val a=RoadEdge(0,0,100,10,2)
        val b=RoadEdge(100,10,0,0,2)
        assertEquals(1,selectRoads(listOf(a,b),48).size)
        assertEquals(0,RoadSceneWire.segmentLimit(20))
        assertTrue(14+9*RoadSceneWire.segmentLimit(244)<=244)
    }
    @Test fun simplifyPreservesCorner(){
        val pts=listOf(LocalPoint(0.0,0.0),LocalPoint(10.0,0.5),LocalPoint(20.0,0.0),LocalPoint(20.0,20.0))
        assertEquals(listOf(pts[0],pts[2],pts[3]),simplifyRoad(pts))
    }
    @Test fun reservesRoadsFarAhead(){
        val near=(0 until 100).map{RoadEdge(-30-it,0,30+it,0,1)}
        val mid=RoadEdge(-100,400,100,400,2)
        val far=RoadEdge(-100,850,100,850,2)
        val selected=selectRoads(near+listOf(mid,far),24,0.0)
        assertTrue(selected.contains(mid));assertTrue(selected.contains(far))
        assertTrue(selected.size<=24)
        val bytes=RoadSceneWire.encode(Geo(0.0,0.0),listOf(far))
        assertEquals(850,ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getShort(16).toInt())
    }
    @Test fun packet(){
        val a=RoadEdge(-20,10,100,200,2)
        val packet=RoadSceneWire.encode(Geo(0.0,0.0),listOf(a))
        assertEquals(23,packet.size)
        assertArrayEquals(byteArrayOf(0xAA.toByte(),0x55,12,18,0),packet.copyOfRange(0,5))
        val b=ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0,b.getInt(5));assertEquals(0,b.getInt(9))
        assertEquals(1,packet[13].toInt())
        assertEquals(-20,b.getShort(14).toInt());assertEquals(200,b.getShort(20).toInt())
        assertEquals(2,packet[22].toInt())
    }
}
