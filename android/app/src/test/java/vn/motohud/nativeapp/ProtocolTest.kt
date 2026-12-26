package vn.motohud.nativeapp
import org.junit.Test
import org.junit.Assert.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
class ProtocolTest {
    @Test fun posMatchesFirmware() {
        val p=Wire.pos(Geo(10.771859,106.698163),40,250)
        assertArrayEquals(byteArrayOf(0xAA.toByte(),0x55,2,12,0),p.copyOfRange(0,5))
        val b=ByteBuffer.wrap(p,5,12).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(107718590,b.int);assertEquals(1066981630,b.int)
        assertEquals(40,b.get().toInt());assertEquals(250,b.short.toInt());assertEquals(0,b.get().toInt())
    }
    @Test fun navAndUtf8() {
        val p=Wire.nav(600,1,"Đường Huỳnh Lâm ".repeat(10))
        val b=ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(3,p[2].toInt());assertEquals(600,b.getShort(5).toInt())
        assertEquals(1,p[7].toInt())
        assertTrue(p[8].toInt()<=63)
        val text=p.copyOfRange(9,p.size).toString(Charsets.UTF_8)
        assertFalse(text.contains('�'));assertEquals(p[8].toInt(),p.size-9)
    }
    @Test fun routeDeltasRoundTrip() {
        val points=listOf(Geo(10.1234567,106.7654321),Geo(10.1234744,106.7654399),Geo(10.1234826,106.7654612),Geo(10.1235001,106.7654999))
        val p=Wire.route(points);val b=ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1,p[2].toInt());assertEquals(13,p[5].toInt());assertEquals(points.size,b.getShort(6).toInt())
        var lat=b.getInt(8);var lon=b.getInt(12)
        for(i in 1 until points.size) {
            lat+=b.getShort(16+(i-1)*4)*100;lon+=b.getShort(18+(i-1)*4)*100
            assertEquals(points[i].lat,lat/1e7,0.000006)
            assertEquals(points[i].lon,lon/1e7,0.000006)
        }
    }
    @Test fun routeMatchingAndManeuver() {
        val a=Geo(10.0,106.0);val b=Geo(10.0,106.001);val c=Geo(10.001,106.001)
        val l=metersBetween(a,b);val full=l+metersBetween(b,c)
        val r=Route(listOf(a,b,c),listOf(Step(b,"Test",1,l),Step(c,"",7,full)),full,100.0)
        val m=matchRoute(r,Geo(10.0,106.0005))
        assertEquals(0,m.segment);assertEquals(l/2,m.along,1.0);assertEquals(1,nextStep(r,m.along).maneuver)
    }
    @Test fun control() { assertArrayEquals(byteArrayOf(0xAA.toByte(),0x55,11,1,0,0),Wire.control(0)) }
}
