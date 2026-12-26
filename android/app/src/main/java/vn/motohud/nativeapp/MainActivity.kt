package vn.motohud.nativeapp

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.content.ContentValues
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.*
import android.os.*
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.util.concurrent.Executors
import kotlin.math.*

@SuppressLint("MissingPermission")
class MainActivity:Activity() {
    private val bg=Color.rgb(243,246,250)
    private val surface=Color.rgb(255,255,255)
    private val ink=Color.rgb(22,35,52)
    private val muted=Color.rgb(89,106,124)
    private val mint=Color.rgb(36,103,230)
    private val amber=Color.rgb(181,103,28)
    private val handler=Handler(Looper.getMainLooper())
    private val io=Executors.newFixedThreadPool(2)
    private val roadIo=Executors.newSingleThreadExecutor()
    private val roadCache=RoadTileCache()
    private var roadLoading=false
    private var roadForeground=false
    private var lastRoadAttempt=0L
    private var lastRoadFallback=0L
    private lateinit var map:RoadMap
    private lateinit var ble:LinkHub
    private lateinit var location:LocationManager
    private lateinit var root:LinearLayout
    private lateinit var status:TextView
    private lateinit var gps:TextView
    private lateinit var guidance:TextView
    private lateinit var road:TextView
    private lateinit var stats:TextView
    private lateinit var connect:TextView
    private lateinit var action:TextView
    private lateinit var displayMode:TextView
    private lateinit var captureButton:TextView
    private var pendingPng:Bitmap?=null
    private lateinit var search:EditText
    private var route:Route?=null
    private var destination:Place?=null
    private var searchResults:List<Place> = emptyList()
    private lateinit var resultsButton:TextView
    private lateinit var themeButton:TextView
    private lateinit var expandButton:TextView
    private var mapExpanded=false
    private var lastRealTick=0L
    private var calculating=false
    private var locationFix:Location?=null
    private var running=false
    private var demo=false
    private var demoHadBle=false
    private var demoPauseAt=0L
    private var useMap=false
    private var offRoute=false
    private var waitingGps=false
    private var wasPaused=false
    private var previousSegment=-1
    private var sentSegment=-200
    private var sentRouteAt=0L
    private var lastEtaAt=0L
    private var lastSceneAt=0L
    private var lastSceneAnchor:Geo?=null
    private var lastSceneHeading=0.0
    private var demoStarted=0L
    private var demoLoading=false
    private var idleInvalid=false
    private var generation=0
    private var lastHeading=0.0
    private var gpsOn=false
    private var alive=true
    private var previousFix:Geo?=null
    private val dp get()=resources.displayMetrics.density
    private fun d(v:Int)=(v*dp).roundToInt()
    private fun shape(c:Int,r:Int=14,border:Int?=null)=GradientDrawable().apply{
        setColor(c);cornerRadius=d(r).toFloat();if(border!=null)setStroke(d(1),border)
    }
    private fun label(s:String,size:Float,color:Int=ink,bold:Boolean=false)=TextView(this).apply{
        text=s;textSize=size;setTextColor(color);if(bold)typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        includeFontPadding=false
    }
    private fun button(s:String,accent:Boolean=false,click:()->Unit)=label(s,14f,if(accent)Color.WHITE else ink,true).apply{
        gravity=Gravity.CENTER;setPadding(d(12),d(12),d(12),d(12));minHeight=d(44)
        background=shape(if(accent)mint else surface,14,if(accent)null else Color.rgb(211,221,234))
        isClickable=true;isFocusable=true;setOnClickListener{click()}
    }
    private fun row()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun LinearLayout.addSpace(px:Int=8){addView(Space(this@MainActivity),if(orientation==LinearLayout.VERTICAL)LinearLayout.LayoutParams(1,d(px))else LinearLayout.LayoutParams(d(px),1))}
    private fun LinearLayout.addWeight(v:View,weight:Float=1f){addView(v,LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,weight))}
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        location=getSystemService(LOCATION_SERVICE) as LocationManager
        root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(bg);setPadding(d(12),d(8),d(12),d(10))}
        if(Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener{v,i->
            val a=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(d(12)+a.left,d(8)+a.top,d(12)+a.right,d(10)+a.bottom);i
        }
        val header=row()
        val brand=label("MotoHUD",24f,ink,true)
        header.addWeight(brand)
        connect=button("Kết nối ESP"){toggleBle()}
        header.addView(connect)
        connect.setOnLongClickListener{
            if(ble.active){toast("Hủy kết nối trước khi nhập MAC");true}
            else{manualBle();true}
        }
        root.addView(header);root.addSpace()
        status=label("Chưa kết nối ESP32",11f,muted)
        root.addView(status);root.addSpace(6)
        status.setOnLongClickListener{
            val details=ble.diagnostics()
            AlertDialog.Builder(this).setTitle("Nhật ký kết nối ESP32")
                .setMessage(details)
                .setPositiveButton("Sao chép"){_,_->
                    val clipboard=getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("MotoHUD BLE",details))
                    toast("Đã sao chép nhật ký")
                }.setNegativeButton("Đóng",null).show()
            true
        }

        val searchRow=row()
        search=EditText(this).apply{
            textSize=15f;setSingleLine(true);setHintTextColor(muted);setTextColor(ink);hint="Tìm địa chỉ, quán, địa điểm"
            setPadding(d(14),d(9),d(12),d(9));background=shape(surface);imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener{_,_,_->findPlaces();true}
        }
        searchRow.addWeight(search);searchRow.addSpace()
        searchRow.addView(button("Tìm",true){findPlaces()})
        root.addView(searchRow);root.addSpace(6)

        val mapFrame=FrameLayout(this).apply{background=shape(surface,18);clipToOutline=true}
        map=RoadMap(this)
        mapFrame.addView(map,FrameLayout.LayoutParams(-1,-1))
        root.addView(mapFrame,LinearLayout.LayoutParams(-1,0,1f))
        // Keep these controls outside the GPU surface; some Android GPU
        // implementations cover sibling overlays rendered inside mapFrame.
        root.addSpace(5)
        val mapControls=row()
        mapControls.addWeight(button("GPS"){centerGps()})
        mapControls.addSpace(4)
        resultsButton=button("Kết quả"){showPlaces()}
        mapControls.addWeight(resultsButton,1.5f)
        mapControls.addSpace(4)
        themeButton=button("Đêm"){ }
        themeButton.setOnClickListener{themeButton.text=if(map.toggleTheme())"Ngày" else "Đêm"}
        mapControls.addWeight(themeButton)
        mapControls.addSpace(4)
        expandButton=button("Mở rộng"){}
        mapControls.addWeight(expandButton,1.15f)
        root.addView(mapControls)
        map.longTap={p->if(!running){searchResults=listOf(Place("Điểm đã chọn",p));selectPlace(searchResults.first())}}
        map.placeTap={p->if(!running)selectPlace(p)}
        root.addSpace(6)

        val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(d(12),d(8),d(12),d(8));background=shape(surface)}
        gps=label("Đang đợi GPS",12f,muted,true);panel.addView(gps);panel.addSpace(5)
        guidance=label("Chọn điểm đến",23f,ink,true);guidance.maxLines=2;panel.addView(guidance);panel.addSpace(5)
        road=label("Tìm địa chỉ hoặc giữ trên bản đồ.",13f,mint);road.maxLines=2;panel.addView(road);panel.addSpace(8)
        stats=label("Chưa có tuyến đường",12f,muted);panel.addView(stats)
        root.addView(panel);root.addSpace(6)
        val controls=row()
        action=button("Bắt đầu",true){if(running)stop()else start()}
        controls.addWeight(action);controls.addSpace()
        controls.addWeight(button("Demo"){demoRoute()})
        controls.addSpace(5)
        controls.addView(button("•••"){showTools()})
        root.addView(controls);root.addSpace(7)
        val extra=row()
        displayMode=button("ESP: Dọc"){useMap=!useMap;displayMode.text=if(useMap)"ESP: SD cũ" else "ESP: Dọc";if(ble.ready)ble.send(Wire.control(if(useMap)2 else 1));lastSceneAt=0;toast(if(useMap)"Đã yêu cầu bản đồ SD" else "Đã chọn bản đồ vector trên ESP")}
        displayMode.setOnLongClickListener{
            if(ble.ready && !useMap){ble.send(Wire.control(4));toast("Đã yêu cầu xoay ESP 180°")}
            else toast("Kết nối BLE và chọn ESP: Dọc trước")
            true
        }
        extra.addWeight(displayMode);extra.addSpace()
        captureButton=button("Chụp ESP32"){captureScreen()}
        captureButton.alpha=0.55f
        extra.addWeight(captureButton,1.3f)
        root.addView(extra)
        val attribution=label("OSRM · tuyến ô tô thử nghiệm",10f,muted)
        root.addView(attribution)
        expandButton.setOnClickListener{
            mapExpanded=!mapExpanded
            val visible=if(mapExpanded)View.GONE else View.VISIBLE
            searchRow.visibility=visible
            extra.visibility=visible
            expandButton.text=if(mapExpanded)"Thu gọn" else "Mở rộng"
        }
        setContentView(root)
        ble=LinkHub(this,{message,ready->
            status.text=message;status.setTextColor(if(ready)mint else muted)
            connect.text=if(ready)if(ble.isWifi)"Ngắt Wi-Fi" else "Ngắt BLE" else if(ble.active)"Hủy kết nối" else "Kết nối ESP"
            captureButton.alpha=if(ready)1f else 0.55f
            if(ready){idleInvalid=false;sentSegment=-200;sentRouteAt=0;lastEtaAt=0;lastSceneAt=0;lastRoadAttempt=0;lastRoadFallback=0;ble.send(Wire.control(if(useMap)2 else 1));if(waitingGps)ble.send(Wire.control(3))}
        },{ wifiAllowed() })
    }
    private fun captureScreen(){
        if(!ble.ready){toast("Kết nối ESP32 trước khi chụp");return}
        if(ble.capturing){ble.cancelCapture();return}
        captureButton.text="Chụp ảnh… 0% (chạm để hủy)"
        ble.capture({ percent ->
            if(alive)captureButton.text="Chụp ảnh… $percent% (chạm để hủy)"
        },{result->
            if(alive){
                captureButton.text="Chụp ESP32"
                result.onSuccess{pixels->
                    val bitmap=Bitmap.createBitmap(pixels.argb,pixels.width,pixels.height,Bitmap.Config.ARGB_8888)
                    showScreenshot(bitmap)
                }.onFailure{toast(it.message?:"Không chụp được màn hình")}
            }
        })
    }
    private fun showScreenshot(bitmap:Bitmap){
        val image=ImageView(this).apply{
            setImageBitmap(bitmap);adjustViewBounds=true;scaleType=ImageView.ScaleType.FIT_CENTER
            contentDescription="Ảnh màn hình ESP32"
            setBackgroundColor(Color.rgb(13,24,36))
        }
        val body=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;setPadding(d(18),d(8),d(18),0)
            addView(label("Ảnh gốc ${bitmap.width} × ${bitmap.height} px",14f,muted))
            addSpace(8)
            addView(image,LinearLayout.LayoutParams(-1,d(if(bitmap.width<bitmap.height)390 else 210)))
        }
        AlertDialog.Builder(this).setTitle("Màn hình ESP32").setView(body)
            .setPositiveButton("Lưu PNG"){_,_->saveScreenshot(bitmap)}
            .setNegativeButton("Đóng",null).show()
    }
    private fun screenshotName()="MotoHUD_"+SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(Date())+".png"
    private fun saveScreenshot(bitmap:Bitmap){
        if(Build.VERSION.SDK_INT>=29){
            io.execute{
                var uri:Uri?=null
                val result=runCatching{
                    val values=ContentValues().apply{
                        put(MediaStore.Images.Media.DISPLAY_NAME,screenshotName())
                        put(MediaStore.Images.Media.MIME_TYPE,"image/png")
                        put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/MotoHUD")
                        put(MediaStore.Images.Media.IS_PENDING,1)
                    }
                    val target=contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)
                        ?:error("Không tạo được ảnh")
                    uri=target
                    contentResolver.openOutputStream(target)?.use{
                        check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                    }?:error("Không mở được ảnh")
                    val updated=ContentValues().apply{put(MediaStore.Images.Media.IS_PENDING,0)}
                    contentResolver.update(target,updated,null,null)
                }
                if(result.isFailure)uri?.let{runCatching{contentResolver.delete(it,null,null)}}
                handler.post{if(alive)toast(if(result.isSuccess)"Đã lưu vào Pictures/MotoHUD" else "Không lưu được ảnh")}
            }
        }else{
            pendingPng=bitmap
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
                addCategory(Intent.CATEGORY_OPENABLE);type="image/png";putExtra(Intent.EXTRA_TITLE,screenshotName())
            },42)
        }
    }
    @Deprecated("Legacy document picker for Android 8–9")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode!=42)return
        val image=pendingPng;pendingPng=null
        val uri=data?.data
        if(resultCode==RESULT_OK && image!=null && uri!=null){
            io.execute{
                val ok=runCatching{contentResolver.openOutputStream(uri)?.use{
                    check(image.compress(Bitmap.CompressFormat.PNG,100,it))
                }?:error("Không mở được tệp")}.isSuccess
                handler.post{if(alive)toast(if(ok)"Đã lưu ảnh" else "Lưu ảnh thất bại")}
            }
        }
    }
    private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_SHORT).show()
    private fun has(p:String)=checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED
    private fun gpsAllowed()=has(Manifest.permission.ACCESS_FINE_LOCATION)||has(Manifest.permission.ACCESS_COARSE_LOCATION)
    private fun freshFix():Location?=locationFix?.takeIf{SystemClock.elapsedRealtimeNanos()-it.elapsedRealtimeNanos<=10_000_000_000L && it.hasAccuracy() && it.accuracy<=120f}
    private fun startGps() {
        if(gpsOn)return
        if(!gpsAllowed()) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION),10);return
        }
        gpsOn=true
        try {
            for(provider in listOf(LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER)) {
                if(location.isProviderEnabled(provider)){
                    location.getLastKnownLocation(provider)?.let{acceptFix(it)}
                    location.requestLocationUpdates(provider,1000L,0f,listener,Looper.getMainLooper())
                }
            }
        } catch(_:SecurityException){gpsOn=false}
        catch(_:Exception){}
    }
    private val listener=object:LocationListener {
        override fun onLocationChanged(l:Location){acceptFix(l)}
        override fun onProviderEnabled(provider:String){}
        override fun onProviderDisabled(provider:String){}
        @Deprecated("legacy")
        override fun onStatusChanged(provider:String?,s:Int,e:Bundle?){}
    }
    private fun acceptFix(l:Location){
        val old=locationFix
        if(old!=null && l.elapsedRealtimeNanos<old.elapsedRealtimeNanos)return
        if(old!=null && l.accuracy>old.accuracy+50 && l.elapsedRealtimeNanos-old.elapsedRealtimeNanos<5_000_000_000L)return
        locationFix=l
        if(demo)return
        val fix=freshFix()?:return
        val p=Geo(fix.latitude,fix.longitude)
        if(fix.hasBearing() && fix.speed>1)lastHeading=fix.bearing.toDouble()
        else previousFix?.let{if(metersBetween(it,p)>8)lastHeading=bearing(it,p)}
        previousFix=p
        if(map.fix==null && !map.hasSelection)map.recenter(p,16)
        // During navigation tick() applies the same matched (or raw) pose
        // and bearing to both the phone and ESP; don't overwrite it here.
        if(!running)map.setFix(p,0.0)
    }
    private fun centerGps(){
        if(!gpsAllowed()){startGps();return}
        if(demo){map.fix?.let{map.follow=true;map.recenter(it,16)};return}
        freshFix()?.let{map.follow=true;map.recenter(Geo(it.latitude,it.longitude),16)}?:toast("Chưa có GPS chính xác; hãy ra chỗ thoáng")
    }
    private fun manualBle(){
        if(Build.VERSION.SDK_INT>=31 && (!has(Manifest.permission.BLUETOOTH_SCAN)||!has(Manifest.permission.BLUETOOTH_CONNECT))){
            toggleBle();return
        }
        if(Build.VERSION.SDK_INT<31 && !gpsAllowed()){toggleBle();return}
        val input=EditText(this).apply{
            setSingleLine(true);hint="AA:BB:CC:DD:EE:FF"
            setText(ble.lastAddress)
            inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        }
        AlertDialog.Builder(this).setTitle("Kết nối theo địa chỉ MAC")
            .setMessage("Quét lại đúng MAC trước khi kết nối. Kiểm tra MAC nếu dùng board khác.")
            .setView(input).setPositiveButton("Kết nối"){_,_->
                val address=input.text.toString().trim().uppercase(java.util.Locale.US)
                ble.connect(address)
            }.setNegativeButton("Hủy",null).show()
    }
    private fun wifiAllowed():Boolean=Build.VERSION.SDK_INT>=29 &&
        (if(Build.VERSION.SDK_INT>=33)has(Manifest.permission.NEARBY_WIFI_DEVICES)else gpsAllowed())
    private fun requestLocalWifi(autoThenBle:Boolean,manual:Boolean=false){
        if(Build.VERSION.SDK_INT<29){if(autoThenBle)beginBle()else toast("Wi-Fi dự phòng cần Android 10+");return}
        if(wifiAllowed()){if(autoThenBle)beginBle()else ble.connectWifi(manual);return}
        val permission=if(Build.VERSION.SDK_INT>=33)Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
        requestPermissions(arrayOf(permission),if(autoThenBle)12 else if(manual)14 else 13)
    }
    private fun toggleBle(){
        if(ble.active){ble.disconnect();return}
        AlertDialog.Builder(this).setTitle("Kết nối ESP32")
            .setItems(arrayOf("Tự động · BLE → Wi-Fi dự phòng","Wi-Fi trực tiếp · không dùng BLE","Chỉ Bluetooth · quét thiết bị","Wi-Fi đã kết nối trong Cài đặt")){_,i->
                when(i){
                    0->{ble.setAuto(true);requestLocalWifi(true)}
                    1->{ble.setAuto(false);requestLocalWifi(false)}
                    2->{ble.setAuto(false);beginBle()}
                    3->{ble.setAuto(false);requestLocalWifi(false,true)}
                }
            }.setNegativeButton("Hủy",null).show()
    }
    private fun beginBle(){
        if(Build.VERSION.SDK_INT>=31 && (!has(Manifest.permission.BLUETOOTH_SCAN)||!has(Manifest.permission.BLUETOOTH_CONNECT))){
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT),11);return
        }
        if(Build.VERSION.SDK_INT<31 && !gpsAllowed()){requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION),11);return}
        showBlePicker()
    }
    private fun showBlePicker(){
        if(isFinishing || ble.ready)return
        val list=ListView(this)
        val rows=ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,ArrayList<String>())
        list.adapter=rows
        val info=label("Đang quét các thiết bị Bluetooth ở gần…",13f,muted)
        val body=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;setPadding(d(16),d(4),d(16),0)
            addView(info);addSpace(6)
            addView(list,LinearLayout.LayoutParams(-1,d(270)))
        }
        var devices:List<BleCandidate> = emptyList()
        val dialog=AlertDialog.Builder(this).setTitle("Thiết bị Bluetooth").setView(body)
            .setNeutralButton("Nhập MAC"){_,_->manualBle()}
            .setNegativeButton("Đóng",null).create()
        dialog.setOnDismissListener{ble.cancelPickerScan()}
        list.setOnItemClickListener{_,_,index,_->
            val selected=devices.getOrNull(index)?:return@setOnItemClickListener
            if(!selected.nav){toast("Hãy chọn NAV-OSM hoặc NAV-OSM2");return@setOnItemClickListener}
            ble.cancelPickerScan();dialog.dismiss();ble.connect(selected.address)
        }
        dialog.show()
        ble.scanDevices({found->
            if(dialog.isShowing){
                devices=found;rows.clear();rows.addAll(found.map{
                    "${if(it.nav)"ESP32 · " else ""}${it.name}\n${it.address} · ${it.rssi} dBm"
                });rows.notifyDataSetChanged()
                info.text="${found.size} thiết bị · chọn NAV-OSM / NAV-OSM2"
            }
        },{message->if(dialog.isShowing)info.text=message})
    }
    private fun showTools(){
        val options=arrayOf("Tính lại tuyến","Hủy tuyến","Phóng to bản đồ","Thu nhỏ bản đồ","Nhập MAC thủ công","Xoay màn hình ESP 180°","Kiểu bản đồ","Kết nối lại ESP đã lưu")
        AlertDialog.Builder(this).setTitle("Công cụ").setItems(options){_,i->
            when(i){
                0->destination?.let{calculate(it)}?:toast("Chưa chọn điểm đến")
                1->stop(clear=true)
                2->map.zoomBy(1)
                3->map.zoomBy(-1)
                4->if(ble.active)toast("Ngắt BLE trước khi nhập MAC")else manualBle()
                5->if(ble.ready && !useMap)ble.send(Wire.control(4))else toast("Kết nối ESP ở chế độ dọc")
                6->AlertDialog.Builder(this).setTitle("Kiểu bản đồ")
                    .setItems(arrayOf("Bright · rõ đường và địa điểm","Positron · tối giản","Liberty · đầy đủ")){_,j->
                        map.setDayStyle(listOf("bright","positron","liberty")[j]);themeButton.text="Đêm"
                    }.show()
                7->if(ble.active)toast("Ngắt kết nối trước")else if(ble.lastAddress.isBlank())toggleBle()
                    else if(Build.VERSION.SDK_INT>=31 && (!has(Manifest.permission.BLUETOOTH_SCAN)||!has(Manifest.permission.BLUETOOTH_CONNECT)))toggleBle()
                    else ble.connect(ble.lastAddress)
            }
        }.show()
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==10 && gpsAllowed())startGps()
        if(requestCode==12){beginBle()}
        if(requestCode==13 || requestCode==14){if(wifiAllowed())ble.connectWifi(requestCode==14)else toast("Cần quyền thiết bị lân cận cho Wi-Fi")}
        if(requestCode==11){
            val allowed=if(Build.VERSION.SDK_INT>=31)has(Manifest.permission.BLUETOOTH_SCAN)&&has(Manifest.permission.BLUETOOTH_CONNECT)else gpsAllowed()
            if(allowed)showBlePicker()else toast("Cần quyền Bluetooth/Thiết bị lân cận")
        }
    }
    private fun findPlaces(){
        val q=search.text.toString().trim()
        if(q.length<2){toast("Nhập địa điểm cần tìm");return}
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken,0)
        search.clearFocus()
        if(running){toast("Dừng dẫn đường trước khi tìm điểm mới");return}
        demoLoading=false;calculating=false
        if(destination!=null)action.text=if(route!=null)"Bắt đầu" else "Chỉ đường"
        val token=++generation
        val near=freshFix()?.let{Geo(it.latitude,it.longitude)}
        guidance.text="Đang tìm…"
        io.execute{
            val result=runCatching{RouteApi.search(q,near)}
            handler.post{
                if(!alive||token!=generation)return@post
                result.onSuccess{places->
                    if(places.isEmpty()){guidance.text="Không có kết quả";return@onSuccess}
                    searchResults=places
                    selectPlace(places.first())
                    if(places.size>1)toast("Đã ghim kết quả đầu tiên; xem ${places.size} kết quả bằng nút Kết quả")
                }.onFailure{guidance.text="Tìm kiếm thất bại";toast(it.message?:"Không kết nối được máy chủ")}
            }
        }
    }
    private fun showPlaces(){
        if(searchResults.isEmpty()){toast("Hãy tìm địa điểm trước");return}
        val places=searchResults.toList()
        AlertDialog.Builder(this).setTitle("${places.size} kết quả")
            .setItems(places.map{it.name}.toTypedArray()){_,i->if(!running)selectPlace(places[i])}
            .setNegativeButton("Đóng",null).show()
    }
    private fun selectPlace(place:Place){
        val places=searchResults.toList().ifEmpty{listOf(place)}
        stop(clear=true)
        searchResults=places;destination=place
        resultsButton.text="Kết quả (${places.size})"
        map.previewPlace(place,places)
        guidance.text=place.name.substringBefore(",")
        road.text=place.name.substringAfter(",",place.name).trim()
        stats.text="Đã ghim trên bản đồ • ${places.size} kết quả"
        action.text="Chỉ đường"
    }
    private fun calculate(place:Place){
        if(calculating)return
        val f=freshFix()
        if(f==null){toast("Chờ GPS chính xác trước khi tính tuyến");startGps();return}
        val origin=Geo(f.latitude,f.longitude)
        val places=searchResults.toList().ifEmpty{listOf(place)}
        stop(clear=true);destination=place;searchResults=places
        resultsButton.text="Kết quả (${places.size})"
        map.previewPlace(place,places)
        calculating=true
        val token=++generation
        guidance.text="Đang tính tuyến…";road.text=place.name;action.text="Đang tính…"
        io.execute{
            val result=runCatching{RouteApi.route(origin,place.point)}
            handler.post{
                if(!alive||token!=generation)return@post
                calculating=false
                result.onSuccess{r->
                    route=r;map.showRoute(r);guidance.text=distanceText(r.meters);road.text=place.name
                    stats.text="${(r.seconds/60).roundToInt()} phút dự kiến • Nhấn Bắt đầu"
                    action.text="Bắt đầu"
                }.onFailure{guidance.text="Không tính được tuyến";action.text="Chỉ đường";toast(it.message?:"Lỗi máy chủ")}
            }
        }
    }
    private fun start(){
        if(calculating)return
        val r=route?:run{destination?.let{calculate(it)}?:toast("Chọn điểm đến trước");return}
        if(!demo && freshFix()==null){toast("Chưa có GPS chính xác");return}
        running=true;idleInvalid=false;offRoute=false;waitingGps=false;wasPaused=false;previousSegment=-1;sentSegment=-200;sentRouteAt=0;lastEtaAt=0;lastSceneAt=0;lastRoadAttempt=0;lastRoadFallback=0
        lastRealTick=0
        if(demo){demoStarted=SystemClock.elapsedRealtime();demoHadBle=ble.ready;demoPauseAt=0L;lastHeading=bearing(r.points[0],r.points[1])}
        map.navigating=true;map.follow=true;map.recenter(if(demo)r.points.first()else freshFix()!!.let{Geo(it.latitude,it.longitude)},16)
        action.text="Dừng";if(ble.ready)ble.send(Wire.control(if(useMap)2 else 1))
        tick()
    }
    private fun stop(clear:Boolean=false){
        if(running||offRoute){ble.stopNavigation();lastSceneAt=0;lastRoadAttempt=0;lastRoadFallback=0}
        running=false;map.navigating=false;offRoute=false;waitingGps=false;action.text="Bắt đầu";wasPaused=false
        if(clear){
            demoLoading=false
            if(demo){lastHeading=0.0;previousFix=null}
            generation++;calculating=false;route=null;destination=null;demo=false;map.demo=false
            searchResults=emptyList();resultsButton.text="Kết quả"
            map.route=null;map.clearSearch();map.follow=true
            val live=freshFix()
            if(live!=null)map.setFix(Geo(live.latitude,live.longitude),0.0)else map.setFix(null,0.0)
            map.invalidate();guidance.text="Chọn điểm đến";road.text="Tìm địa chỉ hoặc giữ trên bản đồ.";stats.text="Chưa có tuyến đường"
        }
        else if(route!=null){guidance.text="Đã dừng";stats.text="Nhấn Bắt đầu để tiếp tục"}
    }
    private fun demoRoute(){
        if(demoLoading){toast("Đang tải tuyến thử nghiệm");return}
        stop(clear=true)
        demoLoading=true
        val token=++generation
        guidance.text="Đang tải tuyến demo…"
        road.text="Dữ liệu đường thật • vị trí mô phỏng"
        // Fixed public example coordinates; no synthetic straight lines between
        // arbitrary intersections. OSRM supplies the actual geometry.
        val origin=Geo(10.771859,106.698163)
        val dest=Geo(10.771220,106.695609)
        io.execute{
            val result=runCatching{RouteApi.route(origin,dest)}
            handler.post{
                if(!alive||token!=generation)return@post
                demoLoading=false
                result.onSuccess{r->
                    demo=true;map.demo=true;route=r;destination=Place("MÔ PHỎNG",r.points.last())
                    map.showRoute(r);start()
                }.onFailure{guidance.text="Không tải được Demo";road.text="Kiểm tra internet rồi thử lại";toast(it.message?:"OSRM không phản hồi")}
            }
        }
    }
    private fun tick(){
        if(!alive)return
        val f=freshFix()
        gps.text=if(demo)"MÔ PHỎNG • Không phải GPS thật" else if(f!=null)"GPS ±${f.accuracy.roundToInt()} m" else "Chờ GPS chính xác…"
        gps.setTextColor(if(demo)amber else if(f!=null)mint else muted)
        if(!running){
            if(ble.ready)sendClockIfDue()
            if(!demo && f==null){
                if(!idleInvalid){
                    map.setFix(null,0.0)
                    if(ble.ready)ble.send(Wire.control(3))
                    idleInvalid=true
                }
            }else if(!demo && f!=null){
                idleInvalid=false
                val idle=Geo(f.latitude,f.longitude)
                val speed=if(f.hasSpeed())(f.speed*3.6f).roundToInt().coerceAtLeast(0)else 0
                if(ble.ready && !useMap){
                    ble.send(DriveWire.encode(idle,speed,0,0,0,"",emptyList(),false,false))
                    sendRoadContext(idle,SystemClock.elapsedRealtime(),0.0)
                    sendClockIfDue()
                }
            }
            return
        }
        val r=route?:return
        val tickTime=SystemClock.elapsedRealtime()
        if(tickTime-lastRealTick<900)return
        lastRealTick=tickTime
        val p:Geo
        val speed:Int
        if(demo){
            if(ble.ready){
                demoHadBle=true
                if(demoPauseAt!=0L){demoStarted+=tickTime-demoPauseAt;demoPauseAt=0L}
            }else if(demoHadBle){
                if(demoPauseAt==0L)demoPauseAt=tickTime
                guidance.text="Demo • chờ ESP32";stats.text="Tạm dừng mô phỏng khi ESP bị ngắt"
                return
            }
            // 5-second pause at the beginning, then 30 km/h along real route.
            val elapsed=((SystemClock.elapsedRealtime()-demoStarted-5000).coerceAtLeast(0L))/1000.0
            val along=(elapsed*8.333333).coerceAtMost(r.cumulative.last())
            p=pointAtDistance(r,along)
            speed=if(along>=r.cumulative.last() || elapsed==0.0)0 else 30
            val ahead=pointAtDistance(r,along+12)
            val behind=pointAtDistance(r,along-12)
            val targetHeading=if(metersBetween(p,ahead)>0.2)bearing(p,ahead)else bearing(behind,p)
            lastHeading=(lastHeading+((targetHeading-lastHeading+540)%360-180)*0.5+360)%360
        }else{
            if(f==null){
                if(!waitingGps){ble.send(Wire.control(3));waitingGps=true;map.setFix(null,0.0)}
                guidance.text="Mất GPS";road.text="Chờ tín hiệu — không dùng chỉ dẫn cũ.";return
            }
            if(waitingGps){waitingGps=false;sentSegment=-200;ble.send(Wire.control(if(useMap)2 else 1))}
            p=Geo(f.latitude,f.longitude);speed=if(f.hasSpeed())(f.speed*3.6f).roundToInt().coerceAtLeast(0)else 0
        }
        val m=matchRoute(r,p,previousSegment);previousSegment=m.segment
        if(!demo && m.error>max(85.0,(f?.accuracy?:0f)*1.5)){
            if(!offRoute)ble.stopNavigation()
            offRoute=true;map.setFix(p,lastHeading);guidance.text="Lệch tuyến";road.text="Nhấn Tính lại khi đã dừng an toàn.";stats.text="Cách tuyến ${m.error.roundToInt()} m";return
        }
        if(offRoute){offRoute=false;sentSegment=-200;ble.send(Wire.control(if(useMap)2 else 1))}
        // Use map-matched point only when GPS uncertainty and distance to route
        // are bounded; otherwise keep the actual fix. At rest use route tangent.
        val snap=demo || (f!=null && f.accuracy<=60f &&
            m.error<=min(35.0,max(15.0,f.accuracy.toDouble())))
        val navPoint=if(snap)m.projected else p
        if(!demo && snap && f!=null && (!f.hasBearing() || !f.hasSpeed() || f.speed<1.5f)){
            lastHeading=bearing(r.points[m.segment],r.points[m.segment+1])
        }
        map.setFix(navPoint,lastHeading)
        val s=nextStep(r,m.along)
        val dist=(s.along-m.along).coerceAtLeast(0.0)
        val remaining=(r.cumulative.last()-m.along).coerceAtLeast(0.0)
        val eta=if(r.cumulative.last()>0)r.seconds*remaining/r.cumulative.last()else 0.0
        guidance.text="${maneuverText(s.maneuver)}  ·  ${distanceText(dist)}"
        val street=s.road.ifBlank{maneuverText(s.maneuver)}
        road.text=street
        stats.text="$speed km/h  •  ${distanceText(remaining)} còn lại  •  ${(eta/60).roundToInt()} phút"
        if(ble.ready){
            val now=SystemClock.elapsedRealtime()
            val maxFrame=ble.maxFrameBytes
            val safeStreet=String(Wire.utf(street,TransferPolicy.driveStreetBytes(maxFrame)),Charsets.UTF_8)
            val limit=TransferPolicy.drivePointLimit(maxFrame,Wire.utf(safeStreet).size)
            if(useMap){
                // Retain old wire types for the landscape SD map.
                if(m.segment!=sentSegment || now-sentRouteAt>=4000 || sentSegment<0){
                    val window=driveWindow(r,m,((maxFrame-16)/4+1).coerceIn(2,56))
                    if(window.size>=2)ble.send(Wire.route(window))
                    sentSegment=m.segment;sentRouteAt=now
                }
                ble.send(Wire.pos(navPoint,speed,lastHeading.roundToInt()))
                ble.send(Wire.nav(dist.roundToInt(),s.maneuver,String(Wire.utf(if(demo)"MO PHONG" else street,(maxFrame-9).coerceAtLeast(0)),Charsets.UTF_8)))
            }else{
                val window=driveWindow(r,m,limit)
                // Atomic pose+route+turn frame, no mismatched positions between packets.
                ble.send(DriveWire.encode(navPoint,speed,lastHeading.roundToInt(),s.maneuver,
                    dist.roundToInt(),safeStreet,window,true,demo))
                sendRoadContext(navPoint,now,lastHeading,routeLookahead(navPoint,r,m.along))
            }
            if(now-lastEtaAt>=10_000 || lastEtaAt==0L){
                ble.send(Wire.eta(eta,String(Wire.utf(if(demo)"MO PHONG" else destination?.name.orEmpty(),(maxFrame-8).coerceAtLeast(0)),Charsets.UTF_8)));ble.send(Wire.clock());lastEtaAt=now
            }
        }
    }
    private fun sendClockIfDue(){
        val now=SystemClock.elapsedRealtime()
        if(ble.ready&&(lastEtaAt==0L||now-lastEtaAt>=15000)){
            ble.send(Wire.clock());lastEtaAt=now
        }
    }
    private fun sendRoadContext(p:Geo,now:Long,heading:Double,lookahead:List<LocalPoint> = emptyList()){
        if(useMap || !ble.ready)return
        val moved=lastSceneAnchor?.let{metersBetween(it,p)}?:10000.0
        val rotated=abs((heading-lastSceneHeading+540)%360-180)
        val refresh=lastSceneAt==0L || now-lastSceneAt>=12000 || moved>=70 || rotated>=35
        if(!refresh)return
        val limit=TransferPolicy.roadLimit(ble.maxFrameBytes)
        if(limit==0)return

        // A single bounded background job. No tile downloads/decoding on the UI
        // or BLE thread. The current and forward tiles are fetched first.
        if(!roadLoading && (lastRoadAttempt==0L || now-lastRoadAttempt>=3000)){
            roadLoading=true;lastRoadAttempt=now
            val token=generation
            val wasDemo=demo
            roadIo.execute{
                val result=runCatching{roadCache.scene(p,heading,limit,lookahead)}.getOrDefault(emptyList())
                handler.post{
                    roadLoading=false
                    if(!alive || !roadForeground || !ble.ready || useMap || token!=generation || wasDemo!=demo)return@post
                    val current=map.fix?:return@post
                    if(result.isNotEmpty() && metersBetween(current,p)<250){
                        publishRoads(p,heading,result,lookahead)
                    }
                }
            }
        }
        // Keep a useful previous scene instead of replacing a wide scene with
        // a narrow one. Only use the phone's loaded tiles before a scene exists,
        // or when the old scene is too far/expired.
        if((lastSceneAt==0L || moved>250 || now-lastSceneAt>24000) &&
            (lastRoadFallback==0L || now-lastRoadFallback>=3000)){
            lastRoadFallback=now
            val fallback=map.nearbyRoads(p,limit,heading)
            if(fallback.isNotEmpty())publishRoads(p,heading,fallback,lookahead)
        }
    }
    private fun publishRoads(p:Geo,heading:Double,edges:List<RoadEdge>,lookahead:List<LocalPoint>){
        val limit=TransferPolicy.roadLimit(ble.maxFrameBytes)
        if(limit==0)return
        val selected=selectRoads(edges,limit,heading,lookahead)
        if(selected.isEmpty())return
        ble.send(RoadSceneWire.encode(p,selected))
        lastSceneAt=SystemClock.elapsedRealtime();lastSceneAnchor=p;lastSceneHeading=heading
    }
    private val ticker=object:Runnable{override fun run(){
        tick()
        val period=TransferPolicy.DEMO_TICK_MS
        if(alive)handler.postDelayed(this,period)
    }}
    override fun onStart(){super.onStart();ble.setForeground(true);roadForeground=true;map.startMap();startGps();handler.removeCallbacks(ticker);handler.postDelayed(ticker,1000)}
    override fun onResume(){super.onResume();map.resumeMap()}
    override fun onPause(){map.pauseMap();super.onPause()}
    override fun onSaveInstanceState(outState:Bundle){super.onSaveInstanceState(outState);map.saveMap(outState)}
    override fun onLowMemory(){super.onLowMemory();map.lowMemory()}
    override fun onStop(){
        roadForeground=false;ble.setForeground(false)
        handler.removeCallbacks(ticker)
        if(gpsOn)try{location.removeUpdates(listener)}catch(_:Exception){}
        gpsOn=false
        if(running){stop();guidance.text="Đã tạm dừng khi rời app"}
        map.stopMap();super.onStop()
    }
    override fun onDestroy(){
        alive=false;handler.removeCallbacksAndMessages(null);map.close();ble.dispose();io.shutdownNow();roadIo.shutdownNow();super.onDestroy()
    }
}
