package vn.motohud.nativeapp

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class DenseMapTest {
    @Test fun actualRouteAroundCorner() {
        val start=Geo(0.0,0.0)
        val points=listOf(start,Geo(.001,0.0),Geo(.001,.009))
        val route=Route(points,emptyList(),1100.0,100.0)
        val targets=routeLookahead(start,route,0.0)
        assertTrue(targets.last().x>700)
        val cornerRoad=RoadEdge(800,110,1000,110,2)
        val irrelevant=(1..100).map{RoadEdge(-it*8,-300,-it*8,300,1)}
        assertTrue(selectRoads(irrelevant+cornerRoad,25,0.0,targets).contains(cornerRoad))
        assertTrue(roadTileKeys(start,0.0,targets).size<=12)
    }
    @Test fun wifiCapacityAndBleCompatibility(){
        val edges=(1..160).map{RoadEdge(it,0,it,100,1)}
        assertEquals(25,TransferPolicy.roadLimit(244))
        assertEquals(160,TransferPolicy.roadLimit(1454))
        val frame=RoadSceneWire.encode(Geo(0.0,0.0),edges)
        assertEquals(1454,frame.size)
        assertEquals(160,frame[13].toInt() and 255)
        val out=ByteArrayOutputStream()
        TcpWire.write(out,2,frame)
        assertArrayEquals(byteArrayOf(2)+frame,TcpWire.read(ByteArrayInputStream(out.toByteArray())))
        assertTrue(runCatching{TcpWire.write(out,2,ByteArray(TcpWire.MAX))}.isFailure)
    }
}
