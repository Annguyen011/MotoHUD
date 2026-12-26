package vn.motohud.nativeapp

import android.content.Context

/** Select a single transport; never send navigation concurrently on BLE and Wi-Fi. */
internal class LinkHub(context:Context,private val update:(String,Boolean)->Unit,private val fallbackAllowed:()->Boolean){
    private enum class Mode{BLE,WIFI}
    private var mode=Mode.BLE
    private var auto=true
    private var selected=false
    private var foreground=true
    private val wifi=WifiLink(context){message,state->if(mode==Mode.WIFI)update(message,state)}
    private val bluetooth=BleLink(context){message,state->onBleState(message,state)}
    private fun onBleState(message:String,state:Boolean){
        if(mode!=Mode.BLE)return
        if(!state && selected && auto && foreground && !bluetooth.active &&
            (message.contains("mã 201") || message.contains("Hết thời gian") || message.contains("GATT lỗi") || message.contains("Không thể ghi BLE") || message.contains("không tìm thấy",ignoreCase=true) || message.contains("Không tìm thấy"))){
            selected=false
            if(fallbackAllowed()){connectWifi();return}
            update("$message • chọn Wi-Fi dự phòng",false)
            return
        }
        update(message,state)
    }
    val isWifi get()=mode==Mode.WIFI
    val ready get()=if(isWifi)wifi.ready else bluetooth.ready
    val active get()=if(isWifi)wifi.active else bluetooth.active
    val capturing get()=if(isWifi)wifi.capturing else bluetooth.capturing
    val maxFrameBytes get()=if(isWifi)wifi.maxFrameBytes else bluetooth.maxFrameBytes
    val lastAddress get()=bluetooth.lastAddress
    fun setAuto(value:Boolean){auto=value}
    fun diagnostics()=bluetooth.diagnostics()+"\n\nWi-Fi:\n"+wifi.diagnostics()
    fun scanDevices(results:(List<BleCandidate>)->Unit,finished:(String)->Unit){
        wifi.close(false);mode=Mode.BLE;selected=false
        bluetooth.scanDevices(results,finished)
    }
    fun cancelPickerScan(){bluetooth.cancelPickerScan()}
    fun connect(address:String?=null){
        wifi.close(false);mode=Mode.BLE;selected=true;bluetooth.connect(address)
    }
    fun connectWifi(manual:Boolean=false){
        selected=false
        mode=Mode.WIFI;bluetooth.disconnect(false);wifi.connect(manual)
    }
    fun send(frame:ByteArray){if(isWifi)wifi.send(frame)else bluetooth.send(frame)}
    fun stopNavigation(){if(isWifi)wifi.stopNavigation()else bluetooth.stopNavigation()}
    fun capture(progress:(Int)->Unit,done:(Result<ScreenPixels>)->Unit){
        if(isWifi)wifi.capture(progress,done)else bluetooth.capture(progress,done)
    }
    fun cancelCapture(){if(isWifi)wifi.cancelCapture()else bluetooth.cancelCapture()}
    fun setForeground(value:Boolean){foreground=value;bluetooth.setForeground(value)}
    fun disconnect(notify:Boolean=true){
        selected=false;bluetooth.disconnect(false);wifi.close(false)
        if(notify)update("Chưa kết nối",false)
    }
    fun dispose(){disconnect(false);wifi.dispose()}
}
