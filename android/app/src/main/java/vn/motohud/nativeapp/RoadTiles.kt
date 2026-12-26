package vn.motohud.nativeapp

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import kotlin.math.*

/** Download only the few vector tiles that contain the local driving view.
 * Same OpenFreeMap data as the visible phone map, independent of its camera.
 * All network, protobuf decoding and road simplification run off the UI thread.
 */
internal data class RoadTile(val z:Int,val x:Int,val y:Int)
internal data class GeoRoad(val points:List<Geo>,val kind:Int)

internal fun roadTileKeys(anchor:Geo,heading:Double,lookahead:List<LocalPoint> = emptyList()):List<RoadTile> {
    val c=cos(Math.toRadians(anchor.lat.coerceIn(-85.0,85.0))).coerceAtLeast(.087)
    // Keep roughly kilometre-sized tiles, including at high latitudes.
    val z=(14+log2(c).roundToInt()).coerceIn(10,14)
    val n=1 shl z
    fun tx(lon:Double)=floor((lon+180.0)/360.0*n).toInt()
    fun ty(lat:Double):Int {
        val r=Math.toRadians(lat.coerceIn(-85.05112878,85.05112878))
        return floor((1.0-asinh(tan(r))/PI)/2.0*n).toInt().coerceIn(0,n-1)
    }
    val dlat=ROAD_RADIUS/110540.0
    val dlon=ROAD_RADIUS/(111320.0*c)
    val cx=tx(anchor.lon);val cy=ty(anchor.lat)
    val a=Math.toRadians(heading)
    val fx=tx(anchor.lon+sin(a)*650.0/(111320*c))
    val fy=ty(anchor.lat+cos(a)*650.0/110540)
    val routeTiles=lookahead.map{
        tx(anchor.lon+it.x/(111320*c)) to ty(anchor.lat+it.y/110540)
    }
    val keys=ArrayList<Pair<RoadTile,Double>>()
    for(x in tx(anchor.lon-dlon)..tx(anchor.lon+dlon)){
        for(y in ty(anchor.lat+dlat)..ty(anchor.lat-dlat)){
            val wrapped=((x%n)+n)%n
            // Current GPS tile first, then the forward tile, then surrounding tiles.
            val score=if(x==cx && y==cy)-10.0 else if(routeTiles.any{it.first==x && it.second==y})-8.0 else if(x==fx&&y==fy)-5.0
                else min(hypot((x-cx).toDouble(),(y-cy).toDouble()),hypot((x-fx).toDouble(),(y-fy).toDouble()))
            keys.add(RoadTile(z,wrapped,y) to score)
        }
    }
    return keys.sortedBy{it.second}.map{it.first}.distinct().take(if(lookahead.isEmpty())9 else 12)
}

private class Pb(private val bytes:ByteArray,private var pos:Int=0,private val end:Int=bytes.size) {
    fun more()=pos<end
    fun uint():Long {
        var value=0L
        for(shift in 0..63 step 7){
            require(pos<end){"Truncated vector tile"}
            val b=bytes[pos++].toInt() and 255
            if(shift==63)require(b<=1){"Invalid varint"}
            value=value or ((b and 127).toLong() shl shift)
            if(b and 128==0)return value
        }
        error("Invalid protobuf varint")
    }
    fun tag():Int {val x=uint();require(x in 1L..Int.MAX_VALUE.toLong());return x.toInt()}
    private fun size():Int {
        val v=uint();require(v>=0 && v<=end-pos);return v.toInt()
    }
    fun sub():Pb {val n=size();val r=Pb(bytes,pos,pos+n);pos+=n;return r}
    fun string():String {
        val n=size();require(n<=65536);val s=String(bytes,pos,n,Charsets.UTF_8);pos+=n;return s
    }
    fun skip(wire:Int){
        when(wire){
            0->uint()
            1->{require(end-pos>=8);pos+=8}
            2->{val n=size();pos+=n}
            5->{require(end-pos>=4);pos+=4}
            else->error("Unsupported protobuf wire $wire")
        }
    }
    fun packed(out:MutableList<Int>,wire:Int,limit:Int){
        fun append(v:Long){require(v in 0L..0xffffffffL && out.size<limit);out.add(v.toInt())}
        if(wire==2){val r=sub();while(r.more())append(r.uint())}
        else if(wire==0)append(uint())
        else error("Bad packed field")
    }
}

/** Minimal, bounded decoder for MVT transportation LineString features.
 * Other layers and properties are intentionally ignored. The route itself
 * still comes from OSRM; no invented roads are used if a tile is unavailable.
 */
internal object MvtRoadDecoder {
    private val major=setOf("motorway","trunk","primary","secondary","tertiary")
    private val minor=setOf("minor","service","street","street_limited","residential","living_street","unclassified","road","motorway_link","trunk_link","primary_link","secondary_link","tertiary_link")
    private fun value(r:Pb):String {
        var s=""
        while(r.more()){
            val t=r.tag()
            if(t==10)s=r.string() else r.skip(t and 7)
        }
        return s
    }
    private fun decodeLine(commands:List<Int>,tile:RoadTile,extent:Int,kind:Int):List<GeoRoad> {
        val out=ArrayList<GeoRoad>()
        var line=ArrayList<Geo>()
        var x=0L;var y=0L;var i=0
        fun zig(v:Int)=((v ushr 1) xor -(v and 1)).toLong()
        fun finish(){if(line.size>=2)out.add(GeoRoad(line,kind));line=ArrayList()}
        val n=(1 shl tile.z).toDouble()
        while(i<commands.size){
            val command=commands[i++]
            val id=command and 7;val count=command ushr 3
            if(id!=1 && id!=2)return emptyList()
            if(count==0 || count>(commands.size-i)/2)return emptyList()
            repeat(count){
                x+=zig(commands[i++]);y+=zig(commands[i++])
                if(abs(x)>extent*4L || abs(y)>extent*4L)return emptyList()
                if(id==1)finish()
                val gx=(tile.x+x.toDouble()/extent)/n
                val gy=(tile.y+y.toDouble()/extent)/n
                val lon=((gx*360.0)%360.0+360.0)%360.0-180.0
                val lat=Math.toDegrees(atan(sinh(PI*(1-2*gy))))
                if(lat.isFinite() && lon.isFinite())line.add(Geo(lat,lon))
            }
        }
        finish();return out
    }
    private fun layer(r:Pb,tile:RoadTile):List<GeoRoad>{
        var name="";var extent=4096
        val features=ArrayList<Pb>();val keys=ArrayList<String>();val values=ArrayList<String>()
        while(r.more()){
            val t=r.tag()
            when(t){
                10->{name=r.string();if(name!="transportation")return emptyList()}
                18->{val f=r.sub();if(features.size<16000)features.add(f)}
                26->{val k=r.string();require(keys.size<65536);keys.add(k)}
                34->{require(values.size<65536);values.add(value(r.sub()))}
                40->{val n=r.uint();require(n in 1L..65536L);extent=n.toInt()}
                else->r.skip(t and 7)
            }
        }
        if(name!="transportation")return emptyList()
        val classIndex=keys.indexOf("class")
        if(classIndex<0)return emptyList()
        val out=ArrayList<GeoRoad>()
        var totalPoints=0
        for(f in features){
            val tags=ArrayList<Int>();val geometry=ArrayList<Int>()
            var type=0
            while(f.more()){
                val t=f.tag()
                when(t ushr 3){
                    2->f.packed(tags,t and 7,2048)
                    3->if(t and 7==0)type=f.uint().toInt() else f.skip(t and 7)
                    4->f.packed(geometry,t and 7,64000)
                    else->f.skip(t and 7)
                }
            }
            if(type!=2)continue
            var category=""
            for(i in 0 until tags.size-1 step 2){
                if(tags[i]==classIndex){category=values.getOrNull(tags[i+1]).orEmpty();break}
            }
            val kind=when(category){in major->2;in minor->1;else->0}
            if(kind==0)continue
            val lines=decodeLine(geometry,tile,extent,kind)
            totalPoints+=lines.sumOf{it.points.size}
            if(totalPoints>60000)break
            out.addAll(lines)
        }
        return out
    }
    fun decode(bytes:ByteArray,tile:RoadTile):List<GeoRoad>{
        require(bytes.size<=6*1024*1024)
        val r=Pb(bytes);val out=ArrayList<GeoRoad>()
        while(r.more()){
            val t=r.tag()
            if(t==26)out.addAll(layer(r.sub(),tile)) else r.skip(t and 7)
        }
        return out
    }
}

internal class RoadTileCache {
    private val cache=object:LinkedHashMap<RoadTile,List<GeoRoad>>(16,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<RoadTile,List<GeoRoad>>?)=size>12
    }
    private val failed=HashMap<RoadTile,Long>()
    private fun readBounded(stream:InputStream,limit:Int):ByteArray {
        val out=ByteArrayOutputStream();val buf=ByteArray(8192)
        while(true){
            if(Thread.currentThread().isInterrupted)throw InterruptedException()
            val n=stream.read(buf);if(n<0)break
            require(out.size()+n<=limit){"Vector tile too large"};out.write(buf,0,n)
        }
        return out.toByteArray()
    }
    private fun fetch(tile:RoadTile):List<GeoRoad>{
        val url=URL("https://tiles.openfreemap.org/planet/latest/${tile.z}/${tile.x}/${tile.y}.pbf")
        val c=url.openConnection() as HttpURLConnection
        c.connectTimeout=3500;c.readTimeout=4500
        c.setRequestProperty("User-Agent","MotoHUD-Explore/3.1")
        c.setRequestProperty("Accept-Encoding","gzip")
        try{
            if(c.responseCode==204 || c.responseCode==404)return emptyList()
            check(c.responseCode in 200..299){"Vector tile HTTP ${c.responseCode}"}
            val raw=c.inputStream.use{readBounded(it,6*1024*1024)}
            val data=if(raw.size>=2 && raw[0]==31.toByte() && raw[1]==139.toByte())
                GZIPInputStream(ByteArrayInputStream(raw)).use{readBounded(it,6*1024*1024)} else raw
            return MvtRoadDecoder.decode(data,tile)
        }finally{c.disconnect()}
    }
    fun scene(anchor:Geo,heading:Double,limit:Int,lookahead:List<LocalPoint> = emptyList()):List<RoadEdge>{
        val now=System.currentTimeMillis()
        failed.entries.removeIf{now-it.value>30000}
        val keys=roadTileKeys(anchor,heading,lookahead)
        val began=System.nanoTime()
        for(key in keys){
            if(Thread.currentThread().isInterrupted || System.nanoTime()-began>9_000_000_000L)break
            if(cache.containsKey(key)||failed.containsKey(key))continue
            try{cache[key]=fetch(key)}catch(_:InterruptedException){Thread.currentThread().interrupt();break}
            catch(_:Exception){failed[key]=now}
        }
        val rows=ArrayList<RoadEdge>()
        val cl=cos(Math.toRadians(anchor.lat)).coerceAtLeast(.01)
        for(key in keys){
            for(road in cache[key].orEmpty()){
                val points=simplifyRoad(road.points.map{
                    LocalPoint(((it.lon-anchor.lon+540)%360-180)*111320*cl,(it.lat-anchor.lat)*110540)
                },3.0)
                for(i in 1 until points.size){
                    val a=points[i-1];val b=points[i]
                    clipRoad(a.x,a.y,b.x,b.y,road.kind)?.let{rows.add(it)}
                }
            }
        }
        return selectRoads(rows,limit,heading,lookahead)
    }
}
