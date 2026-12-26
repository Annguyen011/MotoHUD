package vn.motohud.nativeapp

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import java.util.Calendar

data class Geo(val lat: Double, val lon: Double)
data class Step(val point: Geo, val road: String, val maneuver: Int, val along: Double)
data class Route(val points: List<Geo>, val steps: List<Step>, val meters: Double, val seconds: Double) {
    val cumulative = DoubleArray(points.size).also { a ->
        for (i in 1 until points.size) a[i] = a[i - 1] + metersBetween(points[i - 1], points[i])
    }
}
data class Match(val segment: Int, val projected: Geo, val along: Double, val error: Double)
fun metersBetween(a: Geo, b: Geo): Double {
    val dlat = Math.toRadians(b.lat-a.lat)
    val dlon = Math.toRadians(b.lon-a.lon)
    val h = sin(dlat/2).pow(2) + cos(Math.toRadians(a.lat))*cos(Math.toRadians(b.lat))*sin(dlon/2).pow(2)
    return 6371000.0 * 2 * asin(sqrt(h.coerceIn(0.0,1.0)))
}
fun bearing(a: Geo,b: Geo): Double {
    val p = Math.toRadians(a.lat); val q=Math.toRadians(b.lat); val l=Math.toRadians(b.lon-a.lon)
    return (Math.toDegrees(atan2(sin(l)*cos(q), cos(p)*sin(q)-sin(p)*cos(q)*cos(l)))+360)%360
}
fun matchRoute(r: Route, p: Geo, previous: Int = -1): Match {
    // Search a local window first; fall back to global if far from that window.
    val cosLat=cos(Math.toRadians(p.lat)).coerceAtLeast(0.01)
    fun scan(start: Int, end: Int): Match {
        var best=Match(0,r.points[0],0.0,Double.MAX_VALUE)
        for(i in start..end) {
            val a=r.points[i]; val b=r.points[i+1]
            val ax=(a.lon-p.lon)*cosLat; val ay=a.lat-p.lat
            val dx=(b.lon-a.lon)*cosLat; val dy=b.lat-a.lat
            val den=dx*dx+dy*dy
            val t=if(den<1e-18) 0.0 else (-(ax*dx+ay*dy)/den).coerceIn(0.0,1.0)
            val g=Geo(a.lat+(b.lat-a.lat)*t,a.lon+(b.lon-a.lon)*t)
            val dist=metersBetween(p,g)
            if(dist<best.error) best=Match(i,g,r.cumulative[i]+t*(r.cumulative[i+1]-r.cumulative[i]),dist)
        }
        return best
    }
    if(previous >= 0) {
        val near=scan((previous-20).coerceAtLeast(0),(previous+100).coerceAtMost(r.points.size-2))
        if(near.error<80) return near
    }
    return scan(0,r.points.size-2)
}
fun nextStep(r: Route, along: Double): Step = r.steps.firstOrNull { it.along > along+8 } ?: r.steps.last()
fun maneuverText(id: Int): String = when(id) {
    1 -> "Rẽ trái"; 2 -> "Rẽ phải"; 3 -> "Chếch trái"; 4 -> "Chếch phải"
    5 -> "Quay đầu"; 6 -> "Vòng xuyến"; 7 -> "Đến đích"; else -> "Đi thẳng"
}
fun distanceText(m: Double): String = if(m>=1000) String.format(java.util.Locale.US,"%.1f km",m/1000) else "${m.coerceAtLeast(0.0).roundToInt()} m"

object Wire {
    private fun buf(n:Int)=ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)
    fun frame(type:Int,payload:ByteArray):ByteArray=buf(5+payload.size).apply {
        put(0xAA.toByte()); put(0x55.toByte()); put(type.toByte()); putShort(payload.size.toShort()); put(payload)
    }.array()
    fun utf(s:String,maxBytes:Int=63):ByteArray {
        val out=java.io.ByteArrayOutputStream()
        var i=0
        while(i<s.length) {
            val cp=s.codePointAt(i); val b=String(Character.toChars(cp)).toByteArray(Charsets.UTF_8)
            if(out.size()+b.size>maxBytes.coerceIn(0,63)) break
            out.write(b); i+=Character.charCount(cp)
        }
        return out.toByteArray()
    }
    fun pos(g:Geo,speed:Int,heading:Int):ByteArray=frame(2,buf(12).apply {
        putInt((g.lat*1e7).roundToInt()); putInt((g.lon*1e7).roundToInt())
        put(speed.coerceIn(0,255).toByte()); putShort(((heading%360+360)%360).toShort()); put(0)
    }.array())
    fun nav(meters:Int,id:Int,street:String):ByteArray {
        val s=utf(street)
        return frame(3,buf(4+s.size).apply {
            putShort(meters.coerceIn(0,65535).toShort()); put(id.coerceIn(0,7).toByte()); put(s.size.toByte()); put(s)
        }.array())
    }
    fun eta(seconds:Double,dest:String):ByteArray {
        val a=utf(dest); val t=Calendar.getInstance().apply { add(Calendar.SECOND,seconds.coerceIn(0.0,86400.0*30).roundToInt()) }
        return frame(4,buf(3+a.size).apply { put(t.get(Calendar.HOUR_OF_DAY).toByte()); put(t.get(Calendar.MINUTE).toByte()); put(a.size.toByte()); put(a) }.array())
    }
    fun clock():ByteArray {
        val t=Calendar.getInstance()
        return frame(5,byteArrayOf(t.get(Calendar.HOUR_OF_DAY).toByte(),t.get(Calendar.MINUTE).toByte()))
    }
    // Extension implemented by included ESP32 patch: 0 clear, 1 HUD, 2 legacy map.
    fun control(mode:Int)=frame(11,byteArrayOf(mode.toByte()))
    fun route(points:List<Geo>,zoom:Int=13):ByteArray {
        require(points.size>=2)
        // Use quantized reconstructed previous point, not original doubles, to avoid accumulated error.
        val safe=mutableListOf(points.first())
        for(i in 1 until points.size) {
            val a=safe.last(); val b=points[i]
            val n=max(1,ceil(max(abs(b.lat-a.lat),abs(b.lon-a.lon))/0.30).toInt())
            for(j in 1..n) { safe.add(Geo(a.lat+(b.lat-a.lat)*j/n,a.lon+(b.lon-a.lon)*j/n)); if(safe.size>=64) break }
            if(safe.size>=64) break
        }
        val p=buf(11+(safe.size-1)*4)
        var la=(safe[0].lat*1e7).roundToInt(); var lo=(safe[0].lon*1e7).roundToInt()
        p.put(zoom.coerceIn(11,13).toByte());p.putShort(safe.size.toShort());p.putInt(la);p.putInt(lo)
        for(i in 1 until safe.size) {
            val dy=((safe[i].lat*1e7-la)/100).roundToInt().coerceIn(-32768,32767)
            val dx=((safe[i].lon*1e7-lo)/100).roundToInt().coerceIn(-32768,32767)
            p.putShort(dy.toShort());p.putShort(dx.toShort());la+=dy*100;lo+=dx*100
        }
        return frame(1,p.array())
    }
}
