package vn.motohud.nativeapp

internal enum class LinkStrategy(val title:String,val timeout:Long,val explicit1M:Boolean){
    COMPAT("BLE trực tiếp · 1M",18000L,true),
    DIRECT("BLE trực tiếp · Android",20000L,false),
    FINAL("BLE trực tiếp · 1M lần cuối",24000L,true);
    companion object{
        const val SCAN_SETTLE_MS=800L
        const val CLOSE_SETTLE_MS=3000L
        private const val MAX_ADV_AGE_MS=5000L
        fun fresh(ageMs:Long)=ageMs in 0..MAX_ADV_AGE_MS
        fun forAttempt(attempt:Int)=when(attempt){1->COMPAT;2->DIRECT;3->FINAL;else->error("Retry limit")}
        fun retryDelay(failedAttempt:Int)=when(failedAttempt){1->CLOSE_SETTLE_MS;2->5000L;else->error("Retry limit")}
    }
}
