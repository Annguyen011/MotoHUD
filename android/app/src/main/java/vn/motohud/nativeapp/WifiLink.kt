package vn.motohud.nativeapp

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.net.NetworkCapabilities
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.ArrayDeque

/** Local-only network request. Bind only the HUD socket, never the process;
 * MapLibre/route requests can keep using the phone's default Internet network. */
@SuppressLint("MissingPermission")
internal class WifiLink(private val context:Context,private val update:(String,Boolean)->Unit){
    private val main=Handler(Looper.getMainLooper())
    private val cm=context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val worker=Executors.newSingleThreadExecutor()
    private val lock=Any()
    private val pending=ArrayDeque<ByteArray>()
    private var callback:ConnectivityManager.NetworkCallback?=null
    @Volatile private var epoch=0
    @Volatile private var socket:Socket?=null
    @Volatile var ready=false
        private set
    var active=false
        private set
    private var workerStarted=false
    private val logs=ArrayDeque<String>()
    private var nextShot=0
    private var captureJob:Capture?=null
    private class Capture(val id:Int,val progress:(Int)->Unit,val done:(Result<ScreenPixels>)->Unit){
        val assembler=ScreenshotAssembler(id)
        @Volatile var cancelled=false
        var started=false
        var startedAt=0L
    }
    val capturing get()=synchronized(lock){captureJob!=null}
    val maxFrameBytes=1454
    fun diagnostics()=logs.joinToString("\n")
    private fun status(message:String){
        val t=java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.US).format(java.util.Date())
        if(logs.size>=60)logs.removeFirst()
        logs.addLast("$t  $message")
        android.util.Log.i("MotoHUD_WIFI",message);update(message,ready)
    }
    fun connect(manual:Boolean=false){
        close(false)
        if(Build.VERSION.SDK_INT<29){status("Wi-Fi dự phòng cần Android 10 trở lên");return}
        val config=try{
            JSONObject(context.assets.open("motohud_pair.json").bufferedReader().use{it.readText()})
        }catch(e:Exception){status("APK thiếu cấu hình ghép nối Wi-Fi; build lại từ repository");return}
        val ssid=config.optString("ssid");val key=config.optString("key")
        if(!ssid.matches(Regex("MotoHUD-[0-9A-F]{6}")) || !key.matches(Regex("[0-9a-f]{24}"))){
            status("Cấu hình Wi-Fi không hợp lệ");return
        }
        active=true;ready=false;workerStarted=false
        val token=++epoch
        val cb=object:ConnectivityManager.NetworkCallback(){
            override fun onAvailable(network:Network){main.post{
                if(token!=epoch || !active || workerStarted)return@post
                workerStarted=true;status("Wi-Fi OK • xác thực ESP32")
                worker.execute{runSession(token,network,key)}
            }}
            override fun onLost(network:Network){main.post{
                if(token==epoch && active){close(false);status("Wi-Fi ESP đã ngắt • chạm Kết nối ESP để thử lại")}
            }}
            override fun onUnavailable(){main.post{
                if(token==epoch && active){close(false);status("Không thấy Wi-Fi ESP • bật Wi-Fi và chờ AP khoảng 15–30 giây")}
            }}
        }
        if(manual){
            // On a phone whose OEM refuses WifiNetworkSpecifier, the user can
            // join the private AP in Settings. Never send the key to a Wi-Fi
            // network unless its visible SSID matches the generated one.
            val wm=context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val current=runCatching{wm.connectionInfo.ssid.trim('"')}.getOrNull()
            if(current!=ssid){
                close(false);status("Hãy kết nối đúng Wi-Fi $ssid trong Cài đặt; bật quyền vị trí nếu SSID bị ẩn")
                return
            }
            val network=cm.allNetworks.firstOrNull{n->
                cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true &&
                cm.getLinkProperties(n)?.routes?.any{r->r.gateway?.hostAddress=="192.168.4.1"}==true
            }
            if(network==null){close(false);status("Chưa tìm được đường tới ESP trên Wi-Fi $ssid");return}
            workerStarted=true;status("Wi-Fi đã chọn • xác thực ESP32")
            worker.execute{runSession(token,network,key)}
            return
        }
        callback=cb
        status("Tìm Wi-Fi $ssid • chấp nhận hộp thoại Android")
        try{
            val spec=WifiNetworkSpecifier.Builder().setSsid(ssid).setWpa2Passphrase(key).build()
            val request=NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(spec).build()
            cm.requestNetwork(request,cb,55000)
        }catch(e:Exception){
            close(false);status("Không thể yêu cầu Wi-Fi: ${e.javaClass.simpleName}")
        }
    }
    private fun runSession(token:Int,network:Network,key:String){
        for(attempt in 1..2){
            if(token!=epoch)return
            var session:Socket?=null
            try{
                val s=network.socketFactory.createSocket()
                session=s
                synchronized(lock){
                    if(token!=epoch){s.close();return}
                    socket=s
                }
                s.tcpNoDelay=true;s.soTimeout=5000
                s.connect(InetSocketAddress("192.168.4.1",TcpWire.PORT),5000)
                val input=s.getInputStream();val out=s.getOutputStream()
                val auth=TcpWire.exchange(input,out,1,key.toByteArray(Charsets.US_ASCII))
                require(auth.size==1 && auth[0]==0.toByte()){
                    if(auth.firstOrNull()==2.toByte())"ESP ưu tiên một phiên BLE đang hoạt động" else "Khóa Wi-Fi không khớp"
                }
                synchronized(lock){pending.clear()}
                main.post{
                    if(token==epoch && active){ready=true;status("Đã kết nối ESP32 • Wi-Fi trực tiếp")}
                }
                var lastPing=SystemClock.elapsedRealtime()
                while(token==epoch && !s.isClosed){
                    // Coalesce GPS and map frames, avoid flooding the render loop.
                    val frame=synchronized(lock){
                        pending.pollFirst()
                    }
                    if(frame!=null){
                        val reply=TcpWire.exchange(input,out,2,frame)
                        require(reply.contentEquals(byteArrayOf(0))){"ESP từ chối dữ liệu"}
                    }
                    val job=synchronized(lock){captureJob}
                    if(job!=null){
                        if(job.cancelled){
                            if(job.started)TcpWire.exchange(input,out,2,ScreenshotWire.stop(job.id))
                            finishCapture(job,Result.failure(IllegalStateException("Đã hủy chụp")))
                        }else if(!job.started){
                            val reply=TcpWire.exchange(input,out,2,ScreenshotWire.start(job.id,244))
                            require(reply.contentEquals(byteArrayOf(0))){"ESP không nhận yêu cầu ảnh"}
                            job.started=true;job.startedAt=SystemClock.elapsedRealtime()
                        }else{
                            val result=runCatching{
                                require(SystemClock.elapsedRealtime()-job.startedAt<120000){"Chụp ảnh hết thời gian"}
                                val pixels=job.assembler.accept(TcpWire.exchange(input,out,3))
                                pixels
                            }
                            if(result.isFailure || result.getOrNull()!=null){
                                // If a TCP failure occurred, the stop exchange will fail
                                // and the outer session handler reconnects.
                                TcpWire.exchange(input,out,2,ScreenshotWire.stop(job.id))
                                result.fold({pixels->finishCapture(job,Result.success(pixels!!))},
                                    {e->finishCapture(job,Result.failure(e))})
                            }else{
                                val percent=job.assembler.percent
                                main.post{if(synchronized(lock){captureJob===job})job.progress(percent)}
                                Thread.sleep(30)
                            }
                        }
                    }
                    val now=SystemClock.elapsedRealtime()
                    if(now-lastPing>=5000){
                        require(TcpWire.exchange(input,out,4).contentEquals(byteArrayOf(0))){"ESP không trả lời"}
                        lastPing=now
                    }
                    if(frame==null && job==null)Thread.sleep(25)
                }
                if(token==epoch)throw IllegalStateException("TCP đã đóng")
                return
            }catch(e:Exception){
                if(token!=epoch)return
                // Drop all unacknowledged data on disconnect; fresh navigation
                // will be queued again only after re-authentication.
                synchronized(lock){pending.clear()}
                val job=synchronized(lock){captureJob}
                if(job!=null)finishCapture(job,Result.failure(IllegalStateException("Wi-Fi mất kết nối")))
                val reason=e.message?:e.javaClass.simpleName
                main.post{
                    if(token==epoch){
                        ready=false
                        if(attempt==1)status("Wi-Fi gián đoạn • đang thử lại")
                        else {close(false);status("Wi-Fi thất bại: $reason")}
                    }
                }
                if(attempt==1)try{Thread.sleep(1800)}catch(_:InterruptedException){return}
            }finally{
                try{session?.close()}catch(_:Exception){}
                synchronized(lock){if(socket===session)socket=null}
            }
        }
    }
    fun send(frame:ByteArray){
        if(!ready || frame.size !in 5..maxFrameBytes)return
        synchronized(lock){
            val type=frame[2].toInt() and 255
            // Coalesce only replaceable state, never mode/flip/clear commands.
            if(type in setOf(1,2,3,4,5,6,7,8,9,12,14)){
                pending.removeIf{(it[2].toInt() and 255)==type}
            }
            if(pending.size>=24){
                val i=pending.iterator()
                while(i.hasNext()){
                    val old=i.next()
                    if((old[2].toInt() and 255)!=11){i.remove();break}
                }
                if(pending.size>=24)return
            }
            pending.addLast(frame.copyOf())
        }
    }
    fun stopNavigation(){
        synchronized(lock){pending.clear()}
        send(Wire.control(0))
    }
    fun capture(progress:(Int)->Unit,done:(Result<ScreenPixels>)->Unit){
        if(!ready || capturing){done(Result.failure(IllegalStateException("Cần kết nối ESP, chỉ chụp một ảnh mỗi lần")));return}
        nextShot=(nextShot+1) and 65535
        synchronized(lock){captureJob=Capture(nextShot,progress,done)}
        progress(0)
    }
    fun cancelCapture(){synchronized(lock){captureJob?.cancelled=true}}
    private fun finishCapture(job:Capture,result:Result<ScreenPixels>){
        val deliver=synchronized(lock){
            if(captureJob===job){captureJob=null;true}else false
        }
        if(deliver)main.post{job.done(result)}
    }
    fun close(notify:Boolean=true){
        epoch++;active=false;ready=false;workerStarted=false
        val cb=callback;callback=null
        if(cb!=null)try{cm.unregisterNetworkCallback(cb)}catch(_:Exception){}
        val job=synchronized(lock){
            try{socket?.close()}catch(_:Exception){}
            socket=null;pending.clear()
            captureJob.also{captureJob=null}
        }
        job?.done?.invoke(Result.failure(IllegalStateException("Wi-Fi đã ngắt")))
        if(notify)status("Chưa kết nối")
    }
    fun dispose(){close(false);worker.shutdownNow()}
}
