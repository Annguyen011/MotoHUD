package vn.waydial.app;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

/** Public demonstration endpoints. Only submit a query on explicit user action. */
final class DriveApi {
    static final class Destination extends NavEngine.Point {
        final String label;
        Destination(double lat,double lon,String label){super(lat,lon);this.label=label;}
        public String toString(){return label;}
    }

    private static JSONObject get(String url) throws Exception {
        return new JSONObject(new String(MapSource.download(url),"UTF-8"));
    }

    static ArrayList<Destination> search(String input,String bias) throws Exception {
        ArrayList<Destination> found=new ArrayList<>();
        int campuses=Campus.match(input);
        for(int i=0;i<2;i++)if((campuses & (1<<i))!=0)
            found.add(new Destination(Campus.LAT[i],Campus.LON[i],Campus.LABEL[i]+", Đại học Việt Hàn, Đà Nẵng · Tâm khuôn viên"));
        if(!found.isEmpty())return found;
        String[] coords=input.trim().split("\\s*,\\s*");
        if(coords.length==2) try {
            found.add(new Destination(Double.parseDouble(coords[0]),Double.parseDouble(coords[1]),input));
            return found;
        } catch(IllegalArgumentException ignored) {}
        JSONArray list=get("https://photon.komoot.io/api/?limit=18"+bias+"&q="+URLEncoder.encode(input,"UTF-8")).getJSONArray("features");
        for(int i=0;i<list.length();i++) {
            JSONObject item=list.getJSONObject(i), p=item.getJSONObject("properties");
            JSONArray c=item.getJSONObject("geometry").getJSONArray("coordinates");
            java.util.LinkedHashSet<String> parts=new java.util.LinkedHashSet<>();
            for(String key:new String[]{"name","housenumber","street","district","city","state","country"}) {
                String value=p.optString(key,"").trim();
                if(!value.isEmpty()) parts.add(value);
            }
            if(parts.isEmpty())continue;
            Destination candidate=new Destination(c.getDouble(1),c.getDouble(0),String.join(", ",parts));
            boolean duplicate=false;
            for(Destination prior:found){
                if(prior.label.equalsIgnoreCase(candidate.label) && NavEngine.distance(prior,candidate)<10){
                    duplicate=true;break;
                }
            }
            if(!duplicate)found.add(candidate);
        }
        return found;
    }

    static final class RouteError extends IOException {
        RouteError(String reason){super(reason);}
    }
    static DriveRoute route(NavEngine.Point from,Destination to) throws Exception {
        String url="https://router.project-osrm.org/route/v1/driving/"+from.lon+","+from.lat+";"+to.lon+","+to.lat
            +"?overview=false&steps=true&geometries=geojson";
        JSONObject response=get(url);
        if(!"Ok".equals(response.optString("code")))throw new RouteError("Không có tuyến ô tô phù hợp · Chọn lại điểm");

        JSONArray steps=response.getJSONArray("routes").getJSONObject(0).getJSONArray("legs").getJSONObject(0).getJSONArray("steps");
        ArrayList<double[]> points=new ArrayList<>();
        ArrayList<DriveRoute.Step> turns=new ArrayList<>();
        for(int i=0;i<steps.length();i++) {
            JSONObject s=steps.getJSONObject(i), m=s.getJSONObject("maneuver");
            String type=m.getString("type");
            JSONArray line=s.getJSONObject("geometry").getJSONArray("coordinates");
            for(int j=0;j<line.length();j++) {
                JSONArray p=line.getJSONArray(j);
                double lat=p.getDouble(1),lon=p.getDouble(0);
                double[] last=points.isEmpty()?null:points.get(points.size()-1);
                if(last==null || last[0]!=lat || last[1]!=lon) points.add(new double[]{lat,lon});
                if(points.size()>40000) throw new IOException();
                if(j==0 && !type.equals("depart") && !type.equals("arrive")) {
                    String street=s.optString("name","");
                    int exit=m.optInt("exit",0);
                    int turn=DriveRoute.maneuver(type,m.optString("modifier",""));
                    if(turn==3 && exit>0) street="Lối ra "+exit+" "+street;
                    turns.add(new DriveRoute.Step(points.size()-1,turn,street));
                }
            }
        }
        DriveRoute result=new DriveRoute(points.toArray(new double[0][]),turns);
        if(NavEngine.distance(to,result.road.points[result.road.points.length-1])>100) throw new RouteError("Đích cách đường ô tô hơn 100 m · Ghim tại cổng hoặc đường vào");
        if(NavEngine.distance(from,result.road.points[0])>Math.max(25,from instanceof NavEngine.Fix?((NavEngine.Fix)from).accuracy*1.6:25))
            throw new RouteError("Điểm đầu ở xa đường ô tô · Di chuyển gần đường và thử lại");
        return result;
    }
}
