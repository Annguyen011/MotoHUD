package vn.motohud.nativeapp

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.*

data class Place(val name:String,val point:Geo)
object RouteApi {
    const val UA="MotoHUD-Native/1.0 (personal ESP32 navigation prototype)"
    private fun json(url:String):JSONObject {
        val c=URL(url).openConnection() as HttpURLConnection
        c.connectTimeout=12000;c.readTimeout=20000
        c.setRequestProperty("User-Agent",UA)
        c.setRequestProperty("Accept","application/json")
        try {
            if(c.responseCode !in 200..299) error("Máy chủ trả lỗi HTTP ${c.responseCode}")
            return JSONObject(c.inputStream.bufferedReader().use{it.readText()})
        } finally {c.disconnect()}
    }
    fun search(q:String,near:Geo?=null):List<Place> {
        val s=URLEncoder.encode(q,"UTF-8")
        // Bias results toward the user's approximate area, not a hard geographic
        // filter. Only send the query when the user explicitly taps Search.
        val bias=near?.let{"&lat=${round(it.lat*100)/100}&lon=${round(it.lon*100)/100}"}.orEmpty()
        val list=json("https://photon.komoot.io/api/?q=$s&limit=8$bias").getJSONArray("features")
        return (0 until list.length()).mapNotNull { i->
            val f=list.getJSONObject(i);val p=f.getJSONObject("properties")
            val loc=f.getJSONObject("geometry").getJSONArray("coordinates")
            val parts=listOf("name","street","city","district","state","country").map{p.optString(it)}.filter{it.isNotBlank()}.distinct()
            if(parts.isEmpty())null else Place(parts.joinToString(", "),Geo(loc.getDouble(1),loc.getDouble(0)))
        }
    }
    fun route(start:Geo,end:Geo):Route {
        val u="https://router.project-osrm.org/route/v1/driving/${start.lon},${start.lat};${end.lon},${end.lat}?steps=true&overview=full&geometries=geojson"
        val response=json(u)
        if(response.optString("code")!="Ok")error("Không tìm thấy tuyến đường")
        val r=response.getJSONArray("routes").getJSONObject(0)
        val pts=r.getJSONObject("geometry").getJSONArray("coordinates")
        val points=(0 until pts.length()).map {
            val p=pts.getJSONArray(it);Geo(p.getDouble(1),p.getDouble(0))
        }
        require(points.size>=2){"Tuyến đường quá ngắn"}
        val st=mutableListOf<Step>();var along=0.0
        val legs=r.getJSONArray("legs")
        for(i in 0 until legs.length()) {
            val steps=legs.getJSONObject(i).getJSONArray("steps")
            for(j in 0 until steps.length()) {
                val s=steps.getJSONObject(j);val m=s.getJSONObject("maneuver")
                val type=m.optString("type");val mod=m.optString("modifier")
                val coords=m.getJSONArray("location")
                val id=when {
                    type=="arrive" -> 7
                    type.contains("roundabout")||type.contains("rotary") -> 6
                    mod=="uturn" -> 5
                    mod=="slight left" -> 3
                    mod=="slight right" -> 4
                    mod.contains("left") -> 1
                    mod.contains("right") -> 2
                    else -> 0
                }
                if(type!="depart") st.add(Step(Geo(coords.getDouble(1),coords.getDouble(0)),s.optString("name"),id,along))
                along+=s.optDouble("distance",0.0)
            }
        }
        val full=r.getDouble("distance");val duration=r.getDouble("duration")
        // Calibrate OSRM's along-route distance to the geometry's accumulated distance.
        val geoLen=points.zipWithNext().sumOf{(a,b)->metersBetween(a,b)}
        val scale=if(full>0)geoLen/full else 1.0
        val calibrated=st.map{it.copy(along=(it.along*scale).coerceIn(0.0,geoLen))}.toMutableList()
        if(calibrated.isEmpty()||calibrated.last().maneuver!=7)calibrated.add(Step(points.last(),"",7,geoLen))
        return Route(points,calibrated,full,duration)
    }
}
