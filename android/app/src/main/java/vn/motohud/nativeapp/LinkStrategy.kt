package vn.motohud.nativeapp

internal enum class LinkStrategy(val title:String,val timeout:Long){
    DIRECT("Kết nối trực tiếp",16000L),
    COMPAT("Tương thích BLE 1M",20000L),
    AUTO("Chờ Android tự kết nối",30000L);
    companion object{
        fun forAttempt(attempt:Int)=when(attempt){1->DIRECT;2->COMPAT;else->AUTO}
    }
}
