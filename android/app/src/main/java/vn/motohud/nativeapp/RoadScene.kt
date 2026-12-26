package vn.motohud.nativeapp

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

const val ROAD_RADIUS=1200
data class RoadEdge(val x1:Int,val y1:Int,val x2:Int,val y2:Int,val kind:Int)
fun clipRoad(x1:Double,y1:Double,x2:Double,y2:Double,kind:Int):RoadEdge? {
    if(!x1.isFinite() || !y1.isFinite() || !x2.isFinite() || !y2.isFinite())return null
    val dx=x2-x1;val dy=y2-y1
    val p=doubleArrayOf(-dx,dx,-dy,dy);val q=doubleArrayOf(x1+ROAD_RADIUS,ROAD_RADIUS-x1,y1+ROAD_RADIUS,ROAD_RADIUS-y1)
    var lo=0.0;var hi=1.0
    for(i in 0..3){
        if(abs(p[i])<1e-8){if(q[i]<0)return null;continue}
        val r=q[i]/p[i]
        if(p[i]<0){if(r>hi)return null;lo=max(lo,r)}else{if(r<lo)return null;hi=min(hi,r)}
    }
    val a=(x1+dx*lo).roundToInt();val b=(y1+dy*lo).roundToInt()
    val c=(x1+dx*hi).roundToInt();val d=(y1+dy*hi).roundToInt()
    if(hypot((c-a).toDouble(),(d-b).toDouble())<4)return null
    return RoadEdge(a,b,c,d,kind.coerceIn(1,2))
}
data class LocalPoint(val x:Double,val y:Double)
fun simplifyRoad(points:List<LocalPoint>,epsilon:Double=2.8):List<LocalPoint>{
    if(points.size<3)return points
    val keep=BooleanArray(points.size)
    keep[0]=true;keep[points.lastIndex]=true
    val todo=java.util.ArrayDeque<Pair<Int,Int>>()
    todo.add(0 to points.lastIndex)
    while(todo.isNotEmpty()){
        val (a,b)=todo.removeLast()
        val start=points[a];val end=points[b]
        val dx=end.x-start.x;val dy=end.y-start.y;val den=dx*dx+dy*dy
        var best=-1;var worst=epsilon*epsilon
        for(i in a+1 until b){
            val x=points[i].x-start.x;val y=points[i].y-start.y
            val t=if(den<1e-8)0.0 else ((x*dx+y*dy)/den).coerceIn(0.0,1.0)
            val err=(x-dx*t)*(x-dx*t)+(y-dy*t)*(y-dy*t)
            if(err>worst){worst=err;best=i}
        }
        if(best>=0){keep[best]=true;todo.add(a to best);todo.add(best to b)}
    }
    return points.filterIndexed{i,_->keep[i]}
}
fun selectRoads(roads:List<RoadEdge>,limit:Int,heading:Double=0.0,lookahead:List<LocalPoint> = emptyList()):List<RoadEdge> {
    // Deduplicate carriageways/layer casing duplicates to reduce BLE load.
    fun key(v:RoadEdge):String{
        val a="${(v.x1/4.0).roundToInt()},${(v.y1/4.0).roundToInt()}"
        val b="${(v.x2/4.0).roundToInt()},${(v.y2/4.0).roundToInt()}"
        return if(a<b)"$a:$b"else"$b:$a"
    }
    val angle=Math.toRadians(heading)
    val aheadX=sin(angle);val aheadY=cos(angle)
    fun distance(v:RoadEdge,x:Double,y:Double):Double{
        val dx=(v.x2-v.x1).toDouble();val dy=(v.y2-v.y1).toDouble()
        val den=dx*dx+dy*dy
        val t=if(den==0.0)0.0 else (((x-v.x1)*dx+(y-v.y1)*dy)/den).coerceIn(0.0,1.0)
        return hypot(v.x1+t*dx-x,v.y1+t*dy-y)
    }
    val cap=limit.coerceIn(0,160)
    if(cap==0)return emptyList()
    val unique=roads.sortedByDescending{it.kind}.distinctBy{key(it)}
    // Reserve seats for upcoming junctions, not just the 80 nearest segments.
    // No points are manufactured; each selected edge is from an actual tile.
    val selected=LinkedHashSet<RoadEdge>()
    fun selectAt(point:LocalPoint,n:Int){
        if(n<=0)return
        val x=point.x;val y=point.y
        val candidates=unique.asSequence().filter{it !in selected}.map{
            it to (distance(it,x,y)-if(it.kind==2)20.0 else 0.0)
        }.sortedBy{it.second}.take(n).map{it.first}.toList()
        selected.addAll(candidates)
    }
    val targets=if(lookahead.isNotEmpty())lookahead.take(4)
        else listOf(30.0, 300.0, 600.0, 900.0).map{LocalPoint(aheadX*it,aheadY*it)}
    selectAt(LocalPoint(0.0,0.0),(cap*.30).roundToInt())
    for((i,target) in targets.withIndex()){
        val n=(cap-selected.size)/(targets.size-i)
        selectAt(target,n)
    }
    if(selected.size<cap)selectAt(LocalPoint(0.0,0.0),cap-selected.size)
    return selected.take(cap)
}
/** Sample the real upcoming route by along-route distance, not a straight ray.
 * Constant number of binary searches even on a long route. */
fun routeLookahead(anchor:Geo,route:Route,along:Double):List<LocalPoint>{
    val cl=cos(Math.toRadians(anchor.lat)).coerceAtLeast(.01)
    return listOf(180.0,420.0,700.0,950.0).map{
        val p=pointAtDistance(route,along+it)
        LocalPoint(((p.lon-anchor.lon+540)%360-180)*111320*cl,(p.lat-anchor.lat)*110540)
    }.distinct()
}
object RoadSceneWire {
    // 0x0C: anchor lat/lon E7, count, N*(two local meter endpoints + class).
    fun segmentLimit(maxFrame:Int)=((maxFrame-14)/9).coerceIn(0,160)
    fun encode(anchor:Geo,edges:List<RoadEdge>):ByteArray{
        val n=edges.size.coerceAtMost(160)
        val b=ByteBuffer.allocate(9+9*n).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt((anchor.lat*1e7).roundToInt());b.putInt((anchor.lon*1e7).roundToInt())
        b.put(n.toByte())
        for(e in edges.take(n)){
            b.putShort(e.x1.coerceIn(-ROAD_RADIUS,ROAD_RADIUS).toShort());b.putShort(e.y1.coerceIn(-ROAD_RADIUS,ROAD_RADIUS).toShort())
            b.putShort(e.x2.coerceIn(-ROAD_RADIUS,ROAD_RADIUS).toShort());b.putShort(e.y2.coerceIn(-ROAD_RADIUS,ROAD_RADIUS).toShort())
            b.put(e.kind.coerceIn(1,2).toByte())
        }
        return Wire.frame(12,b.array())
    }
}
