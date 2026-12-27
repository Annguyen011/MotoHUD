package vn.waydial.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import java.io.FileDescriptor;
import java.io.PrintWriter;
import org.json.JSONObject;

/**
 * Gives the round screen what Waze Mod cannot: the map around the rider and the road to the next
 * turn. Runs by itself once started, and uses GPS only while the screen is connected.
 */
public final class NavigationService extends Service implements LocationListener {
    private static final String RUN = "vn.waydial.app.RUN", STOP = "vn.waydial.app.STOP";
    private static final int NOTICE = 301;
    private static final String CHANNEL = "waydial_navigation";
    private static final long TICK_MS = 850, DRIVE_TICK_MS = 250, HOLD_MS = 30000, PARKED_MS = 300000;
    /** Less accurate than this, a position says too little to draw a map around. */
    private static final double MAP_ACCURACY = 100;
    /** Below this speed the GPS bearing is noise, so the map keeps its last heading. */
    private static final double TURN_MAP_SPEED = 1.5;

    interface Listener { void changed(); }

    final class Link extends Binder {
        NavigationService service() { return NavigationService.this; }
    }

    private final Link binder = new Link();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::heartbeat;
    final WazeLink waze = new WazeLink(this);
    WayDialBle bluetooth;
    Extras extras;
    VoiceCoach voice;
    boolean motorcycleMode = true, avoidHighways = true;
    boolean voiceEnabled() { return voice != null && voice.isEnabled(); }
    void setVoiceEnabled(boolean on) {
        getSharedPreferences("appearance", MODE_PRIVATE).edit().putBoolean("voice", on).apply();
        if (voice != null) voice.setEnabled(on);
        changed();
    }
    void setMotorcycleMode(boolean on) {
        motorcycleMode = on;
        getSharedPreferences("appearance", MODE_PRIVATE).edit().putBoolean("moto_mode", on).apply();
        routeCache.evictAll();
        if (inspecting && destination != null) prefetchPreview(destination);
        changed();
    }
    void setAvoidHighways(boolean on) {
        avoidHighways = on;
        getSharedPreferences("appearance", MODE_PRIVATE).edit().putBoolean("avoid_hwy", on).apply();
        routeCache.evictAll();
        if (inspecting && destination != null) prefetchPreview(destination);
        changed();
    }
    void refreshWeather(){extras.refresh(lastPlace());}
    void weatherFor(DriveApi.Destination target){extras.select(target,lastPlace());}
    void showUtility(int view){
        if(demo!=null || destination!=null)return;
        if(view==5)extras.music.sync();
        if(view==4)refreshWeather();
        bluetooth.chooseView(view);
        changed();
    }
    private final WatchFeed watch = new WatchFeed();
    /** Newest report from WayDialBle: state, message, canUpdate, devices. */
    JSONObject screen = new JSONObject();
    private Listener listener;
    private MapSource map;
    private LocationManager locator;
    private PowerManager.WakeLock wakeLock;
    private boolean running, locating, listening;
    private NavEngine.Fix fix;
    /** Where the map stands, held through short GPS dropouts. */
    private NavEngine.Frame frame;
    private long frameAt;
    private double frameAccuracy;
    private boolean parked;
    private volatile String diagnostic = "waiting";
    private boolean previewActive;
    private DemoRide demo;
    private SimDrive sim;
    private long lastSimOverspeedVoiceAt;
    boolean demoLoop = true, demoVoice = false;
    int demoSpeedKmh = 32, demoAlertMode = DemoRide.ALERT_AUTO, demoTurnOverride = -1;
    private int demoShowcaseStep = -1;
    private long demoShowcaseStepAt;
    String demoShowcaseLabel = "";
    private String demoCustomStreet = "";
    private int lastDemoVoiceTurn = -1;
    private MapPatch liveMap;
    private NavEngine.Frame previewFrame;
    private short[] previewShape;
    private int previewTurn, previewDetailTurn, previewMeters, previewSpeed = -1;
    private boolean previewGuidance;
    private String previewArea = "", previewEta = "", previewStreet = "";
    private final java.util.concurrent.ExecutorService router=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.ExecutorService previewRouter=java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final class CachedRoute {
        final long atMs;
        final java.util.ArrayList<DriveRoute> options;
        CachedRoute(long atMs, java.util.ArrayList<DriveRoute> options) { this.atMs = atMs; this.options = options; }
    }
    private final android.util.LruCache<String, CachedRoute> routeCache = new android.util.LruCache<>(6);
    private int generation, previewGen, misses;
    private long retryAt, lastMiss=-1;
    private NavEngine.Point missAnchor;
    private boolean routing, waitingForFix, previewLoading, previewEstimated;
    private long arrivedSince=-1;
    private long publishedFix=-1, publishedAt=-1, lastNoticeAt=-1;
    private String lastNoticeKey="";
    private int sentTurn=-1;
    boolean awaitingGps(){return waitingForFix;}
    boolean previewLoading(){return previewLoading;}
    boolean previewEstimated(){return previewEstimated;}
    boolean isRouting(){return routing;}
    boolean gpsExpired,alternate,useValhalla;

    DriveApi.Destination destination;
    DriveRoute drive;
    private DriveRoute lastKnownRoute;
    final java.util.ArrayList<DriveRoute> routeOptions = new java.util.ArrayList<>();
    int selectedRouteIndex;
    String routeStatus="";
    String previewStatus="";
    String previewInstruction="";
    String nextHint="";
    double remainingSec;
    boolean navigating, inspecting;
    private MapSource destinationSource;
    private MapPatch destinationMap;
    private DriveApi.CancelToken activeRouteToken, previewRouteToken;

    private static String routeCacheKey(NavEngine.Point from, DriveApi.Destination to, double bearingDeg, boolean alt) {
        int b = Double.isFinite(bearingDeg) ? (((int) Math.round(bearingDeg / 45.0)) % 8) : -1;
        return String.format(java.util.Locale.US, "%.4f,%.4f>%.4f,%.4f|b%d|%d",
            Math.rint(from.lat * 4000) / 4000, Math.rint(from.lon * 4000) / 4000,
            Math.rint(to.lat * 10000) / 10000, Math.rint(to.lon * 10000) / 10000, b, alt ? 1 : 0);
    }

    NavEngine.Point searchOrigin() {
        long now = SystemClock.elapsedRealtime();
        if (sim != null) return sim.toFix(now);
        if (fix != null && fix.fresh(now) && fix.accuracy <= 100) return fix;
        Location last = lastPlace();
        if (last == null) return null;
        return new NavEngine.Point(last.getLatitude(), last.getLongitude());
    }

    private NavEngine.Point previewOrigin(boolean[] estimatedOut) {
        long now = SystemClock.elapsedRealtime();
        if (sim != null) {
            estimatedOut[0] = false;
            return sim.toFix(now);
        }
        if (fix != null && fix.previewable(now)) {
            estimatedOut[0] = fix.accuracy > 35;
            return fix;
        }
        Location last = lastPlace();
        if (last != null && last.hasAccuracy() && last.getAccuracy()>0 && last.getAccuracy()<=150 && SystemClock.elapsedRealtimeNanos() - last.getElapsedRealtimeNanos() < 600_000_000_000L) {
            estimatedOut[0] = true;
            return new NavEngine.Point(last.getLatitude(), last.getLongitude());
        }
        estimatedOut[0] = false;
        return null;
    }

    DriveRoute shownRoute() {
        if (drive != null) return drive;
        if (navigating && lastKnownRoute != null) return lastKnownRoute;
        if (inspecting && !routeOptions.isEmpty()) {
            return routeOptions.get(Math.max(0, Math.min(routeOptions.size() - 1, selectedRouteIndex)));
        }
        return null;
    }

    void selectRouteOption(int index) {
        if (index < 0 || index >= routeOptions.size() || index == selectedRouteIndex) return;
        selectedRouteIndex = index;
        if (navigating && drive != null) {
            drive = routeOptions.get(index);
            drive.restart();
            if (voice != null) voice.reset();
            map.prefetchRoute(drive.road);
            lastKnownRoute = drive;
            publishedFix = publishedAt = -1;
            main.removeCallbacks(tick);
            main.post(tick);
        }
        changed();
    }

    String routeWarning() {
        DriveRoute r = shownRoute();
        return r == null ? "" : r.snapWarning();
    }

    void selectPlace(DriveApi.Destination target) {
        stopDemo();
        cancelDrive();
        destination=target;
        inspecting=true;
        routeStatus="Xem điểm đến";
        // An isolated map for browsing, never sent as the rider's position.
        destinationSource=new MapSource(this, patch->{
            if(destination==target && inspecting){destinationMap=patch;bluetooth.sendMap(patch);changed();}
        }, "destination14");
        bluetooth.discardMap();
        bluetooth.destination(target.label,1,null);
        if(bluetooth.showsMap())destinationSource.centerOn(target);
        prefetchPreview(target);
        changed();
    }

    private void cancelPreviewRequest() {
        previewGen++;
        if (previewRouteToken != null) {
            previewRouteToken.cancel();
            previewRouteToken = null;
        }
        previewLoading = false;
    }

    private boolean needsPreview;
    boolean canSwitchPreview(){
        return inspecting && destination!=null && !waitingForFix && !gpsExpired
            && !needsPreview && !previewLoading && routeOptions.isEmpty();
    }
    void switchPreview(){
        if(!canSwitchPreview())return;
        if (!motorcycleMode) useValhalla=!useValhalla;
        prefetchPreview(destination);
        changed();
    }
    DriveApi.Destination manualStart;
    void previewFrom(DriveApi.Destination start) {
        if (!inspecting || destination == null) return;
        endGpsWait();
        gpsExpired=false;
        manualStart=start;
        prefetchPreview(destination);
        changed();
    }

    private void prefetchPreview(final DriveApi.Destination target) {
        cancelPreviewRequest();
        boolean[] est = new boolean[1];
        final NavEngine.Point start = manualStart != null ? manualStart : previewOrigin(est);
        needsPreview = start == null;
        routeOptions.clear();
        selectedRouteIndex = 0;
        if (start == null) {
            previewStatus = "Chọn điểm đi để xem tuyến khi chưa có GPS";
            previewEstimated = false;
            return;
        }
        final int token = ++previewGen;
        final boolean backup = alternate, independent=useValhalla, moto=motorcycleMode, noHwy=avoidHighways;
        final DriveApi.CancelToken cancel = new DriveApi.CancelToken();
        previewRouteToken = cancel;
        previewLoading = true;
        previewEstimated = est[0];
        previewStatus = moto ? "Đang tìm đường xe máy…" : "Đang tìm đường ô tô…";

        final String cacheKey = (moto?"moto:":independent?"valhalla:":"car:")+(noHwy?"nohwy:":"")+routeCacheKey(start, target, Double.NaN, backup);
        CachedRoute cached = routeCache.get(cacheKey);
        if (cached != null && SystemClock.elapsedRealtime() - cached.atMs < 300_000L && !cached.options.isEmpty()) {
            previewLoading = false;
            previewRouteToken = null;
            routeOptions.addAll(cached.options);
            DriveRoute best = routeOptions.get(0);
            previewStatus = (previewEstimated ? "Ước lượng · " : "") + PlaceSearch.durationLabel(best.durationSec)
                + " · " + PlaceSearch.distanceLabel(best.road.meters) + " · " + best.serverLabel;
            changed();
            return;
        }

        main.postDelayed(() -> {
            if(token!=previewGen || !previewLoading || previewRouteToken!=cancel) return;
            cancelPreviewRequest();
            previewStatus="Tìm tuyến quá 16 giây · Thử lại";
            changed();
        },16000);
        previewRouter.submit(() -> {
            java.util.ArrayList<DriveRoute> found = null;
            String err = null;
            try {
                found = moto
                    ? DriveApi.valhalla(start, target, true, noHwy, cancel)
                    : (independent
                        ? DriveApi.valhalla(start, target, false, noHwy, cancel)
                        : DriveApi.routes(start, target, backup, Double.NaN, cancel));
            } catch (DriveApi.CancelledException ignored) {
                return;
            } catch (Exception e) {
                err = DriveApi.describeNetworkError(e);
            }
            final java.util.ArrayList<DriveRoute> result = found;
            final String message = err;
            main.post(() -> {
                if (token != previewGen || destination != target || !inspecting) return;
                previewRouteToken = null;
                previewLoading = false;
                if (result == null || result.isEmpty()) {
                    previewStatus = message == null ? "Không tìm thấy tuyến xem trước" : message;
                } else {
                    routeCache.put(cacheKey, new CachedRoute(SystemClock.elapsedRealtime(), result));
                    routeOptions.clear();
                    routeOptions.addAll(result);
                    selectedRouteIndex = 0;
                    DriveRoute best = result.get(0);
                    previewStatus = (previewEstimated ? "Ước lượng · " : "") + PlaceSearch.durationLabel(best.durationSec)
                        + " · " + PlaceSearch.distanceLabel(best.road.meters) + " · " + best.serverLabel;
                }
                changed();
            });
        });
    }

    void cancelDrive() {
        if (map != null) map.stopPrefetch();
        generation++;
        cancelPreviewRequest();
        if(destinationSource!=null) {
            destinationSource.close();
            bluetooth.discardMap();
            if(liveMap!=null)bluetooth.sendMap(liveMap);
        }
        destinationSource=null; destinationMap=null;
        cancelRequest();gpsExpired=false;alternate=false;useValhalla=false;manualStart=null;needsPreview=false;
        arrivedSince=-1; endGpsWait(); inspecting=false; navigating=false; routing=false;
        drive=null; lastKnownRoute=null; destination=null;
        routeOptions.clear(); selectedRouteIndex=0;
        routeStatus=""; previewStatus=""; previewInstruction=""; nextHint=""; remainingSec=0; previewEstimated=false;
        misses=0; lastMiss=-1; missAnchor=null; retryAt=0; lastNoticeKey="";
        if (voice != null) voice.reset();
        previewShape=null; previewGuidance=false;
        if(bluetooth!=null){bluetooth.destination(null,0,null);bluetooth.guideInfo(0,0,"","");bluetooth.clearScreen();}
        if(running)getSystemService(NotificationManager.class).notify(NOTICE,notification());
        follow(); changed();
    }

    private long waitingSince;
    private java.util.concurrent.Future<?> currentRoute;
    private Runnable deadline;
    private boolean recoverOnline;
    private void cancelRequest(){
        if(deadline!=null)main.removeCallbacks(deadline);
        if(activeRouteToken!=null){activeRouteToken.cancel();activeRouteToken=null;}
        if(currentRoute!=null)currentRoute.cancel(true);
        currentRoute=null;deadline=null;recoverOnline=false;
    }
    private int visibleSat=-1, usedSat;
    private boolean trackingSat;
    private final android.location.GnssStatus.Callback satellites = new android.location.GnssStatus.Callback() {
        @Override public void onSatelliteStatusChanged(android.location.GnssStatus status) {
            if (!trackingSat) return;
            visibleSat=status.getSatelliteCount();
            usedSat=0;
            for (int i=0; i<visibleSat; i++) if (status.usedInFix(i)) usedSat++;
        }
    };

    private void endGpsWait() {
        waitingForFix=false;
        if (trackingSat) {
            trackingSat=false;
            try { locator.unregisterGnssStatusCallback(satellites); }
            catch (RuntimeException ignored) { /* Device may have revoked location. */ }
        }
    }

    void pauseForOriginSearch() {
        if (!waitingForFix) return;
        endGpsWait();
        routeStatus="Chọn điểm đi để xem trước";
        follow();
        changed();
    }

    private String accuracyText(){
        String accuracy=fix==null?"Chưa có vị trí":"Sai số ±"+Math.round(fix.accuracy)+" m";
        return visibleSat<0 ? accuracy : accuracy+" · Dùng "+usedSat+"/"+visibleSat+" vệ tinh";
    }
    void startDrive() {
        if(destination==null || routing || (navigating && drive != null)) return;
        gpsExpired=false;
        // Start immediately with any fresh real LocationManager fix <= 100 m (including indoor/warm-start)
        // instead of stalling 40-60 s waiting for <= 35 m satellite lock.
        if(!hasCoarseFix() || fix.accuracy>100) {
            if (listening && fix==null) {
                locator.removeUpdates(this);
                listening=false;
            }
            waitingForFix=true;waitingSince=SystemClock.elapsedRealtime();
            visibleSat=-1;
            try { trackingSat=locator.registerGnssStatusCallback(satellites, main); }
            catch (RuntimeException unavailable) { trackingSat=false; }
            if(running && !locating)foreground(true);
            follow();
            routeStatus="Đang tìm vị trí GPS · Sẽ tự bắt đầu ngay khi có vị trí";
            changed();return;
        }
        if (manualStart != null) {
            manualStart=null;
            routeOptions.clear();
        }
        endGpsWait();
        navigating=true; inspecting=false; waze.sync(false);
        if(destinationSource!=null) {
            destinationSource.close();
            bluetooth.discardMap();
            if(liveMap!=null)bluetooth.sendMap(liveMap);
        }
        destinationSource=null;
        // Adopt the already-fetched preview route immediately if it matches the current fix.
        if (!routeOptions.isEmpty()) {
            DriveRoute chosen = routeOptions.get(Math.max(0, Math.min(routeOptions.size() - 1, selectedRouteIndex)));
            if (NavEngine.distance(chosen.goal, destination) <= 10.0
                && NavEngine.distance(fix, chosen.road.points[0]) <= Math.max(45, fix.accuracy * 1.8)) {
                chosen.restart();
                if (chosen.track(fix, SystemClock.elapsedRealtime())) {
                    cancelPreviewRequest();
                    drive = chosen;
                    lastKnownRoute = chosen;
                    map.prefetchRoute(drive.road);
                    misses = 0; missAnchor = null;
                    publishedFix = publishedAt = -1; sentTurn = -1;
                    routeStatus = chosen.instruction;
                    previewInstruction = chosen.instruction;
                    remainingSec = chosen.remainingSec;
                    follow();
                    main.removeCallbacks(tick);
                    main.post(tick);
                    changed();
                    return;
                }
            }
        }
        cancelPreviewRequest();
        requestRoute();
        follow();
    }

    private void requestRoute() {
        requestRoute(false);
    }

    private void requestRoute(boolean reroute) {
        cancelRequest();
        final int token=++generation;
        final NavEngine.Fix startFix=fix;
        final DriveApi.Destination goal=destination;
        final double bearing = (startFix != null && startFix.speed >= 2.2 && Double.isFinite(startFix.bearing))
            ? startFix.bearing : Double.NaN;
        publishedFix=publishedAt=-1; sentTurn=-1;
        map.stopPrefetch();
        routing=true;
        // Keep the previous route alive during dynamic rerouting so the map & retry loop never stall.
        if (drive != null) lastKnownRoute = drive;
        if (!reroute) {
            drive=null; previewShape=null; previewGuidance=false;
        }
        final boolean backup=alternate, independent=useValhalla, moto=motorcycleMode, noHwy=avoidHighways;
        final String cacheKey = (moto?"moto:":independent?"valhalla:":"car:")+(noHwy?"nohwy:":"")+routeCacheKey(startFix, goal, bearing, backup);
        CachedRoute cached = (!reroute && lastKnownRoute == null) ? routeCache.get(cacheKey) : null;
        if (cached != null && SystemClock.elapsedRealtime() - cached.atMs < 120_000L && !cached.options.isEmpty()) {
            routing = false;
            routeOptions.clear();
            routeOptions.addAll(cached.options);
            selectedRouteIndex = 0;
            drive = routeOptions.get(0);
            drive.restart();
            lastKnownRoute = drive;
            map.prefetchRoute(drive.road);
            misses = 0; missAnchor = null;
            retryAt = SystemClock.elapsedRealtime() + 4500;
            routeStatus = "Đang xác định vị trí";
            main.removeCallbacks(tick);
            main.post(tick);
            changed();
            return;
        }
        final DriveApi.CancelToken cancel = new DriveApi.CancelToken();
        activeRouteToken = cancel;
        routeStatus = reroute
            ? "Bạn đã rẽ hướng khác · Đang vẽ lại đường…"
            : moto ? (noHwy ? "Đang tính tuyến xe máy (tránh cao tốc)…" : "Đang tính tuyến xe máy…")
            : independent ? "Đang tính tuyến · Valhalla"
            : backup ? "Đang tính tuyến · OSM DE" : "Đang tính tuyến nhanh · OSRM / OSM DE";
        changed();
        deadline=()->{
            if(token!=generation || !routing)return;
            generation++;cancelRequest();routing=false;
            retryAt=SystemClock.elapsedRealtime()+4500;
            routeStatus=reroute?"Chưa tải được đường mới · Sẽ tự thử lại":"Máy chủ tính tuyến quá 16 giây · Chọn dịch vụ khác trong MotoHUD";
            changed();
        };
        main.postDelayed(deadline,16000);
        currentRoute=router.submit(()->{
            java.util.ArrayList<DriveRoute> results=null;
            String reason="Không đọc được tuyến · Chọn điểm trên đường";
            boolean network=false;
            try {
                results = moto
                    ? DriveApi.valhalla(startFix, goal, true, noHwy, bearing, cancel)
                    : (independent
                        ? DriveApi.valhalla(startFix, goal, false, noHwy, bearing, cancel)
                        : DriveApi.routes(startFix, goal, backup, bearing, cancel));
            }
            catch(DriveApi.CancelledException cancelled){return;}
            catch(DriveApi.RouteError e){reason=e.getMessage();network=e.retryAlternate;}
            catch(java.net.UnknownHostException dns){reason="Không phân giải được tên máy chủ · DNS";network=true;}
            catch(javax.net.ssl.SSLException tls){reason=DriveApi.describeNetworkError(tls);}
            catch(java.net.SocketTimeoutException slow){reason="Máy chủ phản hồi chậm · Thử lại";network=true;}
            catch(java.io.IOException e){reason="Lỗi kết nối · Thử lại";network=true;}
            catch(Exception invalid){/* Never log coordinates. */}
            final java.util.ArrayList<DriveRoute> found=results;
            final String message=reason;
            final boolean retryNetwork=network;
            main.post(()->{
                if(token!=generation)return;
                if(deadline!=null)main.removeCallbacks(deadline);
                deadline=null;currentRoute=null;activeRouteToken=null;
                routing=false;
                if(found!=null && !found.isEmpty()){
                    routeOptions.clear();
                    routeCache.put(cacheKey, new CachedRoute(SystemClock.elapsedRealtime(), found));
                    routeOptions.addAll(found);
                    selectedRouteIndex=0;
                    drive=found.get(0);
                    long nowMs = SystemClock.elapsedRealtime();
                    if (fix != null) drive.adoptFrom(fix, nowMs);
                    if (voice != null) {
                        voice.reset();
                        if (reroute) voice.sayNewRoute();
                    }
                    lastKnownRoute=drive;
                    map.prefetchRoute(drive.road);
                    previewStatus=PlaceSearch.durationLabel(drive.durationSec)+" · "+PlaceSearch.distanceLabel(drive.road.meters)+" · "+drive.serverLabel;
                } else if (!reroute) {
                    routeOptions.clear();
                    drive=null;
                }
                misses=0;missAnchor=null;
                recoverOnline=retryNetwork && extras.network()==1;
                retryAt=SystemClock.elapsedRealtime()+4500;
                routeStatus=drive==null?message:(reroute && (found==null || found.isEmpty()))
                    ?"Chưa tải được đường mới · Sẽ tự thử lại"
                    :reroute?"Đã cập nhật đường mới theo hướng bạn đi":"Đang xác định vị trí";
                main.removeCallbacks(tick);main.post(tick);changed();
            });
        });
    }

    private void driveTick(long now,NavEngine.Frame place,int speed) {
        previewGuidance=false; previewShape=null; previewSpeed=speed; nextHint="";
        if(drive!=null) {
            boolean coarseOk = hasCoarseFix() && fix.accuracy <= 100;
            boolean strictOk = fix != null && fix.guidance(now);
            if(!coarseOk) {
                routeStatus="Đang tìm tín hiệu GPS…"; misses=0; missAnchor=null;
            } else if (!strictOk) {
                routeStatus="GPS ±" + Math.round(fix.accuracy) + " m · Tạm dừng báo rẽ";
                misses=0; missAnchor=null;
            } else if(!drive.track(fix, now)) {
                // 1) Instant 0ms adoption if the rider turned onto an already-fetched alternate route!
                int adoptedIdx = -1;
                for (int i = 0; i < routeOptions.size(); i++) {
                    if (i == selectedRouteIndex) continue;
                    DriveRoute alt = routeOptions.get(i);
                    if (alt.adoptFrom(fix, now)) {
                        adoptedIdx = i;
                        break;
                    }
                }
                if (adoptedIdx >= 0) {
                    if (routing) { cancelRequest(); routing = false; }
                    selectedRouteIndex = adoptedIdx;
                    drive = routeOptions.get(adoptedIdx);
                    lastKnownRoute = drive;
                    map.prefetchRoute(drive.road);
                    misses = 0; missAnchor = null;
                    publishedFix = publishedAt = -1; sentTurn = -1;
                    if (voice != null) { voice.reset(); voice.sayNewRoute(); }
                    place = drive.guidanceFrame();
                    previewShape = drive.guidanceShape();
                    previewGuidance = true; previewTurn = drive.turn; previewMeters = drive.meters;
                    remainingSec = drive.remainingSec;
                    previewInstruction = drive.instruction;
                    routeStatus = "Đã chuyển sang đường mới · " + (drive.instruction.isEmpty() ? drive.street : drive.instruction);
                    previewDetailTurn = turnDetailFromWire(drive.turn);
                    previewStreet = drive.street.isEmpty() ? drive.instruction : drive.street;
                    previewEta = drive.arrived ? "" : (PlaceSearch.durationLabel(drive.remainingSec) + " · " + PlaceSearch.distanceLabel(drive.road.meters - drive.along));
                } else {
                    routeStatus = routing ? "Bạn đã rẽ hướng khác · Đang vẽ lại đường…" : "Đang đi hướng khác · Tự vẽ lại tuyến…";
                    double gap = NavEngine.distance(fix, drive.road.points[0]);
                    boolean atAccess = drive.along == 0 && drive.startSnapMeters > 25
                        && gap <= drive.startSnapMeters + 15 && !(fix.speed >= 1.2);
                    if (atAccess) {
                        routeStatus = "Cách đầu tuyến " + Math.round(gap) + " m · Ra đường để bắt đầu";
                        misses = 0; missAnchor = null;
                    }
                    if (!atAccess && lastMiss != fix.time) {
                        lastMiss = fix.time;
                        if (missAnchor == null) {
                            missAnchor = fix;
                            misses = 1;
                        } else {
                            boolean moving = fix.speed >= 1.2 || NavEngine.distance(missAnchor, fix) >= 8.0;
                            if (moving || fix.accuracy <= 15) misses++;
                        }
                    }
                    boolean clearDetour = drive.headingDiverged || drive.error >= 35.0
                        || (missAnchor != null && NavEngine.distance(missAnchor, fix) >= 22.0);
                    int needed = (clearDetour && fix.speed >= 2.0) ? 2
                        : (fix.speed >= 1.5 || (missAnchor != null && NavEngine.distance(missAnchor, fix) >= 12.0)) ? 3 : 5;
                    if (!routing && misses >= needed && now >= retryAt) {
                        if (voice != null) voice.sayRerouting();
                        requestRoute(true);
                    }
                }
            } else {
                // Rider rejoined the route cleanly; cancel any in-flight reroute.
                if (routing) { cancelRequest(); routing = false; }
                misses=0; missAnchor=null;
                place=drive.guidanceFrame();
                previewShape=drive.guidanceShape();
                previewGuidance=true; previewTurn=drive.turn; previewMeters=drive.meters;
                remainingSec=drive.remainingSec;
                previewInstruction=drive.instruction;
                String baseStatus = drive.instruction.isEmpty()?drive.street:drive.instruction;
                routeStatus=baseStatus;
                if(!drive.arrived && drive.nextTurn>=0 && drive.meters<=300 && !drive.nextInstruction.isEmpty()){
                    nextHint="Sau đó: "+drive.nextInstruction+" · "+drive.nextMeters+" m";
                }
                previewDetailTurn=turnDetailFromWire(drive.turn);
                previewStreet=drive.street.isEmpty()?drive.instruction:drive.street;
                previewEta=drive.arrived?"":(PlaceSearch.durationLabel(drive.remainingSec)+" · "+PlaceSearch.distanceLabel(drive.road.meters-drive.along));
                if (voice != null) voice.announce(drive.maneuverIndex, drive.turn, drive.meters, drive.instruction, drive.street, drive.arrived);
            }
        } else if (routing) {
            routeStatus="Đang tính lại tuyến…";
        }
        // Only finish after a sustained, accurate arrival at a standstill.
        if(drive!=null && drive.arrived && previewGuidance && speed>=0 && speed<40) {
            if(arrivedSince<0)arrivedSince=now;
            if(now-arrivedSince>=8000){cancelDrive();return;}
        } else arrivedSince=-1;
        if (!previewGuidance) {
            previewStreet = previewInstruction = previewEta = "";
            previewTurn = previewMeters = 0;
            remainingSec = 0;
            if (voice != null) voice.interruptGuidance();
        }
        previewFrame=place;
        DriveRoute labelRoute = shownRoute();
        previewArea=labelRoute!=null ? labelRoute.serverLabel : motorcycleMode ? "Xe máy · Valhalla" : useValhalla?"Valhalla":alternate?"OSM DE":"OSRM";
        if(!hasCoarseFix()){previewFrame=null;place=null;}
        if(place!=null && bluetooth.showsMap()) map.update(place, speed >= 0 ? speed / 36.0 : 0);
        if(previewGuidance){
            bluetooth.destination(null,0,null);
            bluetooth.guideInfo(2,previewDetailTurn,previewStreet,previewEta);
        } else if(destination!=null){
            bluetooth.guideInfo(0,0,"","");
            bluetooth.destination(destination.label,
                routing?3:drive==null?4:fix==null || !fix.guidance(now)?2:5,null);
        }
        // Do not rewind the HUD to the same old GPS sample at every heartbeat.
        if(!previewGuidance || fix==null || fix.time!=publishedFix || sentTurn!=previewTurn || bluetooth.mapChanged()
                || now-publishedAt>=1500 || !bluetooth.confirmed()) {
            boolean repeat=previewGuidance && fix!=null && fix.time==publishedFix;
            int simLimit = sim != null ? sim.speedLimitKmh : 0;
            int simAlerts = sim != null ? sim.roadAlerts() : 0;
            int simSignType = sim != null ? sim.signType() : 0;
            int simSignMeters = sim != null ? sim.signMeters() : 0;
            bluetooth.publish(sim != null, previewGuidance, previewGuidance?previewTurn:0, previewGuidance?previewMeters:0,
                repeat?-1:speed, simLimit, simAlerts, previewShape, hasCoarseFix()?place:null, simSignType, simSignMeters);
            publishedFix=previewGuidance && fix!=null?fix.time:-1;
            publishedAt=now;sentTurn=previewTurn;
        }
        String noticeKey = previewGuidance && drive != null
            ? (previewTurn + "|" + (previewMeters / 20) + "|" + previewStreet) : "paused";
        if (!noticeKey.equals(lastNoticeKey) && (!previewGuidance || "paused".equals(lastNoticeKey) || now - lastNoticeAt >= 2000)) {
            lastNoticeKey = noticeKey;
            lastNoticeAt = now;
            if (running) getSystemService(NotificationManager.class).notify(NOTICE, notification());
        }
        changed();
        long delayMs = sim != null ? 90L : (bluetooth != null && bluetooth.isReady() ? DRIVE_TICK_MS : TICK_MS);
        main.postDelayed(tick, delayMs);
    }

    boolean canRetry(){return navigating && !routing && drive==null;}
    boolean showingPin(){return inspecting || (navigating && drive==null);}
    MapPatch displayMap(){
        if(demo!=null)return demo.patch;
        if(showingPin())return destinationMap;
        return bluetooth.hudPatch();
    }

    boolean demoActive() { return demo != null; }
    MapPatch previewMap() { return demo != null ? demo.patch : liveMap; }
    NavEngine.Frame previewFrame() { return previewFrame; }
    short[] previewShape() { return previewShape; }
    int previewTurn() { return previewTurn; }
    int previewDetailTurn() { return previewDetailTurn; }
    int previewMeters() { return previewMeters; }
    int previewSpeed() { return previewSpeed; }
    boolean previewGuidance() { return previewGuidance; }
    String previewArea() { return previewArea; }
    String previewEta() { return previewEta; }
    String previewStreet() { return previewStreet; }

    private static int turnDetailFromWire(int wire) {
        switch (wire) {
            case 1: return 2;
            case 2: return 3;
            case 3: return 10;
            case 4: return 17;
            case 5: return 8;
            case 6: return 9;
            default: return 1;
        }
    }

    void previewActive(boolean value) {
        previewActive = value;
        if (!value && demo != null) stopDemo();
        if (!value && sim != null) sim.setControls(false, false, false, false);
        else follow();
    }

    boolean simActive() { return sim != null; }
    String simCompass() { return sim == null ? "" : sim.compassLabel(); }
    int simSpeedKmh() { return sim == null ? 0 : sim.speedKmh(); }
    int simSpeedLimitKmh() { return sim == null ? 0 : sim.speedLimitKmh; }
    int simCameraMeters() { return sim == null ? 0 : (int) Math.ceil(sim.cameraMeters); }
    int simHazardMeters() { return sim == null ? 0 : (int) Math.ceil(sim.hazardMeters); }
    boolean simOverspeed() { return sim != null && sim.isOverspeed(); }

    void startSim() {
        if ("updating".equals(screen.optString("state"))) return;
        if (demo != null) stopDemo();
        if (sim != null) { changed(); return; }
        long now = SystemClock.elapsedRealtime();
        NavEngine.Point origin = searchOrigin();
        double startLat = origin != null ? origin.lat : Campus.LAT[0];
        double startLon = origin != null ? origin.lon : Campus.LON[0];
        sim = new SimDrive(startLat, startLon, 0.0, now);
        lastSimOverspeedVoiceAt = 0;
        fix = sim.toFix(now);
        previewFrame = sim.toFrame();
        previewSpeed = 0;
        previewArea = "Lái thử · " + sim.compassLabel();
        waze.sync(false);
        follow();
        changed();
    }

    void stopSim() {
        if (sim == null) return;
        sim = null;
        if (destination != null) cancelDrive();
        fix = null;
        previewFrame = null; previewShape = null; previewSpeed = -1;
        previewGuidance = false; previewArea = ""; previewStreet = "";
        bluetooth.guideInfo(0, 0, "", "");
        bluetooth.clearScreen();
        follow();
        changed();
    }

    void setSimControls(boolean left, boolean right, boolean gas, boolean brake) {
        if (sim != null) sim.setControls(left, right, gas, brake);
    }

    void setSimSpeedKmh(int kmh) {
        if (sim != null) {
            sim.setSpeedKmh(kmh);
            changed();
        }
    }

    void cycleSimSpeedLimit() {
        if (sim == null) return;
        int lim = sim.cycleSpeedLimit();
        if (voice != null && voice.isEnabled()) {
            voice.saySample(lim > 0 ? ("Giới hạn tốc độ thử nghiệm " + lim + " kilômét giờ") : "Đã tắt giới hạn tốc độ thử nghiệm");
        }
        changed();
    }

    void triggerSimCamera() {
        if (sim == null) return;
        if (sim.cameraMeters > 0) {
            sim.triggerCamera(0);
        } else {
            sim.triggerCamera(300);
            if (voice != null && voice.isEnabled()) {
                voice.saySample("Chú ý camera tốc độ phía trước, 300 mét");
            }
        }
        changed();
    }

    void triggerSimHazard() {
        if (sim == null) return;
        if (sim.hazardMeters > 0) {
            sim.triggerHazard(0);
        } else {
            sim.triggerHazard(250);
            if (voice != null && voice.isEnabled()) {
                voice.saySample("Cảnh báo nguy hiểm phía trước, 250 mét");
            }
        }
        changed();
    }

    /** 1-tap test route ~1.4 km ahead of the virtual motorcycle so the user can test turn-by-turn & rerouting immediately. */
    void startSimQuickRoute() {
        if (sim == null) startSim();
        if (sim == null) return;
        if (destination != null) cancelDrive();
        NavEngine.Point ahead = sim.pointAhead(1400, 28);
        DriveApi.Destination target = new DriveApi.Destination(ahead.lat, ahead.lon,
            "Điểm test · 1,4 km phía trước", "Tuyến thử nghiệm tự động");
        fix = sim.toFix(SystemClock.elapsedRealtime());
        selectPlace(target);
        startDrive();
    }

    void startDemo() {
        if (destination!=null || "updating".equals(screen.optString("state"))) return;
        if (sim != null) stopSim();
        if (demo != null) { changed(); return; }
        long now = SystemClock.elapsedRealtime();
        demo = new DemoRide(now, MapSource.nextId());
        applyDemoSettings(now);
        DemoRide.Frame initial = demo.at(now);
        previewFrame = initial.place; previewShape = initial.shape;
        previewTurn = initial.maneuver; previewMeters = initial.meters;
        previewSpeed = initial.speedTenths; previewGuidance = true; previewArea = "Tuyến thử nghiệm";
        previewStreet = initial.street;
        lastDemoVoiceTurn = -1;
        bluetooth.discardMap();
        bluetooth.clearScreen();
        bluetooth.sendMap(demo.patch);
        waze.sync(false);
        follow();
        changed();
    }

    void stopDemo() {
        demoShowcaseStep = -1;
        demoShowcaseLabel = "";
        demoTurnOverride = -1;
        demoCustomStreet = "";
        if (demo == null) { changed(); return; }
        demo = null;
        previewFrame = null; previewShape = null; previewSpeed = -1;
        previewGuidance = false; previewArea = ""; previewStreet = "";
        bluetooth.guideInfo(0, 0, "", "");
        bluetooth.clearScreen();
        bluetooth.discardMap();
        if (liveMap != null) bluetooth.sendMap(liveMap);
        follow();
        changed();
    }

    boolean demoShowcaseActive() { return demoShowcaseStep >= 0; }

    private void applyDemoSettings(long now) {
        if (demo == null) return;
        demo.loop = demoLoop;
        demo.speedKmh = demoSpeedKmh;
        demo.alertMode = demoAlertMode;
        demo.customStreet = demoCustomStreet;
        if (demoTurnOverride >= 0) demo.overrideTurn(demoTurnOverride, now, 6500);
        else demo.overrideTurn(-1, now, 0);
    }

    void setDemoLoop(boolean on) {
        demoLoop = on;
        if (demo != null) demo.loop = on;
        changed();
    }

    void setDemoVoice(boolean on) {
        demoVoice = on;
        if (on && voice != null) voice.saySample("Đã bật giọng nói thử nghiệm Mô tô Hát U Đê");
        changed();
    }

    void setDemoSpeed(int kmh) {
        demoSpeedKmh = Math.max(15, Math.min(110, kmh));
        if (demo != null) demo.speedKmh = demoSpeedKmh;
        changed();
    }

    void setDemoAlertMode(int mode) {
        demoAlertMode = mode;
        if (mode == DemoRide.ALERT_OVERSPEED && demoSpeedKmh < 68) demoSpeedKmh = 68;
        if (demo != null) {
            demo.alertMode = mode;
            demo.speedKmh = demoSpeedKmh;
        }
        changed();
    }

    void triggerDemoTurn(int turn) {
        demoTurnOverride = turn;
        demoCustomStreet = "";
        long now = SystemClock.elapsedRealtime();
        if (demo == null) startDemo();
        if (demo != null) demo.overrideTurn(turn, now, 6500);
        if (demoVoice && voice != null && turn >= 0) {
            String phrase = turn == 1 ? "Còn 100 mét, rẽ trái vào đường Lê Lợi"
                : turn == 2 ? "Còn 100 mét, rẽ phải vào đường Nguyễn Huệ"
                : turn == 3 ? "Vào vòng xuyến, ra lối thứ hai"
                : turn == 4 ? "Đã đến điểm đến mô phỏng"
                : turn == 5 ? "Quay đầu tại ngã tư phía trước"
                : "Đi thẳng trên đại lộ Võ Văn Kiệt";
            voice.saySample(phrase);
        }
        changed();
    }

    void triggerDemoLongStreet() {
        demoCustomStreet = "Đường Trần Đại Nghĩa · Đại học Việt Hàn · Khu Đô Thị Mới Đà Nẵng";
        if (demo == null) startDemo();
        if (demo != null) demo.customStreet = demoCustomStreet;
        changed();
    }

    void testVoiceSample() {
        if (voice != null) voice.saySample("Còn 100 mét, rẽ phải vào đường Lê Lợi, chú ý camera tốc độ phía trước");
    }

    void startDemoShowcase() {
        if (destination != null || "updating".equals(screen.optString("state"))) return;
        demoLoop = true;
        demoShowcaseStep = 0;
        demoShowcaseStepAt = SystemClock.elapsedRealtime();
        if (demo == null) startDemo();
        applyShowcaseStep(0, demoShowcaseStepAt);
        changed();
    }

    void stopDemoShowcase() {
        demoShowcaseStep = -1;
        demoShowcaseLabel = "";
        demoTurnOverride = -1;
        demoCustomStreet = "";
        if (demo != null) {
            demo.alertMode = demoAlertMode = DemoRide.ALERT_AUTO;
            demo.speedKmh = demoSpeedKmh = 32;
            demo.customStreet = "";
            demo.overrideTurn(-1, SystemClock.elapsedRealtime(), 0);
        }
        changed();
    }

    private void applyShowcaseStep(int step, long now) {
        switch (step) {
            case 0:
                demoShowcaseLabel = "1/5 · Bản đồ 3D + Camera 150m";
                demoSpeedKmh = 36; demoAlertMode = DemoRide.ALERT_CAMERA; demoTurnOverride = 2; demoCustomStreet = "";
                if (bluetooth != null && bluetooth.canChooseView()) bluetooth.chooseView(0);
                break;
            case 1:
                demoShowcaseLabel = "2/5 · Chỉ đường lớn + Vượt tốc 68/50";
                demoSpeedKmh = 68; demoAlertMode = DemoRide.ALERT_OVERSPEED; demoTurnOverride = 1; demoCustomStreet = "";
                if (bluetooth != null && bluetooth.canChooseView()) bluetooth.chooseView(1);
                break;
            case 2:
                demoShowcaseLabel = "3/5 · Xe 3D + Nghiêng cua rẽ phải";
                demoSpeedKmh = 48; demoAlertMode = DemoRide.ALERT_HAZARD; demoTurnOverride = 2; demoCustomStreet = "";
                if (bluetooth != null && bluetooth.canChooseView()) bluetooth.chooseView(2);
                break;
            case 3:
                demoShowcaseLabel = "4/5 · Vòng xuyến + Chữ đường dài + TTS";
                demoSpeedKmh = 30; demoAlertMode = DemoRide.ALERT_NONE; demoTurnOverride = 3;
                demoCustomStreet = "Vòng xuyến Quách Thị Trang · Chợ Bến Thành · Quận 1";
                if (bluetooth != null && bluetooth.canChooseView()) bluetooth.chooseView(0);
                if (demoVoice && voice != null) voice.saySample("Còn 80 mét, vào vòng xuyến Quách Thị Trang");
                break;
            default:
                demoShowcaseLabel = "5/5 · Cao tốc 95 km/h (Full 16 vạch)";
                demoSpeedKmh = 95; demoAlertMode = DemoRide.ALERT_OVERSPEED; demoTurnOverride = 0; demoCustomStreet = "";
                if (bluetooth != null && bluetooth.canChooseView()) bluetooth.chooseView(0);
                break;
        }
        applyDemoSettings(now);
    }

    static void run(android.content.Context context) {
        context.startForegroundService(new Intent(context, NavigationService.class).setAction(RUN));
    }

    @Override public void onCreate() {
        super.onCreate();
        waze.restore();
        waze.reader = (snapshot, at) -> { if (running && demo == null) watch.read(snapshot, at, bluetooth.vehicle()); };
        // Left behind by 0.7.0, whose warnings buzzed the wrist.
        getSystemService(NotificationManager.class).deleteNotificationChannel("waydial_wrist");
        locator = getSystemService(LocationManager.class);
        wakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WayDial:Navigation");
        wakeLock.setReferenceCounted(false);
        bluetooth = new WayDialBle(this, state -> {
            screen = state;
            follow();
            changed();
        });
        android.content.SharedPreferences appPrefs = getSharedPreferences("appearance", MODE_PRIVATE);
        motorcycleMode = appPrefs.getBoolean("moto_mode", true);
        avoidHighways = appPrefs.getBoolean("avoid_hwy", true);
        voice = new VoiceCoach(this, appPrefs.getBoolean("voice", true));
        extras = new Extras(this, bluetooth, this::changed);
        map = new MapSource(this, patch -> {
            liveMap = patch;
            if (demo == null && !inspecting) bluetooth.sendMap(patch);
            changed();
        });
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL, "Bản đồ cho đồng hồ", NotificationManager.IMPORTANCE_LOW));
    }

    @Override public IBinder onBind(Intent intent) { return binder; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && STOP.equals(intent.getAction())) {
            running = false;
            if(destination!=null) cancelDrive();
            stopDemo();
            bluetooth.clearScreen();
            // Let the empty packet leave before the connection closes.
            main.postDelayed(() -> { if (!running) halt(); }, 400);
            return START_NOT_STICKY;
        }
        // Android refuses GPS to a service it restarted itself; the rider then has to open the app.
        if (!foreground(granted(Manifest.permission.ACCESS_FINE_LOCATION)) && !foreground(false)) {
            halt();
            return START_NOT_STICKY;
        }
        running = true;
        bluetooth.setActive(canUseBle());
        if(canUseBle()) bluetooth.retry();
        follow();
        changed();
        return START_STICKY;
    }

    private boolean canUseBle() {
        return Build.VERSION.SDK_INT < 31 || (granted(Manifest.permission.BLUETOOTH_SCAN)
            && granted(Manifest.permission.BLUETOOTH_CONNECT));
    }

    private boolean foreground(boolean location) {
        if (!location && !canUseBle()) return false;
        locating = location;
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTICE, notification(),
                (canUseBle() ? ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE : 0)
                    | (location ? ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION : 0));
            else startForeground(NOTICE, notification());
            return true;
        } catch (RuntimeException denied) {
            locating=false;
            Log.w("WayDial", "Background start refused, location=" + location, denied);
            return false;
        }
    }

    private void halt() {
        running = false;
        follow();
        bluetooth.setActive(false);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        changed();
    }

    private Notification notification() {
        int options = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Intent stop = new Intent(this, NavigationService.class).setAction(STOP);
        String title = locating ? "MotoHUD chạy ngầm" : "Bản đồ đồng hồ đang tạm dừng";
        String body = locating ? "Tự gửi bản đồ khi đồng hồ kết nối. GPS hoạt động khi xem bản đồ hoặc dẫn đường."
            : "Chạm để mở MotoHUD và bật lại bản đồ.";
        if (navigating && drive != null && previewGuidance) {
            String dist = previewMeters == 0 && previewTurn != 0 ? "ngay" : PlaceSearch.distanceLabel(previewMeters);
            title = (previewInstruction.isEmpty() ? "MotoHUD đang dẫn đường" : previewInstruction) + " · " + dist;
            String rem = PlaceSearch.distanceLabel(Math.max(0, drive.road.meters - drive.along));
            String eta = remainingSec > 0 ? " · " + PlaceSearch.durationLabel(remainingSec) : "";
            body = "Còn " + rem + eta + (nextHint.isEmpty() ? "" : " · " + nextHint);
        }
        if (navigating && !previewGuidance) {
            title = "MotoHUD · Tạm dừng báo rẽ";
            body = routeStatus.isEmpty() ? "Đang cập nhật vị trí và tuyến" : routeStatus;
        }
        return new Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_directions)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(PendingIntent.getActivity(this, 0, open, options))
            .addAction(new Notification.Action.Builder(null, "Dừng",
                PendingIntent.getService(this, 1, stop, options)).build())
            .setOnlyAlertOnce(true).setOngoing(true).setCategory(Notification.CATEGORY_SERVICE).build();
    }

    void attach(Listener next) { listener = next; }
    void detach(Listener prior) { if (listener == prior) listener = null; }
    private void changed() { if (listener != null) listener.changed(); }

    boolean running() { return running; }
    boolean hasFix() { return sim != null || (fix != null && fix.usable(SystemClock.elapsedRealtime())); }
    boolean hasCoarseFix() { return sim != null || (fix != null && fix.previewable(SystemClock.elapsedRealtime())); }
    int fixAccuracyMeters() { return sim != null ? 5 : (fix != null && Double.isFinite(fix.accuracy) ? (int) Math.round(fix.accuracy) : -1); }
    boolean sendsMap() { return (sim != null || (listening && held(SystemClock.elapsedRealtime()))) && bluetooth.showsMap(); }
    boolean granted(String permission) { return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED; }

    /** Matches GPS, the Waze link and the wake lock to whether the screen is connected. */
    private void follow() {
        boolean connected = running && bluetooth != null && bluetooth.isReady();
        boolean wanted = running && (connected || previewActive || navigating || waitingForFix) && demo == null && sim == null;
        if (wanted && !listening && locating) {
            for(String provider:new String[]{LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER,"fused"}){
                try {
                    if(!locator.getAllProviders().contains(provider))continue;
                    locator.requestLocationUpdates(provider,250L,0f,this,Looper.getMainLooper());
                    listening=true;
                    Location last=locator.getLastKnownLocation(provider);
                    if(last!=null)onLocationChanged(last);
                } catch(SecurityException | IllegalArgumentException ignored){}
            }
        } else if (!wanted && listening) {
            locator.removeUpdates(this);
            listening = false;
            lostFix();
        }
        if (running && (navigating || waitingForFix || (bluetooth != null && (bluetooth.busy() || (bluetooth.isReady() && hasFix()))))) {
            wakeLock.acquire();
        } else if (wakeLock.isHeld()) {
            wakeLock.release();
        }
        if (!wanted) waze.sync(false);
        if ((!connected || demo != null) && extras != null) {
            extras.stop();
            if(!previewActive || !running || demo!=null)extras.music.stop();
        }
        main.removeCallbacks(tick);
        if (demo != null || sim != null || wanted || connected || waitingForFix) main.post(tick);
    }

    /** Good enough for the weather, also indoors. */
    private Location lastPlace() {
        Location best = null;
        try {
            for (String provider : locator.getProviders(true)) {
                Location next = locator.getLastKnownLocation(provider);
                if(next!=null && SystemClock.elapsedRealtimeNanos()-next.getElapsedRealtimeNanos()<3600000000000L
                    && (best==null || next.getElapsedRealtimeNanos()>best.getElapsedRealtimeNanos()))best=next;
            }
        } catch (SecurityException denied) { return null; }
        return best;
    }

    private void lostFix() {
        fix = null;
    }

    @Override public void onLocationChanged(Location location) {
        if (sim != null) return;
        NavEngine.Fix next;
        try { next = new NavEngine.Fix(location.getLatitude(),location.getLongitude(),
            location.hasAccuracy()?location.getAccuracy():Double.NaN,
            location.hasSpeed()?location.getSpeed():Double.NaN,
            location.hasSpeedAccuracy()?location.getSpeedAccuracyMetersPerSecond():Double.NaN,
            location.hasBearing()?location.getBearing():Double.NaN,
            location.getElapsedRealtimeNanos()/1000000); } catch (IllegalArgumentException invalid) { return; }
        long now = SystemClock.elapsedRealtime();
        if(!next.preferOver(fix,now))return;
        fix = next;
        if (inspecting && destination!=null && manualStart==null && needsPreview && next.previewable(now)
                && !(waitingForFix && next.guidance(now))) {
            prefetchPreview(destination);
            changed();
        }
        if (navigating || waitingForFix
                || (running && bluetooth != null && bluetooth.isReady() && !inspecting && now - publishedAt >= 180)) {
            main.removeCallbacks(tick);
            main.post(tick);
        }
    }

    @Override public void onProviderDisabled(String provider) {}
    @Override public void onProviderEnabled(String provider) {
        if(running && !listening) follow();
    }
    @Override public void onStatusChanged(String provider, int value, Bundle extras) {}

    private void heartbeat() {
        long now = SystemClock.elapsedRealtime();
        if (demo != null) {
            if (demoShowcaseStep >= 0 && now - demoShowcaseStepAt >= 4800) {
                demoShowcaseStep = (demoShowcaseStep + 1) % 5;
                demoShowcaseStepAt = now;
                applyShowcaseStep(demoShowcaseStep, now);
            }
            DemoRide.Frame sample = demo.at(now);
            if (sample.done || !previewActive || "updating".equals(screen.optString("state"))) {
                stopDemo();
                return;
            }
            previewFrame = sample.place; previewShape = sample.shape;
            previewTurn = sample.maneuver; previewMeters = sample.meters;
            previewSpeed = sample.speedTenths; previewGuidance = true; previewArea = "Tuyến thử nghiệm";
            previewStreet = sample.street;
            if (demoVoice && voice != null && sample.maneuver != lastDemoVoiceTurn && sample.meters <= 110) {
                lastDemoVoiceTurn = sample.maneuver;
                voice.announce(sample.maneuver, sample.maneuver, sample.meters, sample.street, sample.street, sample.maneuver == 4);
            }
            bluetooth.publish(true, true, sample.maneuver, sample.meters, sample.speedTenths, sample.speedLimit,
                sample.roadAlerts, sample.shape, sample.place, sample.signType, sample.signMeters);
            bluetooth.guideInfo(2, turnDetailFromWire(sample.maneuver), sample.street,
                sample.speedLimit > 0 ? ("Giới hạn " + sample.speedLimit + " · DEMO") : "CHẾ ĐỘ DEMO");
            changed();
            main.postDelayed(tick, 180);
            return;
        }
        if (sim != null) {
            if ("updating".equals(screen.optString("state"))) {
                stopSim();
                return;
            }
            sim.step(now);
            fix = sim.toFix(now);
            if (sim.isOverspeed() && voice != null && voice.isEnabled() && now - lastSimOverspeedVoiceAt >= 9000) {
                lastSimOverspeedVoiceAt = now;
                voice.saySample("Chú ý, bạn đang vượt quá tốc độ " + sim.speedLimitKmh + " kilômét giờ");
            }
            NavEngine.Frame simFrame = sim.toFrame();
            if (inspecting && destination != null) {
                previewFrame = simFrame;
                previewSpeed = sim.speedTenths();
                previewArea = "Lái thử · " + sim.compassLabel();
                bluetooth.destination(destination.label, 1, destinationMap);
                bluetooth.guideInfo(0, 0, "", "");
                bluetooth.clearScreen();
                if (bluetooth.showsMap() && destinationMap == null && destinationSource != null) destinationSource.centerOn(destination);
                changed();
                main.postDelayed(tick, 120);
                return;
            }
            if (navigating) {
                driveTick(now, simFrame, sim.speedTenths());
                return;
            }
            previewFrame = simFrame;
            previewShape = null;
            previewTurn = 0;
            previewMeters = 0;
            previewSpeed = sim.speedTenths();
            previewGuidance = false;
            previewArea = "Lái thử · " + sim.compassLabel();
            previewStreet = "";
            if (bluetooth.showsMap()) map.update(simFrame, sim.speedMs);
            bluetooth.publish(true, false, 0, 0, sim.speedTenths(),
                sim.speedLimitKmh, sim.roadAlerts(), null, simFrame, sim.signType(), sim.signMeters());
            changed();
            main.postDelayed(tick, 90);
            return;
        }
        if (fix != null && !fix.fresh(now)) lostFix();
        if(waitingForFix && !running && now-waitingSince>=5000){
            endGpsWait();gpsExpired=true;
            routeStatus="Dịch vụ vị trí chưa chạy · Mở lại ứng dụng";
            changed();return;
        }
        if(waitingForFix && destination!=null && !routing){
            if(fix!=null && fix.previewable(now) && fix.accuracy<=100){startDrive();return;}
            long elapsed=(now-waitingSince)/1000;
            if(elapsed>=60 || (elapsed>=4 && !listening)){
                endGpsWait();gpsExpired=true;
                if (!previewActive && !navigating && !bluetooth.isReady()) follow();
                routeStatus=(!listening?"Chưa nhận được dịch vụ vị trí":accuracyText())+" · Kiểm tra GPS hoặc chọn điểm đi";

            }else routeStatus=accuracyText()+" · Đang tìm GPS · "+(60-elapsed)+" s"
                +(elapsed>=3?" · Đang trong nhà? Ra chỗ thoáng hoặc chọn điểm đi":"");
        }
        if(recoverOnline && canRetry() && !waitingForFix && destination!=null && extras.network()>=2 &&
           fix!=null && fix.guidance(now)){recoverOnline=false;requestRoute();}
        if (running && !navigating && Build.VERSION.SDK_INT>=29 && (bluetooth.isReady() || previewActive)) waze.sync(true);
        if (bluetooth.isReady()) extras.tick(lastPlace());
        else if(previewActive)extras.music.tick();
        double speed = fix == null ? Double.NaN : fix.kmh(now);
        boolean validSpeed = Double.isFinite(speed);
        NavEngine.Frame place = place(now);
        if(inspecting && destination!=null){
            bluetooth.destination(destination.label,waitingForFix?2:1,destinationMap);
            bluetooth.guideInfo(0,0,"","");
            bluetooth.clearScreen();
            if(bluetooth.showsMap() && destinationMap==null && destinationSource!=null)destinationSource.centerOn(destination);
            changed();main.postDelayed(tick,TICK_MS);return;
        }
        if(navigating) {
            driveTick(now,place,validSpeed?(int)Math.round(speed*10):-1);
            return;
        }
        int wazeTurn = waze.turn(now), meters = 0;
        short[] shape = null;
        if(wazeTurn!=0) {
            meters=waze.turnMeters(now,validSpeed?speed/3.6:0);
            previewDetailTurn=wazeTurn;
            previewStreet="";
            previewEta="";
            nextHint="";
            previewInstruction="";
            bluetooth.guideInfo(0,0,"","");
        } else {
            previewDetailTurn=0;
            previewStreet="";
            previewEta="";
            nextHint="";
            previewInstruction="";
            bluetooth.guideInfo(0,0,"","");
        }
        if (place != null && bluetooth.showsMap()) map.update(place, validSpeed ? speed / 3.6 : 0);
        previewFrame = place;
        previewShape = shape;
        previewTurn = dialTurn(wazeTurn, meters);
        previewMeters = meters;
        previewSpeed = validSpeed ? (int)Math.round(speed*10) : -1;
        previewGuidance = wazeTurn != 0;
        previewArea = place == null ? "" : Places.near(place.origin.lat, place.origin.lon);
        bluetooth.publish(wazeTurn != 0, dialTurn(wazeTurn, meters), meters,
            validSpeed ? (int) Math.round(speed * 10) : -1, 0, 0,
            shape, place, 0, 0);
        publishedAt = now;
        diagnostic = "gps=" + listening + " fresh=" + hasFix() + " speed=" + (validSpeed ? Math.round(speed) : -1)
            + " wake=" + wakeLock.isHeld()
            + " waze=" + waze.fresh(now)
            + " place=" + (frame == null ? "none" : Math.round(frameAccuracy) + "m/" + (now - frameAt) / 1000 + "s" + (parked ? "/parked" : ""));
        changed();
        main.postDelayed(tick, bluetooth != null && bluetooth.isReady() && hasFix() ? DRIVE_TICK_MS : TICK_MS);
    }

    /** Position and heading from GPS alone. */
    private NavEngine.Frame place(long now) {
        if (fix != null && fix.fresh(now) && fix.accuracy <= MAP_ACCURACY) {
            boolean moving = fix.speed >= TURN_MAP_SPEED && Double.isFinite(fix.bearing);
            // Parked, a worse position that agrees with a better one is only noise.
            boolean noise = !moving && held(now) && parked && fix.accuracy > frameAccuracy + 5
                && NavEngine.distance(frame.origin, fix) <= fix.accuracy;
            if (!noise) {
                frame = new NavEngine.Frame(fix, moving ? Math.toRadians(fix.bearing) : frame == null ? 0 : frame.heading);
                frameAccuracy = fix.accuracy;
            }
            parked = !moving;
            frameAt = now;
        }
        return held(now) ? frame : null;
    }

    private boolean held(long now) { return frame != null && now - frameAt <= (parked ? PARKED_MS : HOLD_MS); }

    /** Data API turn code to the round screen's. */
    private static int dialTurn(int turn, int meters) {
        switch (turn) {
            case 2: case 4: case 6: case 13: case 15: return 1;
            case 3: case 5: case 7: case 14: case 16: return 2;
            case 8: return 5;
            case 9: return 6;
            case 10: case 11: case 12: case 19: case 20: return 3;
            case 17: return meters <= 25 ? 4 : 0;
            default: return 0;
        }
    }

    @Override protected void dump(FileDescriptor fd, PrintWriter writer, String[] args) {
        writer.println("running=" + running + " " + diagnostic + " " + bluetooth.diagnostic() + " " + bluetooth.mapDiagnostic() + " " + extras.diagnostic() + " " + watch.diagnostic());
        writer.println("wazeFields=" + waze.fields());
    }

    @Override public void onDestroy() {
        endGpsWait();
        running = false;
        previewActive = false;
        demo = null;
        listener = null;
        follow();
        main.removeCallbacksAndMessages(null);
        generation++;cancelPreviewRequest();cancelRequest(); router.shutdownNow(); previewRouter.shutdownNow();
        if(destinationSource!=null) destinationSource.close();
        extras.destroy();
        if (voice != null) voice.shutdown();
        map.close();
        bluetooth.close();
        super.onDestroy();
    }
}
