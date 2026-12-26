package vn.motohud.nativeapp
import org.junit.Assert.*
import org.junit.Test

class TransferPolicyTest {
    @Test fun earlyMtuBeforeServices(){
        val s=MtuSession()
        s.onResult(247,true)
        assertEquals(244,s.frameBytes)
        assertFalse(s.tryRequest(false))
        assertFalse(s.requested)
        // New GATT instance uses default until notified.
        s.reset()
        assertEquals(20,s.frameBytes)
        assertTrue(s.tryRequest(false))
        assertFalse(s.tryRequest(false))
        s.onResult(247,true)
        assertEquals(244,s.frameBytes)
        assertFalse(s.tryRequest(false))
    }
    @Test fun defaultAndError(){
        val s=MtuSession()
        s.onResult(517,false)
        assertEquals(23,s.value)
        assertFalse(s.tryRequest(true))
        s.onResult(23,true)
        assertFalse(s.tryRequest(false))
        s.reset();s.onResult(517,true)
        assertEquals(244,s.frameBytes)
    }
    @Test fun writeBudgetAndUnicode(){
        val edges=List(80){RoadEdge(-it,0,it+10,100,2)}
        val anchor=Geo(10.77,106.69)
        val points=List(56){Geo(anchor.lat+it*.00001,anchor.lon)}
        for(mtuBytes in 20..244){
            val n=TransferPolicy.roadLimit(mtuBytes)
            if(n>0)assertTrue(RoadSceneWire.encode(anchor,edges.take(n)).size<=mtuBytes)
            val street=String(Wire.utf("Đường Nguyễn Thị Minh Khai",TransferPolicy.driveStreetBytes(mtuBytes)),Charsets.UTF_8)
            val limit=TransferPolicy.drivePointLimit(mtuBytes,Wire.utf(street).size)
            val f=DriveWire.encode(anchor,30,10,2,99,street,points.take(limit),true,true)
            assertTrue("MTU payload=$mtuBytes frame=${f.size}",f.size<=TransferPolicy.driveBudget(mtuBytes))
        }
        assertEquals(25,TransferPolicy.roadLimit(244))
        assertEquals(0,TransferPolicy.roadLimit(20))
    }
    @Test fun busyRetryCapped(){
        val delays=(1..5).map{TransferPolicy.busyDelay(it)!!}
        assertTrue(delays.zipWithNext().all{(a,b)->a<b})
        assertNull(TransferPolicy.busyDelay(6))
        assertEquals(100L,TransferPolicy.WRITE_GAP_MS)
    }
}
