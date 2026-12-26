package vn.motohud.nativeapp

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.*
import java.util.UUID
import java.util.ArrayDeque

data class BleCandidate(val name:String,val address:String,val rssi:Int,val nav:Boolean)

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
class BleLink(private val context:Context,private val update:(String,Boolean)->Unit) {
    companion object {
        val SERVICE:UUID=UUID.fromString("5a7e1000-2b2f-4f66-9f9a-5c0f8e1a2b3c")
        val CHAR:UUID=UUID.fromString("5a7e1001-2b2f-4f66-9f9a-5c0f8e1a2b3c")
    }
    private val main=Handler(Looper.getMainLooper())
    private val adapter get()=(context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    private var scanner:BluetoothLeScanner?=null
    private var scanCallback:ScanCallback?=null
    private var gatt:BluetoothGatt?=null
    private var characteristic:BluetoothGattCharacteristic?=null
    private val mtuSession=MtuSession()
    private val mtu get()=mtuSession.value
    private var verified=false
    private var probing=false
    private var nextAttAt=0L
    private var busyAttempts=0
    private val pumpTask=Runnable{pump()}
    private var pendingCharacteristic:BluetoothGattCharacteristic?=null
    val maxFrameBytes get()=mtuSession.frameBytes
    private var scanning=false
    private var pickerScanning=false
    private var foreground=true
    private var selectedAddress:String?=null
    private var closeUntil=0L
    private var lastAutoRecoverAt=0L
    private data class Advertisement(val device:BluetoothDevice,val rssi:Int,val seenAt:Long)
    private val advertisements=HashMap<String,Advertisement>()
    private var targetAdvertisement:Advertisement?=null
    private var connecting=false
    private var discovering=false
    private var generation=0
    private var attempts=0
    private var phaseTicket=0
    private var skipMtu=false
    private val history=ArrayDeque<String>()
    private fun record(message:String){
        val time=java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.US).format(java.util.Date())
        if(history.size>=80)history.removeFirst()
        history.addLast("$time  $message")
        android.util.Log.i("MotoHUD_BLE",message)
    }
    fun diagnostics():String=history.joinToString("\n").ifBlank{"Chưa kết nối lần nào"}
    private var target:BluetoothDevice?=null
    private val prefs=context.getSharedPreferences("motohud_ble",Context.MODE_PRIVATE)
    val lastAddress:String get()=prefs.getString("lastAddress","").orEmpty()
    private var pending=ArrayDeque<ByteArray>()
    private var current:ByteArray?=null
    private var offset=0
    private var awaiting=false
    private var ticket=0
    private var shotId=0
    private var shot:ScreenshotAssembler?=null
    private var shotDone:((Result<ScreenPixels>)->Unit)?=null
    private var shotProgress:((Int)->Unit)?=null
    private var shotStarted=0L
    private var shotReading=false
    private var reading=false
    private var cancelShot=false
    private var readsSinceNav=0
    val capturing get()=shot!=null
    val ready get()=characteristic!=null && verified
    val active get()=scanning || connecting || gatt!=null
    private fun status(s:String){record(s);update(s,ready)}

    // The picker uses fresh advertisements; retain their BluetoothDevice
    // identity for connection (important for Android address caching).
    fun scanDevices(results:(List<BleCandidate>)->Unit,finished:(String)->Unit){
        if(ready){finished("Đã kết nối");return}
        disconnect(false)
        val a=adapter
        if(a==null || !a.isEnabled){status("Hãy bật Bluetooth");finished("Hãy bật Bluetooth");return}
        val sc=a.bluetoothLeScanner
        if(sc==null){finished("Bluetooth scanner chưa sẵn sàng");return}
        advertisements.clear()
        val found=LinkedHashMap<String,BleCandidate>()
        val token=++generation
        var lastEmit=0L
        fun emit(){
            results(found.values.sortedWith(compareByDescending<BleCandidate>{it.nav}.thenByDescending{it.rssi}).take(40))
        }
        fun finish(message:String){
            if(token!=generation || !scanning)return
            stopScan();emit();status(message);finished(message)
        }
        val cb=object:ScanCallback(){
            override fun onScanResult(type:Int,r:ScanResult){main.post{
                if(token!=generation || !scanning || !r.isConnectable)return@post
                val observedAt=r.timestampNanos/1_000_000L
                if(!LinkStrategy.fresh(SystemClock.elapsedRealtime()-observedAt))return@post
                val address=r.device.address
                val name=r.scanRecord?.deviceName ?: runCatching{r.device.name}.getOrNull() ?: "Thiết bị BLE"
                val nav=name.contains("NAV-OSM",true)||name.contains("NAVMAP",true)||
                    r.scanRecord?.serviceUuids?.any{it.uuid==SERVICE}==true||address.equals(lastAddress,true)
                if(found.size>=100 && address !in found && !nav)return@post
                advertisements[address]=Advertisement(r.device,r.rssi,observedAt)
                found[address]=BleCandidate(name,address,r.rssi,nav)
                val now=SystemClock.elapsedRealtime()
                if(now-lastEmit>=400){lastEmit=now;emit()}
            }}
            override fun onScanFailed(errorCode:Int){main.post{
                finish(if(errorCode==6)"Android giới hạn tần suất quét • đợi 30 giây"else"Quét BLE lỗi $errorCode")
            }}
        }
        scanner=sc;scanCallback=cb;scanning=true;pickerScanning=true;status("Đang quét thiết bị BLE…")
        try{
            sc.startScan(null,ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).setLegacy(true).build(),cb)
        }catch(e:Exception){finish("Không thể quét BLE");return}
        main.postDelayed({finish(if(found.isEmpty())"Không thấy thiết bị BLE"else"Chọn thiết bị BLE")},10000)
    }
    fun cancelPickerScan(){
        // An asynchronously delivered dialog-dismiss must never cancel a
        // connection recovery scan that started after the picker was closed.
        if(pickerScanning){generation++;stopScan();status("Chưa kết nối")}
    }
    fun setForeground(value:Boolean){
        foreground=value
        if(!value && connecting)disconnect()
    }
    fun connect(address:String?=null) {
        disconnect(false)
        val a=adapter
        if(a==null || !a.isEnabled){status("Hãy bật Bluetooth");return}
        val chosen=(address?:lastAddress.takeIf{BluetoothAdapter.checkBluetoothAddress(it)})
            ?.uppercase(java.util.Locale.US)
        if(chosen==null || !BluetoothAdapter.checkBluetoothAddress(chosen)){
            status("Hãy quét và chọn ESP32");return
        }
        selectedAddress=chosen;attempts=0;skipMtu=false;connecting=true
        lastAutoRecoverAt=0L
        val token=++generation
        val observed=advertisements[chosen]
        advertisements.clear()
        status("Đã chọn ESP32 • $chosen")
        if(observed!=null && LinkStrategy.fresh(SystemClock.elapsedRealtime()-observed.seenAt)){
            target=observed.device;targetAdvertisement=observed
            record("Quảng bá trực tiếp từ danh sách • RSSI ${observed.rssi} dBm")
            scheduleAttempt(token,LinkStrategy.SCAN_SETTLE_MS)
        }else{
            // Never dial a MAC from Android's cache without a live advertisement.
            scanForTarget(token)
        }
    }

    private fun systemState(device:BluetoothDevice?):String{
        if(device==null)return "unknown"
        return runCatching{
            val manager=context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            when(manager.getConnectionState(device,BluetoothProfile.GATT)){
                BluetoothProfile.STATE_CONNECTED->"CONNECTED"
                BluetoothProfile.STATE_CONNECTING->"CONNECTING"
                BluetoothProfile.STATE_DISCONNECTING->"DISCONNECTING"
                else->"DISCONNECTED"
            }
        }.getOrDefault("unknown")
    }

    /** Reacquire a new advertisement before a retry, instead of hammering GATT
     * using the same stale device object. Only the explicitly selected MAC is
     * accepted; a different nearby NAV-OSM is not connected automatically. */
    private fun scanForTarget(token:Int){
        if(token!=generation || !connecting || !foreground)return
        val address=selectedAddress?:run{fail("Không có MAC đã chọn");return}
        val a=adapter
        if(a==null || !a.isEnabled){fail("Bluetooth đã tắt");return}
        stopScan()
        targetAdvertisement=null
        val sc=a.bluetoothLeScanner
        fun missing(message:String){
            if(token!=generation || !connecting)return
            record("$message • Android GATT=${systemState(target)}")
            fail("$message • hãy quét lại ESP32")
        }
        if(sc==null){missing("Scanner chưa sẵn sàng");return}
        val cb=object:ScanCallback(){
            override fun onScanResult(type:Int,r:ScanResult){main.post{
                if(token!=generation || !scanning || pickerScanning || !connecting || scanCallback!==this)return@post
                if(!r.isConnectable || !r.device.address.equals(address,true))return@post
                val observedAt=r.timestampNanos/1_000_000L
                if(!LinkStrategy.fresh(SystemClock.elapsedRealtime()-observedAt))return@post
                val observed=Advertisement(r.device,r.rssi,observedAt)
                target=r.device;targetAdvertisement=observed
                stopScan()
                status("ESP32 đang quảng bá • RSSI ${r.rssi} dBm")
                scheduleAttempt(token,LinkStrategy.SCAN_SETTLE_MS)
            }}
            override fun onScanFailed(errorCode:Int){main.post{
                if(token==generation&&scanning&&!pickerScanning&&scanCallback===this)
                    missing(if(errorCode==6)"Android giới hạn tần suất quét • đợi 30 giây"else"Quét lại lỗi $errorCode")
            }}
        }
        scanner=sc;scanCallback=cb;scanning=true;pickerScanning=false
        status("Kiểm tra quảng bá ESP32 • lần ${attempts+1}/3")
        try{
            sc.startScan(null,ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setLegacy(true).build(),cb)
        }catch(e:Exception){missing("Không thể quét lại");return}
        main.postDelayed({
            if(token==generation && scanning && !pickerScanning && scanCallback===cb)
                missing("Không thấy quảng bá mới trong 7 giây")
        },7000)
    }

    private fun stopScan(){
        val cb=scanCallback
        if(scanning && cb!=null)try{scanner?.stopScan(cb)}catch(_:Exception){}
        scanning=false;pickerScanning=false;scanner=null;scanCallback=null
    }
    private fun scheduleAttempt(token:Int,delay:Long){
        val wait=maxOf(delay,closeUntil-SystemClock.elapsedRealtime())
        main.postDelayed({
            if(token==generation && connecting && foreground && !ready && gatt==null)startAttempt(token)
        },wait)
    }
    private fun armPhase(name:String,timeout:Long){
        val phase=++phaseTicket
        val token=generation
        main.postDelayed({
            if(token==generation && phase==phaseTicket && connecting && gatt!=null && !ready){
                // Do not send writes while an unanswered MTU request might
                // still be active; reopen and use default MTU on next attempt.
                if(name=="MTU")skipMtu=true
                record("Timeout $name • Android GATT=${systemState(target)} • callback chưa hoàn tất")
                retry("Hết thời gian: $name")
            }
        },timeout)
    }
    private fun startAttempt(token:Int){
        if(token!=generation || !connecting || gatt!=null)return
        val observed=targetAdvertisement
        val age=observed?.let{SystemClock.elapsedRealtime()-it.seenAt}
        if(observed==null || age==null || !LinkStrategy.fresh(age)){
            scanForTarget(token)
            return
        }
        val device=observed.device
        targetAdvertisement=null // an advertisement authorizes only one attempt
        attempts++
        mtuSession.reset();discovering=false;verified=false;probing=false
        val strategy=LinkStrategy.forAttempt(attempts)
        status("${strategy.title} · $attempts/3")
        record("MAC=${device.address} • RSSI=${observed.rssi} dBm • ADV age=${age}ms • Android GATT=${systemState(device)}")
        try{
            // Direct LE initiation only, on the chosen PHY. autoConnect is a
            // background request, not a reliable deadline-based foreground retry.
            gatt=if(strategy.explicit1M)
                device.connectGatt(context,false,events,BluetoothDevice.TRANSPORT_LE,
                    BluetoothDevice.PHY_LE_1M_MASK,main)
            else device.connectGatt(context,false,events,BluetoothDevice.TRANSPORT_LE)
            record("connectGatt returned ${if(gatt==null)"null"else"client"}")
            if(gatt==null){retry("GATT trả về null");return}
        }catch(e:Exception){retry("GATT: ${e.message}");return}
        armPhase("GATT",strategy.timeout)
    }
    private fun closeGatt(){
        phaseTicket++;ticket++;awaiting=false;pending.clear();current=null;offset=0
        characteristic=null;pendingCharacteristic=null;discovering=false
        verified=false;probing=false;busyAttempts=0;nextAttAt=0L
        main.removeCallbacks(pumpTask)
        reading=false;shotReading=false
        if(shot!=null)finishShot(Result.failure(IllegalStateException("BLE đã ngắt")),false)
        val old=gatt;gatt=null
        if(old!=null){
            // Release the app's GATT client even when Android never supplied
            // a connection callback. Do not leave an old client alive while
            // a new scan/connection is underway. Late callbacks are ignored.
            try{old.disconnect()}catch(e:Exception){record("GATT disconnect: ${e.javaClass.simpleName}")}
            try{old.close();record("GATT client đã đóng")}catch(e:Exception){record("GATT close: ${e.javaClass.simpleName}")}
            closeUntil=SystemClock.elapsedRealtime()+LinkStrategy.CLOSE_SETTLE_MS
        }
    }
    private fun retry(reason:String){
        if(!connecting || attempts>=3 || target==null || !foreground){
            fail("$reason • giữ dòng trạng thái để xem nhật ký")
            return
        }
        closeGatt()
        val token=generation
        val delay=LinkStrategy.retryDelay(attempts)
        status("$reason • thử lại sau ${delay/1000} giây")
        main.postDelayed({
            if(token==generation && connecting && foreground && gatt==null)
                scanForTarget(token)
        },delay)
    }
    private fun discover(g:BluetoothGatt) {
        if(g!==gatt || discovering)return
        discovering=true
        val ok=try{g.discoverServices()}catch(_:Exception){false}
        if(!ok)retry("Không thể đọc dịch vụ BLE")
    }
    private val events=object:BluetoothGattCallback() {
        override fun onConnectionStateChange(g:BluetoothGatt,status:Int,newState:Int) { main.post {
            if(g!==gatt) return@post
            record("GATT callback: status=$status state=$newState attempt=$attempts")
            if(status!=BluetoothGatt.GATT_SUCCESS || newState==BluetoothProfile.STATE_DISCONNECTED) {
                if(connecting && !ready)retry("GATT lỗi $status")else lostLink("ESP32 đã ngắt ($status)")
                return@post
            }
            if(newState==BluetoothProfile.STATE_CONNECTED && connecting && !discovering && !ready){
                discovering=false;armPhase("dịch vụ BLE",12000)
                this@BleLink.status("GATT OK • đang đọc dịch vụ")
                main.postDelayed({if(g===gatt && !discovering) discover(g)},500)
            }
        } }
        override fun onMtuChanged(g:BluetoothGatt,value:Int,status:Int) { main.post {
            if(g!==gatt)return@post
            record("MTU callback: status=$status value=$value")
            mtuSession.onResult(value,status==BluetoothGatt.GATT_SUCCESS)
            // A callback may precede discovery; retain it, never clear it on
            // service discovery. Only a request actually in flight completes here.
            if(mtuSession.requested && pendingCharacteristic!=null && !probing)beginProbe(g)
        } }
        override fun onServicesDiscovered(g:BluetoothGatt,status:Int) { main.post {
            if(g!==gatt || !connecting || pendingCharacteristic!=null || probing || ready)return@post
            val c=g.getService(SERVICE)?.getCharacteristic(CHAR)
            record("Services callback: status=$status nav=${c!=null}")
            if(status!=BluetoothGatt.GATT_SUCCESS || c==null) {retry("Dịch vụ BLE lỗi $status");return@post}
            if(c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE==0) {
                fail("ESP32 không hỗ trợ ghi có phản hồi");return@post
            }
            // Give the stack time to finish service discovery and deliver
            // unsolicited MTU. In the reported trace MTU 247 is already valid.
            pendingCharacteristic=c
            armPhase("chuẩn bị truyền",12000)
            this@BleLink.status("Dịch vụ OK • chuẩn bị kiểm tra ghi BLE")
            main.postDelayed({
                if(g!==gatt || !connecting || pendingCharacteristic==null || probing)return@postDelayed
                if(!mtuSession.tryRequest(skipMtu)){
                    record(if(mtuSession.observed)"Dùng MTU đã xác nhận $mtu • không yêu cầu lại"else"Không yêu cầu MTU lại; dùng $mtu")
                    beginProbe(g)
                }else{
                    armPhase("MTU",5500)
                    record("Yêu cầu MTU một lần")
                    val asked=try{g.requestMtu(247)}catch(_:Exception){false}
                    if(!asked){record("MTU request không được nhận");beginProbe(g)}
                }
            },400)
        } }
        // Android 13+ supplies a stable ByteArray; older Android uses c.value.
        override fun onCharacteristicRead(g:BluetoothGatt,c:BluetoothGattCharacteristic,value:ByteArray,status:Int){
            handleShotRead(g,c.uuid,value.copyOf(),status)
        }
        override fun onCharacteristicRead(g:BluetoothGatt,c:BluetoothGattCharacteristic,status:Int){
            handleShotRead(g,c.uuid,c.value?.copyOf()?:ByteArray(0),status)
        }
        override fun onCharacteristicWrite(g:BluetoothGatt,c:BluetoothGattCharacteristic,status:Int) { main.post {
            if(g!==gatt || c.uuid!=CHAR || !awaiting)return@post
            awaiting=false;ticket++
            if(status!=BluetoothGatt.GATT_SUCCESS){transferFailed("Ghi BLE callback lỗi $status");return@post}
            deferAtt(TransferPolicy.WRITE_GAP_MS)
            if(probing){
                record("GATT probe: ghi đồng hồ OK")
                finishReady(g)
            }else{
                val f=current
                if(f!=null && offset==f.size){
                    val type=f[2].toInt() and 255
                    if(type==12 || type==11)record("TX OK • type=$type • ${f.size} byte")
                }
                pump()
            }
        } }
    }
    private fun beginProbe(g:BluetoothGatt){
        if(g!==gatt || !connecting || probing)return
        val c=pendingCharacteristic?:return
        pendingCharacteristic=null;characteristic=c
        probing=true;verified=false;current=Wire.clock();offset=0;busyAttempts=0
        armPhase("ghi thử",13000)
        status("Kiểm tra ESP32 • MTU $mtu")
        deferAtt(TransferPolicy.START_GRACE_MS)
        pump()
    }
    private fun finishReady(g:BluetoothGatt){
        if(g!==gatt || !probing)return
        phaseTicket++;probing=false;verified=true;connecting=false
        current=null;offset=0;busyAttempts=0
        // Acknowledged probe confirms the write path before navigation.
        deferAtt(250)
        prefs.edit().putString("lastAddress",g.device.address).apply()
        val name=runCatching{g.device.name}.getOrNull() ?: "ESP32"
        status("Đã kết nối $name • MTU $mtu");pump()
    }
    fun capture(progress:(Int)->Unit,done:(Result<ScreenPixels>)->Unit){
        if(!ready || shot!=null){done(Result.failure(IllegalStateException("Cần kết nối BLE, chỉ chụp một ảnh mỗi lần")));return}
        val c=characteristic?:return
        if(c.properties and BluetoothGattCharacteristic.PROPERTY_READ==0){
            done(Result.failure(IllegalStateException("ESP không hỗ trợ đọc ảnh")));return
        }
        shotId=(shotId+1) and 65535
        shot=ScreenshotAssembler(shotId);shotDone=done;shotProgress=progress
        shotStarted=SystemClock.elapsedRealtime();shotReading=false;cancelShot=false;readsSinceNav=0
        pending.addFirst(ScreenshotWire.start(shotId,maxFrameBytes));progress(0);pump()
    }
    fun cancelCapture(){
        if(shot==null)return
        cancelShot=true
        if(!reading && !awaiting)pump()
    }
    private fun finishShot(result:Result<ScreenPixels>,sendCancel:Boolean=true){
        val done=shotDone
        shot=null;shotDone=null;shotProgress=null;shotReading=false;reading=false;cancelShot=false
        if(sendCancel && ready){
            pending.removeIf{it[2].toInt()==13}
            pending.addFirst(ScreenshotWire.stop(shotId))
        }
        done?.invoke(result)
    }
    private fun readShot(g:BluetoothGatt,c:BluetoothGattCharacteristic){
        if(SystemClock.elapsedRealtime()-shotStarted>180000){
            finishShot(Result.failure(IllegalStateException("Chụp ảnh hết thời gian")),true);pump();return
        }
        reading=true;val t=++ticket
        val ok=try{g.readCharacteristic(c)}catch(_:Exception){false}
        if(!ok){reading=false;finishShot(Result.failure(IllegalStateException("Không đọc được ảnh ESP")));pump();return}
        main.postDelayed({if(g===gatt && reading && ticket==t){
            finishShot(Result.failure(IllegalStateException("ESP không phản hồi ảnh")),false)
            fail("BLE hết thời gian đọc")
        }},6000)
    }
    private fun handleShotRead(g:BluetoothGatt,uuid:UUID,value:ByteArray,status:Int){
        main.post{
            if(g!==gatt || uuid!=CHAR || !reading)return@post
            reading=false;ticket++;deferAtt(20)
            if(cancelShot){finishShot(Result.failure(IllegalStateException("Đã hủy chụp")));pump();return@post}
            val a=shot?:return@post
            if(status!=BluetoothGatt.GATT_SUCCESS){
                finishShot(Result.failure(IllegalStateException("Đọc ảnh GATT lỗi $status")));pump();return@post
            }
            try{
                val pixels=a.accept(value)
                if(pixels!=null){shotProgress?.invoke(100);finishShot(Result.success(pixels));pump();return@post}
                shotProgress?.invoke(a.percent)
                readsSinceNav++
                // Wait for UI capture without busy-looping the BLE stack.
                val wait=if(value.size>=4 && value[3]==0.toByte())130L else 20L
                deferAtt(wait);pump()
            }catch(e:Exception){finishShot(Result.failure(e));pump()}
        }
    }
    // Every write is serialized. Replace unsent frames of the same type (latest fix wins);
    // never discard bytes in the middle of a frame.
    fun send(frame:ByteArray) {
        if(!ready || frame.size<5)return
        pending.removeIf{it[2]==frame[2]}
        if(pending.size>=16){val old=pending.firstOrNull{it[2].toInt()!=13};if(old!=null)pending.remove(old)else return}
        pending.addLast(frame)
        pump()
    }
    fun stopNavigation() {
        // Preserve a queued capture request/finish, never cut a frame in two.
        pending.removeIf{it[2].toInt()!=13}
        send(Wire.control(0))
    }
    private fun deferAtt(delay:Long){
        nextAttAt=maxOf(nextAttAt,SystemClock.elapsedRealtime()+delay)
    }
    private fun transferFailed(message:String){
        if(connecting && !ready)retry(message)else lostLink(message)
    }
    private fun pump() {
        val g=gatt?:return
        val c=characteristic?:return
        if(awaiting || reading)return
        main.removeCallbacks(pumpTask)
        val wait=nextAttAt-SystemClock.elapsedRealtime()
        if(wait>0){main.postDelayed(pumpTask,wait);return}
        if(current==null || offset>=current!!.size){
            // A request becomes readable only after its final ATT write completes.
            if(current?.get(2)?.toInt()==13 && current?.get(5)?.toInt()==1 && shot!=null)
                shotReading=true
            current=null;offset=0
            if(cancelShot && shot!=null)finishShot(Result.failure(IllegalStateException("Đã hủy chụp")))
            // Interleave navigation frames between reading batches; keep GPS/HUD live.
            if(shotReading && (pending.isEmpty() || readsSinceNav<8)){
                readShot(g,c);return
            }
            readsSinceNav=0
            current=pending.pollFirst()
        }
        val f=current?:return
        val end=(offset+maxFrameBytes).coerceAtMost(f.size)
        val data=f.copyOfRange(offset,end)
        val type=if(c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE !=0)
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        awaiting=true
        val code=try {
            if(Build.VERSION.SDK_INT>=33)g.writeCharacteristic(c,data,type)
            else {c.writeType=type;c.value=data
                if(g.writeCharacteristic(c))BluetoothStatusCodes.SUCCESS else -1}
        }catch(e:Exception){record("Ghi BLE exception: ${e.javaClass.simpleName}");-2}
        if(code!=BluetoothStatusCodes.SUCCESS){
            awaiting=false
            val busy=code==BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY || code == -1
            val backoff=if(busy)TransferPolicy.busyDelay(++busyAttempts)else null
            record("GATT writeStart=$code type=${f[2].toInt() and 255} offset=$offset bytes=${data.size} retry=$busyAttempts")
            if(backoff!=null){
                deferAtt(backoff);pump()
            }else transferFailed("Không thể ghi BLE • mã $code")
            return
        }
        busyAttempts=0
        offset=end
        val t=++ticket
        main.postDelayed({if(awaiting && ticket==t)transferFailed("ESP32 không xác nhận gói BLE")},5000)
    }
    private fun lostLink(message:String){
        val address=selectedAddress?:lastAddress
        val now=SystemClock.elapsedRealtime()
        if(!foreground || !BluetoothAdapter.checkBluetoothAddress(address) ||
            (lastAutoRecoverAt!=0L && now-lastAutoRecoverAt<60000)){
            fail("$message • Quét BLE để kết nối lại");return
        }
        lastAutoRecoverAt=now
        stopScan();closeGatt();attempts=0
        selectedAddress=address;connecting=true
        val token=++generation
        status("$message • tự kết nối lại ESP đã chọn")
        main.postDelayed({
            if(token==generation && connecting && foreground)scanForTarget(token)
        },LinkStrategy.CLOSE_SETTLE_MS)
    }
    private fun fail(s:String){disconnect(false);status(s)}
    fun disconnect(notify:Boolean=true){
        generation++;connecting=false;stopScan();closeGatt();target=null;targetAdvertisement=null;selectedAddress=null
        if(notify)status("Chưa kết nối")
    }
}
