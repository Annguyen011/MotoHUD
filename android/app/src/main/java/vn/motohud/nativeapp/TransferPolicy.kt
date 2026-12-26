package vn.motohud.nativeapp

/** MTU belongs to a live GATT instance. The callback can arrive before service
 * discovery (including the default MTU). Never request it twice. */
internal class MtuSession {
    var value=23
        private set
    var observed=false
        private set
    var requested=false
        private set
    fun reset(){value=23;observed=false;requested=false}
    fun onResult(mtu:Int,success:Boolean){
        if(success && mtu in 23..517){value=mtu;observed=true}
    }
    fun tryRequest(skip:Boolean):Boolean{
        if(observed || requested || skip)return false
        requested=true
        return true
    }
    val frameBytes get()=(value-3).coerceIn(20,244)
}

internal object TransferPolicy {
    const val WRITE_GAP_MS=100L
    const val START_GRACE_MS=500L
    const val DEMO_TICK_MS=1000L
    /** API 33 busy return, or legacy boolean false: request not queued.
     * Retry the exact same bytes, with bounded backoff. */
    fun busyDelay(attempt:Int)=when(attempt){
        1->150L;2->300L;3->600L;4->1000L;5->1500L;else->null
    }
    // Preserve forward selection, but avoid fragmented large map scenes.
    fun roadLimit(maxFrame:Int)=((maxFrame-14)/9).coerceIn(0,160)
    // At default ATT MTU a drive frame needs two writes even without a path.
    // Larger MTU: use a single ATT write for the complete atomic drive frame.
    fun driveBudget(maxFrame:Int)=if(maxFrame<31)maxFrame*2 else maxFrame
    fun driveStreetBytes(maxFrame:Int)=(driveBudget(maxFrame)-23-8).coerceIn(0,63)
    fun drivePointLimit(maxFrame:Int,streetBytes:Int)=((driveBudget(maxFrame)-23-streetBytes)/4).coerceIn(2,56)
}
