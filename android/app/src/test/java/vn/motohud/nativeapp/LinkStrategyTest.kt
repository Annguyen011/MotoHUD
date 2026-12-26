package vn.motohud.nativeapp
import org.junit.Assert.*
import org.junit.Test

class LinkStrategyTest {
    @Test fun boundedDirectAttempts(){
        val steps=(1..3).map{LinkStrategy.forAttempt(it)}
        assertEquals(listOf(LinkStrategy.COMPAT,LinkStrategy.DIRECT,LinkStrategy.FINAL),steps)
        assertTrue(steps.first().explicit1M)
        assertFalse(steps[1].explicit1M)
        assertTrue(steps.all{it.timeout in 10000L..30000L})
        assertTrue(runCatching{LinkStrategy.forAttempt(4)}.isFailure)
    }
    @Test fun freshObservationOnly(){
        assertTrue(LinkStrategy.fresh(0))
        assertTrue(LinkStrategy.fresh(LinkStrategy.SCAN_SETTLE_MS))
        assertTrue(LinkStrategy.fresh(5000))
        assertFalse(LinkStrategy.fresh(5001))
        assertFalse(LinkStrategy.fresh(-1))
    }
    @Test fun closeBeforeRetry(){
        assertTrue(LinkStrategy.retryDelay(1)>=LinkStrategy.CLOSE_SETTLE_MS)
        assertTrue(LinkStrategy.retryDelay(2)>LinkStrategy.retryDelay(1))
        assertTrue(runCatching{LinkStrategy.retryDelay(3)}.isFailure)
    }
}
