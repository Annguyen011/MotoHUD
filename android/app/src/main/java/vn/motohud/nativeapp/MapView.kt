package vn.motohud.nativeapp

import android.content.Context
import android.graphics.Color
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.MultiLineString
import org.maplibre.geojson.Point
import kotlin.math.*

/** GPU vector map: no raster tile upscaling. Road context is real visible
 * transportation geometry from OpenFreeMap, not a made-up intersection. */
class RoadMap(context: Context): FrameLayout(context) {
    private val density=resources.displayMetrics.density
    private val view: MapView
    private val status: TextView
    private var map: MapLibreMap?=null
    private var currentStyle: Style?=null
    private var closed=false
    private var dark=false
    private var dayStyle="bright"
    private var center=Geo(16.0,108.2)
    private var zoom=11.0
    var follow=true
    var navigating=false
    var route:Route?=null
        set(value){field=value; drawRoute()}
    var fix:Geo?=null
        private set
    var heading=0.0
        private set
    var demo=false
    var longTap:((Geo)->Unit)?=null
    var placeTap:((Place)->Unit)?=null
    private var selectedPlace:Place?=null
    private var searchPlaces:List<Place> = emptyList()
    private var lastCameraFix:Geo?=null
    private var lastCameraHeading=0.0
    private var fitted:Route?=null
    private var roads=arrayOf<String>()

    init {
        MapLibre.getInstance(context)
        view=MapView(context)
        view.onCreate(null)
        addView(view,LayoutParams(-1,-1))
        status=TextView(context).apply{
            text="Đang tải bản đồ vector…"; textSize=12f
            setTextColor(Color.WHITE); setBackgroundColor(0xD9233747.toInt())
            setPadding(12,8,12,8);setOnClickListener{loadStyle()}
        }
        addView(status,LayoutParams(-2,-2,Gravity.TOP or Gravity.START))
        // Attribution remains visible even if a third-party style changes its metadata.
        val attribution=TextView(context).apply{
            text="OpenFreeMap • © OpenMapTiles • © OpenStreetMap";textSize=9f
            setTextColor(0xFF334155.toInt());setBackgroundColor(0xDFFFFFFF.toInt())
            setPadding(6,3,6,3)
        }
        addView(attribution,LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.START))
        view.addOnDidFailLoadingMapListener { error ->
            if(!closed){status.visibility=View.VISIBLE;status.text="Lỗi bản đồ — chạm để thử lại";android.util.Log.w("MotoHUD_MAP",error)}
        }
        view.getMapAsync { m ->
            if(closed)return@getMapAsync
            map=m
            m.uiSettings.isRotateGesturesEnabled=false
            m.uiSettings.isTiltGesturesEnabled=false
            m.addOnCameraMoveStartedListener { reason ->
                if(reason==MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE)follow=false
            }
            m.addOnCameraIdleListener {
                val cp=m.cameraPosition
                if(!follow)cp.target?.let{center=Geo(it.latitude,it.longitude)}
                zoom=cp.zoom
            }
            m.addOnMapClickListener { ll ->
                val tap=m.projection.toScreenLocation(ll)
                val hit=searchPlaces.minByOrNull{
                    val screen=m.projection.toScreenLocation(latLng(it.point))
                    hypot((screen.x-tap.x).toDouble(),(screen.y-tap.y).toDouble())
                }
                if(hit!=null){
                    val screen=m.projection.toScreenLocation(latLng(hit.point))
                    if(hypot((screen.x-tap.x).toDouble(),(screen.y-tap.y).toDouble())<28*density){
                        placeTap?.invoke(hit);true
                    }else false
                }else false
            }
            m.addOnMapLongClickListener { ll ->
                longTap?.invoke(Geo(ll.latitude,ll.longitude));true
            }
            loadStyle()
            camera(false)
        }
    }
    private fun point(g:Geo)=Point.fromLngLat(g.lon,g.lat)
    private fun latLng(g:Geo)=LatLng(g.lat,g.lon)
    private fun emptyFeatures()=FeatureCollection.fromFeatures(emptyList<Feature>())

    private fun loadStyle() {
        val m=map?:return
        currentStyle=null;roads=emptyArray()
        status.text="Đang tải bản đồ vector…";status.visibility=View.VISIBLE
        val uri=if(dark)"https://tiles.openfreemap.org/styles/dark" else "https://tiles.openfreemap.org/styles/$dayStyle"
        m.setStyle(Style.Builder().fromUri(uri)) { style ->
            if(closed)return@setStyle
            try {
                roads=style.layers.filterIsInstance<LineLayer>()
                    .filter{it.sourceLayer=="transportation"}.map{it.id}.toTypedArray()
                style.addSource(GeoJsonSource("moto-route",emptyFeatures()))
                style.addSource(GeoJsonSource("moto-location",emptyFeatures()))
                style.addSource(GeoJsonSource("moto-destination",emptyFeatures()))
                style.addSource(GeoJsonSource("moto-search",emptyFeatures()))
                style.addLayer(LineLayer("moto-route-border","moto-route").withProperties(
                    lineColor(if(dark)Color.rgb(6,48,88) else Color.rgb(32,82,154)),lineWidth(9.5f),lineCap(Property.LINE_CAP_ROUND),lineJoin(Property.LINE_JOIN_ROUND)))
                style.addLayer(LineLayer("moto-route-main","moto-route").withProperties(
                    lineColor(if(dark)Color.rgb(66,207,255) else Color.rgb(31,112,244)),lineWidth(6.5f),lineCap(Property.LINE_CAP_ROUND),lineJoin(Property.LINE_JOIN_ROUND)))
                style.addLayer(CircleLayer("moto-search-pins","moto-search").withProperties(
                    circleColor(Color.rgb(224,93,50)),circleRadius(5.5f),circleStrokeWidth(2f),circleStrokeColor(Color.WHITE)))
                style.addLayer(CircleLayer("moto-destination-pin","moto-destination").withProperties(
                    circleColor(Color.rgb(215,78,51)),circleRadius(10f),circleStrokeWidth(3f),circleStrokeColor(Color.WHITE)))
                style.addLayer(CircleLayer("moto-position-halo","moto-location").withProperties(
                    circleColor(Color.rgb(37,112,255)),circleRadius(17f),circleOpacity(.20f)))
                style.addLayer(CircleLayer("moto-position-dot","moto-location").withProperties(
                    circleColor(Color.rgb(18,99,243)),circleRadius(8f),circleStrokeWidth(3f),circleStrokeColor(Color.WHITE)))
                currentStyle=style;drawRoute();drawFix();status.visibility=View.GONE
                fitted?.let{fitRoute(it)}
            } catch(e:Exception) {
                android.util.Log.e("MotoHUD_MAP","style",e)
                status.text="Lỗi hiển thị — chạm để thử lại";status.visibility=View.VISIBLE
            }
        }
    }
    private fun drawRoute(){
        val style=currentStyle?:return
        val r=route
        val geo=if(r!=null && r.points.size>=2) FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(r.points.map{point(it)}))) else emptyFeatures()
        style.getSourceAs<GeoJsonSource>("moto-route")?.setGeoJson(geo)
        val end=selectedPlace?.point?:r?.points?.lastOrNull()
        style.getSourceAs<GeoJsonSource>("moto-search")?.setGeoJson(
            FeatureCollection.fromFeatures(searchPlaces.filter{it!=selectedPlace}.map{Feature.fromGeometry(point(it.point))}))
        style.getSourceAs<GeoJsonSource>("moto-destination")?.setGeoJson(if(end!=null)FeatureCollection.fromFeature(Feature.fromGeometry(point(end)))else emptyFeatures())
    }
    private fun drawFix(){
        val g=fix
        currentStyle?.getSourceAs<GeoJsonSource>("moto-location")?.setGeoJson(
            if(g!=null)FeatureCollection.fromFeature(Feature.fromGeometry(point(g)))else emptyFeatures())
    }
    val hasSelection get()=selectedPlace!=null
    fun previewPlace(place:Place,places:List<Place> = listOf(place)){
        selectedPlace=place;searchPlaces=places;follow=false;fitted=null
        center=place.point;zoom=17.0;drawRoute();camera(true)
    }
    fun clearSearch(){selectedPlace=null;searchPlaces=emptyList();drawRoute()}
    private fun camera(smooth:Boolean){
        val m=map?:return
        val cp=CameraPosition.Builder().target(latLng(center)).zoom(zoom)
            .bearing(if(navigating && follow)heading else 0.0)
            .tilt(0.0).build()
        val update=CameraUpdateFactory.newCameraPosition(cp)
        if(smooth)m.easeCamera(update,if(navigating && demo)220 else 650)else m.moveCamera(update)
    }
    fun recenter(g:Geo,z:Int?=null){lastCameraFix=null;center=g;fitted=null;if(z!=null)zoom=z.toDouble().coerceIn(3.0,20.0);camera(false)}
    fun zoomBy(d:Int){zoom=(zoom+d).coerceIn(3.0,20.0);fitted=null;camera(false)}
    fun setFix(g:Geo?,h:Double){
        val old=fix;fix=g;heading=h
        if(old!=g)drawFix()
        if(g!=null && follow){
            val previous=lastCameraFix
            val delta=abs((heading-lastCameraHeading+540)%360-180)
            if(previous==null || metersBetween(previous,g)>0.4 || (navigating && delta>1.5)){
                center=g;fitted=null;lastCameraFix=g;lastCameraHeading=heading;camera(true)
            }
        }
    }
    fun showRoute(r:Route){route=r;follow=false;fitted=r;fitRoute(r)}
    private fun fitRoute(r:Route) {
        val m=map?:return
        if(width<80 || height<80){post{if(!closed && fitted===r && width>=80 && height>=80)fitRoute(r)};return}
        try{
            val b=LatLngBounds.Builder()
            r.points.forEach{b.include(latLng(it))}
            m.moveCamera(CameraUpdateFactory.newLatLngBounds(b.build(),0.0,0.0,(28*density).roundToInt()))
        }catch(_:Exception){center=r.points.first();zoom=16.0;camera(false)}
    }
    fun toggleTheme():Boolean {dark=!dark;loadStyle();return dark}
    fun setDayStyle(style:String){
        require(style in listOf("bright","positron","liberty"))
        dayStyle=style;dark=false;loadStyle()
    }

    // Immediate fallback while the background road tile cache loads. Query
    // transportation in loaded source tiles, beyond the rendered viewport.
    fun nearbyRoads(anchor:Geo,limit:Int,heading:Double):List<RoadEdge> {
        val m=map?:return emptyList()
        val style=currentStyle?:return emptyList()
        if(roads.isEmpty() || width<80 || height<80 || limit<=0)return emptyList()
        if(!follow || zoom<14.5 || metersBetween(anchor,center)>180)return emptyList()
        return try {
            val loaded=style.sources.filterIsInstance<VectorSource>().flatMap{
                runCatching{it.querySourceFeatures(arrayOf("transportation"),null)}.getOrDefault(emptyList())
            }
            val features=loaded.ifEmpty{m.queryRenderedFeatures(RectF(0f,0f,view.width.toFloat(),view.height.toFloat()),*roads)}
            val list=ArrayList<RoadEdge>()
            val cosLat=cos(Math.toRadians(anchor.lat)).coerceAtLeast(.01)
            for(f in features.take(1200)){
                val props=f.properties()
                val category=props?.get("class")?.takeIf{it.isJsonPrimitive}?.asString.orEmpty()
                if(category in listOf("path","track","rail","transit","ferry","aerialway","pier"))continue
                val kind=if(category in listOf("motorway","trunk","primary","secondary","tertiary"))2 else 1
                val geom=f.geometry()
                val lines=when(geom){
                    is LineString->listOf(geom.coordinates())
                    is MultiLineString->geom.coordinates()
                    else->emptyList()
                }
                for(line in lines){
                    // Preserve real junctions while removing sub-pixel bends,
                    // so more complete road shapes fit into the same BLE packet.
                    val local=simplifyRoad(line.map{
                        LocalPoint((it.longitude()-anchor.lon)*111320*cosLat,
                            (it.latitude()-anchor.lat)*110540)
                    })
                    for(i in 1 until local.size){
                        val a=local[i-1];val b=local[i]
                        clipRoad(a.x,a.y,b.x,b.y,kind)?.let{list.add(it)}
                        if(list.size>=1800)break
                    }
                    if(list.size>=1800)break
                }
                if(list.size>=1800)break
            }
            selectRoads(list,limit,heading)
        }catch(e:Exception){android.util.Log.w("MotoHUD_MAP","road context",e);emptyList()}
    }
    fun startMap(){view.onStart()}
    fun resumeMap(){view.onResume()}
    fun pauseMap(){view.onPause()}
    fun stopMap(){view.onStop()}
    fun saveMap(b:Bundle){view.onSaveInstanceState(b)}
    fun lowMemory(){view.onLowMemory()}
    fun close(){if(!closed){closed=true;currentStyle=null;map=null;view.onDestroy()}}
}
