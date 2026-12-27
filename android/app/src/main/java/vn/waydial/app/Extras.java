package vn.waydial.app;

import android.content.Context;
import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.TimeZone;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The time, the weather and the music for the screen's views of the same names. */
final class Extras {
    private static final long CLOCK_MS = 600000, WEATHER_MS = 1800000, RETRY_MS = 120000, STALE_MS = 7200000;
    private static final int SUN = 0, PARTLY = 1, CLOUD = 2, RAIN = 3, STORM = 4, FOG = 5, NIGHT = 6;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final WayDialBle screen;
    private final android.os.BatteryManager battery;
    private final android.net.ConnectivityManager internet;
    private long networkAt;
    private int lastNetwork;
    // 0 unknown, 1 unvalidated, 2 Wi-Fi, 3 mobile, 4 other validated transport.
    int network(){
        try{
            if(internet==null)return 0;
            android.net.NetworkCapabilities c=internet.getNetworkCapabilities(internet.getActiveNetwork());
            if(c==null || !c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED))return 1;
            if(c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI))return 2;
            return c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)?3:4;
        }catch(SecurityException ignored){return 0;}
    }
    boolean unmeteredWifi(){
        try{return network()==2 && !internet.isActiveNetworkMetered();}
        catch(SecurityException denied){return false;}
    }
    private long batteryAt,manualAt=-10000;
    private int request;
    private DriveApi.Destination town;
    private String detail="Chờ vị trí · Hoặc chọn thành phố";
    private String issue="";
    private final Runnable changed;
    private Location latest;
    private boolean disposed;

    String weatherStatus(){
        String age=weather==null?"":" · "+((SystemClock.elapsedRealtime()-weatherAt)/60000)+" phút trước";
        return (asking?"Đang tải…\n":"")+detail+age+(issue.isEmpty()?"":"\n"+issue);
    }
    void select(DriveApi.Destination target,Location gps){
        town=target;request++;asking=false;askAt=0;
        weather=null;weatherAt=-STALE_MS;issue="";
        detail=target==null?"Chờ vị trí · Hoặc chọn thành phố":target.label;
        if(connected)screen.sendExtra(new byte[]{2});
        manualAt=-10000;
        refresh(gps);
    }
    void refresh(Location gps){
        long now=SystemClock.elapsedRealtime();
        if(asking || now-manualAt<10000)return;
        if(town==null && gps==null){issue="Bật vị trí hoặc chọn thành phố";changed.run();return;}
        manualAt=now;
        if(town!=null)ask(town.lat,town.lon);else ask(gps.getLatitude(),gps.getLongitude());
        changed.run();
    }
    void destroy(){disposed=true;request++;stop();music.stop();}

    final Music music;
    private boolean connected, asking;
    private long clockAt;
    private int offset;
    private byte[] weather;
    private long weatherAt = -STALE_MS, askAt;

    Extras(Context context, WayDialBle screen,Runnable changed) {
        this.changed=changed;
        internet=context.getSystemService(android.net.ConnectivityManager.class);
        battery=context.getSystemService(android.os.BatteryManager.class);
        this.screen = screen;
        music = new Music(context, screen::sendExtra);
        screen.onTap(code->{
            if(code==0x44)refresh(latest);
            else music.tap(code);
        });
    }

    /** Called about once a second while the screen is connected. */
    void tick(Location place) {
        long now = SystemClock.elapsedRealtime();
        latest=place;
        if(!connected || now>=networkAt){
            int transport=network();networkAt=now+5000;
            if(!connected || transport!=lastNetwork){
                screen.sendExtra(BlePolicy.phone(android.os.Build.MANUFACTURER,android.os.Build.MODEL,transport));
                lastNetwork=transport;
            }
        }
        if(weather!=null && now-weatherAt>=STALE_MS){
            weather=null;detail="Dự báo đã hết hạn";screen.sendExtra(new byte[]{2});
        }
        if(!connected && weather!=null)screen.sendExtra(weather);
        if(!connected || now>=batteryAt){
            batteryAt=now+60000;
            int percent=battery==null?-1:battery.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
            if(percent>=0 && percent<=100)screen.sendExtra(new byte[]{8,(byte)percent});
        }
        if(!connected)music.stop();
        long clock = System.currentTimeMillis();
        int zone = TimeZone.getDefault().getOffset(clock);
        if (!connected || zone != offset || now - clockAt > CLOCK_MS) {
            offset = zone;
            clockAt = now;
            screen.sendExtra(screen.clockPacket());
        }
        connected = true;
        music.tick();
        if(!asking && now>=askAt && now-weatherAt>=WEATHER_MS){
            if(town!=null)ask(town.lat,town.lon);
            else if(place!=null)ask(place.getLatitude(),place.getLongitude());
        }
    }

    void stop() {
        if (!connected) return;
        connected = false;
        music.stop();
    }

    private void ask(double lat, double lon) {
        asking = true;
        final int id=++request;
        String place=town==null?Places.near(lat,lon):town.label.split(", ",2)[0];
        issue="";
        new Thread(()->{
            byte[] answer=null;
            String note="";
            try{
                byte[] packed=pack(new JSONObject(fetch(lat,lon)),place);
                int at=16+(packed[15]&255);
                String skyName=new String(packed,at+1,packed[at]&255,StandardCharsets.UTF_8);
                note=place+" · "+packed[2]+" °C · "+skyName+"\n"
                    +packed[3]+"–"+packed[4]+" °C · Mưa "+(packed[5]&255)+"%";
                answer=packed;
            }catch(java.io.IOException|JSONException|RuntimeException error){
                Log.w("MotoHUD","Weather unavailable: "+error.getClass().getSimpleName());
            }
            final byte[] found=answer;
            final String summary=note;
            main.post(()->{
                if(disposed || id!=request)return;
                asking=false;
                askAt=SystemClock.elapsedRealtime()+RETRY_MS;
                if(found==null)issue="Không tải được dự báo · Kiểm tra mạng và thử lại";
                else{
                    detail=summary;issue="";weather=found;
                    weatherAt=SystemClock.elapsedRealtime();
                    if(connected)screen.sendExtra(found);
                }
                changed.run();
            });
        },"MotoHUDWeather").start();
    }

    /** One decimal, about 11 km: enough for the weather, and no more than it needs to know. */
    static String address(double lat, double lon) {
        return String.format(Locale.ROOT, "https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f"
            + "&current=temperature_2m,weather_code,is_day&hourly=temperature_2m,weather_code,is_day"
            + "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=2", lat, lon);
    }

    private static String fetch(double lat, double lon) throws java.io.IOException {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(address(lat, lon)).openConnection();
        boolean keepAliveOk = false;
        try {
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setRequestProperty("User-Agent", "WayDial");
            if (connection.getResponseCode() != 200) throw new java.io.IOException("HTTP " + connection.getResponseCode());
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream all = new ByteArrayOutputStream();
                byte[] part = new byte[8192];
                for (int size; (size = input.read(part)) > 0 && all.size() < 200000; ) all.write(part, 0, size);
                keepAliveOk = true;
                return all.toString("UTF-8");
            }
        } finally {
            if (!keepAliveOk) connection.disconnect();
        }
    }

    /** The answer as the screen's weather message, with the hours 3, 6 and 9 from now. */
    static byte[] pack(JSONObject answer, String place) throws JSONException {
        JSONObject now = answer.getJSONObject("current"), hourly = answer.getJSONObject("hourly"), daily = answer.getJSONObject("daily");
        int code = now.getInt("weather_code");
        boolean day = now.getInt("is_day") != 0;
        ByteBuffer out = ByteBuffer.allocate(300).order(ByteOrder.LITTLE_ENDIAN);
        out.put((byte) 2).put((byte) sky(code, day)).put(degrees(now.getDouble("temperature_2m")))
            .put(degrees(daily.getJSONArray("temperature_2m_min").getDouble(0)))
            .put(degrees(daily.getJSONArray("temperature_2m_max").getDouble(0)))
            .put((byte) daily.getJSONArray("precipitation_probability_max").optInt(0));
        JSONArray times = hourly.getJSONArray("time");
        String hour = now.getString("time").substring(0, 13);
        int at = 0;
        while (at < times.length() && !times.getString(at).startsWith(hour)) at++;
        for (int i = at + 3; i <= at + 9; i += 3) {
            out.put(Byte.parseByte(times.getString(i).substring(11, 13)))
                .put((byte) sky(hourly.getJSONArray("weather_code").getInt(i), hourly.getJSONArray("is_day").getInt(i) != 0))
                .put(degrees(hourly.getJSONArray("temperature_2m").getDouble(i)));
        }
        put(out, place);
        put(out, name(code, day));
        return Arrays.copyOf(out.array(), out.position());
    }

    private static byte degrees(double value) { return (byte) Math.max(-99, Math.min(99, Math.round(value))); }

    /** WMO weather codes. */
    private static int sky(int code, boolean day) {
        if (code <= 2) return !day ? NIGHT : code == 0 ? SUN : PARTLY;
        if (code >= 95) return STORM;
        if (code == 45 || code == 48) return FOG;
        return code >= 51 && code <= 67 || code >= 80 && code <= 82 ? RAIN : CLOUD;
    }

    private static String name(int code, boolean day) {
        switch (code) {
            case 0: return day ? "Trời nắng" : "Trời quang";
            case 1: return "Ít mây";
            case 2: return "Có mây";
            case 3: return "Nhiều mây";
            case 45: case 48: return "Sương mù";
            case 51: case 53: case 55: case 56: case 57: return "Mưa phùn";
            case 61: case 66: return "Mưa nhỏ";
            case 63: return "Mưa vừa";
            case 65: case 67: return "Mưa to";
            case 80: return "Mưa rào nhẹ";
            case 81: return "Mưa rào";
            case 82: return "Mưa rào to";
            case 95: return "Mưa dông";
            case 96: case 99: return "Dông, mưa đá";
            default: return code >= 71 && code <= 86 ? "Có tuyết" : "Nhiều mây";
        }
    }

    /** A length byte, then at most 120 bytes of UTF-8 cut between letters. */
    static void put(ByteBuffer out, String text) {
        // The screen's letters are whole, not a letter and a separate accent.
        String whole = Normalizer.normalize(text, Normalizer.Form.NFC).trim();
        int end = whole.offsetByCodePoints(0,Math.min(120,whole.codePointCount(0,whole.length())));
        while (whole.substring(0, end).getBytes(StandardCharsets.UTF_8).length > 120) end = whole.offsetByCodePoints(end, -1);
        byte[] bytes = whole.substring(0, end).getBytes(StandardCharsets.UTF_8);
        out.put((byte) bytes.length).put(bytes);
    }

    String diagnostic() {
        return music.diagnostic() + " weather=" + (weather == null ? "none" : (SystemClock.elapsedRealtime() - weatherAt) / 60000 + "min");
    }
}
