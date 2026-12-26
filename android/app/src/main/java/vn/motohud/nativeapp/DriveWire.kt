package vn.motohud.nativeapp

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** Interpolate a point on the exact route polyline, by accumulated meters. */
fun pointAtDistance(r:Route,distance:Double):Geo{
    val d=distance.coerceIn(0.0,r.cumulative.last())
    val n=r.points.lastIndex
    if(d<=0)return r.points.first()
    if(d>=r.cumulative.last())return r.points.last()
    var lo=0;var hi=n
    while(hi-lo>1){val mid=(lo+hi)/2;if(r.cumulative[mid]<=d)lo=mid else hi=mid}
    val den=r.cumulative[hi]-r.cumulative[lo]
    val t=if(den<=0)0.0 else ((d-r.cumulative[lo])/den).coerceIn(0.0,1.0)
    val a=r.points[lo];val b=r.points[hi]
    return Geo(a.lat+(b.lat-a.lat)*t,a.lon+(b.lon-a.lon)*t)
}
/** Keep a 250m trail and up to 1600m ahead, including actual destination.
 * Never replace arrival with two identical destination coordinates.
 * Simplify in local meters; if needed trim the distant ends, not corners. */
fun driveWindow(r:Route,m:Match,limit:Int):List<Geo>{
    val cap=limit.coerceIn(2,56)
    val from=(m.along-250).coerceAtLeast(0.0)
    val to=(m.along+1600).coerceAtMost(r.cumulative.last())
    val points=ArrayList<Geo>()
    points.add(pointAtDistance(r,from))
    var lo=0;var hi=r.cumulative.size
    while(lo<hi){val mid=(lo+hi)/2;if(r.cumulative[mid]<=from)lo=mid+1 else hi=mid}
    for(i in lo until r.points.size){
        if(r.cumulative[i]>=to)break
        points.add(r.points[i])
    }
    points.add(pointAtDistance(r,to))
    val unique=points.fold(ArrayList<Geo>()){a,p->
        if(a.isEmpty()||metersBetween(a.last(),p)>0.05)a.add(p)
        a
    }
    if(unique.size<2)return emptyList()
    val cosLat=cos(Math.toRadians(m.projected.lat)).coerceAtLeast(.01)
    fun toLocal(g:Geo)=LocalPoint((g.lon-m.projected.lon)*111320*cosLat,(g.lat-m.projected.lat)*110540)
    fun toGeo(g:LocalPoint)=Geo(m.projected.lat+g.y/110540,m.projected.lon+g.x/(111320*cosLat))
    val local=unique.map{toLocal(it)}
    var simplified=simplifyRoad(local,1.0)
    var tolerance=1.0
    while(simplified.size>cap && tolerance<6.0){
        tolerance*=1.5;simplified=simplifyRoad(local,tolerance)
    }
    if(simplified.size<=cap)return simplified.map{toGeo(it)}
    // Dense geometry: retain a contiguous sequence around current position.
    // No skipping across complex intersections merely to meet the packet cap.
    val closest=simplified.indices.minByOrNull{hypot(simplified[it].x,simplified[it].y)}?:0
    val first=(closest-cap/3).coerceIn(0,simplified.size-cap)
    return simplified.subList(first,first+cap).map{toGeo(it)}
}

object DriveWire {
    // 0x0E v1: flags, same pose/heading, next turn, and route window in
    // ONE frame. Route points are signed E5 offsets around the pose E7.
    // Keep the legacy wire types for old SD mode.
    fun encode(p:Geo,speed:Int,heading:Int,turn:Int,distance:Int,street:String,
               path:List<Geo>,active:Boolean,demo:Boolean):ByteArray{
        require(p.lat.isFinite() && p.lon.isFinite() && abs(p.lat)<=85.0511 && abs(p.lon)<=180)
        val name=Wire.utf(street)
        val lat=(p.lat*1e7).roundToInt();val lon=(p.lon*1e7).roundToInt()
        val local=if(active)path.take(56).map{
            val dy=((it.lat*1e7-lat)/100.0).roundToInt()
            val dx=((it.lon*1e7-lon)/100.0).roundToInt()
            require(dy in -32768..32767 && dx in -32768..32767){"Route outside local window"}
            dy to dx
        }else emptyList()
        val b=ByteBuffer.allocate(18+name.size+local.size*4).order(ByteOrder.LITTLE_ENDIAN)
        b.put(1);b.put(((if(active)1 else 0) or (if(demo)2 else 0)).toByte())
        b.putInt(lat);b.putInt(lon);b.put(speed.coerceIn(0,255).toByte());b.putShort(((heading%360+360)%360).toShort())
        b.putShort(distance.coerceIn(0,65535).toShort());b.put(turn.coerceIn(0,7).toByte())
        b.put(name.size.toByte());b.put(local.size.toByte())
        b.put(name);for((dy,dx) in local){b.putShort(dy.toShort());b.putShort(dx.toShort())}
        return Wire.frame(14,b.array())
    }
}
