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
    private static JSONObject request(String address) throws Exception {
        java.net.URL url=new java.net.URL(address);
        javax.net.ssl.HttpsURLConnection conn=(javax.net.ssl.HttpsURLConnection)url.openConnection();
        try {
            conn.setConnectTimeout(5500);conn.setReadTimeout(9500);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent","MotoHUD/0.13 (github.com/Annguyen011/MotoHUD)");
            conn.setRequestProperty("Accept","application/json");
            int status=conn.getResponseCode();
            if(status==429)throw new RouteError("Máy chủ giới hạn lượt tìm · Chờ rồi thử lại (429)");
            if(status!=200 && status!=400)throw new RouteError("Máy chủ tuyến trả HTTP "+status+" · Thử máy chủ khác");
            try(java.io.InputStream in=status==400?conn.getErrorStream():conn.getInputStream();
                java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
                if(in==null)throw new RouteError("Máy chủ không trả dữ liệu · HTTP "+status);
                byte[] buf=new byte[8192];
                for(int n;(n=in.read(buf))!=-1;){
                    if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();
                    if(out.size()+n>5*1024*1024)throw new RouteError("Tuyến quá dài · Chia nhỏ hành trình");
                    out.write(buf,0,n);
                }
                JSONObject json;
                try{json=new JSONObject(out.toString("UTF-8"));}
                catch(org.json.JSONException bad){throw new RouteError("Phản hồi không phải dữ liệu tuyến · HTTP "+status);}
                String code=json.optString("code");
                if("NoSegment".equals(code))throw new RouteError("Không khớp đường · Ghim lại ở lối vào");
                if("NoRoute".equals(code))throw new RouteError("Không có tuyến ô tô nối hai điểm");
                if(!"Ok".equals(code)||status!=200)throw new RouteError("Yêu cầu tuyến bị từ chối · HTTP "+status);
                return json;
            }
        } finally {conn.disconnect();}
    }
    static DriveRoute route(NavEngine.Point from,Destination to,boolean alternate) throws Exception {
        JSONObject response=request(DriveRoute.address(from,to,alternate));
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
                if(points.size()>40000) throw new RouteError("Quá nhiều điểm · Chia nhỏ hành trình");
                if(j==0 && !type.equals("depart") && !type.equals("arrive")) {
                    String street=s.optString("name","");
                    int exit=m.optInt("exit",0);
                    int turn=DriveRoute.maneuver(type,m.optString("modifier",""));
                    if(turn==3 && exit>0) street="Lối ra "+exit+" "+street;
                    if(turn!=0 || type.equals("fork") || type.equals("merge"))
                        turns.add(new DriveRoute.Step(points.size()-1,turn,street));
                }
            }
        }
        if(points.size()<2)throw new RouteError("Hai điểm trùng nhau trên đường · Chọn lại đích");
        DriveRoute result=new DriveRoute(points.toArray(new double[0][]),turns);
        if(NavEngine.distance(to,result.road.points[result.road.points.length-1])>100) throw new RouteError("Đích cách đường ô tô hơn 100 m · Ghim tại cổng hoặc đường vào");
        if(NavEngine.distance(from,result.road.points[0])>Math.max(25,from instanceof NavEngine.Fix?((NavEngine.Fix)from).accuracy*1.6:25))
            throw new RouteError("Điểm đầu ở xa đường ô tô · Di chuyển gần đường và thử lại");
        return result;
    }
}
