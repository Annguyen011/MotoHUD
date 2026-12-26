package vn.motohud.nativeapp
import org.junit.Assert.*
import org.junit.Test

class LinkStrategyTest {
    @Test fun boundedDistinctAttempts(){
        val steps=(1..3).map{LinkStrategy.forAttempt(it)}
        assertEquals(listOf(LinkStrategy.DIRECT,LinkStrategy.COMPAT,LinkStrategy.AUTO),steps)
        assertEquals(3,steps.toSet().size)
        assertTrue(steps.all{it.timeout in 10000L..30000L})
    }
}
