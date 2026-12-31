package vn.waydial.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

/** One page: the watch, its software update, and what the background map still needs. */
public final class MainActivity extends Activity implements NavigationService.Listener {
    private static final int PERMISSIONS = 100, FIRMWARE = 103, PICTURE = 104;
    private int PAGE = 0xff131621, CARD = 0xff1a202e, INK = 0xfff3f5fe, MUTED = 0xffa3aec6,
        GOOD = 0xffd7fa68, WAIT = 0xfff5a623, SOFT = 0xff1f2533;
    private int HERO = 0xff202c4a, HERO_DARK = 0xff161f36, TEAL_BTN = 0xff214df2, STOP_RED = 0xffd92d20;
    private boolean darkMode = true;
    private static final int[] COLORS={0xff214df2,0xff0f766e,0xff6366f1,0xffd9381e};
    private int ACCENT=COLORS[0];
    private int activeTab = 0; // 0 = Trang chính, 1 = Bản đồ, 2 = Cài đặt
    private boolean resumeDismissed, demoLabOpen;
    private Button driveButton, awakeChip, quickEspFab, voiceMuteBtn, bannerCockpitBtn;
    private LinearLayout readyStrip, recentStrip, topOverlay, turnBanner, speedFab;
    private LinearLayout simTopBar, simPad;
    private android.widget.HorizontalScrollView simToolsScroll;
    private TextView simBarStatus, simSpeedVal, simLimitSign, simAlertPill;
    private Button simCancelRouteBtn, demoSimBtn, simLimitBtn, simCamBtn, simHazardBtn, simVoiceBtn;
    private int lastSimAlertKey = -1;
    private boolean simSteerL, simSteerR, simGas, simBrake;
    private android.widget.HorizontalScrollView recentStripScroll;
    private String lastRecentKey = "", lastHomeRecentKey = "", lastUpcomingKey = "", lastDevicesKey = "";
    private int lastEspFabKey = -1, lastHudKey = -1, lastGpsKey = -1, lastMapKey = -1, lastMotoKey = -1;
    private int lastDemoSpeedKey = -1, lastDemoAlertKey = -1, lastDemoTurnKey = -1, lastDemoVehKey = -1, lastDemoDialKey = -1;
    private int lastCustomThemeKey = -1, lastCustomClockKey = -1, lastCustomGaugeKey = -1, lastCustomWarnKey = -1;
    private int lastCustomScreenKey = -1, lastCustomVehKey = -1;
    private int settingsSubPage; // 0 = Main Hub, 1 = Studio Custom, 2 = SD Gallery, 3 = Utilities, 4 = Advanced
    private ScrollView studioScroll, sdGalleryScroll, utilitiesScroll, advancedScroll;
    private HudPreviewCard studioPreviewCard;
    private TextView studioLiveBadge, studioScreenTitle, studioScreenHint;
    private LinearLayout secDriveCard, secVehCard, secClockCard, secWeatherCard, secMusicCard;
    private TextView settingsTopPill, rowSubStudio, rowSubSd, rowSubUtil, rowSubAdv;
    private TextView sdHeaderBadge, sdCardSummary, sdCardMetrics, sdTransferText, sdEmptyText;
    private ProgressBar sdTransferBar;
    private LinearLayout sdTransferCard, sdShotsGrid;
    private Button sdCaptureBtn, sdRefreshBtn;
    private String lastSdGridKey = "";
    private boolean darkMap;
    private Button mapThemeBtn, quickHomeBtn, quickWorkBtn, customTagBtn;
    private final Button[] customScreenBtns = new Button[6];
    private final Button[] customVehBtns = new Button[3];
    private final Button[] customThemeBtns = new Button[6];
    private final Button[] customClockBtns = new Button[4];
    private final Button[] customGaugeBtns = new Button[3];
    private final Button[] customWarnBtns = new Button[6];
    private android.widget.Switch customMphSwitch, customPulseSwitch, customClockBarSwitch;
    private boolean batteryIgnored = true, lastActiveRide = false, firstTabSelect = true;
    private final java.text.SimpleDateFormat clockFmt = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault());
    private final java.util.Date clockDate = new java.util.Date();
    private android.widget.Switch wakeSwitch, motoSwitch, avoidHwySwitch, voiceSwitch, rainLockSwitch, autoBrightSwitch, mapOnHudSwitch, heroBleSwitch;
    private android.widget.Switch demoLoopSwitch, demoVoiceSwitch, demoMapSwitch, demoRainSwitch, demoBrightSwitch;
    private boolean updatingSwitches;
    private TextView badgeHud, badgeGps, badgeMap, bannerMain, bannerSub, bannerNext, speedFabVal;
    private final Button[] colors=new Button[4];

    // Tab 0 (Trang chính) — Idle Dashboard & Active Guidance Cockpit
    private FrameLayout homeTabRoot;
    private ScrollView homeIdleScroll, homeRideScroll;
    private TextView homeGpsBadge, heroDeviceTitle, heroDeviceStatus, heroResumeTitle, heroResumeSub;
    private Button homeMotoBtn, homeCarBtn, heroResumeGo, heroResumeClear, themeFab;
    private LinearLayout heroResumeBar, homeRecentList;
    private HudPreviewCard homePreviewCard, ridePreviewCard;

    // Demo Lab sub-screen (opened from Settings -> Phòng Demo & Lái thử)
    private ScrollView demoScroll;
    private HudPreviewCard demoPreviewCard;
    private TextView demoBleBadge, demoLiveState, demoLiveSub;
    private Button demoStartStopBtn, demoShowcaseBtn;
    private final Button[] demoSpeedBtns = new Button[4];
    private final Button[] demoAlertBtns = new Button[4];
    private final Button[] demoTurnBtns = new Button[6];
    private final Button[] demoViewBtns = new Button[6];
    private final Button[] demoVehBtns = new Button[3];
    private final Button[] demoDialBtns = new Button[4];

    // Active Guidance Cockpit views
    private TextView rideTurnGlyph, rideDistText, rideActionText, rideStreetText, rideSpeedPill;
    private Button rideVoiceBtn;
    private LinearLayout rideNextBar, rideUpcomingList;
    private TextView rideNextGlyph, rideNextStreet;
    private TextView rideEtaClock, rideEtaSub, rideRemainText, rideDestText, rideDoneText, rideHudCaption;
    private ProgressBar rideProgress;
    private Button rideMapBtn, rideStopBtn;

    // Bottom Navigation Bar (3 clean tabs: Trang chính | Bản đồ | Cài đặt)
    private LinearLayout bottomNav;
    private final LinearLayout[] navTabs = new LinearLayout[3];
    private final TextView[] navIcons = new TextView[3];
    private final TextView[] navLabels = new TextView[3];

    private boolean visible, maintenanceOpen;
    private FrameLayout home;
    private ScrollView settingsScroll;
    private Button mapTab, deviceTab, demoButton, connectionButton;
    private TextView locationTitle, speedTitle, navTitle, demoLabel;
    private Button searchButton, fitButton;
    private android.widget.HorizontalScrollView routeChoicesScroll;
    private LinearLayout routeChoices;
    private String lastRouteChoicesKey = "";
    private volatile int searchId;
    private DriveApi.CancelToken searchToken;
    private final android.os.Handler searchHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private java.util.concurrent.Future<?> pendingSearch;
    private final ArrayList<DriveApi.Destination> recent=new ArrayList<>();
    private final android.util.LruCache<String,DriveApi.SearchResult> hits=new android.util.LruCache<>(20);
    private boolean stayAwake;
    private boolean recentLoaded;
    private void haptic(View v) {
        if (v != null) v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private DriveApi.Destination savedPlace(String slot) {
        android.content.SharedPreferences sp = getSharedPreferences("saved_places", MODE_PRIVATE);
        String label = sp.getString(slot + "_label", "");
        if (label == null || label.isEmpty()) return null;
        double lat = Double.longBitsToDouble(sp.getLong(slot + "_lat", 0L));
        double lon = Double.longBitsToDouble(sp.getLong(slot + "_lon", 0L));
        String sub = sp.getString(slot + "_sub", "");
        if (!Double.isFinite(lat) || !Double.isFinite(lon) || (lat == 0 && lon == 0)) return null;
        return new DriveApi.Destination(lat, lon, label, sub);
    }

    private void putSavedPlace(String slot, DriveApi.Destination dest) {
        android.content.SharedPreferences.Editor ed = getSharedPreferences("saved_places", MODE_PRIVATE).edit();
        if (dest == null) {
            ed.remove(slot + "_label").remove(slot + "_lat").remove(slot + "_lon").remove(slot + "_sub").apply();
        } else {
            ed.putString(slot + "_label", dest.label)
                .putString(slot + "_sub", dest.subtitle)
                .putLong(slot + "_lat", Double.doubleToRawLongBits(dest.lat))
                .putLong(slot + "_lon", Double.doubleToRawLongBits(dest.lon))
                .apply();
        }
        refreshSavedShortcuts();
    }

    private void refreshSavedShortcuts() {
        if (quickHomeBtn != null) {
            DriveApi.Destination h = savedPlace("home");
            setTextIf(quickHomeBtn, h == null ? "🏠 Lưu Nhà" : ("🏠 " + (h.title().length() > 14 ? h.title().substring(0, 13) + "…" : h.title())));
        }
        if (quickWorkBtn != null) {
            DriveApi.Destination w = savedPlace("work");
            setTextIf(quickWorkBtn, w == null ? "💼 Lưu Công ty" : ("💼 " + (w.title().length() > 14 ? w.title().substring(0, 13) + "…" : w.title())));
        }
    }

    private void openSavedPlaceMenu(String slot, String slotName) {
        loadRecent();
        DriveApi.Destination existing = savedPlace(slot);
        ArrayList<String> choices = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        if (service != null && service.searchOrigin() != null) {
            final NavEngine.Point cur = service.searchOrigin();
            choices.add("📍 Lưu vị trí GPS hiện tại");
            actions.add(() -> {
                putSavedPlace(slot, new DriveApi.Destination(cur.lat, cur.lon, slotName,
                    String.format(java.util.Locale.US, "%.5f, %.5f", cur.lat, cur.lon)));
                android.widget.Toast.makeText(this, "Đã lưu " + slotName, android.widget.Toast.LENGTH_SHORT).show();
            });
        }
        for (int i = 0; i < Math.min(5, recent.size()); i++) {
            final DriveApi.Destination r = recent.get(i);
            choices.add("🕒 " + r.title());
            actions.add(() -> {
                putSavedPlace(slot, r);
                android.widget.Toast.makeText(this, "Đã gán " + slotName + ": " + r.title(), android.widget.Toast.LENGTH_SHORT).show();
            });
        }
        if (existing != null) {
            choices.add("🗑 Xóa " + slotName);
            actions.add(() -> putSavedPlace(slot, null));
        }
        if (choices.isEmpty()) {
            android.widget.Toast.makeText(this, "Tìm một địa điểm trước hoặc bật GPS để lưu " + slotName, android.widget.Toast.LENGTH_SHORT).show();
            weatherSearch = false; originSearch = false; searchDialog();
            return;
        }
        new AlertDialog.Builder(this)
            .setTitle("Cài đặt nhanh · " + slotName)
            .setItems(choices.toArray(new String[0]), (d, which) -> actions.get(which).run())
            .setNegativeButton("Đóng", null)
            .show();
    }

    private void editRiderTagDialog() {
        if (service == null) return;
        android.widget.EditText et = new android.widget.EditText(this);
        et.setSingleLine(true);
        et.setHint("VD: SH150i · 43-D1");
        et.setText(service.bluetooth.hudRiderTag());
        et.setSelection(et.getText().length());
        et.setPadding(dp(18), dp(14), dp(18), dp(14));
        new AlertDialog.Builder(this)
            .setTitle("Biển tên / Biệt danh trên ESP32")
            .setMessage("Hiển thị trên mặt đồng hồ và trang Trạng thái ESP32 (tối đa 24 byte UTF-8).")
            .setView(et)
            .setPositiveButton("Lưu & Gửi HUD", (d, w) -> {
                if (service == null) return;
                service.bluetooth.setHudRiderTag(et.getText().toString());
                changed();
            })
            .setNeutralButton("Xóa", (d, w) -> {
                if (service == null) return;
                service.bluetooth.setHudRiderTag("");
                changed();
            })
            .setNegativeButton("Hủy", null)
            .show();
    }

    private void loadRecent() {
        if (recentLoaded) return;
        recentLoaded = true;
        recent.clear();
        String raw = getSharedPreferences("search_history", MODE_PRIVATE).getString("items", "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < Math.min(12, arr.length()); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                recent.add(new DriveApi.Destination(
                    o.getDouble("lat"), o.getDouble("lon"),
                    o.getString("label"), o.optString("subtitle", "")));
            }
        } catch (Exception ignored) { recent.clear(); }
    }
    private void saveRecent() {
        JSONArray arr = new JSONArray();
        try {
            for (int i = 0; i < Math.min(12, recent.size()); i++) {
                DriveApi.Destination d = recent.get(i);
                arr.put(new JSONObject()
                    .put("lat", d.lat)
                    .put("lon", d.lon)
                    .put("label", d.label)
                    .put("subtitle", d.subtitle));
            }
        } catch (Exception ignored) { return; }
        getSharedPreferences("search_history", MODE_PRIVATE).edit().putString("items", arr.toString()).apply();
    }
    private static String normalized(String q){
        return PlaceSearch.normalize(q);
    }
    private void placeRow(LinearLayout rows,AlertDialog dialog,DriveApi.Destination place,boolean history,NavEngine.Point origin){
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10),dp(10),dp(10),dp(10));
        row.setBackground(face(false));
        android.widget.ImageView pin=new android.widget.ImageView(this);
        pin.setImageResource(history?android.R.drawable.ic_menu_recent_history:android.R.drawable.ic_menu_mylocation);
        pin.setColorFilter(ACCENT);
        row.addView(pin,new LinearLayout.LayoutParams(dp(24),dp(24)));
        LinearLayout lines=column();
        lines.setPadding(dp(12),0,dp(6),0);
        TextView title=text(place.title(),16,INK,true);
        title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        lines.addView(title);
        if(!place.subtitle.isEmpty()){
            TextView sub=text(place.subtitle,13,MUTED,false);
            sub.setMaxLines(2);sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            lines.addView(sub);
        }
        if(origin!=null){
            double meters=NavEngine.distance(origin,place);
            String length=PlaceSearch.distanceLabel(meters);
            if(!length.isEmpty())lines.addView(text(length+" · đường thẳng",12,ACCENT,true));
        }
        row.addView(lines,new LinearLayout.LayoutParams(0,-2,1));
        row.addView(text("›",24,ACCENT,true));
        row.setOnClickListener(v->{dialog.dismiss();picked(place);});
        add(rows,row);
    }
    private final java.util.concurrent.ExecutorService searches=java.util.concurrent.Executors.newFixedThreadPool(2);

    private String previousQuery="";

    private LinearLayout header,navigation,tabs,mapTools;
    private Button expand;
    private boolean expanded, chromeHidden;
    private void wide(boolean value){
        expanded=value;
        chromeHidden=value;
        if(service!=null)changed();
        expand.setText(value?"↙":"⛶");
    }
    @Override public void onBackPressed(){
        if (demoLabOpen) { openDemoLab(false); return; }
        if (activeTab == 2 && settingsSubPage != 0) { openSettingsSubPage(0); return; }
        if (chromeHidden) { chromeHidden = false; expanded = false; if (service != null) changed(); return; }
        if (activeTab != 0) { selectTab(0); return; }
        super.onBackPressed();
    }
    private void choosePin(DriveApi.Destination place) {
        if (service == null || service.demoActive()) return;
        if (service.simActive() && service.navigating) {
            service.cancelDrive();
        } else if (service.navigating || (service.destination != null && !service.inspecting)) {
            return;
        }
        loadRecent();
        if(expanded)wide(false);
        resumeDismissed = false;
        recent.removeIf(old->NavEngine.distance(old,place)<5 && old.label.equals(place.label));
        recent.add(0,place);
        if(recent.size()>12)recent.remove(recent.size()-1);
        saveRecent();
        preview.recenter();
        service.selectPlace(place);
        openDemoLab(false);
        selectTab(1);
    }

    private void cancelActiveSearch() {
        searchId++;
        if (searchToken != null) { searchToken.cancel(); searchToken = null; }
        if (pendingSearch != null) { pendingSearch.cancel(true); pendingSearch = null; }
    }

    private void searchDialog() {
        loadRecent();
        final NavEngine.Point searchOrigin = (service != null && !service.demoActive()) ? service.searchOrigin() : null;
        LinearLayout panel=column();
        panel.setPadding(dp(18),dp(20),dp(18),dp(12));
        panel.setBackground(shape(CARD,24));
        LinearLayout heading=new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(text(weatherSearch?"Chọn khu vực":originSearch?"Chọn điểm đi":"Tìm điểm đến",22,INK,true),new LinearLayout.LayoutParams(0,-2,1));
        Button erase=button("Xóa gần đây",false,null);
        erase.setTextSize(13);heading.addView(erase);
        panel.addView(heading);
        LinearLayout bar=new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(shape(PAGE,20));
        android.widget.EditText input=new android.widget.EditText(this);
        input.setSingleLine(true);
        input.setHint(weatherSearch?"Tên thành phố hoặc tọa độ":"Địa chỉ, quán, link Maps, tọa độ");
        input.setHintTextColor(MUTED);
        input.setTextColor(INK);
        input.setTextSize(16);
        input.setBackground(null);
        input.setPadding(dp(14),0,dp(6),0);
        input.setText(recent.isEmpty()?previousQuery:"");
        input.setSelectAllOnFocus(true);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        bar.addView(input,new LinearLayout.LayoutParams(0,dp(54),1));
        Button go=button("Tìm",true,null);
        bar.addView(go,new LinearLayout.LayoutParams(dp(68),dp(50)));
        add(panel,bar);
        android.widget.HorizontalScrollView strip=new android.widget.HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout chips=new LinearLayout(this);
        strip.addView(chips);
        final Runnable[] runSearchRef = new Runnable[2]; // [0] = live (Photon only), [1] = explicit (+ Nominatim fallback)
        Button vku=button("VKU",true,v->{input.setText("VKU");input.setSelection(input.length());if(runSearchRef[1]!=null)runSearchRef[1].run();});
        LinearLayout.LayoutParams vkuLp=new LinearLayout.LayoutParams(dp(72),dp(46));vkuLp.rightMargin=dp(6);
        chips.addView(vku,vkuLp);
        for(PlaceSearch.Category cat:PlaceSearch.CATEGORIES){
            Button chip=button(cat.label,false,v->{
                input.setText(cat.label);
                input.setSelection(input.length());
                if(runSearchRef[1]!=null)runSearchRef[1].run();
            });
            chip.setTextSize(14);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(46));lp.rightMargin=dp(6);
            chips.addView(chip,lp);
        }
        add(panel,strip);show(strip,!weatherSearch);
        android.widget.CheckBox preferNearby=new android.widget.CheckBox(this);
        preferNearby.setText("Ưu tiên gần tôi · Gửi vị trí làm tròn 0,01°");
        preferNearby.setTextColor(INK);
        preferNearby.setChecked(!weatherSearch && searchOrigin != null);
        add(panel,preferNearby);
        show(preferNearby,!weatherSearch && searchOrigin != null);
        TextView status=add(panel,text("Gõ để gợi ý tự động hoặc chạm danh mục phía trên.",13,MUTED,false));
        Button sort=button("Gần nhất trong kết quả",false,null);
        sort.setTextSize(14);add(panel,sort);show(sort,false);
        ScrollView scroll=new ScrollView(this);
        LinearLayout rows=column();
        scroll.addView(rows);
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        TextView notice=text("Gợi ý tự động gửi từ khóa tới Photon. Khi bấm Tìm, Nominatim dự phòng nếu thiếu kết quả. Định tuyến dùng OSRM / OSM DE.",11,MUTED,false);
        if(weatherSearch)notice.setText("Photon tìm địa điểm (Nominatim dự phòng khi bấm Tìm). Open-Meteo nhận tọa độ làm tròn 0,1°.");
        panel.addView(notice);
        AlertDialog dialog=new AlertDialog.Builder(this).setView(panel).create();
        Button back=button("‹",false,v->dialog.dismiss());
        back.setContentDescription("Đóng tìm kiếm");
        back.setTextSize(25);back.setPadding(0,0,0,0);
        heading.addView(back,0,new LinearLayout.LayoutParams(dp(46),dp(46)));
        heading.getChildAt(1).setPadding(dp(10),0,0,0);

        final boolean[] suppressWatch = {false};
        final Runnable[] debounceRef = new Runnable[1];
        Runnable showLocal = () -> {
            rows.removeAllViews();
            show(sort, false);
            show(erase, !recent.isEmpty() || hits.size() > 0);
            String typed = input.getText().toString().trim();
            NavEngine.Point origin = (service != null && !service.demoActive()) ? service.searchOrigin() : null;
            NavEngine.Point coords = PlaceSearch.parseCoords(typed);
            if (coords != null) {
                String fmt = String.format(java.util.Locale.US, "%.5f, %.5f", coords.lat, coords.lon);
                placeRow(rows, dialog, new DriveApi.Destination(coords.lat, coords.lon, fmt, "Tọa độ trực tiếp"), false, origin);
            }
            if (!weatherSearch && !typed.isEmpty() && Campus.isSpecificCampusQuery(typed)) {
                int campuses = Campus.match(typed);
                for (int i = 0; i < 2; i++) {
                    if ((campuses & (1 << i)) != 0) {
                        placeRow(rows, dialog, new DriveApi.Destination(
                            Campus.LAT[i], Campus.LON[i],
                            Campus.LABEL[i] + ", Đại học Việt Hàn, Đà Nẵng · Tâm khuôn viên",
                            "Đại học Việt Hàn, Đà Nẵng · Tâm khuôn viên"), false, origin);
                    }
                }
            }
            String key = normalized(typed);
            if (!weatherSearch) {
                for (String[] slot : new String[][]{{"home", "Nhà"}, {"work", "Công ty"}}) {
                    DriveApi.Destination sp = savedPlace(slot[0]);
                    if (sp != null && (key.isEmpty() || normalized(sp.label).contains(key) || normalized(slot[1]).contains(key))) {
                        placeRow(rows, dialog, new DriveApi.Destination(sp.lat, sp.lon,
                            (slot[0].equals("home") ? "🏠 " : "💼 ") + sp.label, sp.subtitle), false, origin);
                    }
                }
            }
            for (DriveApi.Destination place : recent) {
                if (key.isEmpty() || normalized(place.label).contains(key)) {
                    placeRow(rows, dialog, place, true, origin);
                }
            }
            if (typed.isEmpty()) {
                status.setText(rows.getChildCount() > 0 ? "Gần đây · Chạm để xem bản đồ" : "Gõ tên đường, địa điểm hoặc tọa độ");
            } else if (rows.getChildCount() > 0) {
                status.setText("Kết quả nhanh · Đang tìm thêm…");
            } else {
                status.setText("Gõ thêm để xem gợi ý hoặc bấm Tìm");
            }
        };

        final java.util.function.Consumer<Boolean> executeSearch = (Boolean explicit) -> {
            if (debounceRef[0] != null) searchHandler.removeCallbacks(debounceRef[0]);
            String query = input.getText().toString().trim();
            if (query.isEmpty()) {
                if (explicit) input.setError("Nhập điểm đến");
                showLocal.run();
                return;
            }
            cancelActiveSearch();
            previousQuery = query;
            final int id = ++searchId;
            if (explicit) {
                android.view.inputmethod.InputMethodManager im = getSystemService(android.view.inputmethod.InputMethodManager.class);
                if (im != null) im.hideSoftInputFromWindow(input.getWindowToken(), 0);
            }
            NavEngine.Point liveOrigin = (service != null && !service.demoActive()) ? service.searchOrigin() : null;
            final NavEngine.Point bias = (preferNearby.isChecked() && liveOrigin != null) ? liveOrigin : null;
            final String biasKey = bias == null ? "none" : String.format(java.util.Locale.US, "%.2f,%.2f", bias.lat, bias.lon);
            final String cacheKey = normalized(query) + "|" + biasKey + "|" + (explicit ? "1" : "0");
            final DriveApi.CancelToken token = new DriveApi.CancelToken();
            searchToken = token;

            DriveApi.SearchResult cached = hits.get(cacheKey);
            if (cached == null && !explicit) {
                cached = hits.get(normalized(query) + "|" + biasKey + "|1");
            }
            if (cached != null) {
                renderSearchResults(cached, explicit, query, rows, scroll, sort, status, erase, dialog, liveOrigin);
                return;
            }
            show(sort, false);
            if (explicit) rows.removeAllViews();
            status.setText(explicit ? "Đang tìm…" : "Đang gợi ý…");

            pendingSearch = searches.submit(() -> {
                if (id != searchId || token.isCancelled()) return;
                DriveApi.SearchResult found = null;
                String errMsg = null;
                try {
                    found = DriveApi.search(query, bias, explicit, token);
                } catch (DriveApi.CancelledException cancelled) {
                    return;
                } catch (Exception unavailable) {
                    errMsg = DriveApi.describeNetworkError(unavailable);
                }
                final DriveApi.SearchResult results = found;
                final String failure = errMsg;
                runOnUiThread(() -> {
                    if (id != searchId || !dialog.isShowing() || isDestroyed() || isFinishing()) return;
                    if (searchToken == token) searchToken = null;
                    if (!query.equals(input.getText().toString().trim())) return;
                    if (results == null) {
                        status.setText(failure == null ? "Kiểm tra mạng và thử lại" : failure);
                        return;
                    }
                    if (!results.items.isEmpty()) hits.put(cacheKey, results);
                    renderSearchResults(results, explicit, query, rows, scroll, sort, status, erase, dialog, liveOrigin);
                });
            });
        };

        runSearchRef[0] = () -> executeSearch.accept(false);
        runSearchRef[1] = () -> executeSearch.accept(true);

        debounceRef[0] = () -> {
            if (!dialog.isShowing() || isDestroyed() || isFinishing()) return;
            String q = input.getText().toString().trim();
            if (q.length() >= 2 && PlaceSearch.parseCoords(q) == null && !Campus.isSpecificCampusQuery(q)) {
                runSearchRef[0].run();
            }
        };

        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable s) {
                if (suppressWatch[0]) return;
                if (debounceRef[0] != null) searchHandler.removeCallbacks(debounceRef[0]);
                cancelActiveSearch();
                showLocal.run();
                String q = s.toString().trim();
                if (q.length() >= 2 && PlaceSearch.parseCoords(q) == null && !Campus.isSpecificCampusQuery(q)) {
                    searchHandler.postDelayed(debounceRef[0], 150);
                }
            }
        });
        preferNearby.setOnCheckedChangeListener((button, checked) -> {
            String q = input.getText().toString().trim();
            if (q.length() >= 2) executeSearch.accept(true);
            else showLocal.run();
        });
        erase.setOnClickListener(v -> {
            suppressWatch[0] = true;
            recent.clear();
            saveRecent();
            hits.evictAll();
            previousQuery = "";
            input.setText("");
            suppressWatch[0] = false;
            cancelActiveSearch();
            showLocal.run();
        });
        showLocal.run();
        dialog.setOnDismissListener(d -> {
            if (debounceRef[0] != null) searchHandler.removeCallbacks(debounceRef[0]);
            cancelActiveSearch();
        });
        go.setOnClickListener(searchView -> runSearchRef[1].run());
        input.setOnEditorActionListener((v, action, e) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            runSearchRef[1].run();
            return true;
        });
        dialog.show();
        android.view.Window win=dialog.getWindow();
        win.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        win.setLayout((int)(getResources().getDisplayMetrics().widthPixels*.94f),
            (int)(getResources().getDisplayMetrics().heightPixels*.85f));
        win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        input.requestFocus();
    }

    private void renderSearchResults(DriveApi.SearchResult result, boolean explicit, String query,
                                     LinearLayout rows, ScrollView scroll, Button sort,
                                     TextView status, Button erase, AlertDialog dialog,
                                     NavEngine.Point origin) {
        if (result.items.isEmpty()) {
            show(sort, false);
            status.setText(explicit ? "Không tìm thấy · Thử thêm quận/thành phố" : "Chưa có gợi ý · Bấm Tìm để tìm sâu hơn");
            return;
        }
        show(erase, true);
        if (explicit && result.instantExact && result.items.size() == 1 && visible && service != null) {
            dialog.dismiss();
            picked(result.items.get(0));
            return;
        }
        rows.removeAllViews();
        String suffix = weatherSearch ? " · Chạm để xem dự báo" : originSearch ? " · Chọn làm điểm đi" : " · Chạm để ghim & xem đường";
        String via = result.source.isEmpty() ? "" : " (" + result.source + ")";
        status.setText(result.items.size() + " kết quả" + via + suffix);
        if (origin != null && result.items.size() > 1) {
            sort.setSelected(false);
            sort.setText("Sắp xếp gần nhất");
            show(sort, true);
            sort.setOnClickListener(sortView -> {
                boolean near = !sort.isSelected();
                sort.setSelected(near);
                sort.setText(near ? "Theo độ phù hợp" : "Sắp xếp gần nhất");
                ArrayList<DriveApi.Destination> ordered = new ArrayList<>(result.items);
                if (near) ordered.sort(java.util.Comparator.comparingDouble(d -> NavEngine.distance(origin, d)));
                rows.removeAllViews();
                for (DriveApi.Destination d : ordered) placeRow(rows, dialog, d, false, origin);
                scroll.scrollTo(0, 0);
            });
        } else {
            show(sort, false);
        }
        for (DriveApi.Destination place : result.items) placeRow(rows, dialog, place, false, origin);
        scroll.scrollTo(0, 0);
    }

    private MapPreview preview;

    private NavigationService service;
    private boolean bound, asked;
    private byte[] selected;
    private TextView watchTitle, watchDetail, mapTitle, mapDetail, wazeDetail, hudMapStatus;
    private final Button[] hudViews = new Button[6];
    private ProgressBar progress;
    private Button update, connect, forget, mapAction, basicBle, wazeConnect, wazeDisconnect;
    private LinearLayout devices;
    private final Button[] vehicles = new Button[3];
    private final LinearLayout[] dials = new LinearLayout[4];
    private android.widget.ImageView photo;
    private TextView dialDetail,clockDetail;
    private LinearLayout musicCard;
    private TextView forecast, nowPlaying, playerHint, weatherLink;
    private Button permissionMusic, musicHud, weatherHud;
    private final Button[] playerKeys=new Button[5];
    private boolean weatherSearch, originSearch;
    private Button originButton;
    private LinearLayout searchRow;
    private void picked(DriveApi.Destination target){
        if(originSearch){
            if(service!=null)service.previewFrom(target);
            return;
        }
        if(!weatherSearch){choosePin(target);return;}
        if(service!=null)service.weatherFor(target);
    }
    private void utility(int view){
        if(service==null)return;
        if(service.demoActive() || service.destination!=null){
            android.widget.Toast.makeText(this,"Dừng demo hoặc đóng tuyến để mở tiện ích trên HUD",android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        if(view==5 && !Music.allowed(this)){allowMusic();return;}
        service.showUtility(view);
    }

    private final WayDialBle.SdListener sdBleListener = new WayDialBle.SdListener() {
        @Override public void onSdUpdate() {
            if (isDestroyed() || isFinishing()) return;
            if (activeTab == 2) changed();
        }
        @Override public void onShotReady(String name, byte[] zlibRgb565) {
            if (isDestroyed() || isFinishing()) return;
            searches.submit(() -> {
                try {
                    int[] argb = NavPacket.decodeZlibRgb565ToArgb(zlibRgb565, 172 * 320);
                    android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(argb, 172, 320, android.graphics.Bitmap.Config.ARGB_8888);
                    java.io.File out = cachedShotFile(name);
                    java.io.File dir = out.getParentFile();
                    if (dir != null) dir.mkdirs();
                    try (java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
                        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos);
                    }
                    runOnUiThread(() -> {
                        if (isDestroyed() || isFinishing()) return;
                        lastSdGridKey = "";
                        changed();
                        showShotViewer(name, bmp);
                    });
                } catch (Exception err) {
                    runOnUiThread(() -> {
                        if (!isDestroyed()) {
                            android.widget.Toast.makeText(MainActivity.this, "Không giải mã được ảnh " + name, android.widget.Toast.LENGTH_SHORT).show();
                            changed();
                        }
                    });
                }
            });
        }
        @Override public void onSdMessage(String msg) {
            if (!isDestroyed() && !isFinishing() && msg != null && !msg.isEmpty()) {
                android.widget.Toast.makeText(MainActivity.this, msg, android.widget.Toast.LENGTH_SHORT).show();
            }
        }
    };

    private java.io.File cachedShotFile(String name) {
        String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
        return new java.io.File(new java.io.File(getCacheDir(), "esp_shots"), safe + ".png");
    }

    private void showShotViewer(String name, android.graphics.Bitmap bmp) {
        LinearLayout box = column();
        box.setBackground(shape(CARD, 24));
        box.setPadding(dp(18), dp(18), dp(18), dp(14));
        box.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = text("📸  " + name, 17, INK, true);
        box.addView(title);
        TextView sub = text("Ảnh chụp màn hình ESP32-S3 · 172×320 px", 12, MUTED, false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
        slp.topMargin = dp(2); slp.bottomMargin = dp(14);
        box.addView(sub, slp);

        FrameLayout bezel = new FrameLayout(this);
        bezel.setBackground(shapeBorder(0xff0b0f14, 0xff3b4752, 22));
        bezel.setPadding(dp(7), dp(7), dp(7), dp(7));
        android.widget.ImageView img = new android.widget.ImageView(this);
        img.setImageBitmap(bmp);
        img.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        bezel.addView(img, new FrameLayout.LayoutParams(dp(206), dp(384)));
        box.addView(bezel, new LinearLayout.LayoutParams(-2, -2));

        AlertDialog dialog = new AlertDialog.Builder(this).setView(box).create();

        LinearLayout row = new LinearLayout(this);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = dp(16);
        Button saveBtn = button("💾 Lưu về máy", true, v -> {
            haptic(v);
            saveShotToPhoneGallery(name, bmp);
        });
        saveBtn.setMinHeight(dp(44)); saveBtn.setTextSize(13);
        Button delBtn = button("🗑 Xóa SD", false, v -> {
            haptic(v);
            new AlertDialog.Builder(this)
                .setTitle("Xóa ảnh trên thẻ nhớ ESP32?")
                .setMessage("Ảnh " + name + " sẽ bị xóa khỏi /sdcard/motohud/shots/.")
                .setNegativeButton("Giữ lại", null)
                .setPositiveButton("Xóa", (d2, w2) -> {
                    cachedShotFile(name).delete();
                    lastSdGridKey = "";
                    if (service != null) service.bluetooth.deleteSdShot(name);
                    dialog.dismiss();
                    changed();
                }).show();
        });
        delBtn.setMinHeight(dp(44)); delBtn.setTextSize(13); delBtn.setTextColor(STOP_RED);
        row.addView(saveBtn, new LinearLayout.LayoutParams(0, dp(44), 1.3f));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        dlp.leftMargin = dp(8);
        row.addView(delBtn, dlp);
        box.addView(row, rlp);

        Button closeBtn = button("Đóng", false, v -> dialog.dismiss());
        closeBtn.setMinHeight(dp(40)); closeBtn.setTextSize(13);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, dp(40));
        clp.topMargin = dp(8);
        box.addView(closeBtn, clp);

        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        }
    }

    private void saveShotToPhoneGallery(String name, android.graphics.Bitmap bmp) {
        String base = name.toLowerCase(java.util.Locale.ROOT).endsWith(".bmp")
            ? name.substring(0, name.length() - 4) : name;
        String fileName = "MotoHUD_" + base + ".png";
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, fileName);
                cv.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png");
                cv.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                    android.os.Environment.DIRECTORY_PICTURES + "/MotoHUD");
                android.net.Uri uri = getContentResolver().insert(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new java.io.IOException("MediaStore insert returned null");
                try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new java.io.IOException("Output stream null");
                    bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
                }
                android.widget.Toast.makeText(this, "✓ Đã lưu vào Thư viện ảnh (Pictures/MotoHUD)", android.widget.Toast.LENGTH_LONG).show();
            } else {
                java.io.File dir = new java.io.File(getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES), "MotoHUD");
                dir.mkdirs();
                java.io.File f = new java.io.File(dir, fileName);
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                    bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
                }
                android.widget.Toast.makeText(this, "✓ Đã lưu: " + f.getAbsolutePath(), android.widget.Toast.LENGTH_LONG).show();
            }
        } catch (Exception err) {
            android.widget.Toast.makeText(this, "Chưa lưu được ảnh: " + err.getMessage(), android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private final ServiceConnection link = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            service = ((NavigationService.Link) binder).service();
            service.attach(MainActivity.this);
            service.bluetooth.setSdListener(sdBleListener);
            service.previewActive(visible);
            begin();
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            if (service != null) service.bluetooth.setSdListener(null);
            service = null;
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        asked = saved != null;
        android.content.SharedPreferences appearancePrefs = getSharedPreferences("appearance", MODE_PRIVATE);
        ACCENT = appearancePrefs.getInt("accent", COLORS[0]);
        darkMode = appearancePrefs.getBoolean("dark", true);
        if (darkMode) {
            // lucianLabs Night tokens (--paper #131621, --soft #1F2533, --panel #202C4A, --ink #F3F5FE, --muted #A3AEC6, lime #D7FA68)
            PAGE = 0xff131621;
            CARD = 0xff1a202e;
            INK = 0xfff3f5fe;
            MUTED = 0xffa3aec6;
            SOFT = 0xff1f2533;
            GOOD = 0xffd7fa68;
            WAIT = 0xfff5a623;
            HERO = 0xff202c4a;
            HERO_DARK = 0xff161f36;
            TEAL_BTN = 0xff214df2;
        } else {
            // lucianLabs Day tokens (--paper #FFFFFF, --soft #F4F7FC, --ink #12151D, --muted #697180, --blue #214DF2)
            PAGE = 0xffffffff;
            CARD = 0xffffffff;
            INK = 0xff12151d;
            MUTED = 0xff697180;
            SOFT = 0xfff4f7fc;
            GOOD = 0xff214df2;
            WAIT = 0xffb45309;
            HERO = 0xff162759;
            HERO_DARK = 0xff101d45;
            TEAL_BTN = 0xff214df2;
        }
        getWindow().setStatusBarColor(PAGE);
        getWindow().setNavigationBarColor(PAGE);
        if (!darkMode && Build.VERSION.SDK_INT >= 23) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }

        LinearLayout root = column();
        root.setBackgroundColor(PAGE);
        root.setFitsSystemWindows(true);

        // Hidden legacy header fields (kept initialized so state updates stay clean).
        header = new LinearLayout(this);
        locationTitle = text("", 13, MUTED, false);
        connectionButton = button("Kết nối HUD", false, v -> selectTab(2));
        show(header, false);

        // =========================================================================
        // TAB 0 — TRANG CHÍNH (Screen 1 Idle Dashboard + Screen 2 Active Cockpit)
        // =========================================================================
        homeTabRoot = new FrameLayout(this);
        homeTabRoot.setBackgroundColor(PAGE);
        buildHomeDashboard(appearancePrefs);
        buildActiveCockpit();
        homeTabRoot.addView(homeIdleScroll, new FrameLayout.LayoutParams(-1, -1));
        homeTabRoot.addView(homeRideScroll, new FrameLayout.LayoutParams(-1, -1));
        show(homeRideScroll, false);

        // Floating Dark/Light theme toggle FAB (bottom-right of Screen 1)
        themeFab = button("◐", false, v -> {
            appearancePrefs.edit().putBoolean("dark", !darkMode).apply();
            recreate();
        });
        themeFab.setBackground(shapeBorder(darkMode ? 0xff1d2228 : 0xffffffff, borderInk(), 26));
        themeFab.setTextColor(GOOD);
        themeFab.setTextSize(20);
        themeFab.setPadding(0, 0, 0, 0);
        themeFab.setMinHeight(0);
        themeFab.setElevation(dp(8));
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.BOTTOM | Gravity.END);
        fabLp.rightMargin = dp(18);
        fabLp.bottomMargin = dp(18);
        homeTabRoot.addView(themeFab, fabLp);

        // =========================================================================
        // TAB 1 — BẢN ĐỒ (Interactive Full-Bleed MapPreview)
        // =========================================================================
        home = new FrameLayout(this);
        darkMap = getSharedPreferences("appearance", MODE_PRIVATE).getBoolean("dark_map", darkMode);
        home.setBackgroundColor(darkMap ? 0xff0b1218 : 0xffedf2ef);
        preview = new MapPreview(this);
        preview.setDarkMap(darkMap);
        preview.onPin = this::choosePin;
        preview.onTap = () -> {
            chromeHidden = !chromeHidden;
            expanded = chromeHidden;
            if (service != null) changed();
        };
        preview.routeColor = ACCENT;
        home.addView(preview, new FrameLayout.LayoutParams(-1, -1));

        topOverlay = column();
        topOverlay.setPadding(dp(12), dp(10), dp(12), 0);

        searchButton = button("Bạn muốn đi đâu?", false, v -> { weatherSearch = false; originSearch = false; searchDialog(); });
        searchButton.setBackground(shapeBorder(CARD, borderInk(), 26));
        searchButton.setElevation(dp(8));
        searchButton.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        searchButton.setPadding(dp(16), 0, dp(12), 0);
        searchButton.setTextSize(15);
        searchButton.setCompoundDrawablesRelativeWithIntrinsicBounds(android.R.drawable.ic_menu_search, 0, 0, 0);
        searchButton.setCompoundDrawableTintList(ColorStateList.valueOf(GOOD));
        searchButton.setCompoundDrawablePadding(dp(10));
        searchRow = new LinearLayout(this);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchButton.setSingleLine();
        searchRow.addView(searchButton, new LinearLayout.LayoutParams(0, dp(50), 1));
        originButton = button("Điểm đi", false, v -> {
            if (service == null || !service.inspecting) return;
            weatherSearch = false;
            service.pauseForOriginSearch();
            originSearch = true;
            searchDialog();
        });
        originButton.setBackground(shapeBorder(CARD, borderInk(), 24));
        originButton.setElevation(dp(6));
        originButton.setTextSize(13);
        originButton.setSingleLine();
        originButton.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout.LayoutParams originLp = new LinearLayout.LayoutParams(-2, dp(48));
        originLp.leftMargin = dp(6);
        searchRow.addView(originButton, originLp);
        show(originButton, false);
        quickEspFab = button("⚙", false, v -> selectTab(2));
        quickEspFab.setBackground(shapeBorder(CARD, borderInk(), 25));
        quickEspFab.setElevation(dp(8));
        quickEspFab.setTextSize(19);
        quickEspFab.setSingleLine();
        quickEspFab.setPadding(0, 0, 0, 0);
        quickEspFab.setMinHeight(0);
        LinearLayout.LayoutParams espLp = new LinearLayout.LayoutParams(dp(50), dp(50));
        espLp.leftMargin = dp(8);
        searchRow.addView(quickEspFab, espLp);
        topOverlay.addView(searchRow, new LinearLayout.LayoutParams(-1, -2));

        android.widget.HorizontalScrollView statusScroll = new android.widget.HorizontalScrollView(this);
        statusScroll.setHorizontalScrollBarEnabled(false);
        readyStrip = new LinearLayout(this);
        readyStrip.setGravity(Gravity.CENTER_VERTICAL);
        readyStrip.setPadding(dp(2), dp(8), dp(2), dp(2));
        badgeHud = text("HUD · Chờ", 11, MUTED, true);
        badgeGps = text("GPS · Chờ", 11, MUTED, true);
        badgeMap = text("Bản đồ · Chờ", 11, MUTED, true);
        for (TextView pill : new TextView[]{badgeHud, badgeGps, badgeMap}) {
            pill.setBackground(shapeBorder(CARD, borderInk(), 16));
            pill.setElevation(dp(4));
            pill.setPadding(dp(11), dp(6), dp(11), dp(6));
            pill.setSingleLine();
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
            plp.rightMargin = dp(6);
            readyStrip.addView(pill, plp);
        }
        badgeHud.setOnClickListener(v -> selectTab(2));
        badgeMap.setOnClickListener(v -> {
            if (service != null && service.bluetooth != null && service.bluetooth.basicMode()) {
                service.bluetooth.setBasicMode(false);
                android.widget.Toast.makeText(this, "Đã bật ảnh bản đồ trên ESP32", android.widget.Toast.LENGTH_SHORT).show();
                changed();
            } else {
                selectTab(2);
            }
        });
        statusScroll.addView(readyStrip);
        topOverlay.addView(statusScroll, new LinearLayout.LayoutParams(-1, -2));

        recentStripScroll = new android.widget.HorizontalScrollView(this);
        recentStripScroll.setHorizontalScrollBarEnabled(false);
        recentStrip = new LinearLayout(this);
        recentStrip.setPadding(dp(2), dp(6), dp(2), dp(2));
        recentStripScroll.addView(recentStrip);
        topOverlay.addView(recentStripScroll, new LinearLayout.LayoutParams(-1, -2));

        // Emerald live turn banner on Map tab + quick "← Chỉ dẫn" return button
        turnBanner = column();
        turnBanner.setBackground(shape(HERO, 20));
        turnBanner.setElevation(dp(10));
        turnBanner.setPadding(dp(16), dp(14), dp(14), dp(14));
        LinearLayout bannerRow = new LinearLayout(this);
        bannerRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout bannerTextCol = column();
        bannerMain = text("↑  Đi thẳng", 20, Color.WHITE, true);
        bannerSub = text("", 14, 0xffcbece4, false);
        bannerSub.setMaxLines(1);
        bannerSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bannerTextCol.addView(bannerMain);
        bannerTextCol.addView(bannerSub);
        bannerRow.addView(bannerTextCol, new LinearLayout.LayoutParams(0, -2, 1));
        bannerCockpitBtn = button("Chỉ dẫn", false, v -> selectTab(0));
        bannerCockpitBtn.setBackground(shape(HERO_DARK, 12));
        bannerCockpitBtn.setTextColor(0xffd7fa68);
        bannerCockpitBtn.setTextSize(12);
        bannerCockpitBtn.setTypeface(Typeface.DEFAULT_BOLD);
        bannerCockpitBtn.setPadding(dp(10), 0, dp(10), 0);
        bannerCockpitBtn.setMinHeight(0);
        LinearLayout.LayoutParams bcLp = new LinearLayout.LayoutParams(-2, dp(36));
        bcLp.leftMargin = dp(8);
        bannerRow.addView(bannerCockpitBtn, bcLp);
        voiceMuteBtn = button("🔊", false, v -> {
            if (service == null) return;
            service.setVoiceEnabled(!service.voiceEnabled());
        });
        voiceMuteBtn.setBackground(shape(HERO_DARK, 18));
        voiceMuteBtn.setTextColor(Color.WHITE);
        voiceMuteBtn.setTextSize(16);
        voiceMuteBtn.setPadding(0, 0, 0, 0);
        voiceMuteBtn.setMinHeight(0);
        LinearLayout.LayoutParams vmLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        vmLp.leftMargin = dp(6);
        bannerRow.addView(voiceMuteBtn, vmLp);
        turnBanner.addView(bannerRow, new LinearLayout.LayoutParams(-1, -2));
        bannerNext = text("", 13, Color.WHITE, true);
        bannerNext.setBackground(shape(HERO_DARK, 10));
        bannerNext.setPadding(dp(10), dp(5), dp(10), dp(5));
        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(-2, -2);
        nextLp.topMargin = dp(6);
        turnBanner.addView(bannerNext, nextLp);
        show(bannerNext, false);
        demoLabel = text("MÔ PHỎNG · Không phải GPS thật", 11, Color.WHITE, true);
        demoLabel.setBackground(shape(0xffb45309, 10));
        demoLabel.setPadding(dp(8), dp(3), dp(8), dp(3));
        LinearLayout.LayoutParams demoLp = new LinearLayout.LayoutParams(-2, -2);
        demoLp.topMargin = dp(6);
        turnBanner.addView(demoLabel, demoLp);
        show(demoLabel, false);
        show(turnBanner, false);
        topOverlay.addView(turnBanner, new LinearLayout.LayoutParams(-1, -2));

        // Game Mode top bar (visible when SimDrive interactive driving is active)
        simTopBar = new LinearLayout(this);
        simTopBar.setGravity(Gravity.CENTER_VERTICAL);
        simTopBar.setBackground(shapeBorder(0xf00d4e47, GOOD, 18));
        simTopBar.setElevation(dp(8));
        simTopBar.setPadding(dp(12), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams stbLp = new LinearLayout.LayoutParams(-1, -2);
        stbLp.topMargin = dp(8);
        simBarStatus = text("🎮 LÁI THỬ · B 000°", 13, Color.WHITE, true);
        simTopBar.addView(simBarStatus, new LinearLayout.LayoutParams(0, -2, 1));
        Button simPickBtn = button("🎯 Đích", false, v -> {
            weatherSearch = false; originSearch = false; searchDialog();
        });
        simPickBtn.setBackground(shape(HERO_DARK, 16));
        simPickBtn.setTextColor(0xff8be8ce);
        simPickBtn.setTextSize(12); simPickBtn.setTypeface(Typeface.DEFAULT_BOLD);
        simPickBtn.setPadding(dp(10), 0, dp(10), 0); simPickBtn.setMinHeight(0);
        simTopBar.addView(simPickBtn, new LinearLayout.LayoutParams(-2, dp(34)));
        Button simExitBtn = button("■ Thoát", false, v -> {
            simSteerL = simSteerR = simGas = simBrake = false;
            if (service != null) service.stopSim();
        });
        simExitBtn.setBackground(shape(STOP_RED, 16));
        simExitBtn.setTextColor(Color.WHITE);
        simExitBtn.setTextSize(12); simExitBtn.setTypeface(Typeface.DEFAULT_BOLD);
        simExitBtn.setPadding(dp(10), 0, dp(10), 0); simExitBtn.setMinHeight(0);
        LinearLayout.LayoutParams seLp = new LinearLayout.LayoutParams(-2, dp(34));
        seLp.leftMargin = dp(6);
        simTopBar.addView(simExitBtn, seLp);
        show(simTopBar, false);
        topOverlay.addView(simTopBar, stbLp);

        // Scrollable 1-tap Game Mode test toolbar: Quick Route, Speed Limit, Camera, Hazard, ESP32 Views, TTS!
        simToolsScroll = new android.widget.HorizontalScrollView(this);
        simToolsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout simTools = new LinearLayout(this);
        simTools.setGravity(Gravity.CENTER_VERTICAL);
        simTools.setPadding(dp(2), dp(6), dp(2), dp(2));
        Button simQuickRouteBtn = simToolChip("🧭 Tuyến nhanh", true, v -> {
            if (service != null) service.startSimQuickRoute();
        });
        simLimitBtn = simToolChip("🛑 Biển 50", false, v -> {
            if (service != null) service.cycleSimSpeedLimit();
        });
        simCamBtn = simToolChip("📷 Camera", false, v -> {
            if (service != null) service.triggerSimCamera();
        });
        simHazardBtn = simToolChip("⚠ Nguy hiểm", false, v -> {
            if (service != null) service.triggerSimHazard();
        });
        Button simViewMap = simToolChip("🗺 Map", false, v -> {
            if (service != null) service.bluetooth.chooseView(0);
        });
        Button simViewTurn = simToolChip("↱ Rẽ", false, v -> {
            if (service != null) service.bluetooth.chooseView(1);
        });
        Button simViewBike = simToolChip("🏍 Xe 3D", false, v -> {
            if (service != null) service.bluetooth.chooseView(2);
        });
        simVoiceBtn = simToolChip("🔊 TTS", false, v -> {
            if (service != null) service.setVoiceEnabled(!service.voiceEnabled());
        });
        Button[] toolBtns = {simQuickRouteBtn, simLimitBtn, simCamBtn, simHazardBtn, simViewMap, simViewTurn, simViewBike, simVoiceBtn};
        for (int i = 0; i < toolBtns.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
            if (i > 0) lp.leftMargin = dp(6);
            simTools.addView(toolBtns[i], lp);
        }
        simToolsScroll.addView(simTools);
        show(simToolsScroll, false);
        topOverlay.addView(simToolsScroll, new LinearLayout.LayoutParams(-1, -2));

        // Live countdown alert / overspeed pill in Game Mode
        simAlertPill = text("", 13, Color.WHITE, true);
        simAlertPill.setGravity(Gravity.CENTER);
        simAlertPill.setPadding(dp(12), dp(7), dp(12), dp(7));
        simAlertPill.setElevation(dp(8));
        LinearLayout.LayoutParams sapLp = new LinearLayout.LayoutParams(-1, -2);
        sapLp.topMargin = dp(6);
        show(simAlertPill, false);
        topOverlay.addView(simAlertPill, sapLp);

        home.addView(topOverlay, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        mapTools = column();
        mapThemeBtn = button(darkMap ? "☀" : "🌙", false, v -> {
            haptic(v);
            darkMap = !darkMap;
            getSharedPreferences("appearance", MODE_PRIVATE).edit().putBoolean("dark_map", darkMap).apply();
            preview.setDarkMap(darkMap);
            home.setBackgroundColor(darkMap ? 0xff0b1218 : 0xffedf2ef);
            mapThemeBtn.setText(darkMap ? "☀" : "🌙");
        });
        mapThemeBtn.setTextSize(16); mapThemeBtn.setSingleLine(); mapThemeBtn.setPadding(0, 0, 0, 0);
        Button plus = button("+", false, v -> { haptic(v); preview.zoomBy(1.3f); });
        Button minus = button("−", false, v -> { haptic(v); preview.zoomBy(1 / 1.3f); });
        Button gps = button("◎", false, v -> { haptic(v); preview.recenter(); });
        gps.setTextSize(18); gps.setSingleLine(); gps.setPadding(0, 0, 0, 0);
        fitButton = button("⤢", false, v -> { haptic(v); preview.fitRoute(); });
        fitButton.setTextSize(16); fitButton.setSingleLine(); fitButton.setPadding(0, 0, 0, 0);
        expand = button("⛶", false, v -> { haptic(v); wide(!expanded); });
        expand.setTextSize(16); expand.setSingleLine(); expand.setPadding(0, 0, 0, 0);
        for (Button action : new Button[]{mapThemeBtn, expand, fitButton, plus, minus, gps}) {
            action.setBackground(shapeBorder(darkMode ? 0xee15171a : 0xf7ffffff, borderInk(), 23));
            action.setElevation(dp(6));
            action.setMinHeight(0);
            LinearLayout.LayoutParams item = new LinearLayout.LayoutParams(dp(46), dp(46));
            item.bottomMargin = dp(8);
            mapTools.addView(action, item);
        }
        show(fitButton, false);
        FrameLayout.LayoutParams toolPos = new FrameLayout.LayoutParams(dp(46), -2, Gravity.END | Gravity.CENTER_VERTICAL);
        toolPos.rightMargin = dp(12);
        home.addView(mapTools, toolPos);

        LinearLayout bottomStack = column();
        LinearLayout hudRow = new LinearLayout(this);
        hudRow.setGravity(Gravity.BOTTOM);
        hudRow.setPadding(dp(12), 0, dp(12), dp(8));
        speedFab = column();
        speedFab.setGravity(Gravity.CENTER);
        speedFab.setBackground(shapeBorder(darkMode ? 0xf215171a : 0xf7ffffff, borderInk(), 31));
        speedFab.setElevation(dp(6));
        speedFabVal = text("--", 20, GOOD, true);
        speedFabVal.setGravity(Gravity.CENTER);
        TextView speedUnit = text("km/h", 10, MUTED, true);
        speedUnit.setGravity(Gravity.CENTER);
        speedFab.addView(speedFabVal);
        speedFab.addView(speedUnit);
        hudRow.addView(speedFab, new LinearLayout.LayoutParams(dp(62), dp(62)));
        hudRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        TextView attribution = text("© OpenFreeMap · OSM", 10, INK, false);
        attribution.setBackground(shape(darkMode ? 0xcc0a0b0d : 0xccffffff, 8));
        attribution.setPadding(dp(8), dp(3), dp(8), dp(3));
        hudRow.addView(attribution, new LinearLayout.LayoutParams(-2, -2));
        bottomStack.addView(hudRow, new LinearLayout.LayoutParams(-1, -2));

        navigation = column();
        navigation.setBackground(shapeTop(CARD, 24));
        navigation.setElevation(dp(12));
        navigation.setPadding(dp(18), dp(10), dp(18), dp(14));
        View handle = new View(this);
        handle.setBackground(shape(borderInk(), 3));
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(38), dp(4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(10);
        navigation.addView(handle, handleLp);
        LinearLayout glance = new LinearLayout(this);
        glance.setGravity(Gravity.CENTER_VERTICAL);
        navTitle = text("Chờ GPS", 18, INK, true);
        glance.addView(navTitle, new LinearLayout.LayoutParams(0, -2, 1));
        speedTitle = text("-- km/h", 15, GOOD, true);
        speedTitle.setBackground(shapeBorder(tintOf(GOOD, 24), tintOf(GOOD, 80), 14));
        speedTitle.setPadding(dp(10), dp(4), dp(10), dp(4));
        glance.addView(speedTitle);
        navigation.addView(glance);
        mapTitle = add(navigation, text("Sẵn sàng", 14, INK, true));
        mapDetail = add(navigation, text("", 13, MUTED, false));
        routeChoicesScroll = new android.widget.HorizontalScrollView(this);
        routeChoicesScroll.setHorizontalScrollBarEnabled(false);
        routeChoices = new LinearLayout(this);
        routeChoicesScroll.addView(routeChoices);
        add(navigation, routeChoicesScroll);
        show(routeChoicesScroll, false);
        mapAction = add(navigation, button("", false, v -> {}));
        awakeChip = add(navigation, button("", false, v -> {
            stayAwake = !stayAwake;
            getSharedPreferences("appearance", MODE_PRIVATE).edit().putBoolean("awake", stayAwake).apply();
            if (wakeSwitch != null) wakeSwitch.setChecked(stayAwake);
            changed();
        }));
        awakeChip.setTextSize(13);
        awakeChip.setSingleLine();
        show(awakeChip, false);
        LinearLayout actions = add(navigation, new LinearLayout(this));
        bottomStack.addView(navigation, new LinearLayout.LayoutParams(-1, -2));

        // Floating ergonomic Gamepad driving overlay (left: ◀ ▶ steer, center: speed/cruise, right: ▲ Ga / ▼ Phanh)
        simPad = buildSimPad();
        show(simPad, false);
        bottomStack.addView(simPad, new LinearLayout.LayoutParams(-1, -2));

        home.addView(bottomStack, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        driveButton = button("Bắt đầu đi", true, v -> {
            if (service != null && service.awaitingGps()) {
                startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                return;
            }
            if (service == null || service.motorcycleMode || !service.canRetry()) { startSelected(); return; }
            new AlertDialog.Builder(this).setTitle("Chọn dịch vụ chỉ đường")
                .setMessage("Valhalla tính tuyến bằng hệ thống khác. Nếu chọn, vị trí và điểm đến sẽ được gửi tới valhalla1.openstreetmap.de cho chuyến này, kể cả khi tính lại tuyến.")
                .setPositiveButton("Dùng Valhalla", (d, w) -> {
                    if (service != null && service.canRetry()) { service.useValhalla = true; startSelected(); }
                }).setNeutralButton("Thử OSRM", (d, w) -> {
                    if (service != null && service.canRetry()) { service.useValhalla = false; service.alternate = !service.alternate; startSelected(); }
                }).setNegativeButton("Đóng", null).show();
        });
        driveButton.setSingleLine(); driveButton.setPadding(dp(4), 0, dp(4), 0);
        driveButton.setTypeface(Typeface.DEFAULT_BOLD);
        actions.addView(driveButton, new LinearLayout.LayoutParams(0, dp(52), 1));
        show(driveButton, false);
        demoButton = button("▶  Mô phỏng", true, v -> {
            if (service == null) return;
            if (service.destination != null) service.cancelDrive();
            else if (service.demoActive()) service.stopDemo();
            else { service.startDemo(); selectTab(0); }
        });
        demoButton.setPadding(dp(4), 0, dp(4), 0);
        actions.addView(demoButton, new LinearLayout.LayoutParams(0, dp(52), 1));
        mapTitle.setMaxLines(2); mapDetail.setMaxLines(4); locationTitle.setMaxLines(1);
        mapTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);

        // =========================================================================
        // TAB 2 — CÀI ĐẶT (Flagship Minimalist Hub + 4 Smooth Sub-Pages + SD Gallery)
        // =========================================================================
        LinearLayout page = column();
        page.setPadding(dp(18), dp(14), dp(18), dp(28));
        android.content.SharedPreferences options = getSharedPreferences("appearance", MODE_PRIVATE);
        stayAwake = options.getBoolean("awake", false);

        // Top Settings Header with live BLE pill
        LinearLayout setHead = new LinearLayout(this);
        setHead.setGravity(Gravity.CENTER_VERTICAL);
        setHead.addView(text("Cài đặt", 28, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        settingsTopPill = text("○ Chờ ESP32", 11, MUTED, true);
        settingsTopPill.setBackground(shapeBorder(CARD, borderInk(), 16));
        settingsTopPill.setPadding(dp(10), dp(5), dp(10), dp(5));
        setHead.addView(settingsTopPill, new LinearLayout.LayoutParams(-2, -2));
        page.addView(setHead, new LinearLayout.LayoutParams(-1, -2));

        // 1. Sleek ESP32-S3 Connection & Quick View Card
        addSectionTitle(page, "THIẾT BỊ ESP32-S3");
        LinearLayout watch = groupedCard(page);
        watchTitle = text("ESP32-S3 LCD147", 17, INK, true);
        watchDetail = text("Chưa kết nối", 13, MUTED, false);
        watch.addView(watchTitle);
        watch.addView(watchDetail);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(GOOD));
        LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(-1, dp(14));
        progLp.topMargin = dp(8);
        watch.addView(progress, progLp);
        devices = column();
        watch.addView(devices);
        LinearLayout watchBtnRow = new LinearLayout(this);
        LinearLayout.LayoutParams wbLp = new LinearLayout.LayoutParams(-1, -2);
        wbLp.topMargin = dp(10);
        connect = button("Tìm ESP32", true, v -> { haptic(v); if (service != null) service.bluetooth.retryNow(); });
        connect.setMinHeight(dp(42)); connect.setTextSize(14);
        forget = button("Quên HUD", false, v -> new AlertDialog.Builder(this)
            .setTitle("Quên đồng hồ này?").setMessage("Bản đồ sẽ ngừng gửi cho đến khi bạn tìm và chọn lại đồng hồ.")
            .setNegativeButton("Giữ lại", null)
            .setPositiveButton("Quên", (dialog, which) -> { if (service != null) service.bluetooth.disconnect(); }).show());
        forget.setMinHeight(dp(42)); forget.setTextSize(14);
        watchBtnRow.addView(connect, new LinearLayout.LayoutParams(0, dp(42), 1));
        LinearLayout.LayoutParams fgLp = new LinearLayout.LayoutParams(0, dp(42), 1);
        fgLp.leftMargin = dp(8);
        watchBtnRow.addView(forget, fgLp);
        watch.addView(watchBtnRow, wbLp);

        watch.addView(dividerLine());
        mapOnHudSwitch = styledSwitch("Ảnh bản đồ trực tiếp trên ESP32", true, (v, on) -> {
            if (updatingSwitches || service == null) return;
            if (service.bluetooth.basicMode() == on) service.bluetooth.setBasicMode(!on);
        });
        watch.addView(mapOnHudSwitch);
        watch.addView(dividerLine());

        hudMapStatus = text("Màn hình đang hiển thị", 12, MUTED, false);
        LinearLayout.LayoutParams hmsLp = new LinearLayout.LayoutParams(-1, -2);
        hmsLp.topMargin = dp(6); hmsLp.bottomMargin = dp(8);
        watch.addView(hudMapStatus, hmsLp);
        String[] screens = {"Bản đồ 3D", "Chỉ đường", "Xe 3D", "Đồng hồ", "Thời tiết", "Nhạc"};
        LinearLayout displayRow = null;
        for (int i = 0; i < screens.length; i++) {
            if (i % 3 == 0) {
                displayRow = new LinearLayout(this);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) rlp.topMargin = dp(6);
                watch.addView(displayRow, rlp);
            }
            final int selection = i;
            Button choice = button(screens[i], false, v -> {
                haptic(v);
                if (service == null) return;
                if (selection >= 3) {
                    if (service.destination != null) {
                        android.widget.Toast.makeText(this, "Đóng tuyến để mở tiện ích", android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (service.demoActive()) service.stopDemo();
                    if (selection >= 4) utility(selection);
                    else service.bluetooth.chooseView(3);
                    return;
                }
                if (!service.bluetooth.chooseView(selection)) return;
                if (service.destination == null && !service.demoActive() && !service.previewGuidance()) {
                    new AlertDialog.Builder(this).setTitle(screens[selection])
                        .setMessage("Đã chọn chế độ lái trên ESP32. Xem thử ngay bằng tuyến mô phỏng?")
                        .setNegativeButton("Để sau", null).setPositiveButton("Chạy mô phỏng", (d, w) -> {
                            if (service != null && service.destination == null && !service.previewGuidance()) {
                                service.startDemo();
                                selectTab(0);
                            }
                        }).show();
                } else selectTab(0);
            });
            choice.setPadding(dp(4), dp(4), dp(4), dp(4));
            choice.setTextSize(12);
            choice.setMinHeight(dp(38));
            hudViews[i] = choice;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1);
            if (i % 3 != 0) lp.leftMargin = dp(6);
            displayRow.addView(choice, lp);
        }

        // 2. Refined Hub Group: TÙY BIẾN & THẺ NHỚ SD
        addSectionTitle(page, "TÙY BIẾN & THẺ NHỚ ESP32");
        LinearLayout customHub = groupedCard(page);
        TextView[] subHolder = new TextView[1];
        customHub.addView(settingsNavRow("🎨", 0xff164e63, "Giao diện & Tùy biến Pro",
            "Lucian Labs · Số lớn · 16 vạch", subHolder, v -> { haptic(v); openSettingsSubPage(1); }));
        rowSubStudio = subHolder[0];
        customHub.addView(dividerLine());
        customHub.addView(settingsNavRow("🖼", 0xff0d4e47, "Thư viện ảnh & Thẻ nhớ SD",
            "Xem ảnh chụp màn ESP32 · Chụp từ xa · ODO", subHolder, v -> { haptic(v); openSettingsSubPage(2); }));
        rowSubSd = subHolder[0];
        customHub.addView(dividerLine());
        customHub.addView(settingsNavRow("🕒", 0xff3b2f63, "Mặt đồng hồ, Thời tiết & Nhạc",
            "Đồng bộ giờ · Dự báo · Điều khiển nhạc", subHolder, v -> { haptic(v); openSettingsSubPage(3); }));
        rowSubUtil = subHolder[0];

        // 3. Refined Hub Group: DẪN ĐƯỜNG & AN TOÀN
        addSectionTitle(page, "DẪN ĐƯỜNG & AN TOÀN");
        LinearLayout trip = groupedCard(page);
        motoSwitch = styledSwitch("🏍  Chế độ xe máy (Valhalla)", options.getBoolean("moto_mode", true), (v, on) -> {
            if (updatingSwitches || service == null) return;
            if (service.motorcycleMode != on) service.setMotorcycleMode(on);
        });
        trip.addView(motoSwitch);
        trip.addView(dividerLine());
        avoidHwySwitch = styledSwitch("🛣  Ưu tiên tránh cao tốc & thu phí", options.getBoolean("avoid_hwy", true), (v, on) -> {
            if (updatingSwitches || service == null) return;
            if (service.avoidHighways != on) service.setAvoidHighways(on);
        });
        trip.addView(avoidHwySwitch);
        trip.addView(dividerLine());
        voiceSwitch = styledSwitch("🔊  Giọng nói nhắc rẽ tiếng Việt", options.getBoolean("voice", true), (v, on) -> {
            if (updatingSwitches || service == null) return;
            if (service.voiceEnabled() != on) service.setVoiceEnabled(on);
        });
        trip.addView(voiceSwitch);
        trip.addView(dividerLine());
        rainLockSwitch = styledSwitch("🌧  Khóa cảm ứng đi mưa (ESP32)", false, (v, on) -> {
            if (updatingSwitches || service == null) return;
            if (service.bluetooth.rainLock() != on) service.bluetooth.setRainLock(on);
        });
        trip.addView(rainLockSwitch);
        trip.addView(dividerLine());
        autoBrightSwitch = styledSwitch("☀  Tự động sáng Ngày / Đêm (ESP32)", true, (v, on) -> {
            if (updatingSwitches || service == null) return;
            if (service.bluetooth.autoBright() != on) service.bluetooth.setAutoBright(on);
        });
        trip.addView(autoBrightSwitch);
        trip.addView(dividerLine());
        wakeSwitch = styledSwitch("🔆  Giữ sáng màn hình khi dẫn đường", stayAwake, (v, on) -> {
            if (updatingSwitches) return;
            stayAwake = on;
            options.edit().putBoolean("awake", on).apply();
            changed();
        });
        trip.addView(wakeSwitch);

        // 4. Refined Hub Group: THỬ NGHIỆM & HỆ THỐNG
        addSectionTitle(page, "THỬ NGHIỆM & HỆ THỐNG");
        LinearLayout appCard = groupedCard(page);
        appCard.addView(settingsNavRow("🎮", 0xff0f5132, "Phòng Demo & Lái thử ESP32",
            "Lái xe trên bản đồ · Cảnh báo · Giọng nói TTS", subHolder, v -> { haptic(v); openDemoLab(true); }));
        appCard.addView(dividerLine());
        appCard.addView(settingsNavRow("⚙", 0xff28313b, "Nâng cao & Bảo trì",
            "Màu tuyến · Xe 3D · Waze Mod · Cập nhật OTA", subHolder, v -> { haptic(v); openSettingsSubPage(4); }));
        rowSubAdv = subHolder[0];
        appCard.addView(dividerLine());
        android.widget.Switch nightSwitch = styledSwitch("🌓  Giao diện tối (OLED)", darkMode, (v, on) -> {
            if (on == darkMode) return;
            options.edit().putBoolean("dark", on).apply();
            recreate();
        });
        appCard.addView(nightSwitch);

        TextView credit = text("MotoHUD · ESP32-S3 LCD147 · OpenFreeMap © OSM · WayDial (MIT)", 11, MUTED, false);
        credit.setGravity(Gravity.CENTER);
        credit.setPadding(dp(4), dp(18), dp(4), dp(8));
        page.addView(credit);

        settingsScroll = new ScrollView(this);
        settingsScroll.setFillViewport(true);
        settingsScroll.setBackgroundColor(PAGE);
        settingsScroll.addView(page);

        // =========================================================================
        // SUB-PAGE 1 — 🎨 STUDIO TÙY BIẾN ESP32-S3 REALTIME (THEO TỪNG MÀN HÌNH)
        // =========================================================================
        LinearLayout studioPage = column();
        studioPage.setPadding(dp(18), dp(14), dp(18), dp(28));
        studioPage.addView(subPageHeader("Tùy biến ESP32-S3", "Đồng bộ 2 chiều realtime · Lưu NVS", null, () -> openSettingsSubPage(0)));

        // Live 1:1 172x320 ESP32-S3 real-time screen mirror
        LinearLayout previewHero = new LinearLayout(this);
        previewHero.setGravity(Gravity.CENTER_VERTICAL);
        previewHero.setBackground(shapeBorder(CARD, borderInk(), 22));
        previewHero.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams phLp = new LinearLayout.LayoutParams(-1, -2);
        phLp.topMargin = dp(12);
        studioPreviewCard = new HudPreviewCard(this);
        previewHero.addView(studioPreviewCard, new LinearLayout.LayoutParams(dp(102), dp(190)));
        LinearLayout prevInfo = column();
        prevInfo.setPadding(dp(14), 0, 0, 0);
        studioLiveBadge = text("● Đang hiển thị: Bản đồ", 11, GOOD, true);
        studioLiveBadge.setBackground(shapeBorder(tintOf(GOOD, 26), tintOf(GOOD, 90), 16));
        studioLiveBadge.setPadding(dp(10), dp(4), dp(10), dp(4));
        prevInfo.addView(studioLiveBadge, new LinearLayout.LayoutParams(-2, -2));
        TextView prevTitle = text("Gương màn hình ESP32", 16, INK, true);
        LinearLayout.LayoutParams ptLp = new LinearLayout.LayoutParams(-1, -2);
        ptLp.topMargin = dp(8);
        prevInfo.addView(prevTitle, ptLp);
        studioScreenHint = text("Vuốt trên ESP32 hoặc chọn màn hình bên dưới để đồng bộ trực tiếp. Mọi tùy chỉnh hiển thị ngay lập tức.", 12, MUTED, false);
        LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(-1, -2);
        psLp.topMargin = dp(4);
        prevInfo.addView(studioScreenHint, psLp);
        previewHero.addView(prevInfo, new LinearLayout.LayoutParams(0, -2, 1));
        studioPage.addView(previewHero, phLp);

        // 6-Screen Live Selector Grid (mirrors & switches ESP32-S3 views 0..5)
        addSectionTitle(studioPage, "CHỌN MÀN HÌNH ESP32-S3 (6 CHẾ ĐỘ)");
        LinearLayout screenCard = groupedCard(studioPage);
        String[] screenLabels = {"🗺 Bản đồ", "↱ Chỉ dẫn", "🏍 Xe 3D", "🕒 Đồng hồ", "☀ Thời tiết", "🎵 Nhạc"};
        LinearLayout scRow = null;
        for (int i = 0; i < 6; i++) {
            if (i % 3 == 0) {
                scRow = new LinearLayout(this);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) rlp.topMargin = dp(8);
                screenCard.addView(scRow, rlp);
            }
            final int sIdx = i;
            Button b = button(screenLabels[i], false, v -> {
                haptic(v);
                if (service != null) {
                    service.bluetooth.chooseView(sIdx);
                    changed();
                }
            });
            b.setTextSize(12); b.setSingleLine(); b.setMinHeight(0); b.setPadding(dp(4), 0, dp(4), 0);
            customScreenBtns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
            if (i % 3 != 0) lp.leftMargin = dp(6);
            scRow.addView(b, lp);
        }

        // Global 6-Theme OLED Palette (applies live to whichever screen is active)
        addSectionTitle(studioPage, "BẢNG MÀU CHỦ ĐỀ (ÁP DỤNG TOÀN HỆ THỐNG)");
        LinearLayout studio = groupedCard(studioPage);
        String[] themeLabels = {"Lucian", "Cyber", "Ducati", "Porsche", "Emerald", "Ghost"};
        int[] themeColors = {0xffd7fa68, 0xff00f0ff, 0xffff3b3b, 0xffffa62b, 0xff22c58b, 0xff4ade80};
        LinearLayout thRow = null;
        for (int i = 0; i < 6; i++) {
            if (i % 3 == 0) {
                thRow = new LinearLayout(this);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) rlp.topMargin = dp(8);
                studio.addView(thRow, rlp);
            }
            final int tIdx = i;
            Button b = button("● " + themeLabels[i], false, v -> {
                haptic(v);
                if (service != null) {
                    service.bluetooth.setHudTheme(tIdx);
                    service.bluetooth.chooseView(service.bluetooth.activeHudView());
                    changed();
                }
            });
            b.setTextSize(12); b.setSingleLine(); b.setMinHeight(0); b.setPadding(dp(4), 0, dp(4), 0);
            b.setTextColor(themeColors[i]);
            customThemeBtns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
            if (i % 3 != 0) lp.leftMargin = dp(6);
            thRow.addView(b, lp);
        }

        // Dynamic section heading for the currently selected ESP32 screen
        studioScreenTitle = text("CÀI ĐẶT MÀN HÌNH: BẢN ĐỒ", 11, MUTED, true);
        studioScreenTitle.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(-1, -2);
        stLp.topMargin = dp(18); stLp.bottomMargin = dp(6); stLp.leftMargin = dp(4);
        studioPage.addView(studioScreenTitle, stLp);

        // Card A — Driving screens (0=Map, 1=Turn, 2=Bike)
        secDriveCard = groupedCard(studioPage);
        secDriveCard.addView(text("Kiểu thanh tốc độ khi lái", 13, MUTED, false));
        String[] gauLabels = {"16 vạch Sport", "Thanh Neon", "Tối giản"};
        LinearLayout gauRow = new LinearLayout(this);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
        glp.topMargin = dp(8);
        for (int i = 0; i < 3; i++) {
            final int gIdx = i;
            Button b = button(gauLabels[i], false, v -> {
                haptic(v);
                if (service != null) {
                    service.bluetooth.setHudGaugeStyle(gIdx);
                    service.bluetooth.chooseView(service.bluetooth.activeHudView());
                    changed();
                }
            });
            b.setTextSize(12); b.setSingleLine(); b.setMinHeight(0); b.setPadding(dp(2), 0, dp(2), 0);
            customGaugeBtns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1);
            if (i > 0) lp.leftMargin = dp(6);
            gauRow.addView(b, lp);
        }
        secDriveCard.addView(gauRow, glp);

        secDriveCard.addView(dividerLine());
        secDriveCard.addView(text("Cảnh báo trần tốc độ cá nhân (km/h)", 13, MUTED, false));
        int[] warnVals = {0, 50, 60, 70, 80, 100};
        LinearLayout warnRow = new LinearLayout(this);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2);
        wlp.topMargin = dp(8);
        for (int i = 0; i < 6; i++) {
            final int wVal = warnVals[i];
            Button b = button(wVal == 0 ? "Tắt" : String.valueOf(wVal), false, v -> {
                haptic(v);
                if (service != null) {
                    service.bluetooth.setHudSpeedWarnKmh(wVal);
                    service.bluetooth.chooseView(service.bluetooth.activeHudView());
                    changed();
                }
            });
            b.setTextSize(12); b.setSingleLine(); b.setMinHeight(0); b.setPadding(0, 0, 0, 0);
            customWarnBtns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1);
            if (i > 0) lp.leftMargin = dp(4);
            warnRow.addView(b, lp);
        }
        secDriveCard.addView(warnRow, wlp);
        secDriveCard.addView(dividerLine());
        customMphSwitch = styledSwitch("Hiển thị đơn vị dặm/giờ (mph)", false, (v, on) -> {
            if (!updatingSwitches && service != null && service.bluetooth.hudUnitMph() != on) {
                service.bluetooth.setHudUnitMph(on);
                service.bluetooth.chooseView(service.bluetooth.activeHudView());
                changed();
            }
        });
        secDriveCard.addView(customMphSwitch);
        secDriveCard.addView(dividerLine());
        customPulseSwitch = styledSwitch("Nháy viền đỏ khi vượt tốc độ", true, (v, on) -> {
            if (!updatingSwitches && service != null && service.bluetooth.hudOverspeedPulse() != on) {
                service.bluetooth.setHudOverspeedPulse(on);
                service.bluetooth.chooseView(service.bluetooth.activeHudView());
                changed();
            }
        });
        secDriveCard.addView(customPulseSwitch);
        secDriveCard.addView(dividerLine());
        customClockBarSwitch = styledSwitch("Hiện giờ & pin trên thanh HUD", true, (v, on) -> {
            if (!updatingSwitches && service != null && service.bluetooth.hudShowClockBar() != on) {
                service.bluetooth.setHudShowClockBar(on);
                service.bluetooth.chooseView(service.bluetooth.activeHudView());
                changed();
            }
        });
        secDriveCard.addView(customClockBarSwitch);

        // Card B — 3D Vehicle screen (2=Bike)
        secVehCard = groupedCard(studioPage);
        secVehCard.addView(text("Mô hình phương tiện trên màn hình Xe 3D", 13, MUTED, false));
        String[] vehLabels = {"🏍 Xe máy", "🚗 Ô tô", "🚕 Taxi"};
        LinearLayout vehRow = new LinearLayout(this);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, -2);
        vlp.topMargin = dp(8);
        for (int i = 0; i < 3; i++) {
            final int vIdx = i;
            Button b = button(vehLabels[i], false, v -> {
                haptic(v);
                if (service != null) {
                    service.bluetooth.chooseVehicle(vIdx);
                    service.bluetooth.chooseView(2);
                    changed();
                }
            });
            b.setTextSize(12); b.setSingleLine(); b.setMinHeight(0); b.setPadding(dp(2), 0, dp(2), 0);
            customVehBtns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
            if (i > 0) lp.leftMargin = dp(6);
            vehRow.addView(b, lp);
        }
        secVehCard.addView(vehRow, vlp);

        // Card C — Clock screen (3=Clock)
        secClockCard = groupedCard(studioPage);
        secClockCard.addView(text("4 Mặt đồng hồ dọc 1:1 (hiển thị ngay trên ESP32)", 13, MUTED, false));
        String[] clkLabels = {"Số lớn", "Tua máy", "Tối giản", "Thể thao"};
        LinearLayout clkRow = new LinearLayout(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = dp(8);
        for (int i = 0; i < 4; i++) {
            final int cIdx = i;
            Button b = button(clkLabels[i], false, v -> {
                haptic(v);
                if (service != null) {
                    service.bluetooth.setHudClockStyle(cIdx);
                    service.bluetooth.chooseDial(0);
                    service.bluetooth.chooseView(3);
                    changed();
                }
            });
            b.setTextSize(11); b.setSingleLine(); b.setMinHeight(0); b.setPadding(dp(2), 0, dp(2), 0);
            customClockBtns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1);
            if (i > 0) lp.leftMargin = dp(5);
            clkRow.addView(b, lp);
        }
        secClockCard.addView(clkRow, clp);
        secClockCard.addView(dividerLine());
        customTagBtn = button("🏷 Biển tên Rider: Chưa đặt (chạm để sửa)", false, v -> {
            haptic(v);
            editRiderTagDialog();
        });
        customTagBtn.setTextSize(13); customTagBtn.setMinHeight(dp(44));
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(-1, dp(44));
        tagLp.topMargin = dp(4);
        secClockCard.addView(customTagBtn, tagLp);

        // Card D — Weather screen (4=Weather)
        secWeatherCard = groupedCard(studioPage);
        secWeatherCard.addView(text("Màn hình Thời tiết đồng bộ từ Open-Meteo lên ESP32-S3.", 13, MUTED, false));
        LinearLayout wBtnRow = new LinearLayout(this);
        LinearLayout.LayoutParams wbrLp = new LinearLayout.LayoutParams(-1, -2);
        wbrLp.topMargin = dp(10);
        Button stWeatherPush = button("Cập nhật & hiện lên HUD", true, v -> {
            haptic(v);
            if (service != null) {
                service.refreshWeather();
                service.bluetooth.chooseView(4);
                changed();
            }
        });
        stWeatherPush.setTextSize(12); stWeatherPush.setMinHeight(dp(42));
        Button stWeatherPick = button("Chọn nơi", false, v -> {
            haptic(v);
            weatherSearch = true; originSearch = false; searchDialog();
        });
        stWeatherPick.setTextSize(12); stWeatherPick.setMinHeight(dp(42));
        wBtnRow.addView(stWeatherPush, new LinearLayout.LayoutParams(0, dp(42), 1.4f));
        LinearLayout.LayoutParams wpLp = new LinearLayout.LayoutParams(0, dp(42), 0.9f);
        wpLp.leftMargin = dp(8);
        wBtnRow.addView(stWeatherPick, wpLp);
        secWeatherCard.addView(wBtnRow, wbrLp);

        // Card E — Music screen (5=Music)
        secMusicCard = groupedCard(studioPage);
        secMusicCard.addView(text("Màn hình Nhạc hiển thị tên bài hát & điều khiển phát/dừng ngay trên ESP32.", 13, MUTED, false));
        LinearLayout mBtnRow = new LinearLayout(this);
        LinearLayout.LayoutParams mbrLp = new LinearLayout.LayoutParams(-1, -2);
        mbrLp.topMargin = dp(10);
        Button stMusicPush = button("Hiện màn Nhạc lên HUD", true, v -> {
            haptic(v);
            utility(5);
            changed();
        });
        stMusicPush.setTextSize(12); stMusicPush.setMinHeight(dp(42));
        Button stMusicUtil = button("Quyền & Điều khiển", false, v -> {
            haptic(v);
            openSettingsSubPage(3);
        });
        stMusicUtil.setTextSize(12); stMusicUtil.setMinHeight(dp(42));
        mBtnRow.addView(stMusicPush, new LinearLayout.LayoutParams(0, dp(42), 1.2f));
        LinearLayout.LayoutParams mpLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        mpLp.leftMargin = dp(8);
        mBtnRow.addView(stMusicUtil, mpLp);
        secMusicCard.addView(mBtnRow, mbrLp);

        studioScroll = new ScrollView(this);
        studioScroll.setFillViewport(true);
        studioScroll.setBackgroundColor(PAGE);
        studioScroll.addView(studioPage);
        show(studioScroll, false);

        // =========================================================================
        // SUB-PAGE 2 — 🖼 THƯ VIỆN ẢNH & THẺ NHỚ SD ESP32-S3 (OVER BLE!)
        // =========================================================================
        LinearLayout sdPage = column();
        sdPage.setPadding(dp(18), dp(14), dp(18), dp(28));
        TextView[] sdBadgeHolder = new TextView[1];
        sdPage.addView(subPageHeader("Thẻ nhớ ESP32-S3", "Xem & tải ảnh chụp màn hình qua BLE", sdBadgeHolder, () -> openSettingsSubPage(0)));
        sdHeaderBadge = sdBadgeHolder[0];

        // SD Hero Stats Card
        LinearLayout sdHero = column();
        sdHero.setBackground(shapeBorder(0xff0b3d37, GOOD, 22));
        sdHero.setElevation(dp(6));
        sdHero.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(-1, -2);
        shLp.topMargin = dp(12);
        sdCardSummary = text("Kết nối ESP32-S3 để đọc thẻ nhớ SD", 15, Color.WHITE, true);
        sdHero.addView(sdCardSummary);
        sdCardMetrics = text("Ảnh chụp lưu tại /sdcard/motohud/shots/ · Nén zlib truyền nhanh qua BLE", 12, 0xffcbece4, false);
        LinearLayout.LayoutParams smLp = new LinearLayout.LayoutParams(-1, -2);
        smLp.topMargin = dp(4);
        sdHero.addView(sdCardMetrics, smLp);

        LinearLayout sdBtnRow = new LinearLayout(this);
        LinearLayout.LayoutParams sbrLp = new LinearLayout.LayoutParams(-1, -2);
        sbrLp.topMargin = dp(12);
        sdCaptureBtn = button("📸  Chụp màn ESP32", false, v -> {
            haptic(v);
            if (service == null || !service.bluetooth.captureEspScreenshot()) {
                android.widget.Toast.makeText(this, "Kết nối ESP32-S3 trước để chụp ảnh", android.widget.Toast.LENGTH_SHORT).show();
            }
        });
        sdCaptureBtn.setBackground(shape(Color.WHITE, 18));
        sdCaptureBtn.setTextColor(0xff0b3e37);
        sdCaptureBtn.setTypeface(Typeface.DEFAULT_BOLD);
        sdCaptureBtn.setTextSize(13); sdCaptureBtn.setMinHeight(0);
        sdRefreshBtn = button("↻  Làm mới", false, v -> {
            haptic(v);
            if (service == null || !service.bluetooth.requestSdList()) {
                android.widget.Toast.makeText(this, "Kết nối ESP32-S3 trước để đọc thẻ SD", android.widget.Toast.LENGTH_SHORT).show();
            }
        });
        sdRefreshBtn.setBackground(shape(HERO_DARK, 18));
        sdRefreshBtn.setTextColor(0xff8be8ce);
        sdRefreshBtn.setTypeface(Typeface.DEFAULT_BOLD);
        sdRefreshBtn.setTextSize(13); sdRefreshBtn.setMinHeight(0);
        sdBtnRow.addView(sdCaptureBtn, new LinearLayout.LayoutParams(0, dp(42), 1.3f));
        LinearLayout.LayoutParams srBtnLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        srBtnLp.leftMargin = dp(8);
        sdBtnRow.addView(sdRefreshBtn, srBtnLp);
        sdHero.addView(sdBtnRow, sbrLp);
        sdPage.addView(sdHero, shLp);

        // Live Transfer Progress Card
        sdTransferCard = groupedCard(sdPage);
        sdTransferText = text("Đang tải ảnh…", 13, GOOD, true);
        sdTransferCard.addView(sdTransferText);
        sdTransferBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        sdTransferBar.setMax(100);
        sdTransferBar.setProgressTintList(ColorStateList.valueOf(GOOD));
        LinearLayout.LayoutParams stbLp2 = new LinearLayout.LayoutParams(-1, dp(12));
        stbLp2.topMargin = dp(8);
        sdTransferCard.addView(sdTransferBar, stbLp2);
        show(sdTransferCard, false);

        addSectionTitle(sdPage, "ẢNH CHỤP MÀN HÌNH (/motohud/shots)");
        sdEmptyText = text("Chưa có ảnh chụp nào.\nBấm \"📸 Chụp màn ESP32\" phía trên hoặc vuốt xuống → \"Chụp SD\" ngay trên màn hình ESP32.", 13, MUTED, false);
        sdEmptyText.setPadding(dp(4), dp(8), dp(4), dp(12));
        sdPage.addView(sdEmptyText);

        sdShotsGrid = column();
        sdPage.addView(sdShotsGrid, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout sdTip = groupedCard(sdPage);
        sdTip.addView(text("💡 Mẹo khai thác thẻ nhớ MicroSD", 14, INK, true));
        TextView tipBody = text("• /motohud/shots/ — Ảnh chụp màn hình HUD (chạm ảnh ở trên để xem rõ & lưu về Thư viện ảnh ĐT).\n• /motohud/faces/ — Chép ảnh .bmp 24-bit (172×320) để đổi ảnh nền mặt đồng hồ.\n• /motohud/trips/ — Hộp đen hành trình CSV tự động lưu từng chuyến đi thật.", 12, MUTED, false);
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(-1, -2);
        tbLp.topMargin = dp(6);
        sdTip.addView(tipBody, tbLp);

        sdGalleryScroll = new ScrollView(this);
        sdGalleryScroll.setFillViewport(true);
        sdGalleryScroll.setBackgroundColor(PAGE);
        sdGalleryScroll.addView(sdPage);
        show(sdGalleryScroll, false);

        // =========================================================================
        // SUB-PAGE 3 — 🕒 MẶT ĐỒNG HỒ, THỜI TIẾT & NHẠC
        // =========================================================================
        LinearLayout utilPage = column();
        utilPage.setPadding(dp(18), dp(14), dp(18), dp(28));
        utilPage.addView(subPageHeader("Tiện ích HUD", "Đồng hồ, Dự báo thời tiết & Nhạc", null, () -> openSettingsSubPage(0)));

        LinearLayout faces = groupedCard(utilPage);
        add(faces, text("Mặt đồng hồ & Đồng bộ giờ", 16, INK, true));
        clockDetail = add(faces, text("Đồng bộ khi kết nối", 13, MUTED, false));
        LinearLayout clockBtns = add(faces, new LinearLayout(this));
        Button syncClockBtn = button("Đồng bộ giờ", true, v -> setHudTime(0));
        syncClockBtn.setMinHeight(dp(44)); syncClockBtn.setTextSize(14);
        Button manualClockBtn = button("Đặt thủ công", false, v -> {
            java.util.Calendar now = java.util.Calendar.getInstance();
            new android.app.TimePickerDialog(this, (picker, h, m) -> {
                java.util.Calendar time = java.util.Calendar.getInstance();
                long base = time.getTimeInMillis();
                time.set(java.util.Calendar.HOUR_OF_DAY, h);
                time.set(java.util.Calendar.MINUTE, m);
                time.set(java.util.Calendar.SECOND, 0);
                time.set(java.util.Calendar.MILLISECOND, 0);
                setHudTime(time.getTimeInMillis() - base);
            }, now.get(java.util.Calendar.HOUR_OF_DAY), now.get(java.util.Calendar.MINUTE), true).show();
        });
        manualClockBtn.setMinHeight(dp(44)); manualClockBtn.setTextSize(14);
        clockBtns.addView(syncClockBtn, new LinearLayout.LayoutParams(0, dp(44), 1));
        LinearLayout.LayoutParams mcLp = new LinearLayout.LayoutParams(0, dp(44), 1);
        mcLp.leftMargin = dp(8);
        clockBtns.addView(manualClockBtn, mcLp);
        dialDetail = add(faces, text("", 13, MUTED, false));
        String[] styles = {"Số lớn", "Kim cổ điển", "Vòng màu", "Ảnh của tôi"};
        LinearLayout row = null;
        for (int i = 0; i < styles.length; i++) {
            if (i % 2 == 0) row = add(faces, new LinearLayout(this));
            row.addView(dials[i] = dial(styles[i], i), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            ((LinearLayout.LayoutParams) dials[i].getLayoutParams()).leftMargin = i % 2 == 0 ? 0 : dp(10);
        }
        add(faces, button("Chọn ảnh làm mặt đồng hồ", false, v -> choosePicture()));

        LinearLayout forecastCard = groupedCard(utilPage);
        add(forecastCard, text("Thời tiết", 16, INK, true));
        forecast = add(forecastCard, text("Chờ dữ liệu", 15, INK, true));
        weatherLink = add(forecastCard, text("", 12, MUTED, false));
        LinearLayout area = add(forecastCard, new LinearLayout(this));
        Button wGps = button("Vị trí GPS", false, v -> { if (service != null) service.weatherFor(null); });
        Button wPick = button("Chọn nơi", false, v -> { weatherSearch = true; originSearch = false; searchDialog(); });
        wGps.setMinHeight(dp(42)); wGps.setTextSize(13);
        wPick.setMinHeight(dp(42)); wPick.setTextSize(13);
        area.addView(wGps, new LinearLayout.LayoutParams(0, dp(42), 1));
        LinearLayout.LayoutParams wpLp = new LinearLayout.LayoutParams(0, dp(42), 1); wpLp.leftMargin = dp(8);
        area.addView(wPick, wpLp);
        LinearLayout weatherActions = add(forecastCard, new LinearLayout(this));
        Button wRef = button("Làm mới", false, v -> { if (service != null) service.refreshWeather(); });
        wRef.setMinHeight(dp(42)); wRef.setTextSize(13);
        weatherHud = button("Lên HUD", true, v -> utility(4));
        weatherHud.setMinHeight(dp(42)); weatherHud.setTextSize(13);
        weatherActions.addView(wRef, new LinearLayout.LayoutParams(0, dp(42), 1));
        LinearLayout.LayoutParams whLp = new LinearLayout.LayoutParams(0, dp(42), 1); whLp.leftMargin = dp(8);
        weatherActions.addView(weatherHud, whLp);

        musicCard = groupedCard(utilPage);
        add(musicCard, text("Nhạc trên điện thoại", 16, INK, true));
        nowPlaying = add(musicCard, text("", 15, INK, true));
        nowPlaying.setMaxLines(2);
        playerHint = add(musicCard, text("", 12, MUTED, false));
        permissionMusic = add(musicCard, button("Cấp quyền thông báo", true, v -> allowMusic()));
        LinearLayout playback = add(musicCard, new LinearLayout(this));
        String[] labels = {"Trước", "Phát", "Sau", "− Âm lượng", "+ Âm lượng"};
        for (int k = 0; k < labels.length; k++) {
            if (k == 3) playback = add(musicCard, new LinearLayout(this));
            final int command = k + 1;
            Button key = button(labels[k], false, v -> {
                if (service != null) { service.extras.music.tap(command); changed(); }
            });
            key.setPadding(dp(2), 0, dp(2), 0); key.setTextSize(13); key.setMinHeight(dp(44));
            LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, dp(44), 1);
            if (k != 0 && k != 3) klp.leftMargin = dp(6);
            playback.addView(key, klp);
            playerKeys[k] = key;
        }
        musicHud = add(musicCard, button("Hiện nhạc trên HUD", true, v -> utility(5)));
        musicHud.setMinHeight(dp(44)); musicHud.setTextSize(14);

        utilitiesScroll = new ScrollView(this);
        utilitiesScroll.setFillViewport(true);
        utilitiesScroll.setBackgroundColor(PAGE);
        utilitiesScroll.addView(utilPage);
        show(utilitiesScroll, false);

        // =========================================================================
        // SUB-PAGE 4 — ⚙ NÂNG CAO & BẢO TRÌ
        // =========================================================================
        LinearLayout advPage = column();
        advPage.setPadding(dp(18), dp(14), dp(18), dp(28));
        advPage.addView(subPageHeader("Nâng cao & Bảo trì", "Màu bản đồ, Xe 3D, Waze & Firmware OTA", null, () -> openSettingsSubPage(0)));

        LinearLayout style = groupedCard(advPage);
        add(style, text("Màu tuyến trên bản đồ", 16, INK, true));
        LinearLayout palette = add(style, new LinearLayout(this));
        String[] colorNames = {"Ngọc", "Lam", "Tím", "Gạch"};
        for (int i = 0; i < COLORS.length; i++) {
            int index = i;
            Button swatch = colors[i] = button(colorNames[i], true, v -> {
                haptic(v);
                ACCENT = COLORS[index];
                getSharedPreferences("appearance", MODE_PRIVATE).edit().putInt("accent", ACCENT).apply();
                applyPalette();
            });
            swatch.setTextSize(13); swatch.setPadding(0, 0, 0, 0); swatch.setMinHeight(dp(44));
            LinearLayout.LayoutParams sw = new LinearLayout.LayoutParams(0, dp(44), 1);
            if (i > 0) sw.leftMargin = dp(6);
            palette.addView(swatch, sw);
        }
        LinearLayout vehicle = groupedCard(advPage);
        add(vehicle, text("Loại xe 3D trên HUD", 16, INK, true));
        LinearLayout choices = add(vehicle, new LinearLayout(this));
        String[] names = {"Xe máy", "Ô tô", "Taxi"};
        for (int i = 0; i < names.length; i++) {
            int choice = i;
            vehicles[i] = button(names[i], false, v -> { haptic(v); if (service != null) service.bluetooth.chooseVehicle(choice); });
            vehicles[i].setMinHeight(dp(44)); vehicles[i].setTextSize(14);
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(0, dp(44), 1);
            if (i > 0) place.leftMargin = dp(8);
            choices.addView(vehicles[i], place);
        }
        LinearLayout otaCard = groupedCard(advPage);
        add(otaCard, text("Kết nối BLE & Firmware OTA", 16, INK, true));
        basicBle = add(otaCard, button("BLE cơ bản: Tắt", false, v -> {
            if (service != null) service.bluetooth.setBasicMode(!service.bluetooth.basicMode());
        }));
        basicBle.setMinHeight(dp(44)); basicBle.setTextSize(14);
        update = add(otaCard, button("Cập nhật firmware (.mnav)", false, v -> chooseFirmware()));
        update.setMinHeight(dp(44)); update.setTextSize(14);
        LinearLayout source = groupedCard(advPage);
        add(source, text("Waze Data API", 16, INK, true));
        wazeDetail = add(source, text("Chưa cấp quyền Waze Data API.", 13, MUTED, false));
        wazeConnect = add(source, button("Kết nối Waze Mod", true, v -> {
            if (service != null) service.waze.choose(this);
        }));
        wazeDisconnect = add(source, button("Ngắt liên kết Waze", false, v -> {
            if (service != null) { service.waze.disable(); changed(); }
        }));
        show(wazeDisconnect, false);
        show(source, Build.VERSION.SDK_INT >= 29);

        TextView advCredit = text("Bản đồ: OpenFreeMap © OpenMapTiles · Dữ liệu © OpenStreetMap · Thời tiết: Open-Meteo.com\nMotoHUD · dựa trên WayDial (MIT).", 11, MUTED, false);
        advCredit.setPadding(dp(4), dp(18), dp(4), dp(8));
        advPage.addView(advCredit);

        advancedScroll = new ScrollView(this);
        advancedScroll.setFillViewport(true);
        advancedScroll.setBackgroundColor(PAGE);
        advancedScroll.addView(advPage);
        show(advancedScroll, false);

        // Build Demo Lab sub-screen (opened from Settings -> Phòng Demo & Lái thử)
        buildDemoLab();
        show(demoScroll, false);

        // Assemble 3-screen FrameLayout + Smooth Settings Sub-Pages + Demo Lab overlay + clean 3-tab bottom bar
        FrameLayout content = new FrameLayout(this);
        content.addView(homeTabRoot, new FrameLayout.LayoutParams(-1, -1));
        content.addView(home, new FrameLayout.LayoutParams(-1, -1));
        content.addView(settingsScroll, new FrameLayout.LayoutParams(-1, -1));
        content.addView(studioScroll, new FrameLayout.LayoutParams(-1, -1));
        content.addView(sdGalleryScroll, new FrameLayout.LayoutParams(-1, -1));
        content.addView(utilitiesScroll, new FrameLayout.LayoutParams(-1, -1));
        content.addView(advancedScroll, new FrameLayout.LayoutParams(-1, -1));
        content.addView(demoScroll, new FrameLayout.LayoutParams(-1, -1));
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        buildBottomNav();
        root.addView(bottomNav, new LinearLayout.LayoutParams(-1, dp(64)));

        // Legacy fields unused visually
        tabs = new LinearLayout(this);
        mapTab = button("Bản đồ", true, v -> selectTab(1));
        deviceTab = button("Cài đặt", false, v -> selectTab(2));

        setContentView(root);
        selectTab(0);
        applyPalette();
        bound = bindService(new Intent(this, NavigationService.class), link, Context.BIND_AUTO_CREATE);
    }

    private void buildHomeDashboard(android.content.SharedPreferences appearancePrefs) {
        LinearLayout col = column();
        col.setPadding(dp(18), dp(14), dp(18), dp(84));

        // 1. Brand Header: lucianLabs lime mark (#d7fa68 tile by day, lime mark at night) + "MotoHUD" + GPS pill
        LinearLayout topBar = new LinearLayout(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        TextView logo = text("↱", 20, darkMode ? 0xffd7fa68 : 0xff20231f, true);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(darkMode ? shapeBorder(0xff1a202e, 0xffd7fa68, 10) : shape(0xffd7fa68, 10));
        topBar.addView(logo, new LinearLayout.LayoutParams(dp(36), dp(36)));

        LinearLayout titleWrap = new LinearLayout(this);
        titleWrap.setGravity(Gravity.CENTER_VERTICAL);
        titleWrap.setPadding(dp(10), 0, 0, 0);
        titleWrap.addView(text("Moto", 23, INK, true));
        titleWrap.addView(text("HUD", 23, GOOD, true));
        topBar.addView(titleWrap, new LinearLayout.LayoutParams(0, -2, 1));

        homeGpsBadge = text("○ GPS", 12, MUTED, true);
        homeGpsBadge.setBackground(shapeBorder(CARD, borderInk(), 14));
        homeGpsBadge.setPadding(dp(10), dp(5), dp(10), dp(5));
        homeGpsBadge.setOnClickListener(v -> selectTab(1));
        topBar.addView(homeGpsBadge, new LinearLayout.LayoutParams(-2, -2));
        col.addView(topBar, new LinearLayout.LayoutParams(-1, -2));

        // 2. Search Pill with inline Motorcycle / Car switcher
        LinearLayout searchPill = new LinearLayout(this);
        searchPill.setGravity(Gravity.CENTER_VERTICAL);
        searchPill.setBackground(shapeBorder(CARD, borderInk(), 28));
        searchPill.setPadding(dp(16), dp(6), dp(6), dp(6));
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(-1, dp(56));
        spLp.topMargin = dp(16);

        TextView searchIcon = text("⌕", 22, GOOD, true);
        searchPill.addView(searchIcon, new LinearLayout.LayoutParams(-2, -2));
        TextView searchPlaceholder = text("Bạn muốn đi đâu?", 15, MUTED, false);
        searchPlaceholder.setPadding(dp(10), 0, dp(8), 0);
        searchPlaceholder.setOnClickListener(v -> { weatherSearch = false; originSearch = false; searchDialog(); });
        searchIcon.setOnClickListener(v -> { weatherSearch = false; originSearch = false; searchDialog(); });
        searchPill.addView(searchPlaceholder, new LinearLayout.LayoutParams(0, -1, 1));
        searchPlaceholder.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout modeSeg = new LinearLayout(this);
        modeSeg.setGravity(Gravity.CENTER_VERTICAL);
        modeSeg.setBackground(shape(darkMode ? 0xff0d0f12 : SOFT, 22));
        modeSeg.setPadding(dp(3), dp(3), dp(3), dp(3));
        homeMotoBtn = button("🏍", false, v -> { if (service != null) service.setMotorcycleMode(true); });
        homeCarBtn = button("🚗", false, v -> { if (service != null) service.setMotorcycleMode(false); });
        for (Button b : new Button[]{homeMotoBtn, homeCarBtn}) {
            b.setTextSize(15); b.setPadding(0, 0, 0, 0); b.setMinHeight(0);
            modeSeg.addView(b, new LinearLayout.LayoutParams(dp(40), dp(38)));
        }
        searchPill.addView(modeSeg, new LinearLayout.LayoutParams(-2, -2));
        col.addView(searchPill, spLp);

        // 2.5. Instant 1-tap Saved Shortcuts (Nhà & Công ty; long-press to edit!)
        LinearLayout savedRow = new LinearLayout(this);
        savedRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(-1, -2);
        srLp.topMargin = dp(10);
        quickHomeBtn = button("🏠 Lưu Nhà", false, v -> {
            haptic(v);
            DriveApi.Destination h = savedPlace("home");
            if (h != null) choosePin(h);
            else openSavedPlaceMenu("home", "Nhà");
        });
        quickHomeBtn.setOnLongClickListener(v -> { haptic(v); openSavedPlaceMenu("home", "Nhà"); return true; });
        quickWorkBtn = button("💼 Lưu Công ty", false, v -> {
            haptic(v);
            DriveApi.Destination w = savedPlace("work");
            if (w != null) choosePin(w);
            else openSavedPlaceMenu("work", "Công ty");
        });
        quickWorkBtn.setOnLongClickListener(v -> { haptic(v); openSavedPlaceMenu("work", "Công ty"); return true; });
        for (int i = 0; i < 2; i++) {
            Button b = i == 0 ? quickHomeBtn : quickWorkBtn;
            b.setBackground(shapeBorder(CARD, borderInk(), 16));
            b.setTextSize(13); b.setSingleLine(); b.setMinHeight(0);
            b.setPadding(dp(10), 0, dp(10), 0);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(40), 1);
            if (i == 1) blp.leftMargin = dp(8);
            savedRow.addView(b, blp);
        }
        col.addView(savedRow, srLp);
        refreshSavedShortcuts();

        // 3. Deep Emerald Hero Card (Miniature ESP32-S3 Bezel + Quick Controls + Resume Strip)
        LinearLayout heroCard = column();
        heroCard.setBackground(shape(HERO, 24));
        heroCard.setElevation(dp(8));
        heroCard.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams hcLp = new LinearLayout.LayoutParams(-1, -2);
        hcLp.topMargin = dp(16);

        LinearLayout heroTop = new LinearLayout(this);
        heroTop.setGravity(Gravity.CENTER_VERTICAL);

        homePreviewCard = new HudPreviewCard(this);
        homePreviewCard.setOnClickListener(v -> selectTab(1));
        heroTop.addView(homePreviewCard, new LinearLayout.LayoutParams(dp(98), dp(168)));

        LinearLayout heroRight = column();
        heroRight.setPadding(dp(14), 0, 0, 0);

        LinearLayout devHead = new LinearLayout(this);
        devHead.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout devText = column();
        heroDeviceTitle = text("ESP32-S3 HUD", 17, Color.WHITE, true);
        heroDeviceStatus = text("Chưa kết nối", 12, 0xffa8ded4, false);
        devText.addView(heroDeviceTitle);
        devText.addView(heroDeviceStatus);
        devHead.addView(devText, new LinearLayout.LayoutParams(0, -2, 1));

        heroBleSwitch = new android.widget.Switch(this);
        styleHeroSwitch(heroBleSwitch);
        heroBleSwitch.setOnCheckedChangeListener((v, on) -> {
            if (updatingSwitches || service == null) return;
            boolean ready = "ready".equals(service.screen.optString("state", "idle"));
            if (on) {
                service.bluetooth.setBasicMode(false);
                if (!ready && !service.bluetooth.busy()) {
                    if (service.bluetooth.knowsScreen()) service.bluetooth.retryNow();
                    else selectTab(2);
                }
            } else {
                service.bluetooth.setBasicMode(true);
            }
            changed();
        });
        devHead.addView(heroBleSwitch, new LinearLayout.LayoutParams(-2, -2));
        heroRight.addView(devHead, new LinearLayout.LayoutParams(-1, -2));

        heroRight.addView(heroDivider());
        heroRight.addView(heroMenuRow("👁", "Xem bản đồ", v -> selectTab(1)));
        heroRight.addView(heroDivider());
        heroRight.addView(heroMenuRow("🎮", "Demo & Lái thử", v -> openDemoLab(true)));
        heroTop.addView(heroRight, new LinearLayout.LayoutParams(0, -2, 1));
        heroCard.addView(heroTop, new LinearLayout.LayoutParams(-1, -2));

        // Bottom quick-resume strip inside hero card
        heroResumeBar = new LinearLayout(this);
        heroResumeBar.setGravity(Gravity.CENTER_VERTICAL);
        heroResumeBar.setBackground(shape(HERO_DARK, 18));
        heroResumeBar.setPadding(dp(14), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams hrLp = new LinearLayout.LayoutParams(-1, -2);
        hrLp.topMargin = dp(14);
        LinearLayout resText = column();
        heroResumeTitle = text("", 15, Color.WHITE, true);
        heroResumeTitle.setMaxLines(1);
        heroResumeTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heroResumeSub = text("", 12, 0xffb3dfd6, false);
        resText.addView(heroResumeTitle);
        resText.addView(heroResumeSub);
        heroResumeBar.addView(resText, new LinearLayout.LayoutParams(0, -2, 1));

        heroResumeGo = button("Đi tiếp", false, v -> {
            if (service == null) return;
            if (service.destination != null) { startSelected(); return; }
            loadRecent();
            if (!recent.isEmpty()) choosePin(recent.get(0));
        });
        heroResumeGo.setBackground(shape(Color.WHITE, 20));
        heroResumeGo.setTextColor(0xff0b3e37);
        heroResumeGo.setTypeface(Typeface.DEFAULT_BOLD);
        heroResumeGo.setTextSize(14);
        heroResumeGo.setMinHeight(0);
        heroResumeGo.setPadding(dp(16), 0, dp(16), 0);
        LinearLayout.LayoutParams goLp = new LinearLayout.LayoutParams(-2, dp(40));
        goLp.leftMargin = dp(8);
        heroResumeBar.addView(heroResumeGo, goLp);

        heroResumeClear = button("✕", false, v -> {
            if (service != null && service.destination != null) service.cancelDrive();
            else { resumeDismissed = true; changed(); }
        });
        heroResumeClear.setBackground(shape(0x33ffffff, 20));
        heroResumeClear.setTextColor(Color.WHITE);
        heroResumeClear.setTextSize(14);
        heroResumeClear.setMinHeight(0);
        heroResumeClear.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        clLp.leftMargin = dp(8);
        heroResumeBar.addView(heroResumeClear, clLp);
        heroCard.addView(heroResumeBar, hrLp);
        show(heroResumeBar, false);
        col.addView(heroCard, hcLp);

        // 4. "Gần đây" Header + Recent List
        LinearLayout recHead = new LinearLayout(this);
        recHead.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rhLp = new LinearLayout.LayoutParams(-1, -2);
        rhLp.topMargin = dp(22); rhLp.bottomMargin = dp(6);
        recHead.addView(text("Gần đây", 16, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView seeAll = text("Xem tất cả", 14, GOOD, true);
        seeAll.setOnClickListener(v -> { weatherSearch = false; originSearch = false; searchDialog(); });
        recHead.addView(seeAll, new LinearLayout.LayoutParams(-2, -2));
        col.addView(recHead, rhLp);

        homeRecentList = column();
        col.addView(homeRecentList, new LinearLayout.LayoutParams(-1, -2));

        homeIdleScroll = new ScrollView(this);
        homeIdleScroll.setFillViewport(true);
        homeIdleScroll.setBackgroundColor(PAGE);
        homeIdleScroll.addView(col);
    }

    private void buildActiveCockpit() {
        LinearLayout col = column();
        col.setBackgroundColor(PAGE);

        // 1. Full-width Deep Emerald Turn Header
        LinearLayout headerBox = column();
        headerBox.setBackgroundColor(HERO);
        headerBox.setPadding(dp(18), dp(20), dp(16), dp(16));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        rideTurnGlyph = text("↱", 52, Color.WHITE, true);
        rideTurnGlyph.setGravity(Gravity.CENTER);
        topRow.addView(rideTurnGlyph, new LinearLayout.LayoutParams(dp(64), -2));

        LinearLayout midCol = column();
        midCol.setPadding(dp(10), 0, dp(8), 0);
        rideDistText = text("300m", 38, Color.WHITE, true);
        rideDistText.setIncludeFontPadding(false);
        rideActionText = text("Tiếp tục đi thẳng", 14, 0xffbdeae0, false);
        rideStreetText = text("", 19, Color.WHITE, true);
        rideStreetText.setMaxLines(2);
        rideStreetText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        midCol.addView(rideDistText);
        midCol.addView(rideActionText);
        midCol.addView(rideStreetText);
        topRow.addView(midCol, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout rightBadges = column();
        rightBadges.setGravity(Gravity.CENTER_HORIZONTAL);
        rideSpeedPill = text("-- km/h", 14, Color.WHITE, true);
        rideSpeedPill.setBackground(shapeBorder(HERO_DARK, 0x55ffffff, 14));
        rideSpeedPill.setPadding(dp(10), dp(6), dp(10), dp(6));
        rideSpeedPill.setGravity(Gravity.CENTER);
        rightBadges.addView(rideSpeedPill, new LinearLayout.LayoutParams(-2, -2));

        rideVoiceBtn = button("🔊", false, v -> {
            if (service != null) service.setVoiceEnabled(!service.voiceEnabled());
        });
        rideVoiceBtn.setBackground(shape(HERO_DARK, 20));
        rideVoiceBtn.setTextColor(Color.WHITE);
        rideVoiceBtn.setTextSize(17);
        rideVoiceBtn.setPadding(0, 0, 0, 0);
        rideVoiceBtn.setMinHeight(0);
        LinearLayout.LayoutParams rvLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        rvLp.topMargin = dp(8);
        rightBadges.addView(rideVoiceBtn, rvLp);
        topRow.addView(rightBadges, new LinearLayout.LayoutParams(-2, -2));
        headerBox.addView(topRow, new LinearLayout.LayoutParams(-1, -2));
        col.addView(headerBox, new LinearLayout.LayoutParams(-1, -2));

        // 2. Darker Emerald "Sau đó" Sub-bar
        rideNextBar = new LinearLayout(this);
        rideNextBar.setBackgroundColor(HERO_DARK);
        rideNextBar.setGravity(Gravity.CENTER_VERTICAL);
        rideNextBar.setPadding(dp(20), dp(10), dp(18), dp(10));
        rideNextGlyph = text("↰", 18, Color.WHITE, true);
        rideNextBar.addView(rideNextGlyph, new LinearLayout.LayoutParams(-2, -2));
        TextView sauDo = text("  Sau đó  ", 14, 0xffa7dad0, false);
        rideNextBar.addView(sauDo, new LinearLayout.LayoutParams(-2, -2));
        rideNextStreet = text("", 15, Color.WHITE, true);
        rideNextStreet.setMaxLines(1);
        rideNextStreet.setEllipsize(android.text.TextUtils.TruncateAt.END);
        rideNextBar.addView(rideNextStreet, new LinearLayout.LayoutParams(0, -2, 1));
        show(rideNextBar, false);
        col.addView(rideNextBar, new LinearLayout.LayoutParams(-1, -2));

        // 3. Telemetry Body (Arrival Clock + Progress + Split Preview & Upcoming Steps + Action Pills)
        LinearLayout body = column();
        body.setPadding(dp(18), dp(18), dp(18), dp(20));

        LinearLayout etaRow = new LinearLayout(this);
        etaRow.setGravity(Gravity.BOTTOM);
        rideEtaClock = text("--:--", 32, GOOD, true);
        rideEtaClock.setIncludeFontPadding(false);
        etaRow.addView(rideEtaClock, new LinearLayout.LayoutParams(-2, -2));
        rideEtaSub = text("  đến nơi", 14, MUTED, false);
        etaRow.addView(rideEtaSub, new LinearLayout.LayoutParams(0, -2, 1));
        rideRemainText = text("--", 16, INK, true);
        etaRow.addView(rideRemainText, new LinearLayout.LayoutParams(-2, -2));
        body.addView(etaRow, new LinearLayout.LayoutParams(-1, -2));

        rideProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        rideProgress.setMax(1000);
        GradientDrawable track = shape(SOFT, 4);
        GradientDrawable fill = shape(GOOD, 4);
        android.graphics.drawable.ClipDrawable clip = new android.graphics.drawable.ClipDrawable(fill, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL);
        android.graphics.drawable.LayerDrawable layers = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{track, clip});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        rideProgress.setProgressDrawable(layers);
        LinearLayout.LayoutParams rpLp = new LinearLayout.LayoutParams(-1, dp(7));
        rpLp.topMargin = dp(12); rpLp.bottomMargin = dp(8);
        body.addView(rideProgress, rpLp);

        LinearLayout destRow = new LinearLayout(this);
        rideDestText = text("Đang dẫn đường", 13, MUTED, false);
        rideDestText.setMaxLines(1);
        rideDestText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        destRow.addView(rideDestText, new LinearLayout.LayoutParams(0, -2, 1));
        rideDoneText = text("", 13, MUTED, false);
        destRow.addView(rideDoneText, new LinearLayout.LayoutParams(-2, -2));
        body.addView(destRow, new LinearLayout.LayoutParams(-1, -2));

        // Split row: Left = Miniature ESP32-S3 HUD Preview; Right = "Tiếp theo" upcoming steps
        LinearLayout split = new LinearLayout(this);
        LinearLayout.LayoutParams splLp = new LinearLayout.LayoutParams(-1, -2);
        splLp.topMargin = dp(18);

        LinearLayout leftHud = column();
        leftHud.setGravity(Gravity.CENTER_HORIZONTAL);
        ridePreviewCard = new HudPreviewCard(this);
        ridePreviewCard.setOnClickListener(v -> selectTab(1));
        leftHud.addView(ridePreviewCard, new LinearLayout.LayoutParams(dp(106), dp(184)));
        rideHudCaption = text("ESP32-S3 · Chờ", 11, MUTED, false);
        rideHudCaption.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(dp(116), -2);
        capLp.topMargin = dp(8);
        leftHud.addView(rideHudCaption, capLp);
        split.addView(leftHud, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout rightSteps = column();
        rightSteps.setPadding(dp(14), dp(4), 0, 0);
        rightSteps.addView(text("Tiếp theo", 13, MUTED, true));
        rideUpcomingList = column();
        LinearLayout.LayoutParams ulLp = new LinearLayout.LayoutParams(-1, -2);
        ulLp.topMargin = dp(8);
        rightSteps.addView(rideUpcomingList, ulLp);
        split.addView(rightSteps, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(split, splLp);

        // Dual Action Pills: [🗺 Bản đồ] (Teal) + [■ Dừng] (Crimson)
        LinearLayout btnRow = new LinearLayout(this);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(-1, -2);
        brLp.topMargin = dp(22);

        rideMapBtn = button("🗺  Bản đồ", false, v -> selectTab(1));
        rideMapBtn.setBackground(shape(TEAL_BTN, 27));
        rideMapBtn.setTextColor(Color.WHITE);
        rideMapBtn.setTypeface(Typeface.DEFAULT_BOLD);
        rideMapBtn.setTextSize(16);
        rideMapBtn.setMinHeight(0);
        btnRow.addView(rideMapBtn, new LinearLayout.LayoutParams(0, dp(54), 1));

        rideStopBtn = button("■  Dừng", false, v -> {
            if (service == null) return;
            if (service.destination != null) service.cancelDrive();
            else if (service.demoActive()) service.stopDemo();
        });
        rideStopBtn.setBackground(shape(STOP_RED, 27));
        rideStopBtn.setTextColor(Color.WHITE);
        rideStopBtn.setTypeface(Typeface.DEFAULT_BOLD);
        rideStopBtn.setTextSize(16);
        rideStopBtn.setMinHeight(0);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(0, dp(54), 1);
        stLp.leftMargin = dp(12);
        btnRow.addView(rideStopBtn, stLp);
        body.addView(btnRow, brLp);

        col.addView(body, new LinearLayout.LayoutParams(-1, -2));
        homeRideScroll = new ScrollView(this);
        homeRideScroll.setFillViewport(true);
        homeRideScroll.setBackgroundColor(PAGE);
        homeRideScroll.addView(col);
    }

    private void buildBottomNav() {
        bottomNav = new LinearLayout(this);
        bottomNav.setBackgroundColor(PAGE);
        bottomNav.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable navBg = new GradientDrawable();
        navBg.setColor(PAGE);
        bottomNav.setBackground(navBg);
        bottomNav.setElevation(dp(12));

        String[] icons = {"⌂", "🗺", "⚙"};
        String[] titles = {"Trang chính", "Bản đồ", "Cài đặt"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout tab = column();
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(0, dp(6), 0, dp(6));
            tab.setBackground(rippleBorderless());
            TextView ic = text(icons[i], 20, MUTED, false);
            ic.setGravity(Gravity.CENTER);
            TextView lb = text(titles[i], 11, MUTED, true);
            lb.setGravity(Gravity.CENTER);
            tab.addView(ic);
            tab.addView(lb);
            tab.setOnClickListener(v -> {
                haptic(v);
                openDemoLab(false);
                selectTab(idx);
            });
            navTabs[i] = tab;
            navIcons[i] = ic;
            navLabels[i] = lb;
            bottomNav.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private Button holdPadButton(String label, int idleBg, int activeBg, int stroke, int textColor,
                                 java.util.function.Consumer<Boolean> onHold) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(textColor);
        b.setTextSize(17);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setStateListAnimator(null);
        b.setMinHeight(0);
        b.setPadding(0, 0, 0, 0);
        b.setBackground(shapeBorder(idleBg, stroke, 22));
        b.setElevation(dp(8));
        b.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == android.view.MotionEvent.ACTION_DOWN) {
                v.setBackground(shapeBorder(activeBg, GOOD, 22));
                v.setScaleX(0.95f); v.setScaleY(0.95f);
                onHold.accept(true);
                return true;
            }
            if (act == android.view.MotionEvent.ACTION_UP || act == android.view.MotionEvent.ACTION_CANCEL) {
                v.setBackground(shapeBorder(idleBg, stroke, 22));
                v.setScaleX(1f); v.setScaleY(1f);
                onHold.accept(false);
                return true;
            }
            return true;
        });
        return b;
    }

    private void syncSimPad() {
        if (service != null) service.setSimControls(simSteerL, simSteerR, simGas, simBrake);
    }

    private Button simToolChip(String label, boolean highlight, View.OnClickListener click) {
        Button b = button(label, highlight, click);
        b.setBackground(highlight
            ? shape(TEAL_BTN, 18)
            : shapeBorder(darkMode ? 0xee15171a : 0xf7ffffff, borderInk(), 18));
        b.setTextColor(highlight ? Color.WHITE : INK);
        b.setTextSize(12);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setSingleLine();
        b.setMinHeight(0);
        b.setPadding(dp(11), 0, dp(11), 0);
        b.setElevation(dp(5));
        return b;
    }

    private LinearLayout buildSimPad() {
        LinearLayout pad = new LinearLayout(this);
        pad.setGravity(Gravity.BOTTOM);
        pad.setPadding(dp(14), dp(8), dp(14), dp(14));
        pad.setMotionEventSplittingEnabled(true);

        // Left steering cluster: ◀ (Left) & ▶ (Right)
        LinearLayout steerRow = new LinearLayout(this);
        steerRow.setGravity(Gravity.CENTER_VERTICAL);
        steerRow.setMotionEventSplittingEnabled(true);
        Button btnLeft = holdPadButton("◀", 0xe615171a, TEAL_BTN, 0x5522c58b, Color.WHITE, down -> {
            simSteerL = down; syncSimPad();
        });
        btnLeft.setTextSize(24);
        Button btnRight = holdPadButton("▶", 0xe615171a, TEAL_BTN, 0x5522c58b, Color.WHITE, down -> {
            simSteerR = down; syncSimPad();
        });
        btnRight.setTextSize(24);
        steerRow.addView(btnLeft, new LinearLayout.LayoutParams(dp(66), dp(66)));
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(dp(66), dp(66));
        rLp.leftMargin = dp(10);
        steerRow.addView(btnRight, rLp);
        pad.addView(steerRow, new LinearLayout.LayoutParams(-2, -2));

        // Center live speed + red-ring speed limit badge + quick cruise / cancel route
        LinearLayout midCol = column();
        midCol.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout speedRow = new LinearLayout(this);
        speedRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout speedBox = column();
        speedBox.setGravity(Gravity.CENTER);
        speedBox.setBackground(shapeBorder(0xeb101418, borderInk(), 18));
        speedBox.setPadding(dp(11), dp(5), dp(11), dp(5));
        simSpeedVal = text("0", 23, GOOD, true);
        simSpeedVal.setGravity(Gravity.CENTER);
        speedBox.addView(simSpeedVal);
        TextView unit = text("km/h · chạm 45", 9, MUTED, true);
        unit.setGravity(Gravity.CENTER);
        speedBox.addView(unit);
        speedBox.setOnClickListener(v -> {
            if (service != null) service.setSimSpeedKmh(service.simSpeedKmh() >= 40 ? 0 : 45);
        });
        speedRow.addView(speedBox, new LinearLayout.LayoutParams(-2, -2));

        simLimitSign = text("50", 14, 0xff111418, true);
        simLimitSign.setGravity(Gravity.CENTER);
        GradientDrawable signBg = shape(Color.WHITE, 21);
        signBg.setStroke(dp(4), STOP_RED);
        simLimitSign.setBackground(signBg);
        simLimitSign.setOnClickListener(v -> {
            if (service != null) service.cycleSimSpeedLimit();
        });
        LinearLayout.LayoutParams slLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        slLp.leftMargin = dp(8);
        speedRow.addView(simLimitSign, slLp);
        midCol.addView(speedRow, new LinearLayout.LayoutParams(-2, -2));

        simCancelRouteBtn = button("Hủy tuyến", false, v -> {
            if (service != null) service.cancelDrive();
        });
        simCancelRouteBtn.setBackground(shapeBorder(0xeb1d2228, borderInk(), 14));
        simCancelRouteBtn.setTextColor(Color.WHITE);
        simCancelRouteBtn.setTextSize(11);
        simCancelRouteBtn.setMinHeight(0);
        simCancelRouteBtn.setPadding(dp(10), 0, dp(10), 0);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(-2, dp(30));
        crLp.topMargin = dp(6);
        show(simCancelRouteBtn, false);
        midCol.addView(simCancelRouteBtn, crLp);
        pad.addView(midCol, new LinearLayout.LayoutParams(0, -2, 1));

        // Right pedal cluster: ▲ Ga (accelerate) stacked above ▼ Phanh (brake)
        LinearLayout pedalCol = column();
        pedalCol.setMotionEventSplittingEnabled(true);
        Button btnGas = holdPadButton("▲  GA", 0xf00f6c61, 0xff22c58b, GOOD, Color.WHITE, down -> {
            simGas = down; syncSimPad();
        });
        btnGas.setTextSize(14);
        Button btnBrake = holdPadButton("▼  PHANH", 0xf0b42318, STOP_RED, 0x88ff6b6b, Color.WHITE, down -> {
            simBrake = down; syncSimPad();
        });
        btnBrake.setTextSize(12);
        pedalCol.addView(btnGas, new LinearLayout.LayoutParams(dp(84), dp(54)));
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(dp(84), dp(42));
        brLp.topMargin = dp(8);
        pedalCol.addView(btnBrake, brLp);
        pad.addView(pedalCol, new LinearLayout.LayoutParams(-2, -2));

        return pad;
    }

    private void openDemoLab(boolean open) {
        if (demoLabOpen == open) return;
        demoLabOpen = open;
        show(demoScroll, open);
        if (open) {
            demoScroll.animate().cancel();
            demoScroll.setAlpha(0f);
            demoScroll.setTranslationY(dp(14));
            demoScroll.animate().alpha(1f).translationY(0f).setDuration(175)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(2f)).start();
        }
        if (service != null) changed();
    }

    private void buildDemoLab() {
        LinearLayout col = column();
        col.setPadding(dp(18), dp(14), dp(18), dp(28));

        // 1. Sub-page Header with Back button (opened from Settings)
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Button backBtn = button("‹", false, v -> openDemoLab(false));
        backBtn.setBackground(shapeBorder(CARD, borderInk(), 21));
        backBtn.setTextSize(24);
        backBtn.setPadding(0, 0, 0, dp(2));
        backBtn.setMinHeight(0);
        top.addView(backBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout titleCol = column();
        titleCol.setPadding(dp(12), 0, dp(8), 0);
        titleCol.addView(text("Phòng Demo & Lái thử", 21, INK, true));
        titleCol.addView(text("Test toàn bộ app & màn ESP32-S3", 12, MUTED, false));
        top.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1));
        demoBleBadge = text("○ Chưa nối", 11, MUTED, true);
        demoBleBadge.setBackground(shapeBorder(CARD, borderInk(), 14));
        demoBleBadge.setPadding(dp(9), dp(5), dp(9), dp(5));
        demoBleBadge.setOnClickListener(v -> { openDemoLab(false); selectTab(2); });
        top.addView(demoBleBadge, new LinearLayout.LayoutParams(-2, -2));
        col.addView(top, new LinearLayout.LayoutParams(-1, -2));

        // 2. Featured Game Mode Card: Drive virtual motorcycle on real Map!
        LinearLayout simCard = column();
        simCard.setBackground(shapeBorder(0xff0b3d37, GOOD, 22));
        simCard.setElevation(dp(8));
        simCard.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams simCardLp = new LinearLayout.LayoutParams(-1, -2);
        simCardLp.topMargin = dp(14);
        simCard.addView(text("🎮  Lái xe trên bản đồ (như chơi game)", 16, Color.WHITE, true));
        TextView simDesc = text("Dùng phím ◀ ▶ ▲ ▼ điều khiển xe trực tiếp trên bản đồ thật để test chỉ đường, rẽ sang đường khác cho app tự vẽ lại tuyến & xem đồng bộ trên ESP32-S3.", 12, 0xffcbece4, false);
        LinearLayout.LayoutParams sdLp = new LinearLayout.LayoutParams(-1, -2);
        sdLp.topMargin = dp(6);
        simCard.addView(simDesc, sdLp);
        demoSimBtn = button("🎮  Mở bản đồ & Lái thử ngay", false, v -> {
            if (service == null) return;
            if (service.simActive()) {
                simSteerL = simSteerR = simGas = simBrake = false;
                service.stopSim();
            } else {
                service.startSim();
                openDemoLab(false);
                selectTab(1);
            }
        });
        demoSimBtn.setBackground(shape(Color.WHITE, 20));
        demoSimBtn.setTextColor(0xff0b3d37);
        demoSimBtn.setTypeface(Typeface.DEFAULT_BOLD);
        demoSimBtn.setTextSize(14);
        demoSimBtn.setMinHeight(0);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(-1, dp(46));
        sbLp.topMargin = dp(12);
        simCard.addView(demoSimBtn, sbLp);
        col.addView(simCard, simCardLp);

        // 3. Emerald Hero Auto-Demo Simulator Card
        LinearLayout hero = column();
        hero.setBackground(shape(HERO, 24));
        hero.setElevation(dp(8));
        hero.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(-1, -2);
        hLp.topMargin = dp(14);

        LinearLayout heroRow = new LinearLayout(this);
        heroRow.setGravity(Gravity.CENTER_VERTICAL);
        demoPreviewCard = new HudPreviewCard(this);
        demoPreviewCard.setOnClickListener(v -> { openDemoLab(false); selectTab(1); });
        heroRow.addView(demoPreviewCard, new LinearLayout.LayoutParams(dp(94), dp(164)));

        LinearLayout heroCtrl = column();
        heroCtrl.setPadding(dp(14), 0, 0, 0);
        demoLiveState = text("Chế độ Demo sẵn sàng", 16, Color.WHITE, true);
        demoLiveSub = text("Bấm Bắt đầu để test ESP32 không cần GPS", 12, 0xffb3dfd6, false);
        demoLiveSub.setMaxLines(2);
        heroCtrl.addView(demoLiveState);
        heroCtrl.addView(demoLiveSub);

        demoStartStopBtn = button("▶  Bắt đầu Demo", false, v -> {
            if (service == null) return;
            if (service.destination != null) {
                android.widget.Toast.makeText(this, "Dừng tuyến dẫn đường thật trước khi chạy Demo", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            if (service.demoActive()) service.stopDemo();
            else service.startDemo();
        });
        demoStartStopBtn.setBackground(shape(Color.WHITE, 20));
        demoStartStopBtn.setTextColor(0xff0b3e37);
        demoStartStopBtn.setTypeface(Typeface.DEFAULT_BOLD);
        demoStartStopBtn.setTextSize(14);
        demoStartStopBtn.setMinHeight(0);
        LinearLayout.LayoutParams ssLp = new LinearLayout.LayoutParams(-1, dp(44));
        ssLp.topMargin = dp(12);
        heroCtrl.addView(demoStartStopBtn, ssLp);

        demoShowcaseBtn = button("✨  Tự trình diễn 5 cảnh", false, v -> {
            if (service == null) return;
            if (service.destination != null) {
                android.widget.Toast.makeText(this, "Dừng tuyến dẫn đường thật trước khi chạy Demo", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            if (service.demoShowcaseActive()) service.stopDemoShowcase();
            else service.startDemoShowcase();
        });
        demoShowcaseBtn.setBackground(shape(HERO_DARK, 20));
        demoShowcaseBtn.setTextColor(0xff8be8ce);
        demoShowcaseBtn.setTypeface(Typeface.DEFAULT_BOLD);
        demoShowcaseBtn.setTextSize(13);
        demoShowcaseBtn.setMinHeight(0);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(-1, dp(42));
        scLp.topMargin = dp(8);
        heroCtrl.addView(demoShowcaseBtn, scLp);

        heroRow.addView(heroCtrl, new LinearLayout.LayoutParams(0, -2, 1));
        hero.addView(heroRow, new LinearLayout.LayoutParams(-1, -2));

        hero.addView(heroDivider());
        LinearLayout swRow = new LinearLayout(this);
        swRow.setGravity(Gravity.CENTER_VERTICAL);
        demoLoopSwitch = new android.widget.Switch(this);
        demoLoopSwitch.setText("Lặp vô hạn");
        demoLoopSwitch.setTextColor(Color.WHITE);
        demoLoopSwitch.setTextSize(13);
        demoLoopSwitch.setChecked(true);
        styleHeroSwitch(demoLoopSwitch);
        demoLoopSwitch.setOnCheckedChangeListener((v, on) -> {
            if (!updatingSwitches && service != null) service.setDemoLoop(on);
        });
        swRow.addView(demoLoopSwitch, new LinearLayout.LayoutParams(0, -2, 1));

        demoVoiceSwitch = new android.widget.Switch(this);
        demoVoiceSwitch.setText("Giọng nói");
        demoVoiceSwitch.setTextColor(Color.WHITE);
        demoVoiceSwitch.setTextSize(13);
        demoVoiceSwitch.setChecked(false);
        styleHeroSwitch(demoVoiceSwitch);
        demoVoiceSwitch.setOnCheckedChangeListener((v, on) -> {
            if (!updatingSwitches && service != null) service.setDemoVoice(on);
        });
        LinearLayout.LayoutParams dvLp = new LinearLayout.LayoutParams(0, -2, 1);
        dvLp.leftMargin = dp(10);
        swRow.addView(demoVoiceSwitch, dvLp);
        hero.addView(swRow, new LinearLayout.LayoutParams(-1, -2));
        col.addView(hero, hLp);

        // 3. Speed & Road Alerts Simulator Card
        addSectionTitle(col, "Tốc độ & Cảnh báo ESP32");
        LinearLayout speedCard = groupedCard(col);
        speedCard.addView(text("Tốc độ chạy thử (test thanh 16 vạch & vượt tốc)", 13, MUTED, false));
        LinearLayout spdRow = new LinearLayout(this);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(-1, -2);
        srLp.topMargin = dp(8);
        int[] speeds = {25, 48, 68, 95};
        String[] speedLabels = {"25 km/h", "48 km/h", "68 ⚠", "95 km/h"};
        for (int i = 0; i < 4; i++) {
            final int kmh = speeds[i];
            Button b = button(speedLabels[i], false, v -> {
                if (service == null) return;
                if (!service.demoActive() && service.destination == null) service.startDemo();
                service.setDemoSpeed(kmh);
            });
            b.setTextSize(13); b.setMinHeight(0); b.setPadding(dp(2), 0, dp(2), 0);
            demoSpeedBtns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
            if (i > 0) lp.leftMargin = dp(6);
            spdRow.addView(b, lp);
        }
        speedCard.addView(spdRow, srLp);

        speedCard.addView(dividerLine());
        speedCard.addView(text("Biển báo & cảnh báo thử nghiệm", 13, MUTED, false));
        LinearLayout alertRow1 = new LinearLayout(this);
        LinearLayout alertRow2 = new LinearLayout(this);
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(-1, -2);
        arLp.topMargin = dp(8);
        int[] alertModes = {DemoRide.ALERT_AUTO, DemoRide.ALERT_CAMERA, DemoRide.ALERT_HAZARD, DemoRide.ALERT_OVERSPEED};
        String[] alertLabels = {"Tự động", "📷 Camera 150m", "⚠ Nguy hiểm", "🛑 Vượt tốc 68/50"};
        for (int i = 0; i < 4; i++) {
            final int mode = alertModes[i];
            Button b = button(alertLabels[i], false, v -> {
                if (service == null) return;
                if (!service.demoActive() && service.destination == null) service.startDemo();
                service.setDemoAlertMode(mode);
            });
            b.setTextSize(13); b.setMinHeight(0); b.setPadding(dp(4), 0, dp(4), 0);
            demoAlertBtns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
            if (i % 2 == 1) lp.leftMargin = dp(8);
            (i < 2 ? alertRow1 : alertRow2).addView(b, lp);
        }
        speedCard.addView(alertRow1, arLp);
        speedCard.addView(alertRow2, arLp);

        // 4. Maneuver & Scrolling Street & TTS Card
        addSectionTitle(col, "Thử ngã rẽ, Chữ chạy & Giọng nói");
        LinearLayout turnCard = groupedCard(col);
        int[] turnCodes = {-1, 2, 1, 3, 5, 4};
        String[] turnNames = {"Auto", "↱ Rẽ phải", "↰ Rẽ trái", "↻ Vòng xuyến", "↶ Quay đầu", "⚑ Đến nơi"};
        LinearLayout tRow = null;
        for (int i = 0; i < 6; i++) {
            if (i % 3 == 0) {
                tRow = new LinearLayout(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) lp.topMargin = dp(8);
                turnCard.addView(tRow, lp);
            }
            final int code = turnCodes[i];
            Button b = button(turnNames[i], false, v -> {
                if (service == null) return;
                if (service.destination != null) {
                    android.widget.Toast.makeText(this, "Đóng tuyến thật để thử Demo", android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                service.triggerDemoTurn(code);
            });
            b.setTextSize(12); b.setMinHeight(0); b.setPadding(dp(2), 0, dp(2), 0);
            demoTurnBtns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
            if (i % 3 != 0) lp.leftMargin = dp(6);
            tRow.addView(b, lp);
        }
        turnCard.addView(dividerLine());
        LinearLayout extraTestRow = new LinearLayout(this);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(-1, -2);
        etLp.topMargin = dp(6);
        Button longStreetBtn = button("🛣 Tên đường dài", false, v -> {
            if (service != null && service.destination == null) service.triggerDemoLongStreet();
        });
        longStreetBtn.setTextSize(13); longStreetBtn.setMinHeight(0);
        Button testTtsBtn = button("🔊 Đọc thử TTS", true, v -> {
            if (service != null) service.testVoiceSample();
        });
        testTtsBtn.setTextSize(13); testTtsBtn.setMinHeight(0);
        extraTestRow.addView(longStreetBtn, new LinearLayout.LayoutParams(0, dp(44), 1));
        LinearLayout.LayoutParams ttsLp = new LinearLayout.LayoutParams(0, dp(44), 1);
        ttsLp.leftMargin = dp(8);
        extraTestRow.addView(testTtsBtn, ttsLp);
        turnCard.addView(extraTestRow, etLp);

        // 5. Switch 6 ESP32 Screens & 3D Vehicles Instantly
        addSectionTitle(col, "Chuyển nhanh màn ESP32 & Xe 3D");
        LinearLayout viewCard = groupedCard(col);
        String[] viewNames = {"Bản đồ 3D", "Chỉ đường", "Xe 3D", "Đồng hồ", "Thời tiết", "Nhạc"};
        LinearLayout vRow = null;
        for (int i = 0; i < 6; i++) {
            if (i % 3 == 0) {
                vRow = new LinearLayout(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) lp.topMargin = dp(8);
                viewCard.addView(vRow, lp);
            }
            final int viewIdx = i;
            Button b = button(viewNames[i], false, v -> {
                if (service == null) return;
                if (viewIdx >= 3) {
                    if (service.demoActive()) service.stopDemo();
                    if (viewIdx >= 4) utility(viewIdx);
                    else service.bluetooth.chooseView(3);
                } else {
                    service.bluetooth.chooseView(viewIdx);
                    if (!service.demoActive() && service.destination == null) service.startDemo();
                }
                changed();
            });
            b.setTextSize(12); b.setMinHeight(0); b.setPadding(dp(2), 0, dp(2), 0);
            demoViewBtns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
            if (i % 3 != 0) lp.leftMargin = dp(6);
            vRow.addView(b, lp);
        }
        viewCard.addView(dividerLine());
        viewCard.addView(text("Đổi xe 3D trực tiếp", 13, MUTED, false));
        LinearLayout vehRow = new LinearLayout(this);
        LinearLayout.LayoutParams vrLp = new LinearLayout.LayoutParams(-1, -2);
        vrLp.topMargin = dp(8);
        String[] vehNames = {"🏍 Xe máy", "🚗 Ô tô", "🚕 Taxi"};
        for (int i = 0; i < 3; i++) {
            final int vIdx = i;
            Button b = button(vehNames[i], false, v -> {
                if (service != null) {
                    service.bluetooth.chooseVehicle(vIdx);
                    service.bluetooth.chooseView(2);
                    if (!service.demoActive() && service.destination == null) service.startDemo();
                    changed();
                }
            });
            b.setTextSize(13); b.setMinHeight(0); b.setPadding(dp(2), 0, dp(2), 0);
            demoVehBtns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
            if (i > 0) lp.leftMargin = dp(6);
            vehRow.addView(b, lp);
        }
        viewCard.addView(vehRow, vrLp);

        // 6. Test Watch Faces, Hardware Toggles & Utilities
        addSectionTitle(col, "Test Mặt đồng hồ & Phần cứng ESP32");
        LinearLayout hwCard = groupedCard(col);
        hwCard.addView(text("Mặt đồng hồ chờ (4 kiểu)", 13, MUTED, false));
        LinearLayout dialRow = new LinearLayout(this);
        LinearLayout.LayoutParams drLp = new LinearLayout.LayoutParams(-1, -2);
        drLp.topMargin = dp(8);
        String[] dialNames = {"Số lớn", "Kim", "Vòng", "Ảnh"};
        for (int i = 0; i < 4; i++) {
            final int dIdx = i;
            Button b = button(dialNames[i], false, v -> {
                if (service == null) return;
                if (service.demoActive()) service.stopDemo();
                service.bluetooth.chooseDial(dIdx);
                service.bluetooth.chooseView(3);
                changed();
            });
            b.setTextSize(12); b.setMinHeight(0); b.setPadding(dp(2), 0, dp(2), 0);
            demoDialBtns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1);
            if (i > 0) lp.leftMargin = dp(6);
            dialRow.addView(b, lp);
        }
        hwCard.addView(dialRow, drLp);

        hwCard.addView(dividerLine());
        demoMapSwitch = styledSwitch("Ảnh bản đồ truyền lên ESP32", true, (v, on) -> {
            if (!updatingSwitches && service != null && service.bluetooth.basicMode() == on) {
                service.bluetooth.setBasicMode(!on);
            }
        });
        hwCard.addView(demoMapSwitch);
        hwCard.addView(dividerLine());
        demoRainSwitch = styledSwitch("Khóa cảm ứng đi mưa (KHÓA MƯA)", false, (v, on) -> {
            if (!updatingSwitches && service != null && service.bluetooth.rainLock() != on) {
                service.bluetooth.setRainLock(on);
            }
        });
        hwCard.addView(demoRainSwitch);
        hwCard.addView(dividerLine());
        demoBrightSwitch = styledSwitch("Tự động sáng Ngày / Đêm", true, (v, on) -> {
            if (!updatingSwitches && service != null && service.bluetooth.autoBright() != on) {
                service.bluetooth.setAutoBright(on);
            }
        });
        hwCard.addView(demoBrightSwitch);
        hwCard.addView(dividerLine());

        LinearLayout utilRow = new LinearLayout(this);
        LinearLayout.LayoutParams urLp = new LinearLayout.LayoutParams(-1, -2);
        urLp.topMargin = dp(6);
        Button clkBtn = button("🕒 Giờ", false, v -> setHudTime(0));
        Button wthBtn = button("☀ Thời tiết", false, v -> {
            if (service != null) { if (service.demoActive()) service.stopDemo(); utility(4); }
        });
        Button musBtn = button("🎵 Nhạc", false, v -> {
            if (service != null) { if (service.demoActive()) service.stopDemo(); utility(5); }
        });
        Button mapBtn = button("🗺 Xem Map", true, v -> { openDemoLab(false); selectTab(1); });
        Button[] utils = {clkBtn, wthBtn, musBtn, mapBtn};
        for (int i = 0; i < utils.length; i++) {
            utils[i].setTextSize(12); utils[i].setMinHeight(0); utils[i].setPadding(dp(2), 0, dp(2), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
            if (i > 0) lp.leftMargin = dp(6);
            utilRow.addView(utils[i], lp);
        }
        hwCard.addView(utilRow, urLp);

        demoScroll = new ScrollView(this);
        demoScroll.setFillViewport(true);
        demoScroll.setBackgroundColor(PAGE);
        demoScroll.addView(col);
    }

    private void openSettingsSubPage(int subPage) {
        int next = Math.max(0, Math.min(4, subPage));
        boolean diff = next != settingsSubPage;
        settingsSubPage = next;
        maintenanceOpen = (next == 4);
        boolean inTab2 = activeTab == 2 && !demoLabOpen;
        show(settingsScroll, inTab2 && settingsSubPage == 0);
        show(studioScroll, inTab2 && settingsSubPage == 1);
        show(sdGalleryScroll, inTab2 && settingsSubPage == 2);
        show(utilitiesScroll, inTab2 && settingsSubPage == 3);
        show(advancedScroll, inTab2 && settingsSubPage == 4);
        if (diff && inTab2) {
            View shown = settingsSubPage == 1 ? studioScroll
                : settingsSubPage == 2 ? sdGalleryScroll
                : settingsSubPage == 3 ? utilitiesScroll
                : settingsSubPage == 4 ? advancedScroll : settingsScroll;
            shown.animate().cancel();
            shown.setAlpha(0f);
            shown.setTranslationX(settingsSubPage == 0 ? -dp(14) : dp(18));
            shown.animate().alpha(1f).translationX(0f).setDuration(170)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(2f)).start();
        }
        if (settingsSubPage == 2 && service != null && service.bluetooth.canChooseView()) {
            service.bluetooth.requestSdList();
        }
        if (service != null) changed();
    }

    private void selectTab(int tab) {
        int next = Math.max(0, Math.min(2, tab));
        boolean changedTab = firstTabSelect || next != activeTab;
        firstTabSelect = false;
        activeTab = next;
        if (activeTab != 1) { chromeHidden = false; expanded = false; }
        if (activeTab != 2) { settingsSubPage = 0; maintenanceOpen = false; }
        show(homeTabRoot, activeTab == 0);
        show(home, activeTab == 1);
        show(settingsScroll, activeTab == 2 && settingsSubPage == 0);
        show(studioScroll, activeTab == 2 && settingsSubPage == 1);
        show(sdGalleryScroll, activeTab == 2 && settingsSubPage == 2);
        show(utilitiesScroll, activeTab == 2 && settingsSubPage == 3);
        show(advancedScroll, activeTab == 2 && settingsSubPage == 4);
        for (int i = 0; i < 3; i++) {
            boolean active = i == activeTab;
            setColorIf(navIcons[i], active ? GOOD : MUTED);
            setColorIf(navLabels[i], active ? GOOD : MUTED);
            if (active && changedTab) {
                navIcons[i].animate().cancel();
                navIcons[i].setScaleX(0.88f);
                navIcons[i].setScaleY(0.88f);
                navIcons[i].animate().scaleX(1f).scaleY(1f).setDuration(170)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(2f)).start();
            }
        }
        if (changedTab) {
            View target = activeTab == 0 ? homeTabRoot
                : activeTab == 1 ? home : settingsScroll;
            target.animate().cancel();
            target.setAlpha(0f);
            target.setTranslationY(activeTab == 1 ? 0f : dp(10));
            target.animate().alpha(1f).translationY(0f).setDuration(165)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(2f)).start();
        }
        if (service != null) changed();
    }

    private void setHudTime(long delta){
        if(service==null)return;
        boolean queued=service.bluetooth.syncClock(delta);
        android.widget.Toast.makeText(this,queued?"Đang gửi cài đặt qua BLE":"Đã lưu trên điện thoại · Chờ kết nối HUD",android.widget.Toast.LENGTH_SHORT).show();
        changed();
    }

    private void applyPalette() {
        for(int i=0;i<colors.length;i++){
            boolean active=COLORS[i]==ACCENT;
            GradientDrawable chip=shape(COLORS[i],14);
            if(active) chip.setStroke(dp(3),INK);
            colors[i].setSelected(active);
            colors[i].setBackground(chip);
        }
        speedTitle.setTextColor(GOOD);
        speedTitle.setBackground(shapeBorder(tintOf(GOOD, 24), tintOf(GOOD, 80), 14));
        if(speedFabVal!=null)speedFabVal.setTextColor(GOOD);
        progress.setProgressTintList(ColorStateList.valueOf(GOOD));
        searchButton.setCompoundDrawableTintList(ColorStateList.valueOf(GOOD));
        preview.routeColor=ACCENT; preview.invalidate();
        demoButton.setTag(null);
        demoButton.setBackground(face(true));
        driveButton.setBackground(face(true));
        connect.setBackground(face(true));
        update.setBackground(face(false));
        for(View item:dials)item.setTag(null);
        for(Button item:vehicles)item.setTag(null);
        lastRouteChoicesKey="";
        changed();
    }

    private void startSelected(){
        if(service==null || service.destination==null)return;
        if (!service.simActive()) {
            if(!has(Manifest.permission.ACCESS_FINE_LOCATION)){
                android.widget.Toast.makeText(this,"Cấp quyền vị trí chính xác, sau đó bấm Bắt đầu đi.",android.widget.Toast.LENGTH_LONG).show();
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",getPackageName(),null)));
                return;
            }
            android.location.LocationManager gps=getSystemService(android.location.LocationManager.class);
            if(gps!=null && !gps.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)){
                android.widget.Toast.makeText(this,"Bật GPS rồi bấm Bắt đầu đi.",android.widget.Toast.LENGTH_LONG).show();
                startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));return;
            }
            if(!service.running())begin();
        }
        service.startDrive();
        // Stay on the interactive Map with Gamepad controls when in Game Mode!
        selectTab(service.simActive() ? 1 : 0);
    }

    private void showPage(boolean maps) {
        openDemoLab(false);
        selectTab(maps ? 1 : 2);
    }

    @Override protected void onStart(){
        super.onStart();visible=true;
        if(service!=null)service.previewActive(true);
    }

    @Override protected void onStop(){
        visible=false;
        if(service!=null)service.previewActive(false);
        super.onStop();
    }

    private String[] missing() {
        ArrayList<String> list = new ArrayList<>();
        if (!has(Manifest.permission.ACCESS_FINE_LOCATION)) {
            list.add(Manifest.permission.ACCESS_FINE_LOCATION);
            list.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 31 && !hasBluetooth()) {
            list.add(Manifest.permission.BLUETOOTH_SCAN);
            list.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS))
            list.add(Manifest.permission.POST_NOTIFICATIONS);
        return list.toArray(new String[0]);
    }

    private boolean has(String permission) { return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED; }
    private boolean hasBluetooth() {
        return Build.VERSION.SDK_INT < 31 || (has(Manifest.permission.BLUETOOTH_SCAN) && has(Manifest.permission.BLUETOOTH_CONNECT));
    }

    /** Asks for what is missing once, then lets the background service look after itself. */
    private void begin() {
        String[] missing = missing();
        if (missing.length > 0 && !asked) {
            asked = true;
            requestPermissions(missing, PERMISSIONS);
        } else if (service != null && (hasBluetooth() || has(Manifest.permission.ACCESS_FINE_LOCATION))) {
            try { NavigationService.run(this); }
            catch (RuntimeException denied) { android.util.Log.w("WayDial", "Background start refused", denied); }
        }
        changed();
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == PERMISSIONS) begin();
    }

    @Override protected void onResume() {
        super.onResume();
        android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
        batteryIgnored = pm == null || pm.isIgnoringBatteryOptimizations(getPackageName());
        if (service != null) {
            service.attach(this);
            begin();
        }
        install();
    }

    @Override public void changed() {
        if (service == null || isDestroyed()) return;
        JSONObject screen = service.screen;
        String state = screen.optString("state", "idle");
        boolean ready = "ready".equals(state), updating = "updating".equals(state);
        boolean known = service.bluetooth.knowsScreen();
        boolean busy = "scanning".equals(state) || "connecting".equals(state) || "pairing".equals(state);
        boolean demo = service.demoActive();
        boolean sim = service.simActive();
        boolean selectedPlace = service.destination != null;
        boolean basicModeOn = service.bluetooth.basicMode();
        boolean sendingMap = ready && service.sendsMap();
        boolean guidingNow = service.previewGuidance();
        boolean showChrome = !chromeHidden;
        int acc = service.fixAccuracyMeters();

        show(bottomNav, demoLabOpen || activeTab != 1 || showChrome);
        if (updating || sim || (stayAwake && service.navigating && service.drive != null)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        loadRecent();

        // Demo Lab sub-screen overlay (opened from Settings -> Phòng Demo & Lái thử)
        if (demoLabOpen) {
            updateDemoTab(ready, busy, demo, sim, basicModeOn);
            return;
        }

        // Tab 0 (Trang chính): skip Map & Settings work completely for 120Hz scrolling.
        if (activeTab == 0) {
            updateHomeTab(ready, busy, demo, selectedPlace, guidingNow, basicModeOn, acc);
            return;
        }

        // Tab 2 (Cài đặt & 4 Sub-pages): update top pill, live hub subtitles, and active sub-page!
        if (activeTab == 2) {
            setTextIf(settingsTopPill, ready ? ("● ESP32 · MTU " + service.bluetooth.mtu()) : busy ? "◐ Đang nối…" : "○ Chờ ESP32");
            setColorIf(settingsTopPill, ready ? GOOD : busy ? WAIT : MUTED);

            String[] thNames = {"Lucian Labs", "Cyber Neon", "Ducati Corsa", "Porsche Amber", "Emerald Pro", "Stealth Ghost"};
            String[] clkNames = {"Số lớn", "Tua máy", "Tối giản", "Thể thao"};
            String[] gauNames = {"16 vạch", "Neon", "Tối giản"};
            int curTh = service.bluetooth.hudTheme();
            int curClk = service.bluetooth.hudClockStyle();
            int curGau = service.bluetooth.hudGaugeStyle();
            setTextIf(rowSubStudio, thNames[curTh % thNames.length] + " · " + clkNames[curClk % clkNames.length] + " · " + gauNames[curGau % gauNames.length]);
            JSONObject sdObj = service.bluetooth.sdListing();
            if (sdObj != null && sdObj.optBoolean("ready", false)) {
                int mb = sdObj.optInt("mb", 0);
                int sc = sdObj.optJSONArray("shots") == null ? 0 : sdObj.optJSONArray("shots").length();
                String cap = mb >= 1024 ? (((mb + 512) / 1024) + " GB") : (mb + " MB");
                setTextIf(rowSubSd, "SD " + cap + " · " + sc + " ảnh chụp · Chạm xem");
            } else {
                setTextIf(rowSubSd, ready ? "Xem ảnh chụp màn ESP32 · Chụp từ xa" : "Kết nối ESP32-S3 để duyệt thẻ SD");
            }
            int curView = service.bluetooth.activeHudView();
            int curVeh = service.bluetooth.vehicle();
            String[] viewNames = {"Bản đồ", "Chỉ dẫn", "Xe 3D", "Đồng hồ", "Thời tiết", "Nhạc"};
            if (studioPreviewCard != null) {
                studioPreviewCard.setHudState(curView, curTh, curClk, curGau, curVeh,
                    service.bluetooth.hudUnitMph(), service.bluetooth.hudOverspeedPulse(),
                    service.bluetooth.hudShowClockBar(), service.bluetooth.rainLock(),
                    service.bluetooth.hudSpeedWarnKmh(), service.bluetooth.hudRiderTag());
                String wStatus = service.extras.weatherStatus();
                String wTemp = wStatus.contains("°") ? wStatus.substring(0, Math.min(wStatus.length(), wStatus.indexOf("°") + 2)) : "28°C";
                String song = service.extras.music.status();
                studioPreviewCard.setExtrasInfo(wTemp, wStatus, song);
                studioPreviewCard.setLine(service.navigating || demo ? service.previewShape() : null);
                studioPreviewCard.update(service.navigating || demo, service.navigating || demo ? 2 : 0,
                    "250 m", service.destination != null ? service.destination.title() : thNames[curTh % thNames.length],
                    "", formatClock(System.currentTimeMillis()),
                    ready ? "ĐỒNG BỘ LIVE" : "XEM TRƯỚC");
            }
            if (studioLiveBadge != null) {
                int badgeColor = ready ? GOOD : ACCENT;
                setTextIf(studioLiveBadge, (ready ? "● ESP32 LIVE: " : "○ Đang chọn: ") + viewNames[curView % viewNames.length]);
                studioLiveBadge.setBackground(shapeBorder(tintOf(badgeColor, 26), tintOf(badgeColor, 90), 16));
                setColorIf(studioLiveBadge, badgeColor);
            }
            if (studioScreenTitle != null) {
                setTextIf(studioScreenTitle, "CÀI ĐẶT MÀN HÌNH: " + viewNames[curView % viewNames.length].toUpperCase(java.util.Locale.ROOT));
            }
            if (curView != lastCustomScreenKey) {
                lastCustomScreenKey = curView;
                for (int i = 0; i < customScreenBtns.length; i++) {
                    if (customScreenBtns[i] == null) continue;
                    boolean on = i == curView;
                    customScreenBtns[i].setBackground(face(on));
                    setColorIf(customScreenBtns[i], on ? Color.WHITE : INK);
                }
                show(secDriveCard, curView == 0 || curView == 1 || curView == 2);
                show(secVehCard, curView == 2);
                show(secClockCard, curView == 3);
                show(secWeatherCard, curView == 4);
                show(secMusicCard, curView == 5);
            }
            if (curVeh != lastCustomVehKey) {
                lastCustomVehKey = curVeh;
                for (int i = 0; i < customVehBtns.length; i++) {
                    if (customVehBtns[i] == null) continue;
                    boolean on = i == curVeh;
                    customVehBtns[i].setBackground(face(on));
                    setColorIf(customVehBtns[i], on ? Color.WHITE : INK);
                }
            }
            if (settingsSubPage == 2) {
                updateSdGallery(ready);
            }

            setTextIf(watchTitle, updating ? "Đang cập nhật ESP32" : ready ? "ESP32-S3 LCD147 · Đã nối"
                : known ? "ESP32-S3 · Đang chờ" : "Chưa kết nối ESP32");
            setColorIf(watchTitle, ready ? GOOD : INK);
            setTextIf(watchDetail, !hasBluetooth() ? "Cần quyền Thiết bị ở gần để nối HUD."
                : ready ? ("MTU " + service.bluetooth.mtu() + " · " + screen.optString("message", "Sẵn sàng"))
                : screen.optString("message", "Bấm Tìm ESP32 để kết nối."));
            int percent = service.bluetooth.updatePercent();
            show(progress, updating);
            if (updating) {
                progress.setIndeterminate(percent < 0);
                if (percent >= 0) progress.setProgress(percent);
            }
            show(update, maintenanceOpen && known && !updating);
            update.setEnabled(screen.optBoolean("canUpdate") && !demo);
            update.setAlpha(update.isEnabled() ? 1f : .45f);
            updatingSwitches = true;
            try {
                if (mapOnHudSwitch != null && mapOnHudSwitch.isChecked() != !basicModeOn) mapOnHudSwitch.setChecked(!basicModeOn);
                if (motoSwitch != null) motoSwitch.setEnabled(!service.navigating);
                if (avoidHwySwitch != null) avoidHwySwitch.setEnabled(!service.navigating && service.motorcycleMode);
                if (motoSwitch != null && motoSwitch.isChecked() != service.motorcycleMode) motoSwitch.setChecked(service.motorcycleMode);
                if (avoidHwySwitch != null && avoidHwySwitch.isChecked() != service.avoidHighways) avoidHwySwitch.setChecked(service.avoidHighways);
                if (voiceSwitch != null && voiceSwitch.isChecked() != service.voiceEnabled()) voiceSwitch.setChecked(service.voiceEnabled());
                if (rainLockSwitch != null && rainLockSwitch.isChecked() != service.bluetooth.rainLock()) rainLockSwitch.setChecked(service.bluetooth.rainLock());
                if (autoBrightSwitch != null && autoBrightSwitch.isChecked() != service.bluetooth.autoBright()) autoBrightSwitch.setChecked(service.bluetooth.autoBright());
                if (customMphSwitch != null && customMphSwitch.isChecked() != service.bluetooth.hudUnitMph()) customMphSwitch.setChecked(service.bluetooth.hudUnitMph());
                if (customPulseSwitch != null && customPulseSwitch.isChecked() != service.bluetooth.hudOverspeedPulse()) customPulseSwitch.setChecked(service.bluetooth.hudOverspeedPulse());
                if (customClockBarSwitch != null && customClockBarSwitch.isChecked() != service.bluetooth.hudShowClockBar()) customClockBarSwitch.setChecked(service.bluetooth.hudShowClockBar());
            } finally {
                updatingSwitches = false;
            }
            int thKey = service.bluetooth.hudTheme();
            if (thKey != lastCustomThemeKey) {
                lastCustomThemeKey = thKey;
                int[] themeColors = {0xffd7fa68, 0xff00f0ff, 0xffff3b3b, 0xffffa62b, 0xff22c58b, 0xff4ade80};
                for (int i = 0; i < customThemeBtns.length; i++) {
                    if (customThemeBtns[i] == null) continue;
                    boolean on = i == thKey;
                    GradientDrawable bg = shapeBorder(on ? tintOf(themeColors[i], 38) : SOFT, on ? themeColors[i] : borderInk(), 12);
                    customThemeBtns[i].setBackground(bg);
                    setColorIf(customThemeBtns[i], on ? (darkMode ? Color.WHITE : INK) : (i == 0 && !darkMode ? 0xff214df2 : themeColors[i]));
                }
            }
            int clkKey = service.bluetooth.hudClockStyle();
            if (clkKey != lastCustomClockKey) {
                lastCustomClockKey = clkKey;
                for (int i = 0; i < customClockBtns.length; i++) {
                    if (customClockBtns[i] == null) continue;
                    boolean on = i == clkKey;
                    customClockBtns[i].setBackground(face(on));
                    setColorIf(customClockBtns[i], on ? Color.WHITE : INK);
                }
            }
            int gauKey = service.bluetooth.hudGaugeStyle();
            if (gauKey != lastCustomGaugeKey) {
                lastCustomGaugeKey = gauKey;
                for (int i = 0; i < customGaugeBtns.length; i++) {
                    if (customGaugeBtns[i] == null) continue;
                    boolean on = i == gauKey;
                    customGaugeBtns[i].setBackground(face(on));
                    setColorIf(customGaugeBtns[i], on ? Color.WHITE : INK);
                }
            }
            int warnKey = service.bluetooth.hudSpeedWarnKmh();
            if (warnKey != lastCustomWarnKey) {
                lastCustomWarnKey = warnKey;
                int[] warnVals = {0, 50, 60, 70, 80, 100};
                for (int i = 0; i < customWarnBtns.length; i++) {
                    if (customWarnBtns[i] == null) continue;
                    boolean on = warnVals[i] == warnKey;
                    customWarnBtns[i].setBackground(face(on));
                    setColorIf(customWarnBtns[i], on ? Color.WHITE : INK);
                }
            }
            if (customTagBtn != null) {
                String tag = service.bluetooth.hudRiderTag();
                setTextIf(customTagBtn, tag.isEmpty() ? "🏷 Biển tên Rider: Chưa đặt (chạm để sửa)" : ("🏷 Biển tên: " + tag + " · Sửa"));
            }
            show(connect, !ready && !updating && hasBluetooth());
            connect.setEnabled(!busy);
            setTextIf(connect, "scanning".equals(state) ? "Đang tìm…" : known ? "Nối lại HUD" : "Tìm ESP32");
            basicBle.setEnabled(!updating);
            setTextIf(basicBle, basicModeOn ? "BLE cơ bản: Bật" : "BLE cơ bản: Tắt");
            setTextIf(hudMapStatus, service.bluetooth.mapStatus());
            boolean canChoose = service.bluetooth.canChooseView();
            for (Button choice : hudViews) choice.setEnabled(canChoose);
            setTextIf(wazeDetail, Build.VERSION.SDK_INT < 29 ? "Dẫn đường trực tiếp bằng MotoHUD. Waze Mod cần Android 10 trở lên." : service.waze.status());
            show(wazeConnect, Build.VERSION.SDK_INT >= 29 && !service.navigating);
            setTextIf(wazeConnect, service.waze.enabled() ? "Chọn / cấp quyền lại Waze Mod" : "Kết nối Waze Mod");
            show(wazeDisconnect, service.waze.enabled());
            show(forget, known && !updating);
            for (int i = 0; i < vehicles.length; i++) {
                boolean chosen = i == service.bluetooth.vehicle();
                if (vehicles[i].isSelected() == chosen && vehicles[i].getTag() != null) continue;
                vehicles[i].setTag(chosen);
                vehicles[i].setSelected(chosen);
                setColorIf(vehicles[i], chosen ? Color.WHITE : INK);
                vehicles[i].setBackground(face(chosen));
            }
            setTextIf(clockDetail, service.bluetooth.clockReport());
            int dial = service.bluetooth.dial(), sent = service.bluetooth.picturePercent();
            for (int i = 0; i < dials.length; i++) {
                if (dials[i].getTag() != null && dials[i].isSelected() == (i == dial)) continue;
                dials[i].setTag(i);
                dials[i].setSelected(i == dial);
                GradientDrawable frame = shape(SOFT, 16);
                if (i == dial) frame.setStroke(dp(3), ACCENT);
                dials[i].setBackground(frame);
            }
            setTextIf(dialDetail, ready && !service.bluetooth.hasFaces() ? "HUD chưa hỗ trợ đổi mặt; tính năng này là tùy chọn."
                : sent < 0 ? "Chọn mặt hiển thị khi dừng xe. Khi có tuyến, HUD tự chuyển sang dẫn đường."
                : ready ? "Đang nạp ảnh vào đồng hồ: " + sent + "%" : "Ảnh sẽ được nạp khi đồng hồ kết nối.");
            boolean allowed = Music.allowed(this);
            Music music = service.extras.music;
            show(permissionMusic, !allowed);
            setTextIf(forecast, service.extras.weatherStatus());
            boolean blocked = demo || selectedPlace;
            String hint = blocked ? "Đóng tuyến hoặc demo để mở trên HUD" : null;
            setTextIf(weatherLink, blocked ? hint : service.bluetooth.extraStatus(2));
            setTextIf(nowPlaying, music.status());
            setTextIf(playerHint, !allowed ? "MotoHUD cần quyền để kết nối trình phát. Âm thanh vẫn phát trên điện thoại hoặc tai nghe."
                : blocked ? hint : service.bluetooth.extraStatus(3));
            boolean musicAvail = allowed && music.available();
            for (Button key : playerKeys) key.setEnabled(musicAvail);
            setTextIf(playerKeys[1], music.isPlaying() ? "Dừng" : "Phát");
            musicHud.setEnabled(allowed && !blocked && canChoose);
            weatherHud.setEnabled(!blocked && canChoose);
            JSONArray found = screen.optJSONArray("devices");
            StringBuilder dk = new StringBuilder(known ? "K" : "U");
            if (!known && found != null) {
                for (int i = 0; i < found.length(); i++) {
                    JSONObject item = found.optJSONObject(i);
                    if (item != null) dk.append('|').append(item.optString("address")).append(':').append(item.optString("name"));
                }
            }
            String dKey = dk.toString();
            if (!dKey.equals(lastDevicesKey)) {
                lastDevicesKey = dKey;
                devices.removeAllViews();
                for (int i = 0; !known && found != null && i < found.length(); i++) {
                    JSONObject item = found.optJSONObject(i);
                    String address = item.optString("address");
                    add(devices, button(item.optString("name") + " · " + address.substring(Math.max(0, address.length() - 5)), false,
                        v -> { if (service != null) service.bluetooth.select(address); }));
                }
            }
            return;
        }

        // Tab 1 (Bản đồ): zero unnecessary background allocations or relayouts!
        boolean showSimPad = sim && !service.inspecting;
        boolean urgentAlert = !demo && !sim && !selectedPlace && (
            !has(Manifest.permission.ACCESS_FINE_LOCATION)
            || !service.running()
            || (ready && basicModeOn)
            || !batteryIgnored);
        show(topOverlay, showChrome || guidingNow || demo || sim);
        show(simTopBar, sim);
        show(simToolsScroll, sim && !service.inspecting);
        show(simPad, showSimPad);
        if (sim) {
            int sKmh = service.simSpeedKmh();
            int sLim = service.simSpeedLimitKmh();
            int camM = service.simCameraMeters();
            int hazM = service.simHazardMeters();
            boolean over = service.simOverspeed();
            setTextIf(simBarStatus, "🎮 LÁI THỬ · " + service.simCompass() + (ready ? " · ESP32" : ""));
            setTextIf(simSpeedVal, String.valueOf(sKmh));
            setColorIf(simSpeedVal, over ? STOP_RED : GOOD);
            show(simLimitSign, sLim > 0);
            if (sLim > 0) setTextIf(simLimitSign, String.valueOf(sLim));
            setTextIf(simLimitBtn, sLim > 0 ? ("🛑 Biển " + sLim) : "🛑 Biển: Tắt");
            setTextIf(simCamBtn, camM > 0 ? ("📷 " + camM + "m") : "📷 Camera");
            setTextIf(simHazardBtn, hazM > 0 ? ("⚠ " + hazM + "m") : "⚠ Nguy hiểm");
            setTextIf(simVoiceBtn, service.voiceEnabled() ? "🔊 TTS" : "🔇 TTS");
            show(simCancelRouteBtn, service.navigating);

            boolean hasAlert = over || camM > 0 || hazM > 0;
            show(simAlertPill, hasAlert && !service.inspecting);
            if (hasAlert && !service.inspecting) {
                StringBuilder sb = new StringBuilder();
                if (over) sb.append("🛑 VƯỢT TỐC ").append(sKmh).append("/").append(sLim).append(" km/h!");
                if (camM > 0) {
                    if (sb.length() > 0) sb.append("  ·  ");
                    sb.append("📷 Camera ").append(camM).append(" m");
                }
                if (hazM > 0) {
                    if (sb.length() > 0) sb.append("  ·  ");
                    sb.append("⚠ Nguy hiểm ").append(hazM).append(" m");
                }
                setTextIf(simAlertPill, sb.toString());
                int aKey = over ? 2 : 1;
                if (aKey != lastSimAlertKey) {
                    lastSimAlertKey = aKey;
                    simAlertPill.setBackground(shape(over ? STOP_RED : 0xffb45309, 14));
                }
            }
        } else {
            show(simAlertPill, false);
        }
        show(mapTools, showChrome);
        show(navigation, (!showSimPad && selectedPlace) || demo || (showChrome && urgentAlert));
        int espKey = (ready ? 2 : busy ? 1 : 0) + (darkMode ? 8 : 0);
        if (espKey != lastEspFabKey) {
            lastEspFabKey = espKey;
            setColorIf(quickEspFab, ready ? GOOD : busy ? WAIT : INK);
            quickEspFab.setBackground(shapeBorder(ready ? (darkMode ? 0xf2112924 : 0xf7e6f7f0) : CARD,
                ready ? tintOf(GOOD, 120) : borderInk(), 25));
        }
        show(readyStrip, showChrome && !demo && !sim && !selectedPlace && !guidingNow);
        if (readyStrip.getVisibility() == View.VISIBLE) {
            setTextIf(badgeHud, ready ? "● HUD đã nối" : busy ? "◐ Đang nối HUD" : "○ Chưa nối HUD");
            int hudKey = (ready ? 1 : 0) + (darkMode ? 4 : 0);
            if (hudKey != lastHudKey) {
                lastHudKey = hudKey;
                setColorIf(badgeHud, ready ? GOOD : MUTED);
                badgeHud.setBackground(shapeBorder(ready ? (darkMode ? 0xf0112924 : 0xf7e7f7f0) : (darkMode ? 0xee15171a : 0xf7ffffff),
                    ready ? tintOf(GOOD, 110) : borderInk(), 16));
            }
            setTextIf(badgeGps, service.hasFix()
                ? (acc > 0 ? "● GPS tốt (±" + acc + "m)" : "● GPS sẵn sàng")
                : service.hasCoarseFix()
                    ? "◐ Trong nhà (±" + acc + "m)"
                    : "○ Chờ GPS");
            int gpsKey = (service.hasFix() ? 1 : 0) + (darkMode ? 4 : 0);
            if (gpsKey != lastGpsKey) {
                lastGpsKey = gpsKey;
                setColorIf(badgeGps, service.hasFix() ? GOOD : WAIT);
                badgeGps.setBackground(shapeBorder(service.hasFix() ? (darkMode ? 0xf0112924 : 0xf7e7f7f0) : (darkMode ? 0xf02a2114 : 0xf7fff6eb),
                    service.hasFix() ? tintOf(GOOD, 110) : tintOf(WAIT, 110), 16));
            }
            setTextIf(badgeMap, sendingMap ? "● Bản đồ ESP32" : (ready && basicModeOn) ? "○ Ảnh bản đồ: Tắt" : ready ? "○ Bản đồ: Chờ GPS" : "○ Chờ bản đồ ESP32");
            int mapKey = (sendingMap ? 2 : (ready && basicModeOn) ? 1 : 0) + (darkMode ? 8 : 0);
            if (mapKey != lastMapKey) {
                lastMapKey = mapKey;
                setColorIf(badgeMap, sendingMap ? GOOD : (ready && basicModeOn) ? WAIT : MUTED);
                badgeMap.setBackground(shapeBorder(sendingMap ? (darkMode ? 0xf0112924 : 0xf7e7f7f0) : (ready && basicModeOn) ? (darkMode ? 0xf02a2114 : 0xf7fff6eb) : (darkMode ? 0xee15171a : 0xf7ffffff),
                    sendingMap ? tintOf(GOOD, 110) : (ready && basicModeOn) ? tintOf(WAIT, 110) : borderInk(), 16));
            }
        }
        boolean showRecent = showChrome && !demo && !sim && !selectedPlace && !guidingNow;
        show(recentStripScroll, showRecent);
        if (showRecent) {
            StringBuilder rk = new StringBuilder(darkMode ? "D" : "L");
            int count = Math.min(3, recent.size());
            for (int i = 0; i < count; i++) rk.append('|').append(recent.get(i).label);
            String nextKey = rk.toString();
            if (!nextKey.equals(lastRecentKey)) {
                lastRecentKey = nextKey;
                recentStrip.removeAllViews();
                String[][] quickCats = {{"⛽ Xăng","Trạm xăng"},{"☕ Cà phê","Cà phê"},{"🔧 Sửa xe","Sửa xe"},{"🏥 Y tế","Bệnh viện"}};
                int added = 0;
                for (int i = 0; i < count; i++) {
                    DriveApi.Destination dest = recent.get(i);
                    String shortLabel = dest.label.length() > 18 ? dest.label.substring(0, 17) + "…" : dest.label;
                    Button chip = button("📍 " + shortLabel, false, v -> choosePin(dest));
                    chip.setBackground(shapeBorder(darkMode ? 0xee15171a : 0xf7ffffff, borderInk(), 18));
                    chip.setElevation(dp(4));
                    chip.setMinHeight(0);
                    chip.setTextSize(12);
                    chip.setSingleLine();
                    chip.setPadding(dp(12), dp(4), dp(12), dp(4));
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, dp(36));
                    if (added++ > 0) clp.leftMargin = dp(6);
                    recentStrip.addView(chip, clp);
                }
                for (String[] cat : quickCats) {
                    final String query = cat[1];
                    Button chip = button(cat[0], false, v -> {
                        previousQuery = query;
                        weatherSearch = false;
                        originSearch = false;
                        searchDialog();
                    });
                    chip.setBackground(shapeBorder(darkMode ? 0xee15171a : 0xf7ffffff, borderInk(), 18));
                    chip.setElevation(dp(4));
                    chip.setMinHeight(0);
                    chip.setTextSize(12);
                    chip.setSingleLine();
                    chip.setPadding(dp(12), dp(4), dp(12), dp(4));
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, dp(36));
                    if (added++ > 0) clp.leftMargin = dp(6);
                    recentStrip.addView(chip, clp);
                }
            }
        }
        boolean activeNav = !demo && service.navigating && service.drive != null;
        show(awakeChip, activeNav);
        if (activeNav) {
            setTextIf(awakeChip, stayAwake ? "☀ Màn hình: Luôn sáng (chạm để đổi)" : "🌙 Màn hình: Tự tắt (chạm để giữ sáng)");
        }
        searchButton.setEnabled(!updating && !demo && (!selectedPlace || service.inspecting));
        show(searchRow, !demo && !sim && !guidingNow && (!selectedPlace || service.inspecting));
        show(originButton, service.inspecting && !updating);
        setTextIf(originButton, service.manualStart == null ? "Điểm đi" : "Đổi điểm đi");
        setTextIf(searchButton, service.inspecting ? "Đổi điểm đến" : "Bạn muốn đi đâu?");
        boolean canStart = selectedPlace && (service.inspecting || service.canRetry());
        show(driveButton, canStart);
        setTextIf(driveButton, service.awaitingGps() ? "Kiểm tra GPS" : service.canRetry() ? (service.motorcycleMode ? "Thử lại xe máy" : "Chọn dịch vụ") : service.gpsExpired ? "Thử lại" : "Bắt đầu đi");
        driveButton.setEnabled(!updating);
        LinearLayout.LayoutParams cancel = (LinearLayout.LayoutParams) demoButton.getLayoutParams();
        if (cancel.width != (canStart ? dp(78) : 0)) {
            cancel.width = canStart ? dp(78) : 0; cancel.weight = canStart ? 0 : 1; cancel.leftMargin = canStart ? dp(8) : 0;
            demoButton.setLayoutParams(cancel);
        }
        setTextIf(demoButton, canStart ? "Hủy" : selectedPlace ? "Dừng dẫn đường" : demo ? "■  Dừng demo" : "▶  Mô phỏng");
        if (!Boolean.valueOf(selectedPlace).equals(demoButton.getTag())) {
            demoButton.setTag(selectedPlace);
            demoButton.setBackground(face(!selectedPlace));
        }
        setColorIf(demoButton, selectedPlace ? INK : Color.WHITE);
        demoButton.setEnabled(!updating);
        show(demoLabel, demo);
        int speed = service.previewSpeed();
        String speedNum = speed < 0 ? "--" : String.valueOf(Math.round(speed / 10f));
        setTextIf(speedTitle, speedNum + " km/h");
        setTextIf(speedFabVal, speedNum);
        show(speedFab, showChrome && !service.inspecting && !showSimPad);
        String[] turns = {"↑  Đi thẳng", "↰  Rẽ trái", "↱  Rẽ phải", "Vòng xuyến", "Đến đích", "Quay đầu", "Quay phải"};
        int turn = Math.max(0, Math.min(6, service.previewTurn()));
        String turnLine = turn == 4 ? "Cuối tuyến" : turns[turn] + (turn == 4 ? "" : service.previewMeters() == 0 && turn != 0 ? " ngay" : " · " + PlaceSearch.distanceLabel(service.previewMeters()));
        boolean showTurnBanner = guidingNow || demo || (sim && service.navigating);
        show(turnBanner, showTurnBanner);
        if (showTurnBanner) {
            if (!guidingNow && !demo && sim) {
                setTextIf(bannerMain, service.isRouting() ? "🧭 Đang vẽ tuyến mới…" : "🧭 Đang bám tuyến…");
                setTextIf(bannerSub, service.routeStatus.isEmpty() ? "Tiếp tục lái xe để cập nhật" : service.routeStatus);
                show(bannerNext, false);
            } else {
                setTextIf(bannerMain, turnLine);
                String streetSub = demo ? "Tuyến mô phỏng ESP32-S3"
                    : !service.previewStreet().isEmpty() ? service.previewStreet()
                    : service.destination != null ? service.destination.label : service.previewArea();
                setTextIf(bannerSub, streetSub);
                show(bannerNext, !service.nextHint.isEmpty());
                if (!service.nextHint.isEmpty()) setTextIf(bannerNext, service.nextHint);
            }
            setTextIf(voiceMuteBtn, service.voiceEnabled() ? "🔊" : "🔇");
            show(voiceMuteBtn, !demo);
        }
        setTextIf(navTitle, guidingNow ? turnLine
            : service.hasFix() ? "Đang theo dõi GPS"
            : service.hasCoarseFix() ? "Vị trí trong nhà (±" + acc + " m)" : "Chờ GPS");
        preview.destination = service.destination;
        preview.upcoming = service.drive != null && service.previewGuidance() && !service.drive.arrived
            && service.extras.unmeteredWifi() ? service.drive.road.at(Math.min(service.drive.road.meters, service.drive.along + 900)) : null;
        preview.inspecting = service.showingPin();
        DriveRoute shown = demo ? null : service.shownRoute();
        preview.activeRoute = shown;
        preview.routeOptions = demo ? null : service.routeOptions;
        preview.selectedOption = service.selectedRouteIndex;
        preview.routeDimmed = !demo && service.navigating && (service.drive == null || !service.previewGuidance());
        preview.show(service.displayMap(), service.showingPin() ? null : service.previewFrame(), service.showingPin() ? null : service.previewShape(), demo);
        show(fitButton, !demo && service.inspecting && shown != null);
        String choicesKey = "";
        if (!demo && service.inspecting && service.routeOptions.size() > 1) {
            StringBuilder kb = new StringBuilder().append(service.selectedRouteIndex);
            for (DriveRoute opt : service.routeOptions) kb.append('|').append(Math.round(opt.road.meters)).append(':').append(Math.round(opt.durationSec));
            choicesKey = kb.toString();
        }
        if (!choicesKey.equals(lastRouteChoicesKey)) {
            lastRouteChoicesKey = choicesKey;
            routeChoices.removeAllViews();
            if (!choicesKey.isEmpty()) {
                for (int i = 0; i < service.routeOptions.size(); i++) {
                    DriveRoute opt = service.routeOptions.get(i);
                    boolean active = i == service.selectedRouteIndex;
                    final int idx = i;
                    String label = (i == 0 ? "Nhanh nhất · " : "Tuyến " + (i + 1) + " · ")
                        + PlaceSearch.durationLabel(opt.durationSec) + " · " + PlaceSearch.distanceLabel(opt.road.meters);
                    Button pill = button(label, active, v -> { if (service != null) service.selectRouteOption(idx); });
                    pill.setTextSize(13); pill.setSingleLine(); pill.setPadding(dp(12), 0, dp(12), 0);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(42));
                    if (i > 0) lp.leftMargin = dp(6);
                    routeChoices.addView(pill, lp);
                }
                show(routeChoicesScroll, true);
            } else show(routeChoicesScroll, false);
        }
        if (service.showingPin()) {
            if (shown != null && service.inspecting) {
                setTextIf(navTitle, PlaceSearch.durationLabel(shown.durationSec) + " · " + PlaceSearch.distanceLabel(shown.road.meters));
                setTextIf(speedTitle, shown.serverLabel);
            } else {
                setTextIf(navTitle, service.previewLoading() ? "Đang tìm tuyến…" : "Điểm đến");
                setTextIf(speedTitle, "");
            }
        }

        if (demo) {
            map("Mô phỏng", WAIT, ready ? service.bluetooth.mapStatus() :
                "Chỉ xem trên điện thoại; kết nối HUD để kiểm thử BLE.", null, null);
        } else if (selectedPlace) {
            String note = service.routeStatus;
            String snapWarn = service.routeWarning();
            if (service.inspecting && !service.awaitingGps() && !service.gpsExpired) {
                if (!service.previewStatus.isEmpty()) note = service.previewStatus;
                else note = ready ? service.bluetooth.mapStatus() : "Xem trước trên điện thoại · Chưa kết nối HUD";
                if (!snapWarn.isEmpty()) note += "\n" + snapWarn;
                if (service.manualStart != null) note = "Từ " + service.manualStart.title() + " · Chỉ xem trước. Khi đi dùng GPS.\n" + note;
                else if (!has(Manifest.permission.ACCESS_FINE_LOCATION)) note = "Cấp vị trí chính xác hoặc chọn điểm đi";
            }
            if (service.drive != null && service.previewGuidance() && !service.drive.arrived) {
                String eta = service.remainingSec > 0 ? " · " + PlaceSearch.durationLabel(service.remainingSec) : "";
                note = "Còn " + PlaceSearch.distanceLabel(service.drive.road.meters - service.drive.along) + eta + " · " + note;
                if (!service.nextHint.isEmpty()) note += "\n" + service.nextHint;
            }
            if (service.awaitingGps() && service.manualStart != null) note = "Xem trước từ " + service.manualStart.title() + " · " + note;
            final DriveApi.Destination end = service.destination;

            if (service.previewGuidance() && ready) note += "\n" + service.bluetooth.mapStatus();
            if (service.canSwitchPreview() && service.motorcycleMode) {
                map(end.label, INK, note, "Thử lại xe máy", v -> {
                    if (service != null && service.destination == end) service.switchPreview();
                });
            } else if (service.canSwitchPreview()) {
                boolean switchToValhalla = !service.useValhalla;
                map(end.label, INK, note, switchToValhalla ? "Thử Valhalla" : "Thử OSRM", v -> {
                    if (service == null || service.destination != end || !service.canSwitchPreview()) return;
                    if (!switchToValhalla) { service.switchPreview(); return; }
                    new AlertDialog.Builder(this).setTitle("Xem tuyến với Valhalla")
                        .setMessage("Gửi điểm đi và điểm đến cho valhalla1.openstreetmap.de để xem trước và tính tuyến ô tô trong chuyến này?")
                        .setPositiveButton("Đồng ý", (d, w) -> {
                            if (service != null && service.destination == end && !service.useValhalla) service.switchPreview();
                        }).setNegativeButton("Đóng", null).show();
                });
            } else map(end.label, INK, note, null, null);
        } else if (!has(Manifest.permission.ACCESS_FINE_LOCATION)) {
            map("Bản đồ chưa chạy", WAIT, "Cần quyền vị trí chính xác để vẽ bản đồ quanh xe.",
                "Mở cài đặt quyền", v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null))));
        } else if (!service.running()) {
            map("Bản đồ đang tắt", WAIT, "Bật lại dịch vụ chạy nền để MotoHUD tìm đường và gửi bản đồ lên ESP32.",
                "Bật lại", v -> begin());
        } else if (ready && basicModeOn) {
            map("Bản đồ ESP32 đang tắt", WAIT, "Chế độ BLE cơ bản chỉ gửi mũi tên. Tắt BLE cơ bản để ESP32 hiển thị bản đồ và di chuyển theo tuyến.",
                "Bật bản đồ ESP32", v -> {
                    if (service == null) return;
                    service.bluetooth.setBasicMode(false);
                    android.widget.Toast.makeText(this, "Đã bật truyền bản đồ lên ESP32", android.widget.Toast.LENGTH_SHORT).show();
                    changed();
                });
        } else if (!batteryIgnored) {
            map("Bản đồ có thể bị tắt khi chạy ngầm", WAIT, "Cho MotoHUD chạy nền không giới hạn pin để tính đường và đồng bộ bản đồ lên ESP32 khi tắt màn hình.",
                "Cho phép chạy nền", v -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.fromParts("package", getPackageName(), null)));
                    } catch (android.content.ActivityNotFoundException none) {
                        startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    }
                });
        } else if (service.sendsMap()) {
            map(service.bluetooth.mapStatus(), GOOD, "Chọn điểm đến và bấm Bắt đầu đi để tính tuyến và đồng bộ bản đồ chạy ngầm lên ESP32.", null, null);
        } else if (ready) {
            map(service.bluetooth.mapStatus(), WAIT, "Kiểm tra GPS và kết nối mạng để tải nền bản đồ.", null, null);
        } else {
            map("Bản đồ sẵn sàng", INK, "Kết nối HUD để đồng bộ bản đồ.", null, null);
        }
    }

    private void updateDemoTab(boolean ready, boolean busy, boolean demo, boolean sim, boolean basicModeOn) {
        setTextIf(demoBleBadge, ready ? ("● ESP32 · MTU " + service.bluetooth.mtu())
            : busy ? "◐ Đang nối…" : "○ Chưa nối");
        setColorIf(demoBleBadge, ready ? GOOD : busy ? WAIT : MUTED);
        setTextIf(demoSimBtn, sim ? "■  Đang Lái thử (Bấm để dừng)" : "🎮  Mở bản đồ & Lái thử ngay");
        if (!Boolean.valueOf(sim).equals(demoSimBtn.getTag())) {
            demoSimBtn.setTag(sim);
            demoSimBtn.setBackground(shape(sim ? STOP_RED : Color.WHITE, 20));
            setColorIf(demoSimBtn, sim ? Color.WHITE : 0xff0b3d37);
        }

        String nowClock = formatClock(System.currentTimeMillis());
        int turn = demo ? Math.max(0, Math.min(6, service.previewTurn())) : 2;
        String distText = demo
            ? (turn == 4 ? "Đến nơi" : PlaceSearch.distanceLabel(service.previewMeters()))
            : "Sẵn sàng";
        String streetText = demo && !service.previewStreet().isEmpty()
            ? service.previewStreet()
            : "ESP32-S3 Test Lab";
        int spd = demo && service.previewSpeed() >= 0 ? Math.round(service.previewSpeed() / 10f) : service.demoSpeedKmh;
        demoPreviewCard.setLine(demo ? service.previewShape() : null);
        demoPreviewCard.update(demo, turn, distText, streetText, "", nowClock, demo ? (spd + " km/h") : "DEMO");

        boolean showcase = service.demoShowcaseActive();
        setTextIf(demoLiveState, showcase ? "Đang trình diễn tự động"
            : demo ? ("Đang chạy · " + spd + " km/h") : "Chế độ Demo sẵn sàng");
        setTextIf(demoLiveSub, showcase ? service.demoShowcaseLabel
            : demo ? (turnVerb(turn) + " " + streetText)
            : (ready ? "ESP32 đã nối · Bấm Bắt đầu để test mọi tính năng" : "Chưa nối ESP32 · Vẫn test được trên điện thoại"));

        setTextIf(demoStartStopBtn, demo ? "■  Dừng Demo" : "▶  Bắt đầu Demo");
        if (!Boolean.valueOf(demo).equals(demoStartStopBtn.getTag())) {
            demoStartStopBtn.setTag(demo);
            demoStartStopBtn.setBackground(shape(demo ? STOP_RED : Color.WHITE, 20));
            setColorIf(demoStartStopBtn, demo ? Color.WHITE : 0xff0b3e37);
        }
        setTextIf(demoShowcaseBtn, showcase ? "■  Dừng trình diễn" : "✨  Tự trình diễn 5 cảnh");
        if (!Boolean.valueOf(showcase).equals(demoShowcaseBtn.getTag())) {
            demoShowcaseBtn.setTag(showcase);
            demoShowcaseBtn.setBackground(shape(showcase ? 0xffb45309 : HERO_DARK, 20));
            setColorIf(demoShowcaseBtn, showcase ? Color.WHITE : 0xff8be8ce);
        }

        updatingSwitches = true;
        try {
            if (demoLoopSwitch.isChecked() != service.demoLoop) demoLoopSwitch.setChecked(service.demoLoop);
            if (demoVoiceSwitch.isChecked() != service.demoVoice) demoVoiceSwitch.setChecked(service.demoVoice);
            if (demoMapSwitch.isChecked() != !basicModeOn) demoMapSwitch.setChecked(!basicModeOn);
            if (demoRainSwitch.isChecked() != service.bluetooth.rainLock()) demoRainSwitch.setChecked(service.bluetooth.rainLock());
            if (demoBrightSwitch.isChecked() != service.bluetooth.autoBright()) demoBrightSwitch.setChecked(service.bluetooth.autoBright());
        } finally {
            updatingSwitches = false;
        }

        int[] speeds = {25, 48, 68, 95};
        int spdKey = service.demoSpeedKmh;
        if (spdKey != lastDemoSpeedKey) {
            lastDemoSpeedKey = spdKey;
            for (int i = 0; i < 4; i++) {
                boolean active = speeds[i] == spdKey;
                demoSpeedBtns[i].setBackground(face(active));
                setColorIf(demoSpeedBtns[i], active ? Color.WHITE : INK);
            }
        }
        int[] alertModes = {DemoRide.ALERT_AUTO, DemoRide.ALERT_CAMERA, DemoRide.ALERT_HAZARD, DemoRide.ALERT_OVERSPEED};
        int alKey = service.demoAlertMode;
        if (alKey != lastDemoAlertKey) {
            lastDemoAlertKey = alKey;
            for (int i = 0; i < 4; i++) {
                boolean active = alertModes[i] == alKey;
                demoAlertBtns[i].setBackground(face(active));
                setColorIf(demoAlertBtns[i], active ? Color.WHITE : INK);
            }
        }
        int[] turnCodes = {-1, 2, 1, 3, 5, 4};
        int tKey = service.demoTurnOverride + 2;
        if (tKey != lastDemoTurnKey) {
            lastDemoTurnKey = tKey;
            for (int i = 0; i < 6; i++) {
                boolean active = turnCodes[i] == service.demoTurnOverride;
                demoTurnBtns[i].setBackground(face(active));
                setColorIf(demoTurnBtns[i], active ? Color.WHITE : INK);
            }
        }
        boolean canView = service.bluetooth.canChooseView();
        for (Button b : demoViewBtns) b.setEnabled(canView || !ready);
        int vehKey = service.bluetooth.vehicle();
        if (vehKey != lastDemoVehKey) {
            lastDemoVehKey = vehKey;
            for (int i = 0; i < 3; i++) {
                boolean active = i == vehKey;
                demoVehBtns[i].setBackground(face(active));
                setColorIf(demoVehBtns[i], active ? Color.WHITE : INK);
            }
        }
        int dialKey = service.bluetooth.dial();
        if (dialKey != lastDemoDialKey) {
            lastDemoDialKey = dialKey;
            for (int i = 0; i < 4; i++) {
                boolean active = i == dialKey;
                demoDialBtns[i].setBackground(face(active));
                setColorIf(demoDialBtns[i], active ? Color.WHITE : INK);
            }
        }
    }

    private void updateHomeTab(boolean ready, boolean busy, boolean demo, boolean selectedPlace,
                               boolean guidingNow, boolean basicModeOn, int acc) {
        boolean activeRide = demo || service.navigating || guidingNow;
        if (activeRide != lastActiveRide) {
            lastActiveRide = activeRide;
            show(homeIdleScroll, !activeRide);
            show(themeFab, !activeRide);
            show(homeRideScroll, activeRide);
            View shownView = activeRide ? homeRideScroll : homeIdleScroll;
            shownView.animate().cancel();
            shownView.setAlpha(0f);
            shownView.animate().alpha(1f).setDuration(180).start();
        } else {
            show(homeIdleScroll, !activeRide);
            show(themeFab, !activeRide);
            show(homeRideScroll, activeRide);
        }

        String nowClock = formatClock(System.currentTimeMillis());
        int turn = Math.max(0, Math.min(6, service.previewTurn()));
        String distText = turn == 4 ? "Cuối tuyến"
            : (service.previewMeters() == 0 && turn != 0) ? "Ngay"
            : PlaceSearch.distanceLabel(service.previewMeters());
        String streetText = demo ? "Đường mô phỏng"
            : !service.previewStreet().isEmpty() ? service.previewStreet()
            : service.destination != null ? service.destination.title()
            : !service.previewArea().isEmpty() ? service.previewArea() : "Sẵn sàng";
        String nextShort = service.nextHint.replace("Sau đó: ", "").replace("Sau đó ", "").trim();
        String etaClock = (service.remainingSec > 0)
            ? formatClock(System.currentTimeMillis() + Math.round(service.remainingSec * 1000.0))
            : "";

        if (!activeRide) {
            setTextIf(homeGpsBadge, service.hasFix() ? (acc > 0 ? "● GPS ±" + acc + "m" : "● GPS")
                : service.hasCoarseFix() ? "◐ ±" + acc + "m" : "○ Chờ GPS");
            setColorIf(homeGpsBadge, service.hasFix() ? GOOD : WAIT);

            // Inline motorcycle / car segmented toggle (update background ONLY when mode changes!)
            int motoKey = service.motorcycleMode ? 1 : 0;
            if (motoKey != lastMotoKey) {
                lastMotoKey = motoKey;
                homeMotoBtn.setBackground(shape(motoKey == 1 ? TEAL_BTN : Color.TRANSPARENT, 19));
                homeCarBtn.setBackground(shape(motoKey == 0 ? TEAL_BTN : Color.TRANSPARENT, 19));
            }

            setTextIf(heroDeviceTitle, "ESP32-S3 LCD147");
            setTextIf(heroDeviceStatus, ready
                ? (basicModeOn ? "Đã nối · Chỉ mũi tên" : "Đã nối · MTU " + service.bluetooth.mtu())
                : busy ? "Đang tìm & kết nối…" : "Chưa kết nối");
            updatingSwitches = true;
            try {
                boolean swOn = ready && !basicModeOn;
                if (heroBleSwitch.isChecked() != swOn) heroBleSwitch.setChecked(swOn);
            } finally {
                updatingSwitches = false;
            }

            DriveRoute previewRoute = service.shownRoute();
            String idleDist = previewRoute != null ? PlaceSearch.distanceLabel(previewRoute.road.meters) : "Sẵn sàng";
            String idleStreet = service.destination != null ? service.destination.title()
                : !recent.isEmpty() ? recent.get(0).title() : "ESP32-S3 HUD";
            String idleEta = previewRoute != null ? ("Đến " + formatClock(System.currentTimeMillis() + Math.round(previewRoute.durationSec * 1000.0))) : "";
            homePreviewCard.setHudState(service.bluetooth.activeHudView(), service.bluetooth.hudTheme(),
                service.bluetooth.hudClockStyle(), service.bluetooth.hudGaugeStyle(), service.bluetooth.vehicle(),
                service.bluetooth.hudUnitMph(), service.bluetooth.hudOverspeedPulse(),
                service.bluetooth.hudShowClockBar(), service.bluetooth.rainLock(),
                service.bluetooth.hudSpeedWarnKmh(), service.bluetooth.hudRiderTag());
            String hwStatus = service.extras.weatherStatus();
            String hwTemp = hwStatus.contains("°") ? hwStatus.substring(0, Math.min(hwStatus.length(), hwStatus.indexOf("°") + 2)) : "28°C";
            homePreviewCard.setExtrasInfo(hwTemp, hwStatus, service.extras.music.status());
            homePreviewCard.update(false, 0, idleDist, idleStreet, "", nowClock, idleEta);
            refreshSavedShortcuts();

            DriveApi.Destination quickDest = service.destination != null ? service.destination
                : (!resumeDismissed && !recent.isEmpty() ? recent.get(0) : null);
            show(heroResumeBar, quickDest != null);
            if (quickDest != null) {
                setTextIf(heroResumeTitle, quickDest.title());
                if (service.destination != null && previewRoute != null) {
                    setTextIf(heroResumeSub, PlaceSearch.distanceLabel(previewRoute.road.meters) + " · " + PlaceSearch.durationLabel(previewRoute.durationSec));
                    setTextIf(heroResumeGo, "Đi tiếp");
                } else {
                    NavEngine.Point origin = service.searchOrigin();
                    String dStr = origin != null ? ("~" + PlaceSearch.distanceLabel(NavEngine.distance(origin, quickDest)) + " · ") : "";
                    setTextIf(heroResumeSub, dStr + (quickDest.subtitle.isEmpty() ? "Gần đây" : quickDest.subtitle));
                    setTextIf(heroResumeGo, "Đi ngay");
                }
            }

            NavEngine.Point origin = service.searchOrigin();
            StringBuilder rk = new StringBuilder(darkMode ? "D" : "L");
            rk.append(origin == null ? "N" : Math.round(origin.lat * 1000) + "," + Math.round(origin.lon * 1000));
            int count = Math.min(5, recent.size());
            for (int i = 0; i < count; i++) rk.append('|').append(recent.get(i).label);
            String key = rk.toString();
            if (!key.equals(lastHomeRecentKey)) {
                lastHomeRecentKey = key;
                homeRecentList.removeAllViews();
                if (count == 0) {
                    TextView empty = text("Chưa có điểm đến gần đây.\nChạm thanh tìm kiếm phía trên hoặc mở Bản đồ để ghim nơi muốn đi.", 13, MUTED, false);
                    empty.setPadding(dp(4), dp(10), dp(4), dp(10));
                    homeRecentList.addView(empty);
                } else {
                    for (int i = 0; i < count; i++) {
                        final DriveApi.Destination dest = recent.get(i);
                        LinearLayout row = new LinearLayout(this);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(dp(4), dp(13), dp(4), dp(13));
                        row.setBackground(rippleBorderless());
                        android.widget.ImageView ic = new android.widget.ImageView(this);
                        ic.setImageResource(android.R.drawable.ic_menu_recent_history);
                        ic.setColorFilter(MUTED);
                        row.addView(ic, new LinearLayout.LayoutParams(dp(20), dp(20)));
                        LinearLayout col = column();
                        col.setPadding(dp(12), 0, dp(8), 0);
                        TextView t = text(dest.title(), 15, INK, true);
                        t.setMaxLines(1); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        col.addView(t);
                        if (!dest.subtitle.isEmpty()) {
                            TextView s = text(dest.subtitle, 12, MUTED, false);
                            s.setMaxLines(1); s.setEllipsize(android.text.TextUtils.TruncateAt.END);
                            col.addView(s);
                        }
                        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
                        if (origin != null) {
                            String dLabel = "~" + PlaceSearch.distanceLabel(NavEngine.distance(origin, dest));
                            row.addView(text(dLabel, 13, MUTED, false), new LinearLayout.LayoutParams(-2, -2));
                        }
                        row.setOnClickListener(v -> choosePin(dest));
                        homeRecentList.addView(row, new LinearLayout.LayoutParams(-1, -2));
                        if (i + 1 < count) homeRecentList.addView(dividerLine());
                    }
                }
            }
            return;
        }

        // Silence stale maneuvers even while the old route remains visible.
        ridePreviewCard.setLine(guidingNow ? service.previewShape() : null);
        if (!demo && !guidingNow) {
            String status = service.routeStatus.isEmpty() ? "Đang xác định vị trí" : service.routeStatus;
            setTextIf(rideTurnGlyph, "◎");
            setTextIf(rideDistText, "—");
            setTextIf(rideActionText, service.canRetry() ? "Chưa có tuyến" : "Đang cập nhật");
            setTextIf(rideStreetText, status);
            setTextIf(rideSpeedPill, "— km/h");
            show(rideNextBar, false);
            show(rideVoiceBtn, false);
            setTextIf(rideEtaClock, "--:--");
            setTextIf(rideEtaSub, "");
            setTextIf(rideRemainText, status);
            setTextIf(rideDestText, service.destination == null ? "" : service.destination.title());
            setTextIf(rideDoneText, "");
            rideProgress.setProgress(0);
            ridePreviewCard.update(false, 0, "—", status, "", nowClock, "");
            setTextIf(rideHudCaption, service.bluetooth.mapStatus());
            if (!lastUpcomingKey.equals("pause:" + status)) {
                lastUpcomingKey = "pause:" + status;
                rideUpcomingList.removeAllViews();
                rideUpcomingList.addView(upcomingStepRow("◎", status, ""));
            }
            return;
        }
        // Active Guidance Cockpit (Screen 2)
        setTextIf(rideTurnGlyph, turnGlyph(turn));
        setTextIf(rideDistText, distText);
        setTextIf(rideActionText, demo ? "Mô phỏng dẫn đường" : turn == 4 ? "Cuối tuyến" : turnVerb(turn));
        setTextIf(rideStreetText, streetText);
        int spd = service.previewSpeed();
        setTextIf(rideSpeedPill, spd < 0 ? "-- km/h" : (Math.round(spd / 10f) + " km/h"));
        show(rideVoiceBtn, !demo);
        setTextIf(rideVoiceBtn, service.voiceEnabled() ? "🔊" : "🔇");

        show(rideNextBar, !nextShort.isEmpty());
        if (!nextShort.isEmpty()) {
            setTextIf(rideNextGlyph, service.drive != null && service.drive.nextTurn >= 0 ? turnGlyph(service.drive.nextTurn) : "↳");
            setTextIf(rideNextStreet, nextShort);
        }

        DriveRoute drv = service.drive;
        if (drv != null && !demo) {
            double remainM = Math.max(0, drv.road.meters - drv.along);
            double doneM = Math.max(0, drv.along);
            int prog = drv.road.meters > 1 ? (int) Math.round(Math.max(0, Math.min(1000, (doneM * 1000.0) / drv.road.meters))) : 0;
            if (rideProgress.getProgress() != prog) rideProgress.setProgress(prog);
            setTextIf(rideEtaClock, etaClock.isEmpty() ? "--:--" : etaClock);
            setTextIf(rideEtaSub, "  đến nơi");
            String dur = service.remainingSec > 0 ? PlaceSearch.durationLabel(service.remainingSec) + " · " : "";
            setTextIf(rideRemainText, dur + PlaceSearch.distanceLabel(remainM));
            setTextIf(rideDestText, "Tới " + (service.destination != null ? service.destination.title() : "điểm đến"));
            setTextIf(rideDoneText, "Đã đi " + PlaceSearch.distanceLabel(doneM));
        } else {
            int p = 0;
            if (rideProgress.getProgress() != p) rideProgress.setProgress(p);
            setTextIf(rideEtaClock, demo ? "DEMO" : nowClock);
            setTextIf(rideEtaSub, demo ? "  chế độ thử" : "  đang tìm tuyến");
            setTextIf(rideRemainText, demo ? "ESP32-S3" : (service.routeStatus.isEmpty() ? "Đang tính…" : "Chờ GPS"));
            setTextIf(rideDestText, demo ? "Tuyến mô phỏng trực tiếp"
                : service.destination != null ? ("Tới " + service.destination.title()) : "Đang dẫn đường");
            setTextIf(rideDoneText, demo ? "Dữ liệu mô phỏng" : "");
        }

        ridePreviewCard.update(true, turn, distText, streetText, nextShort, nowClock,
            etaClock.isEmpty() ? "" : ("Đến " + etaClock));
        setTextIf(rideHudCaption, ready
            ? ("ESP32-S3 · MTU " + service.bluetooth.mtu() + "\n" + service.bluetooth.mapStatus())
            : busy ? "ESP32-S3\nĐang kết nối…" : "ESP32-S3\nChưa kết nối");

        // Upcoming 2-3 maneuvers list on right side of Screen 2
        StringBuilder uk = new StringBuilder();
        if (drv != null && !demo) {
            uk.append(System.identityHashCode(drv)).append('|').append(drv.maneuverIndex).append('|').append(Math.round(drv.along / 25.0)).append('|').append(drv.steps.size());
        } else {
            uk.append(demo ? "DEMO" : "WAIT").append('|').append(turn);
        }
        String uKey = uk.toString();
        if (!uKey.equals(lastUpcomingKey)) {
            lastUpcomingKey = uKey;
            rideUpcomingList.removeAllViews();
            if (drv != null && !demo && drv.steps != null) {
                int added = 0;
                for (int i = drv.maneuverIndex; i < drv.steps.size() && added < 3; i++) {
                    DriveRoute.Step st = drv.steps.get(i);
                    double stAlong = (st.index >= 0 && st.index < drv.road.cumulative.length) ? drv.road.cumulative[st.index] : 0;
                    double deltaM = stAlong - drv.along;
                    if (deltaM <= 35) continue;
                    if (added > 0) rideUpcomingList.addView(dividerLine());
                    String name = st.street.isEmpty() ? turnVerb(st.turn) : st.street;
                    rideUpcomingList.addView(upcomingStepRow(turnGlyph(st.turn), name, PlaceSearch.distanceLabel(deltaM)));
                    added++;
                }
                if (added < 3 && service.destination != null) {
                    if (added > 0) rideUpcomingList.addView(dividerLine());
                    rideUpcomingList.addView(upcomingStepRow("⚑", service.destination.title(),
                        PlaceSearch.distanceLabel(Math.max(0, drv.road.meters - drv.along))));
                }
            } else if (demo) {
                rideUpcomingList.addView(upcomingStepRow("↱", "Đang mô phỏng tuyến", "Trực tiếp"));
                rideUpcomingList.addView(dividerLine());
                rideUpcomingList.addView(upcomingStepRow("⚑", "Kiểm tra đồng bộ HUD", "ESP32-S3"));
            } else {
                rideUpcomingList.addView(upcomingStepRow("◎", service.routeStatus.isEmpty() ? "Đang tính tuyến…" : service.routeStatus, ""));
            }
        }
    }

    private LinearLayout upcomingStepRow(String glyph, String title, String dist) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(9), 0, dp(9));
        TextView ic = text(glyph, 17, INK, true);
        ic.setGravity(Gravity.CENTER);
        row.addView(ic, new LinearLayout.LayoutParams(dp(24), -2));
        LinearLayout col = column();
        col.setPadding(dp(8), 0, 0, 0);
        TextView t = text(title, 14, INK, true);
        t.setMaxLines(1); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(t);
        if (!dist.isEmpty()) col.addView(text(dist, 12, MUTED, false));
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    private void addSectionTitle(LinearLayout parent, String title) {
        TextView tv = text(title, 13, GOOD, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(18); lp.bottomMargin = dp(8); lp.leftMargin = dp(4);
        parent.addView(tv, lp);
    }

    private LinearLayout groupedCard(LinearLayout parent) {
        LinearLayout view = column();
        view.setBackground(shapeBorder(CARD, borderInk(), 20));
        view.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        parent.addView(view, lp);
        return view;
    }

    private View dividerLine() {
        View v = new View(this);
        v.setBackgroundColor(borderInk());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        lp.topMargin = dp(4); lp.bottomMargin = dp(4);
        v.setLayoutParams(lp);
        return v;
    }

    private View heroDivider() {
        View v = new View(this);
        v.setBackgroundColor(0x28ffffff);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        lp.topMargin = dp(8); lp.bottomMargin = dp(8);
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout heroMenuRow(String icon, String label, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(8), dp(4), dp(8));
        row.setBackground(new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(0x33ffffff), null, shape(Color.WHITE, 12)));
        TextView ic = text(icon, 16, 0xffcbece4, false);
        ic.setGravity(Gravity.CENTER);
        row.addView(ic, new LinearLayout.LayoutParams(dp(24), -2));
        TextView lb = text(label, 15, Color.WHITE, true);
        lb.setPadding(dp(8), 0, 0, 0);
        row.addView(lb, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(text("›", 20, 0xffa8ded4, true), new LinearLayout.LayoutParams(-2, -2));
        row.setOnClickListener(click);
        return row;
    }

    private android.widget.Switch styledSwitch(String label, boolean checked, android.widget.CompoundButton.OnCheckedChangeListener listener) {
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setText(label);
        sw.setTextSize(15);
        sw.setTextColor(INK);
        sw.setMinHeight(dp(48));
        sw.setChecked(checked);
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new ColorStateList(states, new int[]{Color.WHITE, 0xffd2dae2}));
        sw.setTrackTintList(new ColorStateList(states, new int[]{GOOD, darkMode ? 0xff2f353d : 0xffc6d4d0}));
        sw.setOnCheckedChangeListener(listener);
        return sw;
    }

    private void styleHeroSwitch(android.widget.Switch sw) {
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new ColorStateList(states, new int[]{Color.WHITE, 0xffd2ece6}));
        sw.setTrackTintList(new ColorStateList(states, new int[]{0xff22c58b, 0x55000000}));
    }

    private LinearLayout subPageHeader(String title, String subtitle, TextView[] badgeHolder, Runnable onBack) {
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Button backBtn = button("‹", false, v -> { haptic(v); onBack.run(); });
        backBtn.setBackground(shapeBorder(CARD, borderInk(), 20));
        backBtn.setTextSize(23);
        backBtn.setPadding(0, 0, 0, dp(2));
        backBtn.setMinHeight(0);
        top.addView(backBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout tCol = column();
        tCol.setPadding(dp(12), 0, dp(8), 0);
        tCol.addView(text(title, 21, INK, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            tCol.addView(text(subtitle, 12, MUTED, false));
        }
        top.addView(tCol, new LinearLayout.LayoutParams(0, -2, 1));
        if (badgeHolder != null && badgeHolder.length > 0) {
            TextView pill = text("○ Chờ", 11, MUTED, true);
            pill.setBackground(shapeBorder(CARD, borderInk(), 14));
            pill.setPadding(dp(9), dp(5), dp(9), dp(5));
            top.addView(pill, new LinearLayout.LayoutParams(-2, -2));
            badgeHolder[0] = pill;
        }
        return top;
    }

    private LinearLayout settingsNavRow(String icon, int badgeBg, String title, String subtitle,
                                        TextView[] subHolder, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(10), dp(2), dp(10));
        row.setBackground(rippleBorderless());

        TextView badge = text(icon, 16, Color.WHITE, false);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(shape(badgeBg, 11));
        row.addView(badge, new LinearLayout.LayoutParams(dp(38), dp(38)));

        LinearLayout mid = column();
        mid.setPadding(dp(12), 0, dp(8), 0);
        mid.addView(text(title, 15, INK, true));
        TextView sub = text(subtitle, 12, MUTED, false);
        sub.setMaxLines(1);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mid.addView(sub);
        if (subHolder != null && subHolder.length > 0) subHolder[0] = sub;
        row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));

        TextView chev = text("›", 22, MUTED, false);
        chev.setPadding(dp(4), 0, dp(2), 0);
        row.addView(chev, new LinearLayout.LayoutParams(-2, -2));
        row.setOnClickListener(click);
        return row;
    }

    private void updateSdGallery(boolean ready) {
        if (service == null || sdShotsGrid == null) return;
        JSONObject info = service.bluetooth.sdListing();
        int dlPct = service.bluetooth.sdDownloadPct();
        String dlName = service.bluetooth.sdDownloadingName();
        String st = service.bluetooth.sdStatus();

        boolean sdOk = info != null && info.optBoolean("ready", false);
        int mb = info == null ? 0 : info.optInt("mb", 0);
        String cap = mb >= 1024 ? (((mb + 512) / 1024) + " GB") : (mb + " MB");
        setTextIf(sdHeaderBadge, !ready ? "○ Chưa nối" : sdOk ? ("● SD " + cap) : "○ Không SD");
        setColorIf(sdHeaderBadge, !ready ? MUTED : sdOk ? GOOD : WAIT);

        if (!ready) {
            setTextIf(sdCardSummary, "Chưa kết nối ESP32-S3");
            setTextIf(sdCardMetrics, "Hãy kết nối Bluetooth với ESP32-S3 để đọc thẻ nhớ MicroSD và xem ảnh chụp.");
        } else if (info == null) {
            setTextIf(sdCardSummary, st.isEmpty() ? "Bấm \"Làm mới\" để đọc thẻ nhớ SD" : st);
            setTextIf(sdCardMetrics, "Ảnh nén zlib RGB565 truyền qua BLE (~1 giây/ảnh) · Không cần Wi-Fi");
        } else if (!sdOk) {
            setTextIf(sdCardSummary, "ESP32 chưa gắn thẻ nhớ SD FAT32");
            setTextIf(sdCardMetrics, "Gắn thẻ MicroSD định dạng FAT32 vào khe TF trên ESP32-S3 rồi bấm Làm mới.");
        } else {
            long odoM = info.optLong("odo", 0L);
            String odoStr = odoM >= 1_000_000L ? ((odoM / 1000L) + " km")
                : String.format(java.util.Locale.US, "%.1f km", odoM / 1000.0);
            int oilKm = info.optInt("oil", 1500);
            int trips = info.optInt("trips", 0);
            int best = info.optInt("best", 0);
            int faces = info.optInt("faces", 0);
            setTextIf(sdCardSummary, "Thẻ nhớ MicroSD " + cap + " · ODO " + odoStr);
            setTextIf(sdCardMetrics, "Nhớt còn " + oilKm + " km · Max " + best + " km/h · "
                + trips + " chuyến CSV · " + faces + " ảnh nền");
        }

        boolean downloading = dlPct >= 0;
        show(sdTransferCard, downloading);
        if (downloading) {
            setTextIf(sdTransferText, "⬇ Đang tải " + dlName + " qua BLE… " + dlPct + "%");
            sdTransferBar.setProgress(dlPct);
        }
        sdCaptureBtn.setEnabled(ready && !downloading);
        sdRefreshBtn.setEnabled(ready && !downloading);

        JSONArray shots = (info != null && sdOk) ? info.optJSONArray("shots") : null;
        int count = shots == null ? 0 : shots.length();
        show(sdEmptyText, count == 0);

        StringBuilder key = new StringBuilder(darkMode ? "D" : "L").append(':').append(count);
        for (int i = 0; i < count; i++) {
            String n = shots.optString(i, "");
            key.append('|').append(n).append(':').append(cachedShotFile(n).isFile() ? '1' : '0');
        }
        String nextKey = key.toString();
        if (nextKey.equals(lastSdGridKey)) return;
        lastSdGridKey = nextKey;

        sdShotsGrid.removeAllViews();
        LinearLayout gridRow = null;
        for (int i = 0; i < count; i++) {
            final String shotName = shots.optString(i, "");
            if (shotName.isEmpty()) continue;
            if (i % 2 == 0) {
                gridRow = new LinearLayout(this);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) rlp.topMargin = dp(10);
                sdShotsGrid.addView(gridRow, rlp);
            }
            LinearLayout tile = column();
            tile.setBackground(shapeBorder(CARD, borderInk(), 16));
            tile.setPadding(dp(10), dp(10), dp(10), dp(10));
            tile.setGravity(Gravity.CENTER_HORIZONTAL);

            java.io.File cached = cachedShotFile(shotName);
            boolean hasCache = cached.isFile();
            if (hasCache) {
                android.graphics.Bitmap thumb = android.graphics.BitmapFactory.decodeFile(cached.getAbsolutePath());
                if (thumb != null) {
                    android.widget.ImageView iv = new android.widget.ImageView(this);
                    iv.setImageBitmap(thumb);
                    iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
                    iv.setBackground(shapeBorder(0xff0b0f14, borderInk(), 12));
                    iv.setPadding(dp(3), dp(3), dp(3), dp(3));
                    tile.addView(iv, new LinearLayout.LayoutParams(dp(92), dp(164)));
                } else {
                    hasCache = false;
                }
            }
            if (!hasCache) {
                LinearLayout ph = column();
                ph.setGravity(Gravity.CENTER);
                ph.setBackground(shapeBorder(darkMode ? 0xff0d1117 : SOFT, borderInk(), 12));
                ph.addView(text("🖼", 28, GOOD, false));
                TextView hint = text("Chạm tải ảnh", 11, MUTED, true);
                hint.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-2, -2);
                hlp.topMargin = dp(6);
                ph.addView(hint, hlp);
                tile.addView(ph, new LinearLayout.LayoutParams(dp(92), dp(164)));
            }

            TextView fn = text(shotName, 12, INK, true);
            fn.setMaxLines(1); fn.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-2, -2);
            flp.topMargin = dp(8);
            tile.addView(fn, flp);
            TextView tag = text(hasCache ? "✓ Sẵn sàng xem" : "⬇ Tải qua BLE", 10, hasCache ? GOOD : MUTED, true);
            tile.addView(tag);

            final boolean cachedNow = hasCache;
            tile.setOnClickListener(v -> {
                haptic(v);
                if (cachedNow) {
                    android.graphics.Bitmap full = android.graphics.BitmapFactory.decodeFile(cached.getAbsolutePath());
                    if (full != null) { showShotViewer(shotName, full); return; }
                }
                if (service == null || !service.bluetooth.downloadSdShot(shotName)) {
                    android.widget.Toast.makeText(this, "Chờ ESP32-S3 kết nối để tải ảnh", android.widget.Toast.LENGTH_SHORT).show();
                }
            });

            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i % 2 == 1) tlp.leftMargin = dp(10);
            gridRow.addView(tile, tlp);
        }
        if (count % 2 == 1 && gridRow != null) {
            LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(0, 1, 1);
            spLp.leftMargin = dp(10);
            gridRow.addView(new View(this), spLp);
        }
    }

    private Button settingsActionRow(String label, String suffix, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label + "   ›");
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setTextColor(INK);
        b.setTextSize(15);
        b.setBackground(rippleBorderless());
        b.setStateListAnimator(null);
        b.setMinHeight(dp(48));
        b.setPadding(dp(4), dp(6), dp(4), dp(6));
        b.setOnClickListener(click);
        return b;
    }

    private static String turnGlyph(int turn) {
        switch (turn) {
            case 1: return "↰";
            case 2: return "↱";
            case 3: return "↻";
            case 4: return "⚑";
            case 5: return "↶";
            case 6: return "↷";
            default: return "↑";
        }
    }

    private static String turnVerb(int turn) {
        switch (turn) {
            case 1: return "Rẽ trái vào";
            case 2: return "Rẽ phải vào";
            case 3: return "Vào vòng xuyến";
            case 4: return "Sắp đến đích";
            case 5: return "Quay đầu trái";
            case 6: return "Quay đầu phải";
            default: return "Đi thẳng theo";
        }
    }

    private String formatClock(long millis) {
        clockDate.setTime(millis);
        return clockFmt.format(clockDate);
    }

    private static void setTextIf(TextView view, CharSequence text) {
        CharSequence value = text == null ? "" : text;
        if (!android.text.TextUtils.equals(view.getText(), value)) view.setText(value);
    }

    private static void setColorIf(TextView view, int color) {
        if (view.getCurrentTextColor() != color) view.setTextColor(color);
    }

    private android.graphics.drawable.Drawable rippleBorderless() {
        return new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(darkMode ? 0x2622c58b : 0x220d4e47), null, shape(Color.WHITE, 12));
    }

    private void map(String title, int color, String detail, String action, View.OnClickListener click) {
        setTextIf(mapTitle, title);
        setColorIf(mapTitle, color);
        setTextIf(mapDetail, detail);
        show(mapAction, action != null);
        if (action != null) {
            setTextIf(mapAction, action);
            mapAction.setOnClickListener(click);
        }
    }

    private void chooseFirmware() {
        new AlertDialog.Builder(this).setTitle("Cập nhật firmware tùy chọn")
            .setMessage("Không cần cập nhật nếu HUD đang hoạt động. Chỉ chọn gói .mnav đã ký dành đúng cho LCD147.")
            .setNegativeButton("Hủy",null).setPositiveButton("Chọn tệp",(dialog,which)->pickFirmware()).show();
    }

    private void pickFirmware() {
        if(service!=null && service.demoActive())service.stopDemo();
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(picker, FIRMWARE); }
        catch (android.content.ActivityNotFoundException none) { watchDetail.setText("Không mở được trình chọn tệp."); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == WazeLink.REQUEST) {
            if (service != null) service.waze.result(result == RESULT_OK);
            changed();
            return;
        }
        if (request == PICTURE) {
            if (result == RESULT_OK && data != null && data.getData() != null) usePicture(data.getData());
            return;
        }
        if (request != FIRMWARE || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri chosen = data.getData();
        new Thread(() -> {
            byte[] image = null;
            try { image = FirmwarePackage.read(getContentResolver().openInputStream(chosen)); }
            catch (Exception invalid) { android.util.Log.w("WayDial", "Unusable update file", invalid); }
            byte[] read = image;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (read == null) {
                    if (service != null) service.bluetooth.firmwarePickerError("Tệp này không phải gói cập nhật WayDial (.mnav).");
                    return;
                }
                selected = read;
                install();
            });
        }, "WayDialFirmwareFile").start();
    }

    private LinearLayout dial(String name, int index) {
        LinearLayout view = column();
        view.setPadding(dp(10), dp(12), dp(10), dp(10));
        view.setGravity(Gravity.CENTER_HORIZONTAL);
        android.widget.ImageView picture = new android.widget.ImageView(this);
        picture.setImageResource(getResources().getIdentifier("face_" + index, "drawable", getPackageName()));
        picture.setClipToOutline(true);
        picture.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View face, android.graphics.Outline outline) { outline.setOval(0, 0, face.getWidth(), face.getHeight()); }
        });
        view.addView(picture, new LinearLayout.LayoutParams(dp(112), dp(112)));
        if (index == WayDialBle.PHOTO) {
            photo = picture;
            showPhoto();
        }
        TextView label = add(view, text(name, 15, INK, false));
        label.setGravity(Gravity.CENTER);
        view.setContentDescription(name);
        view.setOnClickListener(v -> {
            if (index == WayDialBle.PHOTO && !photoFile().exists()) choosePicture();
            else if (service != null) {
                service.bluetooth.chooseDial(index);
                android.widget.Toast.makeText(this,"Đã chọn "+name+" · Xem khi HUD chờ",android.widget.Toast.LENGTH_SHORT).show();
            }
        });
        return view;
    }

    private java.io.File photoFile() { return new java.io.File(getFilesDir(), "face.png"); }

    private void showPhoto() {
        android.graphics.Bitmap own = android.graphics.BitmapFactory.decodeFile(photoFile().getPath());
        if (own != null) photo.setImageBitmap(own);
    }

    private void choosePicture() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(picker, PICTURE); }
        catch (android.content.ActivityNotFoundException none) { dialDetail.setText("Không mở được trình chọn ảnh."); }
    }

    /** Crops the middle of the picture to the screen's 240 pixels; only that copy is kept and sent. */
    private void usePicture(Uri chosen) {
        new Thread(() -> {
            boolean made = false;
            try {
                android.graphics.Bitmap small = WatchPicture.square(getContentResolver(), chosen);
                try (java.io.OutputStream out = new java.io.FileOutputStream(photoFile())) {
                    small.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
                }
                try (java.io.OutputStream out = new java.io.FileOutputStream(new java.io.File(getFilesDir(), "face.z"))) {
                    out.write(WatchPicture.pack(small));
                }
                made = true;
            } catch (java.io.IOException | RuntimeException invalid) { android.util.Log.w("WayDial", "Unusable picture", invalid); }
            boolean usable = made;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (!usable) { dialDetail.setText("Không đọc được ảnh này. Hãy chọn ảnh khác."); return; }
                showPhoto();
                if (service != null) service.bluetooth.choosePicture();
            });
        }, "WayDialPicture").start();
    }

    private void allowMusic() {
        ComponentName access = new ComponentName(this, MusicListener.class);
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, access.flattenToString()));
                return;
            }
        } catch (android.content.ActivityNotFoundException | SecurityException none) { /* The list below has it too. */ }
        try {startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));}
        catch(android.content.ActivityNotFoundException|SecurityException unavailable){
            android.widget.Toast.makeText(this,"Tìm mục Truy cập thông báo trong Cài đặt Android",android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void install() {
        if (service == null || selected == null) return;
        byte[] image = selected;
        selected = null;
        service.bluetooth.beginUpdate(image);
    }

    @Override protected void onDestroy() {
        if (service != null) {
            service.bluetooth.setSdListener(null);
            service.detach(this);
        }
        searchHandler.removeCallbacksAndMessages(null);
        cancelActiveSearch();
        searches.shutdownNow();
        if(preview!=null)preview.release();
        if (bound) unbindService(link);
        super.onDestroy();
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private static void show(View view, boolean visible) {
        int next = visible ? View.VISIBLE : View.GONE;
        if (view.getVisibility() != next) view.setVisibility(next);
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private LinearLayout card(LinearLayout page) {
        LinearLayout view = column();
        view.setBackground(shapeBorder(CARD, borderInk(), 22));
        view.setElevation(dp(2));
        view.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        place.topMargin = dp(14);
        page.addView(view, place);
        return view;
    }

    // lucianLabs --rule 1px hairline border
    private int borderInk() { return darkMode ? 0xff303648 : 0xffe2e6ed; }

    private static int tintOf(int color, int alpha) {
        return (color & 0x00ffffff) | ((alpha & 255) << 24);
    }

    private GradientDrawable shape(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private GradientDrawable shapeBorder(int color, int stroke, float radius) {
        GradientDrawable shape = shape(color, radius);
        shape.setStroke(Math.max(1, dp(1)), stroke);
        return shape;
    }

    private GradientDrawable shapeTop(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        float r = dp(radius);
        shape.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        shape.setStroke(Math.max(1, dp(1)), borderInk());
        return shape;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setLineSpacing(0, 1.15f);
        return view;
    }

    private android.graphics.drawable.Drawable face(boolean main) {
        GradientDrawable bg = main ? shape(ACCENT, 12) : shapeBorder(SOFT, borderInk(), 12);
        return new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(main ? 0x33ffffff : tintOf(ACCENT, 36)), bg, null);
    }

    private Button button(String label, boolean main, View.OnClickListener click) {
        Button view = new Button(this);
        view.setText(label);
        view.setAllCaps(false);
        view.setTextSize(15);
        view.setLetterSpacing(-0.015f);
        view.setGravity(Gravity.CENTER);
        view.setTextColor(main ? Color.WHITE : INK);
        view.setStateListAnimator(null);
        view.setBackground(face(main));
        view.setMinHeight(dp(48));
        view.setOnClickListener(click);
        view.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == android.view.MotionEvent.ACTION_DOWN) {
                v.animate().cancel();
                v.animate().scaleX(0.975f).scaleY(0.975f).setDuration(110)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(2f)).start();
            } else if (act == android.view.MotionEvent.ACTION_UP || act == android.view.MotionEvent.ACTION_CANCEL) {
                v.animate().cancel();
                v.animate().scaleX(1f).scaleY(1f).setDuration(150)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(2f)).start();
            }
            return false;
        });
        return view;
    }

    private static <T extends View> T add(LinearLayout parent, T view) {
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (parent.getChildCount() > 0) place.topMargin = Math.round(10 * parent.getResources().getDisplayMetrics().density);
        parent.addView(view, place);
        return view;
    }
}
