package vn.motohud.nativeapp

import org.junit.Test
import org.junit.Assert.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

class DriveWireTest {
    private val a=Geo(10.0,106.0)
    private val b=Geo(10.001,106.0)
    private val c=Geo(10.001,106.001)
    private val d=Geo(10.002,106.001)
    private val points=listOf(a,b,c,d)
    private val r=Route(points,emptyList(),points.zipWithNext().sumOf{metersBetween(it.first,it.second)},60.0)
    @Test fun interpolatesAndPreservesArrivalTrail(){
        val mid=pointAtDistance(r,r.cumulative[1]/2)
        assertEquals(10.0005,mid.lat,0.000001)
        val end=Match(2,d,r.cumulative.last(),0.0)
        val path=driveWindow(r,end,48)
        assertTrue(path.size>=2)
        assertEquals(d.lat,path.last().lat,0.000001)
        assertEquals(d.lon,path.last().lon,0.000001)
        assertTrue(metersBetween(path.first(),path.last())>50)
    }
    @Test fun containsDistantUpcomingTurn(){
        val p1=Geo(10.0,106.0);val p2=Geo(10.009,106.0);val p3=Geo(10.009,106.004)
        val path=listOf(p1,p2,p3)
        val r=Route(path,emptyList(),path.zipWithNext().sumOf{metersBetween(it.first,it.second)},180.0)
        val window=driveWindow(r,Match(0,p1,0.0,0.0),39)
        assertTrue(window.any{metersBetween(it,p2)<1.5})
        assertTrue(metersBetween(window.first(),window.last())>1000)
    }
    @Test fun atomicFrameOffsets(){
        val p=DriveWire.encode(b,42,90,1,120,"Test",listOf(a,b,c),true,true)
        val bb=ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(14,p[2].toInt())
        assertEquals(p.size-5,bb.getShort(3).toInt())
        assertEquals(1,p[5].toInt())
        assertEquals(3,p[6].toInt())
        assertEquals(100010000,bb.getInt(7))
        assertEquals(1060000000,bb.getInt(11))
        assertEquals(42,p[15].toInt())
        assertEquals(90,bb.getShort(16).toInt())
        assertEquals(120,bb.getShort(18).toInt())
        assertEquals(1,p[20].toInt())
        assertEquals(4,p[21].toInt())
        assertEquals(3,p[22].toInt())
        assertEquals("Test",p.copyOfRange(23,27).toString(Charsets.UTF_8))
        assertEquals(-100,bb.getShort(27).toInt())
        assertEquals(0,bb.getShort(29).toInt())
        assertEquals(100,bb.getShort(37).toInt())
    }
    @Test fun idleDoesNotCarryOldRoute(){
        val p=DriveWire.encode(a,0,0,0,0,"",points,false,false)
        assertEquals(0,p[6].toInt())
        assertEquals(0,p[22].toInt())
        assertEquals(23,p.size)
    }
}
