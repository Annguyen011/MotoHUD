package vn.waydial.app;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.util.Log;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Owns one GATT session. All connection state and writes run on the main thread. */
final class WayDialBle {
    private static final UUID SERVICE = UUID.fromString("9e4d0001-4c6b-4f74-901a-e9bb870d2fc2");
    private static final UUID PACKET = UUID.fromString("9e4d0002-4c6b-4f74-901a-e9bb870d2fc2");
    private static final UUID OTA_CONTROL = UUID.fromString("9e4d0003-4c6b-4f74-901a-e9bb870d2fc2");
    private static final UUID OTA_DATA = UUID.fromString("9e4d0004-4c6b-4f74-901a-e9bb870d2fc2");
    /** Present only on firmware that accepts the speed-limit byte and road-sign flags. */
    private static final UUID FEATURES = UUID.fromString("9e4d0005-4c6b-4f74-901a-e9bb870d2fc2");
    /** Present only on firmware that draws the route shape appended after the packet. */
    private static final UUID ROUTE = UUID.fromString("9e4d0006-4c6b-4f74-901a-e9bb870d2fc2");
    /** Present only on firmware that draws map patches. */
    private static final UUID MAP = UUID.fromString("9e4d0007-4c6b-4f74-901a-e9bb870d2fc2");
    private static final UUID SIGN_DETAIL = UUID.fromString("9e4d0008-4c6b-4f74-901a-e9bb870d2fc2");
    /** Present only on firmware that draws more than the motorcycle. */
    private static final UUID VEHICLE = UUID.fromString("9e4d000a-4c6b-4f74-901a-e9bb870d2fc2");
    /** Time, weather, music and watch faces, and the taps on the music view. */
    private static final UUID EXTRAS = UUID.fromString("9e4d000b-4c6b-4f74-901a-e9bb870d2fc2");
    private static final UUID TAPS = UUID.fromString("9e4d000c-4c6b-4f74-901a-e9bb870d2fc2");
    private static final UUID NOTIFY = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    static final int PHOTO = 3;
    private static final String VEHICLE_KEY = "vehicle", DIAL_KEY = "dial", PICTURE_KEY = "picture_waits";
    private static final int MAP_HEADER = 3, MAP_MAX_CHUNKS = 255;
    private static final String TAG = "WayDialBle";
    private static final String SCREEN_ADDRESS = "screen_address";
    private static final String SCREEN_NAME = "screen_name";
    private static final String BASIC_MODE = "basic_ble_mode";
    private static final String RAIN_LOCK_KEY = "rain_lock";
    private static final String AUTO_BRIGHT_KEY = "auto_bright";
    private static final String HUD_THEME_KEY = "hud_theme";
    private static final String HUD_CLOCK_STYLE_KEY = "hud_clock_style";
    private static final String HUD_GAUGE_STYLE_KEY = "hud_gauge_style";
    private static final String HUD_UNIT_MPH_KEY = "hud_unit_mph";
    private static final String HUD_PULSE_KEY = "hud_pulse";
    private static final String HUD_CLOCK_BAR_KEY = "hud_clock_bar";
    private static final String HUD_SPEED_WARN_KEY = "hud_speed_warn";
    private static final String HUD_RIDER_TAG_KEY = "hud_rider_tag";
    private static final long DIRECT_CONNECT_MS = 7000;
    private static final long AUTO_CONNECT_MS = 30000;
    private static final long DISCOVERY_MS = 6500;
    private static final long FRAME_MAX_AGE_MS = 1800;

    interface Listener { void status(JSONObject info); }
    interface SdListener {
        void onSdUpdate();
        void onShotReady(String name, byte[] zlibRgb565);
        void onSdMessage(String message);
    }

    private static final class Device {
        final BluetoothDevice device;
        final String name;
        Device(BluetoothDevice device, String name) { this.device = device; this.name = name == null ? "WayDial ESP32" : name; }
    }

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final BluetoothAdapter adapter;
    private final SharedPreferences preferences;
    private final Map<String, Device> found = new LinkedHashMap<>();
    private final ScanEvents scanEvents = new ScanEvents();
    private final GattEvents gattEvents = new GattEvents();
    private final BondEvents bondEvents = new BondEvents();
    private final Runnable scanTimeout = this::finishScan;
    private final Runnable connectTimeout = this::onConnectTimeout;
    private final Runnable writeTimeout = this::onWriteTimeout;
    private final Runnable initialMtuTimeout = this::onInitialMtuTimeout;
    private final Runnable retryWrite = this::flush;
    private final Runnable reconnectTask = this::reconnect;
    private final Runnable otaTimeout = () -> updateFailed("Đồng hồ quá thời gian phản hồi.");
    private final Runnable mtuTimeout = () -> startTransfer(20);

    private enum Upgrade { WAIT_NAV, MTU, BEGIN, HEADER, CHECK_HEADER, IMAGE, FINISH, VERIFY, REBOOT }

    private boolean active;
    private boolean scanning;
    private boolean sending;
    private boolean waitingForBond;
    private boolean allowPairing;
    private boolean destroyed;
    private int retries;
    private int busyWrites;
    private long writeBlockedUntil, busySince = -1, bulkAfter, readySince, optionalAfter;
    private int bulkFailures;
    private boolean bulkSuspended;
    private int mtuTimeouts;
    private boolean reconnectPending, initializingMtu, mtuRequested, postAuthMtuTried, navConfirmed;
    private byte[] lastRawWeather;
    private int session;
    private int sequence;
    private long acknowledgedFrames;
    // Link the successful navigation write to the actual bytes passed to GATT.
    private int pendingSeq, pendingLimit, ackSeq, ackLimit;
    private int pendingSign, pendingMeters, ackSign, ackMeters;
    private long lostAt = -1;
    private long lastRecovery = -1;
    private int recoveries;
    private Device preferred;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic packetCharacteristic;
    private boolean roadSigns;
    private boolean signDetail;
    private boolean routeShape;
    private BluetoothGattCharacteristic mapCharacteristic, vehicleCharacteristic;
    /** What the screen has acknowledged on this connection, -1 before that. */
    private int shownVehicle = -1, sentVehicle;
    private BluetoothGattCharacteristic extrasCharacteristic;
    /** The switch for taps, null once it is on. */
    private android.bluetooth.BluetoothGattDescriptor tapSwitch;
    /** Newest unsent message of each kind. */
    private final Map<Byte, byte[]> outbox = new LinkedHashMap<>();
    private byte[] picture;
    private int pictureChunk;
    private byte[] sentExtra;
    private final String[] extraState={"","","Chưa gửi","Chưa gửi"};
    String extraStatus(int kind) {
        if(!isReady())return "Chưa kết nối HUD";
        if(!hasFaces())return "Thiếu kênh dữ liệu HUD";
        if(outbox.containsKey((byte)kind))return "Đang gửi";
        return extraState[kind];
    }
    private byte[] lastDestination, lastGuide;
    private long destinationSentAt, guideSentAt;
    private String clockStatus="Chưa đồng bộ";
    private String dialStatus="";
    String clockReport(){
        String mode=preferences.getLong("hudClockDelta",0L)==0?"Theo điện thoại":"Giờ tùy chỉnh";
        if(!isReady())return mode+" · Kết nối HUD để gửi cài đặt";
        if(!hasFaces())return "Không tìm thấy kênh đồng hồ trên HUD";
        return mode+" · "+clockStatus+(dialStatus.isEmpty()?"":" · "+dialStatus);
    }
    byte[] clockPacket(){
        long now=System.currentTimeMillis();
        long local=now+java.util.TimeZone.getDefault().getOffset(now)+preferences.getLong("hudClockDelta",0L);
        return ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN).put((byte)1)
            .putInt((int)((local+500)/1000)).array();
    }
    boolean syncClock(long delta){
        preferences.edit().putLong("hudClockDelta",delta).apply();
        if(!isReady() || !hasFaces() || upgrade!=null)return false;
        clockStatus="Đang gửi giờ";
        sendExtra(clockPacket());
        sendExtra(new byte[]{4,(byte)dial()});
        return true;
    }
    void destination(String label,int stage,MapPatch preview){
        if(!isReady() || !hasFaces() || upgrade!=null)return;
        int id=preview!=null && preview==shownMap && !basicMode()?preview.id:-1;
        byte[] msg=NavPacket.destination(label,stage,id,negotiatedMtu);
        long now=SystemClock.elapsedRealtime();
        if(java.util.Arrays.equals(lastDestination,msg) && (stage==0 || now-destinationSentAt<4000))return;
        lastDestination=msg;destinationSentAt=now;
        sendExtra(msg);
    }
    void guideInfo(int source,int detailTurn,String street,String eta){
        if(!isReady() || !hasFaces() || upgrade!=null)return;
        byte[] msg=NavPacket.guideInfo(source,detailTurn,street,eta,negotiatedMtu);
        long now=SystemClock.elapsedRealtime();
        if(java.util.Arrays.equals(lastGuide,msg) && (source==0 || now-guideSentAt<4000))return;
        lastGuide=msg;guideSentAt=now;
        sendExtra(msg);
    }
    private java.util.function.IntConsumer tapped = code -> {};
    private SdListener sdListener;
    private JSONObject sdListing;
    private String sdDownloadingName = "";
    private int sdDownloadPct = -1;
    private String sdStatus = "";
    private final NavPacket.BleChunkAssembler sdListAsm = new NavPacket.BleChunkAssembler();
    private final NavPacket.BleChunkAssembler sdShotAsm = new NavPacket.BleChunkAssembler();
    private final Runnable sdTimeoutTask = () -> {
        if (sdDownloadPct < 0) return;
        String failed = sdDownloadingName;
        sdDownloadPct = -1;
        sdDownloadingName = "";
        sdShotAsm.reset();
        sdStatus = "Quá thời gian tải " + failed + " · Chạm để thử lại";
        if (sdListener != null) {
            sdListener.onSdMessage(sdStatus);
            sdListener.onSdUpdate();
        }
    };

    private static String describeSdErrno(int errno) {
        switch (errno) {
            case 2: return "Không tìm thấy thư mục/file (ENOENT)";
            case 5: return "Lỗi giao tiếp thẻ SD (EIO)";
            case 12: return "Thiếu bộ nhớ đệm (ENOMEM)";
            case 13: return "Không có quyền ghi (EACCES)";
            case 22: return "Tên file/tham số không hợp lệ (EINVAL)";
            case 28: return "Thẻ nhớ SD đã đầy (ENOSPC)";
            case 30: return "Thẻ SD đang chỉ đọc (EROFS)";
            default: return errno > 0 ? ("Mã lỗi SD #" + errno) : "";
        }
    }

    void setSdListener(SdListener listener) { sdListener = listener; }
    JSONObject sdListing() { return sdListing; }
    String sdDownloadingName() { return sdDownloadingName; }
    int sdDownloadPct() { return sdDownloadPct; }
    String sdStatus() { return sdStatus; }

    boolean requestSdList() {
        if (!canChooseView()) return false;
        sdListAsm.reset();
        sdStatus = "Đang đọc danh sách thẻ nhớ SD…";
        sendExtra(NavPacket.sdRequest(1, null));
        if (sdListener != null) sdListener.onSdUpdate();
        return true;
    }

    boolean captureEspScreenshot() {
        if (!canChooseView()) return false;
        sdStatus = "Đang chụp màn hình ESP32 vào thẻ SD…";
        sendExtra(NavPacket.sdRequest(2, null));
        if (sdListener != null) sdListener.onSdUpdate();
        return true;
    }

    boolean downloadSdShot(String name) {
        if (!canChooseView() || !NavPacket.isSafeShotName(name)) return false;
        main.removeCallbacks(sdTimeoutTask);
        sdShotAsm.reset();
        sdDownloadingName = name;
        sdDownloadPct = 0;
        sdStatus = "Đang tải " + name + " qua BLE…";
        sendExtra(NavPacket.sdRequest(3, name));
        main.postDelayed(sdTimeoutTask, 10000);
        if (sdListener != null) sdListener.onSdUpdate();
        return true;
    }

    boolean deleteSdShot(String name) {
        if (!canChooseView() || !NavPacket.isSafeShotName(name)) return false;
        sdStatus = "Đang xóa " + name + "…";
        sendExtra(NavPacket.sdRequest(4, name));
        if (sdListener != null) sdListener.onSdUpdate();
        return true;
    }
    private enum Kind { NAV, TAPS, EXTRA, VEHICLE, MAP, PICTURE }
    private Kind sentKind = Kind.NAV;
    /** Newest patch, sent again after a reconnect; shownMap is the one the screen holds now. */
    private MapPatch latestMap, shownMap, poseMap;
    boolean mapChanged(){return shownMap!=null && shownMap!=poseMap;}
    MapPatch hudPatch(){return showsMap()?shownMap:null;}
    private MapPatch sentMap;
    private static final int MAP_UNPACK_MS = 1800;
    private boolean supportsAck;
    private MapPatch received,failedMap;
    private int resends;
    private void mapResult(int id,boolean ok){
        if(latestMap==null || latestMap.id!=id || !showsMap())return;
        supportsAck=true;
        if(ok){
            received=latestMap;shownMap=latestMap;failedMap=null;
            report();
        }else if(mapChunk==mapChunks)retryMap(latestMap);
        else failedMap=latestMap;
    }
    private void retryMap(MapPatch sent){
        if(latestMap!=sent || sent==received || !showsMap())return;
        if(resends++<1){failedMap=null;mapChunk=0;flush();}
        else{failedMap=sent;report();}
    }
    /** The phone's stored service list has been dropped once since the app started. */
    private boolean servicesRefreshed;
    private int mapChunk, mapChunks, mapBytes;
    private BluetoothGattCharacteristic otaControl;
    private BluetoothGattCharacteristic otaData;
    private byte[] updateImage;
    private Upgrade upgrade;
    private int otaOffset, otaChunk, otaPercent;
    /** ATT MTU agreed on this connection, 0 before any exchange. A client may exchange it only once. */
    private int negotiatedMtu;
    private byte[] queued;
    private long queuedAt;
    private String state = "idle";
    private String message = "Chưa kết nối đồng hồ.";

    WayDialBle(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        adapter = manager == null ? null : manager.getAdapter();
        preferences = context.getSharedPreferences("waydial_screen", Context.MODE_PRIVATE);
        IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(bondEvents, filter, Context.RECEIVER_EXPORTED);
        else context.registerReceiver(bondEvents, filter);
    }

    void setActive(boolean enabled) {
        if (active == enabled) return;
        active = enabled;
        if (!active) {
            lostAt = -1;
            stopScan();
            if ("scanning".equals(state)) update("idle", "Quét đã tạm dừng.");
            cancelReconnect();
            if (upgrade != null) updateFailed("Đã dừng cập nhật.");
            else if (isReady()) clearScreen();
            else if (!waitingForBond) {
                closeGatt();
                if (preferred != null && !"error".equals(state)) update("lost", "Sẽ kết nối lại khi mở WayDial.");
            }
        } else if (gatt == null && !scanning && !"error".equals(state)) {
            restoreScreen();
            if (preferred != null) scheduleReconnect(0);
        }
    }

    void permissionDenied() { update("error", "Hãy cấp quyền Bluetooth hoặc Thiết bị ở gần cho WayDial."); }

    String diagnostic() {
        return "ble=" + state + " acknowledged=" + acknowledgedFrames + " signs=" + roadSigns + " detail=" + signDetail
            + " reconnects=" + recoveries + " recoveryMs=" + lastRecovery + " retry=" + retries
            + " mtu=" + negotiatedMtu + " navConfirmed=" + navConfirmed + " bulkPaused=" + bulkSuspended
            + " basic=" + basicMode();
    }

    void report() {
        if (destroyed) return;
        try {
            JSONObject status = new JSONObject();
            status.put("state", state);
            status.put("message", message);
            status.put("canUpdate", "ready".equals(state) && otaControl != null && otaData != null);
            JSONArray devices = new JSONArray();
            for (Map.Entry<String, Device> item : found.entrySet()) {
                devices.put(new JSONObject().put("address", item.getKey()).put("name", item.getValue().name));
            }
            status.put("devices", devices);
            listener.status(status);
        } catch (JSONException ignored) {}
    }

    private void update(String next, String text) {
        state = next;
        message = text;
        report();
    }

    void scan() {
        if (destroyed || "ready".equals(state) || "connecting".equals(state) || "pairing".equals(state)) return;
        if (adapter == null) {
            update("error", "Điện thoại chưa hỗ trợ Bluetooth LE.");
            return;
        }
        try {
            if (!adapter.isEnabled()) {
                update("error", "Bật Bluetooth trên điện thoại rồi quét lại.");
                return;
            }
            cancelReconnect();
            stopScan();
            closeGatt();
            scanner = adapter.getBluetoothLeScanner();
            if (scanner == null) {
                update("error", "Bluetooth LE chưa sẵn sàng.");
                return;
            }
            found.clear();
            ScanFilter filter = new ScanFilter.Builder().setServiceUuid(new ParcelUuid(SERVICE)).build();
            scanning = true;
            scanner.startScan(Collections.singletonList(filter),
                new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanEvents);
            update("scanning", "Đang tìm đồng hồ WayDial trong 12 giây…");
            main.postDelayed(scanTimeout, 12000);
        } catch (SecurityException | IllegalStateException error) {
            stopScan();
            update("error", "Chưa quét được Bluetooth. Kiểm tra quyền và thử lại.");
        }
    }

    private void stopScan() {
        main.removeCallbacks(scanTimeout);
        if (scanning && scanner != null) {
            try { scanner.stopScan(scanEvents); } catch (SecurityException | IllegalStateException ignored) {}
        }
        scanning = false;
        scanner = null;
    }

    private void finishScan() {
        stopScan();
        update("idle", found.isEmpty() ? "Chưa tìm thấy đồng hồ. Kiểm tra nguồn rồi quét lại." :
            "Chọn đồng hồ WayDial trong danh sách.");
    }

    void select(String address) {
        Device device = found.get(address);
        if (device == null || !active || destroyed) return;
        retries = 0;
        bulkFailures = 0;
        bulkSuspended = false;
        mtuTimeouts = 0;
        lostAt = -1;
        allowPairing = true;
        preferred = device;
        connect(device, false);
    }

    private void restoreScreen() {
        if (preferred != null || adapter == null) return;
        String address = preferences.getString(SCREEN_ADDRESS, "");
        if (!BluetoothAdapter.checkBluetoothAddress(address)) return;
        try {
            BluetoothDevice device = adapter.getRemoteDevice(address);
            if (device.getBondState() == BluetoothDevice.BOND_BONDED) {
                allowPairing = false;
                preferred = new Device(device, preferences.getString(SCREEN_NAME, "WayDial ESP32"));
            } else if (adapter.isEnabled()) preferences.edit().remove(SCREEN_ADDRESS).remove(SCREEN_NAME).apply();
        } catch (SecurityException ignored) { permissionDenied(); }
    }

    private void connect(Device target, boolean autoConnect) {
        if (destroyed || !active) return;
        cancelReconnect();
        stopScan();
        closeGatt();
        try {
            if (adapter == null || !adapter.isEnabled()) {
                update("lost", "Bluetooth đang tắt. WayDial sẽ kết nối lại khi bật.");
                return;
            }
            update(autoConnect ? "lost" : "connecting", autoConnect
                ? "Đang chờ " + target.name + " vào vùng kết nối…" : "Đang kết nối " + target.name + "…");
            Log.i(TAG, "connect attempt=" + retries + " auto=" + autoConnect);
            gatt = target.device.connectGatt(context, autoConnect, gattEvents, BluetoothDevice.TRANSPORT_LE);
            if (gatt == null) {
                connectionFailed("Chưa kết nối được đồng hồ.", true);
                return;
            }
            main.postDelayed(connectTimeout, autoConnect ? AUTO_CONNECT_MS : DIRECT_CONNECT_MS);
        } catch (SecurityException error) { permissionDenied(); }
    }

    void disconnect() {
        preferred = null;
        retries = 0;
        lostAt = -1;
        allowPairing = false;
        preferences.edit().remove(SCREEN_ADDRESS).remove(SCREEN_NAME).apply();
        cancelReconnect();
        stopScan();
        queued = null;
        closeGatt();
        update("idle", "Đã ngắt kết nối đồng hồ.");
    }

    private void ready() {
        if (initializingMtu || isReady() || gatt == null) return;
        main.removeCallbacks(connectTimeout);
        waitingForBond = false;
        allowPairing = false;
        // A previous automatic exchange may already have supplied the MTU.
        // Do not start any ATT write while our request is in flight.
        initializingMtu = true;
        update("connecting", "Đang chuẩn bị đường truyền BLE…");
        if ((routeShape || mapCharacteristic != null) && negotiatedMtu <= 23 && !mtuRequested && mtuTimeouts < 2) {
            try {
                mtuRequested = gatt.requestMtu(517);
                if (mtuRequested) {
                    main.postDelayed(initialMtuTimeout, 5000);
                    return;
                }
            } catch (SecurityException error) {
                connectionFailed("Bluetooth chưa được cấp quyền.", false);
                return;
            }
        }
        finishReady();
    }

    private void onInitialMtuTimeout() {
        if (!initializingMtu) return;
        mtuTimeouts++;
        Log.w(TAG, "Initial MTU timeout (" + mtuTimeouts + "); continuing with default payload");
        finishReady();
    }

    private void finishReady() {
        if (!initializingMtu || gatt == null || destroyed) return;
        main.removeCallbacks(initialMtuTimeout);
        initializingMtu = false;
        negotiatedMtu = Math.max(23, negotiatedMtu);
        readySince = SystemClock.elapsedRealtime();
        optionalAfter = readySince + BlePolicy.optionalDelay(retries);
        navConfirmed = false;
        session = ThreadLocalRandom.current().nextInt();
        sequence = 0;
        queued = null;
        String address = preferred.device.getAddress();
        if (!address.equals(preferences.getString(SCREEN_ADDRESS, ""))) {
            preferences.edit().putString(SCREEN_ADDRESS, address).putString(SCREEN_NAME, preferred.name).apply();
        }
        Log.i(TAG, "GATT initialized mtu=" + negotiatedMtu + " requested=" + mtuRequested);
        update("ready", "BLE đã nối • đang xác nhận gói dẫn đường…");
    }

    void publish(boolean guidance, int maneuver, int meters, int speedTenths, int speedLimit, int roadAlerts,
                 short[] shape, NavEngine.Frame frame, int sign, int signMeters) {
        publish(false, guidance, maneuver, meters, speedTenths, speedLimit, roadAlerts, shape, frame, sign, signMeters);
    }

    void publish(boolean demo, boolean guidance, int maneuver, int meters, int speedTenths, int speedLimit,
                 int roadAlerts, short[] shape, NavEngine.Frame frame, int sign, int signMeters) {
        if (!active || !isReady()) return;
        // Older firmware drops the whole packet, turn included, when byte 3 or the sign flags are set.
        if (!roadSigns) speedLimit = roadAlerts = 0;
        byte[] packet = NavPacket.encode(session, ++sequence, guidance, maneuver, meters, speedTenths,
            speedLimit, roadAlerts);
        if (demo) packet = NavPacket.demo(packet);
        // Older firmware rejects anything longer than 20 bytes.
        if (!basicMode()) {
            if (routeShape && guidance) packet = NavPacket.fitRoute(packet, shape, negotiatedMtu);
            if (shownMap != null && frame != null){
                byte[] pose=shownMap.pose(frame);
                if(pose!=null) {
                    byte[] extended=NavPacket.withPose(packet,pose);
                    if(extended.length<=negotiatedMtu-3){packet=extended;poseMap=shownMap;}
                }
            }
            if (signDetail && roadSigns && roadAlerts != 0)
                packet = NavPacket.withSign(packet, sign, signMeters, negotiatedMtu);
        }
        enqueue(packet);
    }

    int mtu() { return negotiatedMtu; }
    boolean showsMap() { return isReady() && !basicMode() && !bulkSuspended && mapCharacteristic != null && negotiatedMtu >= 100; }

    boolean basicMode() { return preferences.getBoolean(BASIC_MODE, false); }
    boolean rainLock() { return preferences.getBoolean(RAIN_LOCK_KEY, false); }
    boolean autoBright() { return preferences.getBoolean(AUTO_BRIGHT_KEY, true); }
    int hudTheme() { return preferences.getInt(HUD_THEME_KEY, 0); }
    int hudClockStyle() { return preferences.getInt(HUD_CLOCK_STYLE_KEY, 0); }
    int hudGaugeStyle() { return preferences.getInt(HUD_GAUGE_STYLE_KEY, 0); }
    boolean hudUnitMph() { return preferences.getBoolean(HUD_UNIT_MPH_KEY, false); }
    boolean hudOverspeedPulse() { return preferences.getBoolean(HUD_PULSE_KEY, true); }
    boolean hudShowClockBar() { return preferences.getBoolean(HUD_CLOCK_BAR_KEY, true); }
    int hudSpeedWarnKmh() { return preferences.getInt(HUD_SPEED_WARN_KEY, 0); }
    String hudRiderTag() { return preferences.getString(HUD_RIDER_TAG_KEY, ""); }

    void setRainLock(boolean enabled) {
        preferences.edit().putBoolean(RAIN_LOCK_KEY, enabled).apply();
        sendHudPrefs();
        report();
    }

    void setAutoBright(boolean enabled) {
        preferences.edit().putBoolean(AUTO_BRIGHT_KEY, enabled).apply();
        sendHudPrefs();
        report();
    }

    void setHudTheme(int theme) {
        preferences.edit().putInt(HUD_THEME_KEY, ((theme % 6) + 6) % 6).apply();
        sendHudPrefs();
        report();
    }

    void setHudClockStyle(int style) {
        preferences.edit().putInt(HUD_CLOCK_STYLE_KEY, ((style % 4) + 4) % 4).apply();
        sendHudPrefs();
        report();
    }

    void setHudGaugeStyle(int style) {
        preferences.edit().putInt(HUD_GAUGE_STYLE_KEY, ((style % 3) + 3) % 3).apply();
        sendHudPrefs();
        report();
    }

    void setHudUnitMph(boolean mph) {
        preferences.edit().putBoolean(HUD_UNIT_MPH_KEY, mph).apply();
        sendHudPrefs();
        report();
    }

    void setHudOverspeedPulse(boolean on) {
        preferences.edit().putBoolean(HUD_PULSE_KEY, on).apply();
        sendHudPrefs();
        report();
    }

    void setHudShowClockBar(boolean on) {
        preferences.edit().putBoolean(HUD_CLOCK_BAR_KEY, on).apply();
        sendHudPrefs();
        report();
    }

    void setHudSpeedWarnKmh(int kmh) {
        int clean = kmh <= 0 ? 0 : Math.max(30, Math.min(150, kmh));
        preferences.edit().putInt(HUD_SPEED_WARN_KEY, clean).apply();
        sendHudPrefs();
        report();
    }

    void setHudRiderTag(String tag) {
        String clean = tag == null ? "" : tag.replaceAll("[\\p{Cntrl}]+", " ").trim();
        preferences.edit().putString(HUD_RIDER_TAG_KEY, clean).apply();
        sendHudPrefs();
        report();
    }

    void sendHudPrefs() {
        byte flags = (byte) ((rainLock() ? 1 : 0) | (autoBright() ? 2 : 0));
        sendExtra(new byte[]{11, flags});
        sendExtra(NavPacket.customHud(
            hudTheme(), hudClockStyle(), hudGaugeStyle(),
            hudUnitMph(), hudOverspeedPulse(), hudShowClockBar(),
            autoBright(), rainLock(), hudSpeedWarnKmh(), hudRiderTag()));
    }

    void setBasicMode(boolean enabled) {
        if (upgrade != null) return;
        preferences.edit().putBoolean(BASIC_MODE, enabled).apply();
        // An already accepted ATT operation is allowed to complete, but cannot
        // acknowledge a patch from the previous mode.
        queued = null;
        shownMap = null;
        sentMap = null;
        mapChunk = 0;
        if (!enabled) {
            bulkSuspended = false;
            bulkFailures = 0;
        }
        Log.i(TAG, "basic mode=" + enabled);
        report();
        flush();
    }

    /** The user's retry does not forget the bond, change the MAC or reset the phone. */
    void retryNow() {
        if (!active || destroyed || scanning || isReady() || upgrade != null || waitingForBond) return;
        restoreScreen();
        if (preferred == null) { scan(); return; }
        cancelReconnect();
        closeGatt();
        retries = 0;
        scheduleReconnect(1200);
        update("lost", "Đang nối lại HUD đã lưu…");
    }

    /** 0 motorcycle, 1 car, 2 taxi: the rider's choice, kept on the phone and by the screen. */
    int vehicle() { return preferences.getInt(VEHICLE_KEY, 0); }

    void chooseVehicle(int vehicle) {
        preferences.edit().putInt(VEHICLE_KEY, vehicle).apply();
        flush();
        report();
    }

    void onTap(java.util.function.IntConsumer listener) { tapped = listener; }

    /** Sends a message whose first byte is its kind, replacing an unsent one of that kind. */
    void sendExtra(byte[] message) {
        if (message != null && message.length > 0 && message[0] == 2) {
            lastRawWeather = message.length > 1 ? message : null;
        }
        if (!isReady() || extrasCharacteristic == null) return;
        outbox.put(message[0], BlePolicy.compact(message,negotiatedMtu));
        flush();
    }

    private static final String HUD_VIEW_KEY = "hudView";
    int activeHudView() {
        int v = preferences.getInt(HUD_VIEW_KEY, 0);
        return (v >= 0 && v <= 5) ? v : 0;
    }

    static int decodeViewSync(byte[] value) {
        return NavPacket.decodeViewSync(value);
    }

    boolean canChooseView() { return isReady() && extrasCharacteristic != null && upgrade == null; }

    boolean chooseView(int view) {
        if (view < 0 || view > 5) return false;
        preferences.edit().putInt(HUD_VIEW_KEY, view).apply();
        report();
        if (!canChooseView()) return false;
        sendExtra(new byte[] {6, (byte) view});
        return true;
    }

    /** Report the actual transport gate rather than blaming GPS or Waze for missing tiles. */
    String mapStatus() {
        if (!isReady()) return "Chưa kết nối HUD";
        if (basicMode()) return "BLE cơ bản đang tắt truyền bản đồ";
        if (bulkSuspended) return "Tạm dừng bản đồ do lỗi truyền BLE";
        if (mapCharacteristic == null) return "Firmware chưa có kênh truyền bản đồ";
        if (negotiatedMtu < 100) return "MTU " + negotiatedMtu + " chưa đủ để gửi bản đồ";
        if (latestMap == null) return "Chờ dữ liệu nền bản đồ";
        if (latestMap.data.length > Math.min(48*1024, MAP_MAX_CHUNKS*(Math.min(480, negotiatedMtu-3)-MAP_HEADER)))
            return "Nền bản đồ quá lớn · Chỉ gửi tuyến";
        if(failedMap==latestMap && latestMap!=null)return "HUD chưa xác nhận nền · Kết nối lại";
        if(shownMap!=null && shownMap==latestMap && received==shownMap)return "HUD đã giải nén bản đồ";
        if (shownMap != latestMap) return "Đang gửi bản đồ · " + mapChunk + "/" + mapChunks + " gói";
        return "Đã gửi nền bản đồ tới HUD";
    }

    boolean hasFaces() { return extrasCharacteristic != null; }

    int dial() { return preferences.getInt(DIAL_KEY, 0); }

    void chooseDial(int dial) {
        preferences.edit().putInt(DIAL_KEY, dial).apply();
        dialStatus="Đang gửi mặt đồng hồ";
        sendExtra(new byte[] {4, (byte) dial});
        report();
    }

    /** Shows a new picture as the watch face. It waits on the phone until the screen has it all. */
    void choosePicture() {
        preferences.edit().putInt(DIAL_KEY, PHOTO).putBoolean(PICTURE_KEY, true).apply();
        loadPicture();
        flush();
        report();
    }

    java.io.File pictureFile() { return new java.io.File(context.getFilesDir(), "face.z"); }

    /** How much of the picture has gone, or -1 when none is waiting. */
    int picturePercent() {
        return !preferences.getBoolean(PICTURE_KEY, false) ? -1 : picture == null ? 0
            : Math.min(100, pictureChunk * pictureBytes() * 100 / picture.length);
    }

    private int pictureBytes() { return Math.min(480, negotiatedMtu - 3) - 5; }

    private void loadPicture() {
        picture = null;
        pictureChunk = 0;
        if (extrasCharacteristic == null || !preferences.getBoolean(PICTURE_KEY, false)) return;
        try { picture = java.nio.file.Files.readAllBytes(pictureFile().toPath()); }
        catch (java.io.IOException missing) { preferences.edit().putBoolean(PICTURE_KEY, false).apply(); }
    }

    /** The first message that fits one packet; longer ones wait for the packet size to be agreed. */
    private byte[] nextExtra() {
        if(extrasCharacteristic==null)return null;
        for(byte[] message:outbox.values()){
            if(basicMode() && message[0]==5)continue;
            if(message.length<=Math.max(23,negotiatedMtu)-3)return message;
        }
        return null;
    }

    private byte[] nextPictureChunk() {
        if (picture == null || negotiatedMtu < 100 || bulkSuspended || basicMode()) return null;
        int size = pictureBytes(), count = (picture.length + size - 1) / size, from = pictureChunk * size;
        int length = Math.min(size, picture.length - from);
        return ByteBuffer.allocate(5 + length).order(ByteOrder.LITTLE_ENDIAN).put((byte) 5)
            .putShort((short) pictureChunk).putShort((short) count).put(picture, from, length).array();
    }

    /** After a write of anything but navigation or map. The turn matters more than any of these. */
    private void onExtraWrite(int status) {
        main.removeCallbacks(writeTimeout);
        sending = false;
        boolean done = status == BluetoothGatt.GATT_SUCCESS;
        if (done) writeSucceeded();
        else Log.w(TAG, sentKind + " write refused, status=" + status);
        switch (sentKind) {
            case VEHICLE:
                if (done) shownVehicle = sentVehicle;
                else vehicleCharacteristic = null;
                break;
            case TAPS: tapSwitch = null; break;
            case EXTRA:
                outbox.values().remove(sentExtra);
                if(sentExtra[0]==2 || sentExtra[0]==3)
                    extraState[sentExtra[0]]=done?"Đã ghi BLE":"Lỗi ghi BLE "+status;
                if(sentExtra[0]==1)clockStatus=done?"Đã ghi giờ qua BLE":"Ghi giờ lỗi BLE "+status;
                if(sentExtra[0]==4)dialStatus=done?"Đã ghi mặt qua BLE":"Ghi mặt lỗi BLE "+status;
                if(sentExtra[0]==1 || sentExtra[0]==4)report();
                break;
            default:
                // A picture chosen during this write has started again from its first part.
                if (!done) picture = null;
                else if (picture != null && sentExtra == picture && ++pictureChunk * pictureBytes() >= picture.length) {
                    Log.i(TAG, "Watch face sent, " + picture.length + " bytes");
                    picture = null;
                    preferences.edit().putBoolean(PICTURE_KEY, false).apply();
                    outbox.put((byte) 4, new byte[] {4, (byte) dial()});
                }
                if (pictureChunk % 8 == 0 || picture == null) report();
        }
        if (upgrade == Upgrade.WAIT_NAV) prepareTransfer();
        else flush();
    }

    /** Sends a map patch between navigation packets, which always go first. */
    void discardMap() {
        latestMap = null;
        shownMap = null;poseMap=null;
        mapChunk = 0;
    }

    void sendMap(MapPatch patch) {
        if(latestMap==patch && failedMap==null && (shownMap==patch || mapChunk>0))return;
        received=failedMap=null;resends=0;
        latestMap = patch;
        mapChunk = 0;
        flush();
    }

    String mapDiagnostic() {
        return "faces=" + hasFaces() + " taps=" + (hasFaces() && tapSwitch == null) + " dial=" + dial() + " picture=" + picturePercent() + " vehicle=" + vehicle() + " shownVehicle=" + shownVehicle + " mtu=" + negotiatedMtu + " mapReady=" + (mapCharacteristic != null) + " map=" + (shownMap == null ? "none" : String.valueOf(shownMap.id))
            + (latestMap == null ? "" : " mapBytes=" + latestMap.data.length)
            + (latestMap == shownMap ? "" : " mapChunk=" + mapChunk + "/" + mapChunks);
    }

    private byte[] nextMapChunk() {
        if (!showsMap() || latestMap == null || latestMap.data.length > 48*1024 || latestMap == shownMap || (mapChunk > 0 && mapChunk == mapChunks)) return null;
        if (mapChunk == 0) {
            mapBytes = Math.min(480, negotiatedMtu - 3) - MAP_HEADER;
            mapChunks = (latestMap.data.length + mapBytes - 1) / mapBytes;
            if (mapChunks > MAP_MAX_CHUNKS) return null;
        }
        int from = mapChunk * mapBytes, size = Math.min(mapBytes, latestMap.data.length - from);
        return ByteBuffer.allocate(MAP_HEADER + size).put((byte) latestMap.id).put((byte) mapChunk)
            .put((byte) mapChunks).put(latestMap.data, from, size).array();
    }

    private void onMapWrite(int status) {
        main.removeCallbacks(writeTimeout);
        sending = false;
        if (status == BluetoothGatt.GATT_SUCCESS) {
            writeSucceeded();
            // A patch that arrived during this write has restarted the count at 0.
            if (sentMap == latestMap && ++mapChunk == mapChunks) {
                bulkFailures = 0;
                MapPatch sent = latestMap;
                BluetoothGatt client=gatt;
                if(failedMap==sent){main.post(()->retryMap(sent));}
                else main.postDelayed(()->{
                    if(client!=gatt || !showsMap() || sent!=latestMap || received==sent || mapChunk!=mapChunks)return;
                    if(supportsAck)retryMap(sent);
                    else {shownMap=sent;report();} // older firmware
                },MAP_UNPACK_MS);
            }
        } else {
            // The turn matters more than the map: carry on without it on this connection.
            Log.w(TAG, "Map write refused, status=" + status);
            mapCharacteristic = null;
            shownMap = null;
        }
        if (upgrade == Upgrade.WAIT_NAV) prepareTransfer();
        else flush();
    }

    void firmwarePickerError(String text) { update(state, text); }

    boolean confirmed(){return isReady() && navConfirmed;}
    boolean isReady() { return "ready".equals(state); }

    boolean canUpdate() { return isReady() && otaControl != null && otaData != null; }

    void beginUpdate(byte[] image) {
        if (!canUpdate() || !active || gatt == null) {
            firmwarePickerError("Kết nối lại đồng hồ hỗ trợ cập nhật rồi thử lại.");
            return;
        }
        queued = null;
        main.removeCallbacks(retryWrite);
        updateImage = image;
        otaOffset = 0;
        otaPercent = -1;
        upgrade = Upgrade.WAIT_NAV;
        update("updating", "Đang chuẩn bị cập nhật đồng hồ. Giữ app mở và đừng rút nguồn đồng hồ.");
        if (!sending) prepareTransfer();
    }

    private void prepareTransfer() {
        if (upgrade != Upgrade.WAIT_NAV) return;
        upgrade = Upgrade.MTU;
        try {
            gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);
            if (negotiatedMtu > 23) startTransfer(negotiatedMtu - 3);
            else if (!mtuRequested && (mtuRequested = gatt.requestMtu(517))) main.postDelayed(mtuTimeout, 3000);
            else startTransfer(20);
        } catch (SecurityException error) { updateFailed("Bluetooth chưa được cấp quyền."); }
    }

    private void startTransfer(int payloadSize) {
        if (upgrade != Upgrade.MTU) return;
        main.removeCallbacks(mtuTimeout);
        otaChunk = Math.min(480, Math.max(20, payloadSize));
        otaWrite(Upgrade.BEGIN, otaControl, new byte[]{1});
    }

    private void otaWrite(Upgrade phase, BluetoothGattCharacteristic target, byte[] bytes) {
        upgrade = phase;
        try {
            if (!write(target, bytes)) { updateFailed("Không gửi được dữ liệu cập nhật."); return; }
        } catch (SecurityException error) { updateFailed("Bluetooth chưa được cấp quyền."); return; }
        main.postDelayed(otaTimeout, 10000);
    }

    private void otaRead(Upgrade phase) {
        upgrade = phase;
        try {
            if (!gatt.readCharacteristic(otaControl)) { updateFailed("Không đọc được trạng thái cập nhật."); return; }
        } catch (SecurityException error) { updateFailed("Bluetooth chưa được cấp quyền."); return; }
        main.postDelayed(otaTimeout, 10000);
    }

    private void nextData(int end, Upgrade phase) {
        int next = Math.min(end, otaOffset + otaChunk);
        byte[] bytes = Arrays.copyOfRange(updateImage, otaOffset, next);
        otaOffset = next;
        otaWrite(phase, otaData, bytes);
    }

    private void onOtaWrite(BluetoothGattCharacteristic characteristic, int status) {
        boolean dataWrite = upgrade == Upgrade.HEADER || upgrade == Upgrade.IMAGE;
        if (characteristic != (dataWrite ? otaData : otaControl)) return;
        main.removeCallbacks(otaTimeout);
        if (status != BluetoothGatt.GATT_SUCCESS) { updateFailed("Đồng hồ từ chối ghi dữ liệu cập nhật."); return; }
        switch (upgrade) {
            case BEGIN: nextData(FirmwarePackage.HEADER_BYTES, Upgrade.HEADER); break;
            case HEADER:
                if (otaOffset < FirmwarePackage.HEADER_BYTES) nextData(FirmwarePackage.HEADER_BYTES, Upgrade.HEADER);
                else otaRead(Upgrade.CHECK_HEADER);
                break;
            case IMAGE:
                int percent = (otaOffset - FirmwarePackage.HEADER_BYTES) * 100
                    / (updateImage.length - FirmwarePackage.HEADER_BYTES);
                if (percent / 5 != otaPercent / 5 || otaPercent < 0) {
                    otaPercent = percent;
                    update("updating", "Đã truyền " + percent + "%. Giữ app mở và đừng rút nguồn đồng hồ.");
                }
                if (otaOffset < updateImage.length) nextData(updateImage.length, Upgrade.IMAGE);
                else otaWrite(Upgrade.FINISH, otaControl, new byte[]{2});
                break;
            case FINISH: otaRead(Upgrade.VERIFY); break;
            case REBOOT:
                retries = 0;
                servicesRefreshed = false;
                connectionFailed("Ảnh đã được đồng hồ xác minh. Đang kết nối lại sau khi khởi động.", true);
                break;
            default: break;
        }
    }

    private void onOtaStatus(byte[] bytes, int status) {
        if (upgrade != Upgrade.CHECK_HEADER && upgrade != Upgrade.VERIFY) return;
        main.removeCallbacks(otaTimeout);
        if (status != BluetoothGatt.GATT_SUCCESS || bytes == null || bytes.length != 12 || bytes[0] != 1) {
            updateFailed("Không đọc được xác nhận từ đồng hồ.");
            return;
        }
        ByteBuffer reply = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int written = reply.getInt(4), total = reply.getInt(8);
        if (upgrade == Upgrade.CHECK_HEADER && bytes[1] == 2 && written == 0 &&
            total == updateImage.length - FirmwarePackage.HEADER_BYTES) {
            nextData(updateImage.length, Upgrade.IMAGE);
        } else if (upgrade == Upgrade.VERIFY && bytes[1] == 3 && written == total &&
            total == updateImage.length - FirmwarePackage.HEADER_BYTES) {
            otaWrite(Upgrade.REBOOT, otaControl, new byte[]{3});
        } else {
            updateFailed(bytes[2] == 2 ? "Chữ ký gói cập nhật không khớp với đồng hồ." :
                "Đồng hồ chưa xác minh được gói cập nhật (mã " + (bytes[2] & 255) + ").");
        }
    }

    private void updateFailed(String text) {
        connectionFailed(text, false);
        // Leave the reason readable for a while, then carry on as before.
        scheduleReconnect(8000);
    }

    /** Tries again after an error that stopped the automatic reconnection. */
    void retry() {
        if (!active || gatt != null || scanning || reconnectPending || "error".equals(state)) return;
        restoreScreen();
        scheduleReconnect(0);
    }

    /** Between a found connection and its end, when the phone must not fall asleep. */
    boolean busy() { return isReady() || "connecting".equals(state) || "pairing".equals(state) || upgrade != null; }

    boolean knowsScreen() { return preferred != null; }

    /** Progress of the running update, or -1 while it is being prepared or checked. */
    int updatePercent() { return upgrade == Upgrade.IMAGE ? otaPercent : -1; }

    void clearScreen() {
        queued = null;
        if ("ready".equals(state)) enqueue(NavPacket.encode(session, ++sequence, false, 0, 0, -1, 0, 0));
    }

    private void enqueue(byte[] bytes) {
        queued = bytes;
        queuedAt = SystemClock.elapsedRealtime();
        flush();
    }

    private void flush() {
        if (sending || initializingMtu || gatt == null || packetCharacteristic == null || !"ready".equals(state)) return;
        long now = SystemClock.elapsedRealtime();
        main.removeCallbacks(retryWrite);
        if (now < writeBlockedUntil) {
            main.postDelayed(retryWrite, writeBlockedUntil - now);
            return;
        }
        if (queued != null && now - queuedAt > FRAME_MAX_AGE_MS) queued = null;
        // Verify authenticated navigation before optional writes on each connection.
        if (queued == null && !navConfirmed) return;
        Kind kind;
        byte[] bytes = queued;
        BluetoothGattCharacteristic target = packetCharacteristic;
        byte[] extra = nextExtra();
        if(queued==null && basicMode() && extra==null && tapSwitch==null)return;
        if (bytes != null) kind = Kind.NAV;
        else if (now < optionalAfter) {
            main.postDelayed(retryWrite, optionalAfter - now);
            return;
        } else if (tapSwitch != null) {
            kind = Kind.TAPS;
            bytes = android.bluetooth.BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
        } else if (extra != null) {
            kind = Kind.EXTRA;
            target = extrasCharacteristic;
            bytes = extra;
        } else if (vehicleCharacteristic != null && shownVehicle != vehicle()) {
            kind = Kind.VEHICLE;
            target = vehicleCharacteristic;
            bytes = new byte[] {(byte) vehicle()};
        } else if (now < bulkAfter) {
            main.postDelayed(retryWrite, bulkAfter - now);
            return;
        } else if ((bytes = nextMapChunk()) != null) {
            kind = Kind.MAP;
            target = mapCharacteristic;
        } else {
            kind = Kind.PICTURE;
            target = extrasCharacteristic;
            bytes = nextPictureChunk();
        }
        if (bytes == null) return;
        boolean isMap = kind == Kind.MAP;
        queued = null;
        sentKind = kind;
        sentExtra = kind == Kind.PICTURE ? picture : bytes;
        if (kind == Kind.VEHICLE) sentVehicle = bytes[0];
        if (isMap) sentMap = latestMap;
        int result;
        try { result = kind == Kind.TAPS ? switchStatus(tapSwitch, bytes) : writeStatus(target, bytes); }
        catch (SecurityException error) {
            connectionFailed("Bluetooth chưa được cấp quyền.", false);
            return;
        }
        if (result != BluetoothStatusCodes.SUCCESS) {
            Log.w(TAG, "write start kind=" + kind + " code=" + result + " mtu=" + negotiatedMtu);
            // API <33 only returns false, not the reason why GATT rejected the operation.
            if (result == BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY ||
                (Build.VERSION.SDK_INT < 33 && result == BluetoothStatusCodes.ERROR_UNKNOWN)) {
                if (kind == Kind.NAV) queued = bytes;
                deferBusyWrite();
            } else if (kind == Kind.MAP) onMapWrite(result);
            else if (kind != Kind.NAV) onExtraWrite(result);
            else connectionFailed("Chưa gửi được dữ liệu BLE • mã " + result, true);
            return;
        }
        if (kind == Kind.NAV) {
            pendingSeq = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(8);
            pendingLimit = (bytes[1] & 0x80) == 0 ? 0 : bytes[3] & 255;
            int tail=bytes.length-5;
            boolean detail=tail>=NavPacket.SIZE && bytes[tail]==0x57 && bytes[tail+1]==0x53;
            pendingSign=detail ? bytes[tail+2]&255 : 0;
            pendingMeters=detail ? (bytes[tail+3]&255) | ((bytes[tail+4]&255)<<8) : 0;
        }
        sending = true;
        if (kind == Kind.MAP || kind == Kind.PICTURE) bulkAfter = now + BlePolicy.BULK_GAP_MS;
        main.postDelayed(writeTimeout, BlePolicy.WRITE_TIMEOUT_MS);
    }

    private void writeSucceeded() {
        busyWrites = 0;
        busySince = -1;
        writeBlockedUntil = 0;
    }

    private void deferBusyWrite() {
        long now = SystemClock.elapsedRealtime();
        if (busySince < 0) busySince = now;
        if (now - busySince >= BlePolicy.BUSY_BUDGET_MS) {
            connectionFailed("Hàng đợi BLE không phản hồi • đang phục hồi kết nối.", true);
            return;
        }
        long delay = BlePolicy.busyDelay(busyWrites++);
        writeBlockedUntil = now + delay;
        main.removeCallbacks(retryWrite);
        main.postDelayed(retryWrite, delay);
    }

    private void onWriteTimeout() {
        Log.w(TAG, "write callback timeout kind=" + sentKind + " mtu=" + negotiatedMtu);
        // Do not overlap a new write with a possibly still-in-flight ATT operation.
        connectionFailed("Đồng hồ không phản hồi gói " + sentKind + " • đang phục hồi BLE.", true);
    }

    private boolean write(BluetoothGattCharacteristic target, byte[] bytes) {
        return writeStatus(target, bytes) == BluetoothStatusCodes.SUCCESS;
    }

    private int switchStatus(android.bluetooth.BluetoothGattDescriptor target, byte[] bytes) {
        if (Build.VERSION.SDK_INT >= 33) return gatt.writeDescriptor(target, bytes);
        return target.setValue(bytes) && gatt.writeDescriptor(target)
            ? BluetoothStatusCodes.SUCCESS : BluetoothStatusCodes.ERROR_UNKNOWN;
    }

    private int writeStatus(BluetoothGattCharacteristic target, byte[] bytes) {
        if (Build.VERSION.SDK_INT >= 33) {
            return gatt.writeCharacteristic(target, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        }
        target.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        return target.setValue(bytes) && gatt.writeCharacteristic(target)
            ? BluetoothStatusCodes.SUCCESS : BluetoothStatusCodes.ERROR_UNKNOWN;
    }

    /** BluetoothGatt.refresh() is not public API; without it only the new features stay hidden. */
    private boolean refreshServices(BluetoothGatt client) {
        try {
            if (!Boolean.TRUE.equals(BluetoothGatt.class.getMethod("refresh").invoke(client))) return false;
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w(TAG, "Stored services not refreshed", error);
            return false;
        }
        Log.i(TAG, "Reading the services from the screen again");
        main.removeCallbacks(connectTimeout);
        main.postDelayed(connectTimeout, DISCOVERY_MS);
        main.postDelayed(() -> {
            if (client != gatt || destroyed) return;
            try {
                if (!client.discoverServices()) connectionFailed("Không đọc được dịch vụ của đồng hồ.", true);
            } catch (SecurityException error) { connectionFailed("Bluetooth chưa được cấp quyền.", false); }
        }, 600);
        return true;
    }

    private void closeGatt() {
        main.removeCallbacks(connectTimeout);
        main.removeCallbacks(writeTimeout);
        main.removeCallbacks(retryWrite);
        main.removeCallbacks(otaTimeout);
        main.removeCallbacks(mtuTimeout);
        main.removeCallbacks(initialMtuTimeout);
        waitingForBond = false;
        initializingMtu = mtuRequested = postAuthMtuTried = navConfirmed = false;
        bulkAfter = 0;
        writeSucceeded();
        sending = false;
        queued = null;
        packetCharacteristic = null;
        roadSigns = false;
        signDetail = false;
        routeShape = false;
        mapCharacteristic = vehicleCharacteristic = null;
        shownVehicle = -1;
        extrasCharacteristic = null;
        tapSwitch = null;
        received=failedMap=poseMap=null;resends=0;supportsAck=false;
        outbox.clear();extraState[2]=extraState[3]="Chưa gửi";
        lastDestination=null; clockStatus="Chưa đồng bộ"; dialStatus="";
        picture = null;
        shownMap = null;
        mapChunk = 0;
        negotiatedMtu = 0;
        otaControl = otaData = null;
        upgrade = null;
        updateImage = null;
        BluetoothGatt old = gatt;
        gatt = null;
        if (old != null) {
            try {
                old.disconnect();
                old.close();
            } catch (SecurityException ignored) {}
        }
    }

    private void cancelReconnect() {
        main.removeCallbacks(reconnectTask);
        reconnectPending = false;
    }

    private void scheduleReconnect(long delay) {
        cancelReconnect();
        if (!active || preferred == null || adapter == null) return;
        try {
            if (adapter.isEnabled()) {
                reconnectPending = true;
                main.postDelayed(reconnectTask, delay);
            }
            else update("lost", "Bluetooth đang tắt. WayDial sẽ kết nối lại khi bật.");
        } catch (SecurityException error) { permissionDenied(); }
    }

    private void reconnect() {
        reconnectPending = false;
        if (!active || preferred == null || gatt != null || scanning) return;
        boolean autoConnect = retries >= 2;
        retries = Math.min(retries + 1, BlePolicy.MAX_RETRY_LEVEL);
        connect(preferred, autoConnect);
    }

    private void onConnectTimeout() {
        connectionFailed(waitingForBond ? "Ghép nối đã hết thời gian."
            : "Đồng hồ chưa phản hồi. WayDial sẽ kết nối lại.", !waitingForBond);
    }

    private void connectionFailed(String text, boolean retry) {
        if (retry && (sending || busySince >= 0) && (sentKind == Kind.MAP || sentKind == Kind.PICTURE) && ++bulkFailures >= 4) {
            bulkSuspended = true;
            Log.w(TAG, "Bulk transfer suspended after repeated transport failures; navigation remains enabled");
        }
        Log.w(TAG, "link failure state=" + state + " mtu=" + negotiatedMtu + " navAck=" + navConfirmed
            + " readyMs=" + (isReady() ? SystemClock.elapsedRealtime() - readySince : 0)
            + " sending=" + sending + " kind=" + sentKind + " basic=" + basicMode()
            + " retry=" + retry + ": " + text);
        if (retry && isReady() && lostAt < 0) lostAt = SystemClock.elapsedRealtime();
        cancelReconnect();
        closeGatt();
        boolean willRetry = retry && preferred != null;
        long delay = BlePolicy.reconnectDelay(retries);
        if (willRetry) scheduleReconnect(delay);
        update(willRetry ? "lost" : "error", willRetry ? text + " • thử lại sau " + (delay / 1000) + "s" : text);
    }

    void close() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        stopScan();
        closeGatt();
        context.unregisterReceiver(bondEvents);
    }

    private final class ScanEvents extends ScanCallback {
        @Override public void onScanResult(int callbackType, ScanResult result) {
            main.post(() -> {
                if (!scanning || destroyed) return;
                BluetoothDevice discovered = result.getDevice();
                String address = discovered.getAddress();
                if (found.containsKey(address)) return;
                String name = result.getScanRecord() == null ? null : result.getScanRecord().getDeviceName();
                found.put(address, new Device(discovered, name));
                report();
            });
        }

        @Override public void onScanFailed(int errorCode) {
            main.post(() -> {
                if (!scanning) return;
                stopScan();
                update("error", "Quét Bluetooth chưa thành công. Hãy thử lại.");
            });
        }
    }

    private final class GattEvents extends BluetoothGattCallback {
        @Override public void onServiceChanged(BluetoothGatt client) {
            main.post(() -> {
                if (client == gatt) Log.i(TAG, "Service Changed callback state=" + state);
                if (client == gatt && "ready".equals(state) && otaControl == null) {
                    connectionFailed("Đồng hồ vừa cập nhật dịch vụ Bluetooth. Đang kết nối lại.", true);
                }
            });
        }

        @Override
        public void onConnectionStateChange(BluetoothGatt client, int status, int connection) {
            main.post(() -> {
                if (client != gatt || destroyed) return;
                if (status == BluetoothGatt.GATT_SUCCESS && connection == BluetoothProfile.STATE_CONNECTED) {
                    if (isReady() || initializingMtu || waitingForBond || upgrade != null) return;
                    try {
                        // Reported so the service keeps the phone awake until the screen is ready.
                        update("connecting", "Đang kết nối " + preferred.name + "…");
                        main.removeCallbacks(connectTimeout);
                        main.postDelayed(connectTimeout, DISCOVERY_MS);
                        if (!client.discoverServices()) connectionFailed("Không đọc được dịch vụ của đồng hồ.", true);
                    } catch (SecurityException error) { connectionFailed("Bluetooth chưa được cấp quyền.", false); }
                } else if (connection == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                    Log.i(TAG, "GATT disconnected, status=" + status + " connection=" + connection);
                    if (upgrade == Upgrade.REBOOT) connectionFailed("Đồng hồ đang khởi động lại.", true);
                    else if (upgrade != null) updateFailed("Mất kết nối khi cập nhật. Có thể ghép lại và thử lại.");
                    else connectionFailed(waitingForBond ? "Ghép nối chưa hoàn tất. Hãy quét lại." : "Đồng hồ mất kết nối • GATT=" + status, !waitingForBond);
                }
            });
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt client, int status) {
            main.post(() -> {
                if (client != gatt || destroyed || isReady() || initializingMtu || waitingForBond || upgrade != null) return;
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    connectionFailed("Chưa đọc được dịch vụ Bluetooth. Đang nối lại.", true);
                    return;
                }
                BluetoothGattService service = client.getService(SERVICE);
                packetCharacteristic = service == null ? null : service.getCharacteristic(PACKET);
                otaControl = service == null ? null : service.getCharacteristic(OTA_CONTROL);
                otaData = service == null ? null : service.getCharacteristic(OTA_DATA);
                roadSigns = service != null && service.getCharacteristic(FEATURES) != null;
                signDetail = service != null && service.getCharacteristic(SIGN_DETAIL) != null;
                routeShape = service != null && service.getCharacteristic(ROUTE) != null;
                mapCharacteristic = service == null ? null : service.getCharacteristic(MAP);
                vehicleCharacteristic = service == null ? null : service.getCharacteristic(VEHICLE);
                extrasCharacteristic = service == null ? null : service.getCharacteristic(EXTRAS);
                BluetoothGattCharacteristic taps = service == null ? null : service.getCharacteristic(TAPS);
                tapSwitch = taps == null ? null : taps.getDescriptor(NOTIFY);
                try { if (tapSwitch != null && !client.setCharacteristicNotification(taps, true)) tapSwitch = null; }
                catch (SecurityException error) { tapSwitch = null; }
                if (extrasCharacteristic != null) {
                    outbox.put((byte)1,clockPacket());
                    outbox.put((byte)4,new byte[]{4,(byte)dial()});
                }
                loadPicture();
                // Android keeps the service list of a bonded screen, even across firmware updates, so
                // missing features may only mean an old list. Read it from the screen once.
                if ((!routeShape || mapCharacteristic == null || !signDetail || vehicleCharacteristic == null || extrasCharacteristic == null) && !servicesRefreshed) {
                    servicesRefreshed = true;
                    if (refreshServices(client)) return;
                }
                if (packetCharacteristic == null ||
                    (packetCharacteristic.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) == 0) {
                    connectionFailed("Đồng hồ chưa có phần mềm WayDial Bluetooth phù hợp.", false);
                    return;
                }
                try {
                    int bond = client.getDevice().getBondState();
                    if (bond == BluetoothDevice.BOND_BONDED) {
                        ready();
                    } else if (!allowPairing) {
                        connectionFailed("Đồng hồ đã mất ghép nối. Hãy quét và ghép nối lại.", false);
                    } else {
                        waitingForBond = true;
                        update("pairing", "Nhập mã 6 số trên đồng hồ tròn khi điện thoại hỏi.");
                        main.removeCallbacks(connectTimeout);
                        main.postDelayed(connectTimeout, 60000);
                        if (bond != BluetoothDevice.BOND_BONDING && !client.getDevice().createBond()) {
                            connectionFailed("Điện thoại chưa bắt đầu ghép nối được.", false);
                        }
                    }
                } catch (SecurityException error) { connectionFailed("Bluetooth chưa được cấp quyền.", false); }
            });
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt client, BluetoothGattCharacteristic characteristic, int status) {
            main.post(() -> {
                if (client != gatt || destroyed) return;
                if (upgrade != null && (characteristic == otaControl || characteristic == otaData)) {
                    onOtaWrite(characteristic, status);
                    return;
                }
                if (!sending) return;
                if (sentKind == Kind.MAP && MAP.equals(characteristic.getUuid())) {
                    onMapWrite(status);
                    return;
                }
                if ((sentKind == Kind.VEHICLE && VEHICLE.equals(characteristic.getUuid()))
                    || ((sentKind == Kind.EXTRA || sentKind == Kind.PICTURE) && EXTRAS.equals(characteristic.getUuid()))) {
                    onExtraWrite(status);
                    return;
                }
                if (sentKind != Kind.NAV || !PACKET.equals(characteristic.getUuid())) return;
                main.removeCallbacks(writeTimeout);
                sending = false;
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    if (SystemClock.elapsedRealtime() - readySince >= BlePolicy.STABLE_MS) {
                        retries = 0;
                        bulkFailures = 0;
                        bulkSuspended = false;
                    }
                    writeSucceeded();
                    boolean first = !navConfirmed;
                    navConfirmed = true;
                    acknowledgedFrames++;
                    ackSeq = pendingSeq;
                    ackLimit = pendingLimit;
                    ackSign = pendingSign;
                    ackMeters = pendingMeters;
                    if (lostAt >= 0) {
                        lastRecovery = SystemClock.elapsedRealtime() - lostAt;
                        lostAt = -1;
                        recoveries++;
                        Log.i(TAG, "Navigation write acknowledged after reconnect in " + lastRecovery + " ms");
                    }
                    if (first && upgrade == null) {
                        Log.i(TAG, "First authenticated navigation write acknowledged");
                        sendHudPrefs();
                        if (negotiatedMtu <= 23 && !postAuthMtuTried && (routeShape || mapCharacteristic != null)) {
                            postAuthMtuTried = true;
                            try {
                                Log.i(TAG, "Retrying MTU 517 after authenticated navigation write");
                                gatt.requestMtu(517);
                            } catch (RuntimeException ignored) {}
                        } else if (negotiatedMtu > 23) {
                            try { gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH); }
                            catch (RuntimeException ignored) {}
                        }
                        update("ready", "Đã kết nối " + preferred.name + " • MTU " + negotiatedMtu
                            + (basicMode() ? " • BLE cơ bản" : bulkSuspended ? " • chế độ ổn định (tạm dừng truyền ảnh/bản đồ)" : ""));
                    }
                    if (upgrade == Upgrade.WAIT_NAV) prepareTransfer();
                    else flush();
                }
                else if (status == BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION ||
                         status == BluetoothGatt.GATT_INSUFFICIENT_ENCRYPTION) {
                    boolean retry = retries < 2;
                    connectionFailed(retry ? "Đang khôi phục liên kết Bluetooth đã ghép nối."
                        : "Không xác thực được đồng hồ. Hãy quét và ghép nối lại.", retry);
                } else if (upgrade == null && status == BluetoothGatt.GATT_CONNECTION_CONGESTED) {
                    deferBusyWrite();
                } else connectionFailed("Gửi dữ liệu BLE chưa thành công • GATT=" + status, true);
            });
        }

        @Override public void onDescriptorWrite(BluetoothGatt client, android.bluetooth.BluetoothGattDescriptor descriptor, int status) {
            main.post(() -> { if (client == gatt && !destroyed && sending && sentKind == Kind.TAPS) onExtraWrite(status); });
        }

        @Override public void onCharacteristicChanged(BluetoothGatt client, BluetoothGattCharacteristic characteristic, byte[] value) {
            if (!TAPS.equals(characteristic.getUuid()) || value==null)return;
            if(value.length==3 && value[0]==0x51){
                int id=value[1]&255;
                boolean ok=value[2]==1;
                main.post(()->{if(client==gatt && isReady())mapResult(id,ok);});
                return;
            }
            int lead = value.length > 0 ? (value[0] & 255) : -1;
            if (value.length >= 2 && value.length <= 3 && lead == 0x62) {
                final int code = value[1] & 255;
                final int errno = value.length == 3 ? (value[2] & 255) : 0;
                main.post(() -> {
                    if (client != gatt || !isReady()) return;
                    main.removeCallbacks(sdTimeoutTask);
                    if (code == 4) {
                        sdStatus = "✓ Đã chụp màn hình ESP32 vào thẻ SD";
                        if (sdListener != null) {
                            sdListener.onSdMessage("Đã chụp màn hình ESP32 vào thẻ nhớ SD!");
                            sdListener.onSdUpdate();
                        }
                    } else {
                        sdDownloadPct = -1;
                        sdDownloadingName = "";
                        String detail = describeSdErrno(errno);
                        String msg = code == 1 ? "ESP32 chưa gắn thẻ nhớ SD FAT32"
                            : code == 2 ? ("Không đọc được ảnh trên SD" + (detail.isEmpty() ? "" : " · " + detail))
                            : ("Ghi/truyền thẻ SD thất bại" + (detail.isEmpty() ? " · Thử lại" : " · " + detail));
                        sdStatus = msg;
                        if (sdListener != null) {
                            sdListener.onSdMessage(msg);
                            sdListener.onSdUpdate();
                        }
                    }
                });
                return;
            }
            if (value.length >= 6 && lead == 0x60) {
                final byte[] done = sdListAsm.push(value);
                if (done != null) {
                    main.post(() -> {
                        if (client != gatt || !isReady()) return;
                        try {
                            sdListing = new JSONObject(new String(done, java.nio.charset.StandardCharsets.UTF_8));
                            boolean readySd = sdListing.optBoolean("ready", false);
                            int count = sdListing.optJSONArray("shots") == null ? 0 : sdListing.optJSONArray("shots").length();
                            sdStatus = readySd
                                ? ("Thẻ SD sẵn sàng · " + count + " ảnh chụp")
                                : "ESP32 chưa gắn thẻ nhớ SD FAT32";
                        } catch (Exception ignored) {
                            sdStatus = "Lỗi đọc danh sách thẻ SD";
                        }
                        if (sdListener != null) sdListener.onSdUpdate();
                    });
                }
                return;
            }
            if (value.length >= 6 && lead == 0x61) {
                final byte[] done = sdShotAsm.push(value);
                final int pct = sdShotAsm.percent();
                main.post(() -> {
                    if (client != gatt || !isReady()) return;
                    main.removeCallbacks(sdTimeoutTask);
                    if (done != null) {
                        String finishedName = sdDownloadingName;
                        sdDownloadPct = -1;
                        sdDownloadingName = "";
                        sdStatus = "✓ Đã tải " + finishedName;
                        if (sdListener != null) {
                            sdListener.onShotReady(finishedName, done);
                            sdListener.onSdUpdate();
                        }
                    } else {
                        sdDownloadPct = pct;
                        sdStatus = "Đang tải " + sdDownloadingName + " · " + pct + "%";
                        main.postDelayed(sdTimeoutTask, 10000);
                        if (sdListener != null) sdListener.onSdUpdate();
                    }
                });
                return;
            }
            final int syncedView = decodeViewSync(value);
            if (syncedView >= 0) {
                main.post(() -> {
                    if (client != gatt || !isReady()) return;
                    if (activeHudView() != syncedView) {
                        preferences.edit().putInt(HUD_VIEW_KEY, syncedView).apply();
                        report();
                    }
                });
                return;
            }
            if(value.length!=1)return;
            final int code=value[0]&255;
            main.post(()->{
                if(client!=gatt || !isReady())return;
                if(code>=0x40 && code<=0x43){
                    preferences.edit().putInt(DIAL_KEY,code-0x40).apply();
                    dialStatus="Đã đổi mặt trên HUD";
                    report();
                } else tapped.accept(code);
            });
        }

        @Override public void onCharacteristicChanged(BluetoothGatt client, BluetoothGattCharacteristic characteristic) {
            byte[] value = characteristic.getValue();
            onCharacteristicChanged(client, characteristic, value == null ? null : value.clone());
        }

        @Override public void onMtuChanged(BluetoothGatt client, int mtu, int status) {
            main.post(() -> {
                if (client != gatt) return;
                Log.i(TAG, "MTU callback status=" + status + " mtu=" + mtu);
                int previous = negotiatedMtu;
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    negotiatedMtu = Math.max(23, mtu);
                    if (mtu > 23) {
                        mtuTimeouts = 0;
                        try { gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH); }
                        catch (RuntimeException ignored) {}
                    }
                }
                if (initializingMtu) finishReady();
                else if (upgrade == Upgrade.MTU) startTransfer(status == BluetoothGatt.GATT_SUCCESS ? mtu - 3 : 20);
                else if (navConfirmed && negotiatedMtu > 23 && previous <= 23) {
                    if (lastRawWeather != null) outbox.put((byte) 2, BlePolicy.compact(lastRawWeather, negotiatedMtu));
                    update("ready", "Đã kết nối " + preferred.name + " • MTU " + negotiatedMtu
                        + (basicMode() ? " • BLE cơ bản" : bulkSuspended ? " • chế độ ổn định (tạm dừng truyền ảnh/bản đồ)" : ""));
                    flush();
                }
            });
        }

        @Override public void onCharacteristicRead(BluetoothGatt client, BluetoothGattCharacteristic characteristic,
                                                     byte[] value, int status) {
            main.post(() -> { if (client == gatt && characteristic == otaControl) onOtaStatus(value, status); });
        }

        @Override public void onCharacteristicRead(BluetoothGatt client, BluetoothGattCharacteristic characteristic, int status) {
            byte[] value = characteristic.getValue();
            onCharacteristicRead(client, characteristic, value == null ? null : value.clone(), status);
        }
    }

    private final class BondEvents extends BroadcastReceiver {
        @Override public void onReceive(Context unused, Intent intent) {
            if (destroyed) return;
            String action = intent.getAction();
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
                int radio = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                if (radio == BluetoothAdapter.STATE_TURNING_OFF || radio == BluetoothAdapter.STATE_OFF) {
                    stopScan();
                    if (upgrade != null) updateFailed("Bluetooth đã tắt khi đang cập nhật đồng hồ.");
                    else if (preferred != null) connectionFailed("Bluetooth đang tắt. WayDial sẽ kết nối lại khi bật.", true);
                } else if (radio == BluetoothAdapter.STATE_ON && active && gatt == null) {
                    restoreScreen();
                    if (preferred != null) {
                        retries = 0;
                        scheduleReconnect(0);
                    }
                }
                return;
            }

            if (!BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action) || !waitingForBond || gatt == null) return;
            BluetoothDevice device = Build.VERSION.SDK_INT >= 33
                ? intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class)
                : intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (!gatt.getDevice().equals(device)) return;
            try {
                if (device.getBondState() == BluetoothDevice.BOND_BONDED) ready();
                else if (device.getBondState() == BluetoothDevice.BOND_NONE &&
                    intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_NONE)
                    == BluetoothDevice.BOND_BONDING) connectionFailed("Ghép nối chưa được xác nhận.", false);
            } catch (SecurityException error) { connectionFailed("Bluetooth chưa được cấp quyền.", false); }
        }
    }
}
