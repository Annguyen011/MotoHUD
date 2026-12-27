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
    private int PAGE = 0xfff4f7f5, CARD = 0xffffffff, INK = 0xff152f2d, MUTED = 0xff647a75,
        GOOD = 0xff168455, WAIT = 0xffa65b18;
    private int SOFT = 0xffe5efeb;
    private boolean darkMode;
    private static final int[] COLORS={0xff007578,0xff1954be,0xff7041a4,0xffa23d25};
    private int ACCENT=COLORS[0];
    private Button driveButton, awakeChip, quickEspFab, voiceMuteBtn;
    private LinearLayout readyStrip, recentStrip, topOverlay, turnBanner, speedFab;
    private android.widget.HorizontalScrollView recentStripScroll;
    private String lastRecentKey = "";
    private android.widget.Switch wakeSwitch, motoSwitch, avoidHwySwitch, voiceSwitch, rainLockSwitch, autoBrightSwitch;
    private TextView badgeHud, badgeGps, badgeMap, bannerMain, bannerSub, bannerNext, speedFabVal;
    private final Button[] colors=new Button[4];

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

    private LinearLayout header,navigation,tabs,mapTools,espDrawer;
    private View drawerScrim;
    private Button expand;
    private boolean expanded, chromeHidden, drawerOpen;
    private void wide(boolean value){
        expanded=value;
        chromeHidden=value;
        if(service!=null)changed();
        expand.setText(value?"↙":"⛶");
    }
    private void openDrawer(boolean open) {
        drawerOpen = open;
        show(drawerScrim, open);
        show(espDrawer, open);
        if (open) {
            espDrawer.setTranslationX(dp(320));
            espDrawer.animate().translationX(0).setDuration(200).start();
            if (service != null) changed();
        }
    }
    @Override public void onBackPressed(){
        if (drawerOpen) { openDrawer(false); return; }
        if (chromeHidden) { chromeHidden = false; expanded = false; if (service != null) changed(); return; }
        super.onBackPressed();
    }
    private void choosePin(DriveApi.Destination place) {
        if(service==null || service.demoActive() || service.navigating || (service.destination!=null && !service.inspecting))return;
        loadRecent();
        if(expanded)wide(false);
        recent.removeIf(old->NavEngine.distance(old,place)<5 && old.label.equals(place.label));
        recent.add(0,place);
        if(recent.size()>12)recent.remove(recent.size()-1);
        saveRecent();
        preview.recenter();
        service.selectPlace(place);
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
                    searchHandler.postDelayed(debounceRef[0], 250);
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

    private final ServiceConnection link = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            service = ((NavigationService.Link) binder).service();
            service.attach(MainActivity.this);
            service.previewActive(visible);
            begin();
        }
        @Override public void onServiceDisconnected(ComponentName name) { service = null; }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        asked = saved != null;
        android.content.SharedPreferences appearancePrefs = getSharedPreferences("appearance", MODE_PRIVATE);
        ACCENT = appearancePrefs.getInt("accent", COLORS[0]);
        darkMode = appearancePrefs.getBoolean("dark", false);
        if (darkMode) {
            PAGE = 0xff0d1516;
            CARD = 0xff162324;
            INK = 0xffeef6f4;
            MUTED = 0xff93aca8;
            SOFT = 0xff223335;
            GOOD = 0xff36c98e;
            WAIT = 0xfff3b15c;
        }
        LinearLayout root = column();
        root.setBackgroundColor(PAGE);
        root.setFitsSystemWindows(true);
        header = new LinearLayout(this);
        header.setBackgroundColor(CARD);
        header.setElevation(dp(4));
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(18),dp(10),dp(14),dp(10));
        LinearLayout brand=column();
        brand.addView(text("ESP32-S3 HUD",22,INK,true));
        locationTitle=text("Cài đặt & điều khiển màn hình",13,MUTED,false);
        brand.addView(locationTitle);
        header.addView(brand,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        connectionButton=button("Kết nối HUD",false,v->{
            showPage(false);
            if(service!=null && !service.bluetooth.isReady() && !service.bluetooth.busy()) service.bluetooth.retryNow();
        });
        header.addView(connectionButton,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(44)));
        root.addView(header);

        // Full-bleed Google Maps 1:1 canvas: tap map to hide/show overlays cleanly.
        home = new FrameLayout(this);
        home.setBackgroundColor(darkMode ? 0xff111c1e : 0xffedf2ef);
        preview=new MapPreview(this);
        preview.onPin=this::choosePin;
        preview.onTap=() -> {
            if (drawerOpen) { openDrawer(false); return; }
            chromeHidden = !chromeHidden;
            expanded = chromeHidden;
            if (service != null) changed();
        };
        preview.routeColor=ACCENT;
        home.addView(preview,new FrameLayout.LayoutParams(-1,-1));

        // Top floating overlay: search bar + quick ESP pill + status/category chips + emerald turn banner.
        topOverlay = column();
        topOverlay.setPadding(dp(12), dp(10), dp(12), 0);

        searchButton=button("Tìm điểm đến trên MotoHUD…",false,v->{weatherSearch=false;originSearch=false;searchDialog();});
        searchButton.setBackground(shapeBorder(CARD, borderInk(), 26));
        searchButton.setElevation(dp(8));
        searchButton.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        searchButton.setPadding(dp(16),0,dp(12),0);
        searchButton.setTextSize(15);
        searchButton.setCompoundDrawablesRelativeWithIntrinsicBounds(android.R.drawable.ic_menu_search,0,0,0);
        searchButton.setCompoundDrawableTintList(ColorStateList.valueOf(ACCENT));
        searchButton.setCompoundDrawablePadding(dp(10));
        searchRow=new LinearLayout(this);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchButton.setSingleLine();
        searchRow.addView(searchButton,new LinearLayout.LayoutParams(0,dp(50),1));
        originButton=button("Điểm đi",false,v->{
            if(service==null || !service.inspecting)return;
            weatherSearch=false;
            service.pauseForOriginSearch();
            originSearch=true;
            searchDialog();
        });
        originButton.setBackground(shapeBorder(CARD, borderInk(), 24));
        originButton.setElevation(dp(6));
        originButton.setTextSize(13);
        originButton.setSingleLine();
        originButton.setPadding(dp(12),0,dp(12),0);
        LinearLayout.LayoutParams originLp = new LinearLayout.LayoutParams(-2, dp(48));
        originLp.leftMargin = dp(6);
        searchRow.addView(originButton, originLp);
        show(originButton,false);
        quickEspFab = button("☰", false, v -> openDrawer(true));
        quickEspFab.setBackground(shapeBorder(CARD, borderInk(), 25));
        quickEspFab.setElevation(dp(8));
        quickEspFab.setTextSize(20);
        quickEspFab.setTypeface(Typeface.DEFAULT_BOLD);
        quickEspFab.setSingleLine();
        quickEspFab.setPadding(0, 0, 0, 0);
        quickEspFab.setMinHeight(0);
        LinearLayout.LayoutParams espLp = new LinearLayout.LayoutParams(dp(50), dp(50));
        espLp.leftMargin = dp(8);
        searchRow.addView(quickEspFab, espLp);
        topOverlay.addView(searchRow,new LinearLayout.LayoutParams(-1,-2));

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
        badgeHud.setOnClickListener(v -> showPage(false));
        badgeMap.setOnClickListener(v -> {
            if (service != null && service.bluetooth != null && service.bluetooth.basicMode()) {
                service.bluetooth.setBasicMode(false);
                android.widget.Toast.makeText(this, "Đã bật truyền bản đồ lên ESP32", android.widget.Toast.LENGTH_SHORT).show();
                changed();
            } else {
                showPage(false);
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

        // Google Maps-style emerald live maneuver banner floating at top during guidance / demo.
        turnBanner = column();
        turnBanner.setBackground(shape(0xff0d7a5f, 20));
        turnBanner.setElevation(dp(10));
        turnBanner.setPadding(dp(16), dp(14), dp(14), dp(14));
        LinearLayout bannerRow = new LinearLayout(this);
        bannerRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout bannerTextCol = column();
        bannerMain = text("↑  Đi thẳng", 21, Color.WHITE, true);
        bannerSub = text("", 14, 0xffd5f5ec, false);
        bannerSub.setMaxLines(1);
        bannerSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bannerTextCol.addView(bannerMain);
        bannerTextCol.addView(bannerSub);
        bannerRow.addView(bannerTextCol, new LinearLayout.LayoutParams(0, -2, 1));
        voiceMuteBtn = button("🔊", false, v -> {
            if (service == null) return;
            service.setVoiceEnabled(!service.voiceEnabled());
        });
        voiceMuteBtn.setBackground(shape(0xff085945, 20));
        voiceMuteBtn.setTextColor(Color.WHITE);
        voiceMuteBtn.setTextSize(17);
        voiceMuteBtn.setPadding(0, 0, 0, 0);
        voiceMuteBtn.setMinHeight(0);
        LinearLayout.LayoutParams vmLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        vmLp.leftMargin = dp(8);
        bannerRow.addView(voiceMuteBtn, vmLp);
        turnBanner.addView(bannerRow, new LinearLayout.LayoutParams(-1, -2));
        bannerNext = text("", 13, Color.WHITE, true);
        bannerNext.setBackground(shape(0xff085945, 10));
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

        home.addView(topOverlay, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        // Floating circular map controls on the right edge (Google Maps FAB style).
        mapTools=column();
        Button plus=button("+",false,v->preview.zoomBy(1.3f));
        Button minus=button("−",false,v->preview.zoomBy(1/1.3f));
        Button gps=button("◎",false,v->preview.recenter());
        gps.setTextSize(18);gps.setSingleLine();gps.setPadding(0,0,0,0);
        fitButton=button("⤢",false,v->preview.fitRoute());
        fitButton.setTextSize(16);fitButton.setSingleLine();fitButton.setPadding(0,0,0,0);
        expand=button("⛶",false,v->wide(!expanded));
        expand.setTextSize(16);expand.setSingleLine();expand.setPadding(0,0,0,0);
        for(Button action:new Button[]{expand,fitButton,plus,minus,gps}) {
            action.setBackground(shapeBorder(darkMode ? 0xee162324 : 0xf7ffffff, borderInk(), 23));
            action.setElevation(dp(6));
            action.setMinHeight(0);
            LinearLayout.LayoutParams item=new LinearLayout.LayoutParams(dp(46),dp(46));
            item.bottomMargin=dp(8); mapTools.addView(action,item);
        }
        show(fitButton,false);
        FrameLayout.LayoutParams toolPos=new FrameLayout.LayoutParams(dp(46),-2,Gravity.END|Gravity.CENTER_VERTICAL);
        toolPos.rightMargin=dp(12); home.addView(mapTools,toolPos);

        // Bottom stack: floating circular speedometer + attribution + rounded Google Maps bottom sheet.
        LinearLayout bottomStack = column();
        LinearLayout hudRow = new LinearLayout(this);
        hudRow.setGravity(Gravity.BOTTOM);
        hudRow.setPadding(dp(12), 0, dp(12), dp(8));
        speedFab = column();
        speedFab.setGravity(Gravity.CENTER);
        speedFab.setBackground(shapeBorder(darkMode ? 0xf0162324 : 0xf7ffffff, borderInk(), 31));
        speedFab.setElevation(dp(6));
        speedFabVal = text("--", 20, ACCENT, true);
        speedFabVal.setGravity(Gravity.CENTER);
        TextView speedUnit = text("km/h", 10, MUTED, true);
        speedUnit.setGravity(Gravity.CENTER);
        speedFab.addView(speedFabVal);
        speedFab.addView(speedUnit);
        hudRow.addView(speedFab, new LinearLayout.LayoutParams(dp(62), dp(62)));
        View spacer = new View(this);
        hudRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        TextView attribution=text("© OpenFreeMap · OSM",10,INK,false);
        attribution.setBackground(shape(darkMode ? 0xbb0d1516 : 0xccffffff, 8));
        attribution.setPadding(dp(8),dp(3),dp(8),dp(3));
        hudRow.addView(attribution,new LinearLayout.LayoutParams(-2,-2));
        bottomStack.addView(hudRow, new LinearLayout.LayoutParams(-1, -2));

        navigation = column();
        navigation.setBackground(shapeTop(CARD, 26));
        navigation.setElevation(dp(12));
        navigation.setPadding(dp(18), dp(10), dp(18), dp(14));
        View handle = new View(this);
        handle.setBackground(shape(borderInk(), 3));
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(38), dp(4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(10);
        navigation.addView(handle, handleLp);
        LinearLayout glance=new LinearLayout(this);glance.setGravity(Gravity.CENTER_VERTICAL);
        navTitle=text("Chờ GPS",19,INK,true);
        glance.addView(navTitle,new LinearLayout.LayoutParams(0,-2,1));
        speedTitle=text("-- km/h",16,ACCENT,true);
        speedTitle.setBackground(shapeBorder(tintOf(ACCENT, 26), tintOf(ACCENT, 80), 14));
        speedTitle.setPadding(dp(10), dp(4), dp(10), dp(4));
        glance.addView(speedTitle);
        navigation.addView(glance);
        mapTitle=add(navigation,text("Sẵn sàng",14,INK,true));
        mapDetail=add(navigation,text("",13,MUTED,false));
        routeChoicesScroll=new android.widget.HorizontalScrollView(this);
        routeChoicesScroll.setHorizontalScrollBarEnabled(false);
        routeChoices=new LinearLayout(this);
        routeChoicesScroll.addView(routeChoices);
        add(navigation,routeChoicesScroll);
        show(routeChoicesScroll,false);
        mapAction=add(navigation,button("",false,v->{}));
        awakeChip=add(navigation,button("",false,v->{
            stayAwake=!stayAwake;
            getSharedPreferences("appearance",MODE_PRIVATE).edit().putBoolean("awake",stayAwake).apply();
            if(wakeSwitch!=null)wakeSwitch.setChecked(stayAwake);
            changed();
        }));
        awakeChip.setTextSize(13);
        awakeChip.setSingleLine();
        show(awakeChip,false);
        LinearLayout actions=add(navigation,new LinearLayout(this));
        bottomStack.addView(navigation, new LinearLayout.LayoutParams(-1, -2));
        home.addView(bottomStack, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        driveButton=button("Đi đến đây",true,v->{
            if(service!=null && service.awaitingGps()){
                startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                return;
            }
            if(service==null || !service.canRetry()){startSelected();return;}
            new AlertDialog.Builder(this).setTitle("Chọn dịch vụ chỉ đường")
                .setMessage("Valhalla tính tuyến ô tô bằng hệ thống khác. Nếu chọn, vị trí và điểm đến sẽ được gửi tới valhalla1.openstreetmap.de cho chuyến này, kể cả khi tính lại tuyến.")
                .setPositiveButton("Dùng Valhalla",(d,w)->{
                    if(service!=null && service.canRetry()){service.useValhalla=true;startSelected();}
                }).setNeutralButton("Thử OSRM",(d,w)->{
                    if(service!=null && service.canRetry()){service.useValhalla=false;service.alternate=!service.alternate;startSelected();}
                }).setNegativeButton("Đóng",null).show();
        });
        driveButton.setSingleLine(); driveButton.setPadding(dp(4),0,dp(4),0);
        driveButton.setTypeface(Typeface.DEFAULT_BOLD);
        actions.addView(driveButton,new LinearLayout.LayoutParams(0,dp(54),1));
        show(driveButton,false);
        demoButton=button("▶  Chạy demo",true,v->{
            if(service==null)return;
            if(service.destination!=null)service.cancelDrive();
            else if(service.demoActive())service.stopDemo();
            else service.startDemo();
        });
        demoButton.setPadding(dp(4),0,dp(4),0);
        actions.addView(demoButton,new LinearLayout.LayoutParams(0,dp(54),1));
        mapTitle.setMaxLines(2); mapDetail.setMaxLines(4); locationTitle.setMaxLines(1);
        mapTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        navTitle.setTextSize(19); speedTitle.setTextSize(19);
        FrameLayout content=new FrameLayout(this);
        content.addView(home,new FrameLayout.LayoutParams(-1,-1));
        root.addView(content,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout page = column();
        page.setPadding(dp(16), dp(2), dp(16), dp(20));

        android.content.SharedPreferences options=getSharedPreferences("appearance",MODE_PRIVATE);
        stayAwake=options.getBoolean("awake",false);
        LinearLayout trip=card(page);
        add(trip,text("Dẫn đường & ESP32 thông minh",18,INK,true));
        motoSwitch = new android.widget.Switch(this);
        motoSwitch.setText("Chế độ xe máy (Valhalla)");
        motoSwitch.setTextSize(15); motoSwitch.setTextColor(INK); motoSwitch.setMinHeight(dp(46));
        motoSwitch.setChecked(options.getBoolean("moto_mode", true));
        motoSwitch.setOnCheckedChangeListener((v, on) -> {
            if (service != null && service.motorcycleMode != on) service.setMotorcycleMode(on);
        });
        add(trip, motoSwitch);
        avoidHwySwitch = new android.widget.Switch(this);
        avoidHwySwitch.setText("Tránh đường cao tốc / thu phí");
        avoidHwySwitch.setTextSize(15); avoidHwySwitch.setTextColor(INK); avoidHwySwitch.setMinHeight(dp(46));
        avoidHwySwitch.setChecked(options.getBoolean("avoid_hwy", true));
        avoidHwySwitch.setOnCheckedChangeListener((v, on) -> {
            if (service != null && service.avoidHighways != on) service.setAvoidHighways(on);
        });
        add(trip, avoidHwySwitch);
        voiceSwitch = new android.widget.Switch(this);
        voiceSwitch.setText("Giọng nói nhắc rẽ tiếng Việt");
        voiceSwitch.setTextSize(15); voiceSwitch.setTextColor(INK); voiceSwitch.setMinHeight(dp(46));
        voiceSwitch.setChecked(options.getBoolean("voice", true));
        voiceSwitch.setOnCheckedChangeListener((v, on) -> {
            if (service != null && service.voiceEnabled() != on) service.setVoiceEnabled(on);
        });
        add(trip, voiceSwitch);
        rainLockSwitch = new android.widget.Switch(this);
        rainLockSwitch.setText("Khóa cảm ứng đi mưa (ESP32)");
        rainLockSwitch.setTextSize(15); rainLockSwitch.setTextColor(INK); rainLockSwitch.setMinHeight(dp(46));
        rainLockSwitch.setOnCheckedChangeListener((v, on) -> {
            if (service != null && service.bluetooth.rainLock() != on) service.bluetooth.setRainLock(on);
        });
        add(trip, rainLockSwitch);
        autoBrightSwitch = new android.widget.Switch(this);
        autoBrightSwitch.setText("Tự động sáng Ngày / Đêm (ESP32)");
        autoBrightSwitch.setTextSize(15); autoBrightSwitch.setTextColor(INK); autoBrightSwitch.setMinHeight(dp(46));
        autoBrightSwitch.setChecked(true);
        autoBrightSwitch.setOnCheckedChangeListener((v, on) -> {
            if (service != null && service.bluetooth.autoBright() != on) service.bluetooth.setAutoBright(on);
        });
        add(trip, autoBrightSwitch);
        wakeSwitch=new android.widget.Switch(this);
        wakeSwitch.setText("Giữ sáng điện thoại");wakeSwitch.setTextSize(16);wakeSwitch.setTextColor(INK);
        wakeSwitch.setMinHeight(dp(48));wakeSwitch.setChecked(stayAwake);
        wakeSwitch.setOnCheckedChangeListener((v,on)->{
            stayAwake=on;
            options.edit().putBoolean("awake",on).apply();
            changed();
        });
        add(trip,wakeSwitch);
        add(trip,text("Chỉ giữ sáng khi MotoHUD đang mở và có tuyến thật.",13,MUTED,false));
        android.widget.Switch nightSwitch = new android.widget.Switch(this);
        nightSwitch.setText("Giao diện tối (đi đêm)");
        nightSwitch.setTextSize(16);
        nightSwitch.setTextColor(INK);
        nightSwitch.setMinHeight(dp(48));
        nightSwitch.setChecked(darkMode);
        nightSwitch.setOnCheckedChangeListener((v, on) -> {
            if (on == darkMode) return;
            options.edit().putBoolean("dark", on).apply();
            recreate();
        });
        add(trip, nightSwitch);
        LinearLayout style=card(page);
        add(style,text("Cá nhân hóa",21,INK,true));
        add(style,text("Màu nút và tuyến đường trên điện thoại",14,MUTED,false));
        LinearLayout palette=add(style,new LinearLayout(this));
        String[] colorNames={"Ngọc","Lam","Tím","Gạch"};
        for(int i=0;i<COLORS.length;i++){
            int index=i;
            Button swatch=colors[i]=button(colorNames[i],true,v->{
                ACCENT=COLORS[index];
                getSharedPreferences("appearance",MODE_PRIVATE).edit().putInt("accent",ACCENT).apply();
                applyPalette();
            });
            swatch.setTextSize(13);swatch.setPadding(0,0,0,0);
            swatch.setContentDescription("Màu "+colorNames[i]);
            LinearLayout.LayoutParams sw=new LinearLayout.LayoutParams(0,dp(48),1);
            if(i>0)sw.leftMargin=dp(6);
            palette.addView(swatch,sw);
        }
        LinearLayout faces = card(page);
        add(faces, text("Mặt đồng hồ khi chờ", 18, INK, true));
        clockDetail=add(faces,text("Đồng bộ khi kết nối",14,INK,false));
        add(faces,button("Đồng bộ giờ điện thoại",true,v->setHudTime(0)));
        add(faces,button("Đặt giờ thủ công",false,v->{
            java.util.Calendar now=java.util.Calendar.getInstance();
            new android.app.TimePickerDialog(this,(picker,h,m)->{
                java.util.Calendar time=java.util.Calendar.getInstance();
                long base=time.getTimeInMillis();
                time.set(java.util.Calendar.HOUR_OF_DAY,h);
                time.set(java.util.Calendar.MINUTE,m);
                time.set(java.util.Calendar.SECOND,0);
                time.set(java.util.Calendar.MILLISECOND,0);
                setHudTime(time.getTimeInMillis()-base);
            },now.get(java.util.Calendar.HOUR_OF_DAY),now.get(java.util.Calendar.MINUTE),true).show();
        }));
        dialDetail = add(faces, text("", 15, MUTED, false));
        String[] styles = {"Số lớn", "Kim cổ điển", "Vòng màu", "Ảnh của tôi"};
        LinearLayout row = null;
        for (int i = 0; i < styles.length; i++) {
            if (i % 2 == 0) row = add(faces, new LinearLayout(this));
            row.addView(dials[i] = dial(styles[i], i), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            ((LinearLayout.LayoutParams) dials[i].getLayoutParams()).leftMargin = i % 2 == 0 ? 0 : dp(10);
        }
        add(faces, button("Chọn ảnh làm mặt đồng hồ", true, v -> choosePicture()));

        LinearLayout watch = card(page);
        watchTitle = add(watch, text("Đồng hồ", 18, INK, true));
        watchDetail = add(watch, text("", 15, MUTED, false));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(ACCENT));
        watch.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(20)));
        add(watch,button("Bảo trì firmware  ·  tùy chọn",false,v->{
            maintenanceOpen=!maintenanceOpen;changed();
        }));
        update = add(watch, button("Chọn tệp firmware (.mnav)", false, v -> chooseFirmware()));
        show(update,false);
        connect = add(watch, button("Tìm đồng hồ", true, v -> { if (service != null) service.bluetooth.retryNow(); }));
        basicBle = add(watch, button("BLE cơ bản: Tắt", false, v -> {
            if (service != null) service.bluetooth.setBasicMode(!service.bluetooth.basicMode());
        }));
        add(watch, text("Dùng BLE cơ bản để kiểm tra hướng rẽ và tốc độ, không truyền ảnh hoặc bản đồ HUD.", 13, MUTED, false));
        devices = column();
        watch.addView(devices);
        forget = add(watch, button("Quên đồng hồ này", false, v -> new AlertDialog.Builder(this)
            .setTitle("Quên đồng hồ này?").setMessage("Bản đồ sẽ ngừng gửi cho đến khi bạn tìm và chọn lại đồng hồ.")
            .setNegativeButton("Giữ lại", null)
            .setPositiveButton("Quên", (dialog, which) -> { if (service != null) service.bluetooth.disconnect(); }).show()));

        LinearLayout hudDisplay = card(page);
        add(hudDisplay, text("Màn hình ESP32", 18, INK, true));
        hudMapStatus = add(hudDisplay, text("Chưa kết nối HUD", 14, MUTED, false));
        String[] screens = {"Bản đồ 3D", "Chỉ đường", "Xe 3D", "Đồng hồ", "Thời tiết", "Nhạc"};
        LinearLayout displayRow = null;
        for (int i=0;i<screens.length;i++) {
            if (i % 2 == 0) displayRow = add(hudDisplay, new LinearLayout(this));
            final int selection=i;
            Button choice=button(screens[i], false, v -> {
                if(service==null)return;
                if(selection>=3){
                    if(service.destination!=null){
                        android.widget.Toast.makeText(this,"Đóng tuyến để mở tiện ích",android.widget.Toast.LENGTH_SHORT).show();return;
                    }
                    if(service.demoActive())service.stopDemo();
                    if(selection>=4)utility(selection);
                    else service.bluetooth.chooseView(3);
                    return;
                }
                if(!service.bluetooth.chooseView(selection))return;
                if(service.destination==null && !service.demoActive() && !service.previewGuidance()){
                    new AlertDialog.Builder(this).setTitle(screens[selection])
                        .setMessage("Đã chọn chế độ lái. Khi chờ, HUD tự trở về đồng hồ. Xem thử bằng tuyến mô phỏng?")
                        .setNegativeButton("Để sau",null).setPositiveButton("Chạy demo",(d,w)->{
                            if(service!=null && service.destination==null && !service.previewGuidance()){
                                showPage(true);service.startDemo();
                            }
                        }).show();
                }else showPage(true);
            });
            choice.setPadding(dp(3),dp(6),dp(3),dp(6));choice.setTextSize(15);
            choice.setMinHeight(dp(54));
            hudViews[i]=choice;
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1);
            if (i%2==1) lp.leftMargin=dp(8);
            displayRow.addView(choice,lp);
        }
        add(hudDisplay, text("Chạm cạnh dưới đồng hồ trên HUD để mở 6 tiện ích. BLE cơ bản hỗ trợ thời tiết và nhạc. Tắt BLE cơ bản nếu cần truyền ảnh và bản đồ.", 13, MUTED, false));

        LinearLayout source = card(page);
        add(source, text("Nguồn chỉ đường", 18, INK, true));
        wazeDetail = add(source, text("Chưa cấp quyền Waze Data API.", 15, MUTED, false));
        wazeConnect = add(source, button("Kết nối Waze Mod", true, v -> {
            if (service != null) service.waze.choose(this);
        }));
        wazeDisconnect = add(source, button("Ngắt liên kết Waze", false, v -> {
            if (service != null) { service.waze.disable(); changed(); }
        }));
        show(wazeDisconnect,false);

        LinearLayout vehicle = card(page);
        add(vehicle, text("Loại xe", 18, INK, true));
        add(vehicle, text("Xe hiện trên màn Xe 3D của đồng hồ.", 15, MUTED, false));
        LinearLayout choices = add(vehicle, new LinearLayout(this));
        String[] names = {"Xe máy", "Ô tô", "Taxi"};
        for (int i = 0; i < names.length; i++) {
            int choice = i;
            vehicles[i] = button(names[i], false, v -> { if (service != null) service.bluetooth.chooseVehicle(choice); });
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) place.leftMargin = dp(8);
            choices.addView(vehicles[i], place);
        }

        LinearLayout forecastCard=card(page);
        add(forecastCard,text("Thời tiết",20,INK,true));
        forecast=add(forecastCard,text("Chờ dữ liệu",17,INK,true));
        weatherLink=add(forecastCard,text("",13,MUTED,false));
        LinearLayout area=add(forecastCard,new LinearLayout(this));
        area.addView(button("Vị trí GPS",false,v->{if(service!=null)service.weatherFor(null);}),new LinearLayout.LayoutParams(0,-2,1));
        area.addView(button("Chọn nơi",false,v->{weatherSearch=true;originSearch=false;searchDialog();}),new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout weatherActions=add(forecastCard,new LinearLayout(this));
        weatherActions.addView(button("Làm mới",false,v->{if(service!=null)service.refreshWeather();}),new LinearLayout.LayoutParams(0,-2,1));
        weatherHud=button("Lên HUD",true,v->utility(4));
        weatherActions.addView(weatherHud,new LinearLayout.LayoutParams(0,-2,1));
        add(forecastCard,text("Open-Meteo · Tọa độ làm tròn 0,1°. Chọn nơi áp dụng trong phiên này.",12,MUTED,false));

        musicCard=card(page);
        add(musicCard,text("Nhạc trên điện thoại",20,INK,true));
        nowPlaying=add(musicCard,text("",16,INK,true));
        nowPlaying.setMaxLines(3);
        playerHint=add(musicCard,text("",13,MUTED,false));
        permissionMusic=add(musicCard,button("Cấp quyền truy cập thông báo",true,v->allowMusic()));
        LinearLayout playback=add(musicCard,new LinearLayout(this));
        String[] labels={"Trước","Phát","Sau","− Âm lượng","+ Âm lượng"};
        for(int k=0;k<labels.length;k++){
            if(k==3)playback=add(musicCard,new LinearLayout(this));
            final int command=k+1;
            Button key=button(labels[k],false,v->{
                if(service!=null){service.extras.music.tap(command);changed();}
            });
            key.setPadding(dp(2),0,dp(2),0);key.setTextSize(14);
            playback.addView(key,new LinearLayout.LayoutParams(0,dp(50),1));
            playerKeys[k]=key;
        }
        musicHud=add(musicCard,button("Hiện nhạc trên HUD",true,v->utility(5)));
        add(musicCard,button("Tìm lại trình phát",false,v->{
            if(service!=null){service.extras.music.sync();changed();}
        }));

        TextView hint = text("Vuốt xuống để xem điện thoại, pin và mạng. Chạm giữa HUD để đổi mặt đồng hồ khi chờ hoặc chuyển bản đồ và mũi tên khi dẫn đường. Vuốt ngang để đổi màn. Vuốt lên để chỉnh sáng, vuốt xuống để đóng.", 14, MUTED, false);
        hint.setPadding(dp(4), dp(20), dp(4), 0);
        page.addView(hint);
        TextView credit = text("Bản đồ: OpenFreeMap © OpenMapTiles, dữ liệu © OpenStreetMap. Thời tiết: Open-Meteo.com (CC BY 4.0).", 12, MUTED, false);
        credit.setPadding(dp(4), dp(12), dp(4), 0);
        page.addView(credit);
        TextView thanks=text("MotoHUD · mã nguồn dựa trên WayDial (MIT) — trungtranchplay.",12,MUTED,false);
        page.addView(thanks);

        // Prioritize connection, road view and clock. Leave optional tools collapsed.
        page.removeView(watch);page.addView(watch,0);
        page.removeView(hudDisplay);page.addView(hudDisplay,1);
        page.removeView(style);page.removeView(vehicle);page.removeView(source);
        page.removeView(forecastCard);page.addView(forecastCard,2);
        page.removeView(musicCard);page.addView(musicCard,3);
        int optionalAt=page.indexOfChild(hint);
        LinearLayout more=column();
        more.addView(style);more.addView(vehicle);
        if(Build.VERSION.SDK_INT>=29)more.addView(source);
        show(more,false);
        Button advanced=button("Tùy chọn khác  ＋",false,v->{
            boolean open=more.getVisibility()!=View.VISIBLE;
            show(more,open);
            ((Button)v).setText(open?"Thu gọn  −":"Tùy chọn khác  ＋");
        });
        page.addView(advanced,optionalAt);page.addView(more,optionalAt+1);
        settingsScroll=new ScrollView(this);
        settingsScroll.setFillViewport(true);
        settingsScroll.addView(page);

        // Slide-over right drawer for ESP32-S3 settings (opened via top-right ☰ button).
        drawerScrim = new View(this);
        drawerScrim.setBackgroundColor(0x88000000);
        drawerScrim.setOnClickListener(v -> openDrawer(false));
        show(drawerScrim, false);
        content.addView(drawerScrim, new FrameLayout.LayoutParams(-1, -1));

        espDrawer = column();
        espDrawer.setBackgroundColor(PAGE);
        espDrawer.setElevation(dp(16));
        LinearLayout drawerHeader = new LinearLayout(this);
        drawerHeader.setBackgroundColor(CARD);
        drawerHeader.setElevation(dp(4));
        drawerHeader.setGravity(Gravity.CENTER_VERTICAL);
        drawerHeader.setPadding(dp(16), dp(12), dp(12), dp(12));
        LinearLayout dBrand = column();
        dBrand.addView(text("Cài đặt ESP32-S3", 19, INK, true));
        dBrand.addView(text("HUD · BLE · Giao diện", 12, MUTED, false));
        drawerHeader.addView(dBrand, new LinearLayout.LayoutParams(0, -2, 1));
        Button drawerDemo = button("▶ Demo", false, v -> {
            openDrawer(false);
            if (service == null) return;
            if (service.demoActive()) service.stopDemo();
            else if (service.destination == null) service.startDemo();
        });
        drawerDemo.setTextSize(12);
        drawerDemo.setSingleLine();
        drawerDemo.setPadding(dp(10), 0, dp(10), 0);
        drawerDemo.setMinHeight(0);
        LinearLayout.LayoutParams ddLp = new LinearLayout.LayoutParams(-2, dp(38));
        ddLp.rightMargin = dp(8);
        drawerHeader.addView(drawerDemo, ddLp);
        Button closeDrawer = button("✕", false, v -> openDrawer(false));
        closeDrawer.setTextSize(16);
        closeDrawer.setPadding(0, 0, 0, 0);
        closeDrawer.setMinHeight(0);
        drawerHeader.addView(closeDrawer, new LinearLayout.LayoutParams(dp(40), dp(40)));
        espDrawer.addView(drawerHeader, new LinearLayout.LayoutParams(-1, -2));
        espDrawer.addView(settingsScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        int drawerWidth = Math.min(dp(360), Math.round(getResources().getDisplayMetrics().widthPixels * 0.88f));
        FrameLayout.LayoutParams drawerLp = new FrameLayout.LayoutParams(drawerWidth, -1, Gravity.END);
        show(espDrawer, false);
        content.addView(espDrawer, drawerLp);

        // Keep tabs hidden (1:1 Google Maps full-bleed mode; ESP32 settings live in top-right ☰ drawer).
        tabs = new LinearLayout(this);
        mapTab = button("Bản đồ", true, v -> openDrawer(false));
        deviceTab = button("ESP32", false, v -> openDrawer(true));
        show(tabs, false);
        root.addView(tabs);
        setContentView(root);
        show(header, false);
        showPage(true);
        applyPalette();
        bound = bindService(new Intent(this, NavigationService.class), link, Context.BIND_AUTO_CREATE);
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
            GradientDrawable chip=shape(COLORS[i],16);
            if(active) chip.setStroke(dp(3),INK);
            colors[i].setSelected(active);
            colors[i].setBackground(chip);
        }
        speedTitle.setTextColor(ACCENT);
        speedTitle.setBackground(shapeBorder(tintOf(ACCENT, 26), tintOf(ACCENT, 80), 14));
        if(speedFabVal!=null)speedFabVal.setTextColor(ACCENT);
        progress.setProgressTintList(ColorStateList.valueOf(ACCENT));
        searchButton.setCompoundDrawableTintList(ColorStateList.valueOf(ACCENT));
        preview.routeColor=ACCENT; preview.invalidate();
        demoButton.setTag(null);
        demoButton.setBackground(face(true));
        driveButton.setBackground(face(true));
        connect.setBackground(face(true));
        update.setBackground(face(false));
        for(View item:dials)item.setTag(null);
        for(Button item:vehicles)item.setTag(null);
        lastRouteChoicesKey="";
        showPage(home.getVisibility()==View.VISIBLE);
        changed();
    }

    private void startSelected(){
        if(service==null || service.destination==null)return;
        if(!has(Manifest.permission.ACCESS_FINE_LOCATION)){
            android.widget.Toast.makeText(this,"Cấp quyền vị trí chính xác, sau đó bấm Đi đến đây.",android.widget.Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",getPackageName(),null)));
            return;
        }
        android.location.LocationManager gps=getSystemService(android.location.LocationManager.class);
        if(gps!=null && !gps.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)){
            android.widget.Toast.makeText(this,"Bật GPS rồi bấm Đi đến đây.",android.widget.Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));return;
        }
        if(!service.running())begin();
        service.startDrive();
    }

    private void showPage(boolean maps) {
        show(header, false);
        show(home, true);
        if (!maps) openDrawer(true);
        else openDrawer(false);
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

        if(drawerOpen){
            watchTitle.setText(updating ? "Đang cập nhật đồng hồ" : ready ? "Đồng hồ đã kết nối"
                : known ? "Đang chờ đồng hồ" : "Chưa có đồng hồ");
            watchTitle.setTextColor(ready ? GOOD : INK);
            watchDetail.setText(!hasBluetooth() ? "Cần quyền Thiết bị ở gần để nối đồng hồ."
                : screen.optString("message", ""));
            int percent = service.bluetooth.updatePercent();
            progress.setVisibility(updating ? View.VISIBLE : View.GONE);
            progress.setIndeterminate(percent < 0);
            if (percent >= 0) progress.setProgress(percent);
            show(update, maintenanceOpen && known && !updating);
            update.setEnabled(screen.optBoolean("canUpdate") && !service.demoActive());
        }
        connectionButton.setText(ready ? ("●  HUD · " + service.bluetooth.mtu()) : busy ? "◐  Đang nối…" : "Kết nối HUD");
        connectionButton.setTextColor(ready ? GOOD : busy ? WAIT : INK);
        connectionButton.setBackground(shapeBorder(ready ? tintOf(GOOD, 28) : busy ? tintOf(WAIT, 28) : SOFT,
            ready ? tintOf(GOOD, 90) : busy ? tintOf(WAIT, 90) : borderInk(), 22));
        boolean demo=service.demoActive();
        boolean selectedPlace=service.destination!=null;
        boolean basicModeOn=service.bluetooth.basicMode();
        boolean sendingMap=ready && service.sendsMap();
        boolean guidingNow=service.previewGuidance();
        boolean urgentAlert = !demo && !selectedPlace && (
            !has(Manifest.permission.ACCESS_FINE_LOCATION)
            || !service.running()
            || (ready && basicModeOn)
            || !getSystemService(android.os.PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()));
        boolean showChrome = !chromeHidden;
        show(topOverlay, showChrome || guidingNow || demo);
        show(mapTools, showChrome);
        show(navigation, selectedPlace || demo || (showChrome && urgentAlert));
        quickEspFab.setText("☰");
        quickEspFab.setTextColor(ready ? GOOD : busy ? WAIT : INK);
        quickEspFab.setBackground(shapeBorder(ready ? (darkMode ? 0xf2122d26 : 0xf7e6f7f0) : CARD,
            ready ? tintOf(GOOD, 120) : borderInk(), 25));
        show(readyStrip, showChrome && !demo && !selectedPlace && !guidingNow);
        badgeHud.setText(ready?"● HUD đã nối":busy?"◐ Đang nối HUD":"○ Chưa nối HUD");
        badgeHud.setTextColor(ready?GOOD:MUTED);
        badgeHud.setBackground(shapeBorder(ready ? (darkMode ? 0xf0132e27 : 0xf7e7f7f0) : (darkMode ? 0xee162324 : 0xf7ffffff),
            ready ? tintOf(GOOD, 110) : borderInk(), 16));
        int acc = service.fixAccuracyMeters();
        badgeGps.setText(service.hasFix()
            ? (acc > 0 ? "● GPS tốt (±" + acc + "m)" : "● GPS sẵn sàng")
            : service.hasCoarseFix()
                ? "◐ Trong nhà (±" + acc + "m)"
                : "○ Chờ GPS");
        badgeGps.setTextColor(service.hasFix()?GOOD:WAIT);
        badgeGps.setBackground(shapeBorder(service.hasFix() ? (darkMode ? 0xf0132e27 : 0xf7e7f7f0) : (darkMode ? 0xf02c2214 : 0xf7fff6eb),
            service.hasFix() ? tintOf(GOOD, 110) : tintOf(WAIT, 110), 16));
        badgeMap.setText(sendingMap?"● Bản đồ ESP32":(ready && basicModeOn)?"○ BLE cơ bản (tắt map)":ready?"○ Bản đồ: Chờ GPS":"○ Chờ bản đồ ESP32");
        badgeMap.setTextColor(sendingMap?GOOD:(ready && basicModeOn)?WAIT:MUTED);
        badgeMap.setBackground(shapeBorder(sendingMap ? (darkMode ? 0xf0132e27 : 0xf7e7f7f0) : (ready && basicModeOn) ? (darkMode ? 0xf02c2214 : 0xf7fff6eb) : (darkMode ? 0xee162324 : 0xf7ffffff),
            sendingMap ? tintOf(GOOD, 110) : (ready && basicModeOn) ? tintOf(WAIT, 110) : borderInk(), 16));
        loadRecent();
        boolean showRecent = showChrome && !demo && !selectedPlace && !guidingNow;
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
                    chip.setBackground(shapeBorder(darkMode ? 0xee162324 : 0xf7ffffff, borderInk(), 18));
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
                    chip.setBackground(shapeBorder(darkMode ? 0xee162324 : 0xf7ffffff, borderInk(), 18));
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
            awakeChip.setText(stayAwake ? "☀ Màn hình: Luôn sáng (chạm để đổi)" : "🌙 Màn hình: Tự tắt (chạm để giữ sáng)");
        }
        searchButton.setEnabled(!updating && !demo && (!selectedPlace || service.inspecting));
        show(searchRow,!demo && !guidingNow && (!selectedPlace || service.inspecting));
        show(originButton,service.inspecting && !updating);
        originButton.setText(service.manualStart==null?"Điểm đi":"Đổi điểm đi");
        searchButton.setText(service.inspecting?"Đổi điểm đến":"Tìm điểm đến trên MotoHUD…");
        boolean canStart=selectedPlace && (service.inspecting || service.canRetry());
        show(driveButton,canStart);
        driveButton.setText(service.awaitingGps()?"Kiểm tra GPS":service.canRetry()?"Chọn dịch vụ":service.gpsExpired?"Thử lại":"Bắt đầu đi");
        driveButton.setEnabled(!updating);
        LinearLayout.LayoutParams cancel=(LinearLayout.LayoutParams)demoButton.getLayoutParams();
        if(cancel.width!=(canStart?dp(78):0)){
            cancel.width=canStart?dp(78):0;cancel.weight=canStart?0:1;cancel.leftMargin=canStart?dp(8):0;
            demoButton.setLayoutParams(cancel);
        }
        demoButton.setText(canStart?"Hủy":selectedPlace?"Dừng dẫn đường":demo?"■  Dừng demo":"▶  Chạy demo");
        if(!Boolean.valueOf(selectedPlace).equals(demoButton.getTag())) {
            demoButton.setTag(selectedPlace);
            demoButton.setBackground(face(!selectedPlace));
        }
        demoButton.setTextColor(selectedPlace?INK:Color.WHITE);
        demoButton.setEnabled(!updating);
        show(demoLabel,demo);
        locationTitle.setText(demo?"Tuyến mô phỏng":service.previewArea().isEmpty()?"Cài đặt & điều khiển màn hình":service.previewArea());
        int speed=service.previewSpeed();
        String speedNum = speed < 0 ? "--" : String.valueOf(Math.round(speed / 10f));
        speedTitle.setText(speedNum + " km/h");
        speedFabVal.setText(speedNum);
        show(speedFab, showChrome && !service.inspecting);
        String[] turns={"↑  Đi thẳng","↰  Rẽ trái","↱  Rẽ phải","Vòng xuyến","Đến đích","Quay đầu","Quay phải"};
        int turn=Math.max(0,Math.min(6,service.previewTurn()));
        String turnLine = turns[turn]+(turn==4?"":service.previewMeters()==0 && turn!=0?" ngay":" · "+PlaceSearch.distanceLabel(service.previewMeters()));
        show(turnBanner, guidingNow || demo);
        if (guidingNow || demo) {
            bannerMain.setText(turnLine);
            String streetSub = demo ? "Tuyến mô phỏng ESP32-S3"
                : !service.previewStreet().isEmpty() ? service.previewStreet()
                : service.destination != null ? service.destination.label : service.previewArea();
            bannerSub.setText(streetSub);
            voiceMuteBtn.setText(service.voiceEnabled() ? "🔊" : "🔇");
            show(voiceMuteBtn, !demo);
            show(bannerNext, !service.nextHint.isEmpty());
            if (!service.nextHint.isEmpty()) bannerNext.setText(service.nextHint);
        }
        navTitle.setText(guidingNow ? turnLine :
            service.hasFix()?"Đang theo dõi GPS":
            service.hasCoarseFix()?"Vị trí trong nhà (±"+acc+" m)":"Chờ GPS");
        preview.destination=service.destination;
        preview.upcoming=service.drive!=null && service.previewGuidance() && !service.drive.arrived
            && service.extras.unmeteredWifi()?service.drive.road.at(Math.min(service.drive.road.meters,service.drive.along+900)):null;
        preview.inspecting=service.showingPin();
        DriveRoute shown=demo?null:service.shownRoute();
        preview.activeRoute=shown;
        preview.routeOptions=demo?null:service.routeOptions;
        preview.selectedOption=service.selectedRouteIndex;
        preview.routeDimmed=!demo && service.navigating && (service.drive==null || !service.previewGuidance());
        preview.show(service.displayMap(),service.showingPin()?null:service.previewFrame(),service.showingPin()?null:service.previewShape(),demo);
        show(fitButton,!demo && service.inspecting && shown!=null);
        String choicesKey="";
        if(!demo && service.inspecting && service.routeOptions.size()>1){
            StringBuilder kb=new StringBuilder().append(service.selectedRouteIndex);
            for(DriveRoute opt:service.routeOptions)kb.append('|').append(Math.round(opt.road.meters)).append(':').append(Math.round(opt.durationSec));
            choicesKey=kb.toString();
        }
        if(!choicesKey.equals(lastRouteChoicesKey)){
            lastRouteChoicesKey=choicesKey;
            routeChoices.removeAllViews();
            if(!choicesKey.isEmpty()){
                for(int i=0;i<service.routeOptions.size();i++){
                    DriveRoute opt=service.routeOptions.get(i);
                    boolean active=i==service.selectedRouteIndex;
                    final int idx=i;
                    String label=(i==0?"Nhanh nhất · ":"Tuyến "+(i+1)+" · ")
                        +PlaceSearch.durationLabel(opt.durationSec)+" · "+PlaceSearch.distanceLabel(opt.road.meters);
                    Button pill=button(label,active,v->{if(service!=null)service.selectRouteOption(idx);});
                    pill.setTextSize(13);pill.setSingleLine();pill.setPadding(dp(12),0,dp(12),0);
                    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(42));
                    if(i>0)lp.leftMargin=dp(6);
                    routeChoices.addView(pill,lp);
                }
                show(routeChoicesScroll,true);
            } else show(routeChoicesScroll,false);
        }
        if(service.showingPin()) {
            if(shown!=null && service.inspecting){
                navTitle.setText(PlaceSearch.durationLabel(shown.durationSec)+" · "+PlaceSearch.distanceLabel(shown.road.meters));
                speedTitle.setText(shown.serverLabel);
                locationTitle.setText(service.previewEstimated()?"Ước lượng tuyến":"Xem trước tuyến");
            } else {
                navTitle.setText(service.previewLoading()?"Đang tìm tuyến…":"Điểm đến");
                speedTitle.setText("");
                locationTitle.setText("Xem trước");
            }
        }
        if(drawerOpen){
            if (motoSwitch != null && motoSwitch.isChecked() != service.motorcycleMode) motoSwitch.setChecked(service.motorcycleMode);
            if (avoidHwySwitch != null && avoidHwySwitch.isChecked() != service.avoidHighways) avoidHwySwitch.setChecked(service.avoidHighways);
            if (voiceSwitch != null && voiceSwitch.isChecked() != service.voiceEnabled()) voiceSwitch.setChecked(service.voiceEnabled());
            if (rainLockSwitch != null && rainLockSwitch.isChecked() != service.bluetooth.rainLock()) rainLockSwitch.setChecked(service.bluetooth.rainLock());
            if (autoBrightSwitch != null && autoBrightSwitch.isChecked() != service.bluetooth.autoBright()) autoBrightSwitch.setChecked(service.bluetooth.autoBright());
            update.setAlpha(update.isEnabled() ? 1f : .45f);
            show(connect, !ready && !updating && hasBluetooth());
            connect.setEnabled(!busy);
            connect.setText("scanning".equals(state) ? "Đang tìm…" : known ? "Nối lại HUD" : "Tìm đồng hồ");
            basicBle.setEnabled(!updating);
            basicBle.setText(service.bluetooth.basicMode() ? "BLE cơ bản: Bật" : "BLE cơ bản: Tắt");
            hudMapStatus.setText(service.bluetooth.mapStatus());
            for (Button choice : hudViews) choice.setEnabled(service.bluetooth.canChooseView());
            wazeDetail.setText(Build.VERSION.SDK_INT<29?"Dẫn đường trực tiếp bằng MotoHUD. Waze Mod cần Android 10 trở lên.":service.waze.status());
            show(wazeConnect,Build.VERSION.SDK_INT>=29 && !service.navigating);
            wazeConnect.setText(service.waze.enabled() ? "Chọn / cấp quyền lại Waze Mod" : "Kết nối Waze Mod");
            show(wazeDisconnect, service.waze.enabled());
            show(forget, known && !updating);
            for (int i = 0; i < vehicles.length; i++) {
                boolean chosen = i == service.bluetooth.vehicle();
                if (vehicles[i].isSelected() == chosen && vehicles[i].getTag() != null) continue;
                vehicles[i].setTag(chosen);
                vehicles[i].setSelected(chosen);
                vehicles[i].setTextColor(chosen ? Color.WHITE : INK);
                vehicles[i].setBackground(face(chosen));
            }
            clockDetail.setText(service.bluetooth.clockReport());
            int dial = service.bluetooth.dial(), sent = service.bluetooth.picturePercent();
            for (int i = 0; i < dials.length; i++) {
                if (dials[i].getTag() != null && dials[i].isSelected() == (i == dial)) continue;
                dials[i].setTag(i);
                dials[i].setSelected(i == dial);
                GradientDrawable frame = shape(SOFT, 16);
                if (i == dial) frame.setStroke(dp(3), ACCENT);
                dials[i].setBackground(frame);
            }
            dialDetail.setText(ready && !service.bluetooth.hasFaces() ? "HUD chưa hỗ trợ đổi mặt; tính năng này là tùy chọn."
                : sent < 0 ? "Chọn mặt hiển thị khi dừng xe. Khi có tuyến, HUD tự chuyển sang dẫn đường."
                : ready ? "Đang nạp ảnh vào đồng hồ: " + sent + "%" : "Ảnh sẽ được nạp khi đồng hồ kết nối.");
            boolean allowed=Music.allowed(this);
            Music music=service.extras.music;
            show(permissionMusic,!allowed);
            forecast.setText(service.extras.weatherStatus());
            boolean blocked=demo || selectedPlace;
            String hint=blocked?"Đóng tuyến hoặc demo để mở trên HUD":null;
            weatherLink.setText(blocked?hint:service.bluetooth.extraStatus(2));
            nowPlaying.setText(music.status());
            playerHint.setText(!allowed?"MotoHUD cần quyền để kết nối trình phát. Âm thanh vẫn phát trên điện thoại hoặc tai nghe.":
                blocked?hint:service.bluetooth.extraStatus(3));
            for(Button key:playerKeys)key.setEnabled(allowed && music.available());
            playerKeys[1].setText(music.isPlaying()?"Dừng":"Phát");
            musicHud.setEnabled(allowed && !blocked && service.bluetooth.canChooseView());
            weatherHud.setEnabled(!blocked && service.bluetooth.canChooseView());
            devices.removeAllViews();
            JSONArray found = screen.optJSONArray("devices");
            for (int i = 0; !known && found != null && i < found.length(); i++) {
                JSONObject item = found.optJSONObject(i);
                String address = item.optString("address");
                add(devices, button(item.optString("name") + " · " + address.substring(Math.max(0, address.length() - 5)), false,
                    v -> { if (service != null) service.bluetooth.select(address); }));
            }
        }
        if (updating || (stayAwake && service.navigating && service.drive!=null)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        if (demo) {
            map("Mô phỏng", WAIT, ready ? service.bluetooth.mapStatus() :
                "Chỉ xem trên điện thoại; kết nối HUD để kiểm thử BLE.", null, null);
        } else if (selectedPlace) {
            String note=service.routeStatus;
            String snapWarn=service.routeWarning();
            if(service.inspecting && !service.awaitingGps() && !service.gpsExpired) {
                if (!service.previewStatus.isEmpty()) note = service.previewStatus;
                else note = ready?service.bluetooth.mapStatus():"Xem trước trên điện thoại · Chưa kết nối HUD";
                if(!snapWarn.isEmpty()) note += "\n" + snapWarn;
                if(service.manualStart!=null)note="Từ "+service.manualStart.title()+" · Chỉ xem trước. Khi đi dùng GPS.\n"+note;
                else if(!has(Manifest.permission.ACCESS_FINE_LOCATION))note="Cấp vị trí chính xác hoặc chọn điểm đi";
            }
            if(service.drive!=null && service.previewGuidance() && !service.drive.arrived){
                String eta=service.remainingSec>0?" · "+PlaceSearch.durationLabel(service.remainingSec):"";
                note="Còn "+PlaceSearch.distanceLabel(service.drive.road.meters-service.drive.along)+eta+" · "+note;
                if(!service.nextHint.isEmpty()) note += "\n" + service.nextHint;
            }
            if(service.awaitingGps() && service.manualStart!=null)note="Xem trước từ "+service.manualStart.title()+" · "+note;
            final DriveApi.Destination end=service.destination;

            if(service.previewGuidance() && ready)note+="\n"+service.bluetooth.mapStatus();
            if(service.canSwitchPreview()){
                boolean switchToValhalla=!service.useValhalla;
                map(end.label,INK,note,switchToValhalla?"Thử Valhalla":"Thử OSRM",v->{
                    if(service==null || service.destination!=end || !service.canSwitchPreview())return;
                    if(!switchToValhalla){service.switchPreview();return;}
                    new AlertDialog.Builder(this).setTitle("Xem tuyến với Valhalla")
                        .setMessage("Gửi điểm đi và điểm đến cho valhalla1.openstreetmap.de để xem trước và tính tuyến ô tô trong chuyến này?")
                        .setPositiveButton("Đồng ý",(d,w)->{
                            if(service!=null && service.destination==end && !service.useValhalla)service.switchPreview();
                        }).setNegativeButton("Đóng",null).show();
                });
            } else map(end.label,INK,note,null,null);
        } else if (!has(Manifest.permission.ACCESS_FINE_LOCATION)) {
            map("Bản đồ chưa chạy", WAIT, "Cần quyền vị trí chính xác để vẽ bản đồ quanh xe.",
                "Mở cài đặt quyền", v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null))));
        } else if (!service.running()) {
            map("Bản đồ đang tắt", WAIT, "Bật lại dịch vụ chạy nền để MotoHUD tìm đường và gửi bản đồ lên ESP32.",
                "Bật lại", v -> begin());
        } else if (ready && service.bluetooth.basicMode()) {
            map("Bản đồ ESP32 đang tắt", WAIT, "Chế độ BLE cơ bản chỉ gửi mũi tên. Tắt BLE cơ bản để ESP32 hiển thị bản đồ và di chuyển theo tuyến.",
                "Bật bản đồ ESP32", v -> {
                    if (service == null) return;
                    service.bluetooth.setBasicMode(false);
                    android.widget.Toast.makeText(this, "Đã bật truyền bản đồ lên ESP32", android.widget.Toast.LENGTH_SHORT).show();
                    changed();
                });
        } else if (!getSystemService(android.os.PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())) {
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
            map(service.bluetooth.mapStatus(), GOOD, "Chọn điểm đến và bấm Đi đến đây để tính tuyến và đồng bộ bản đồ chạy ngầm lên ESP32.",null,null);
        } else if (ready) {
            map(service.bluetooth.mapStatus(), WAIT, "Kiểm tra GPS và kết nối mạng để tải nền bản đồ.", null, null);
        } else {
            map("Bản đồ sẵn sàng", INK, "Kết nối HUD để đồng bộ bản đồ.", null, null);
        }
    }

    private void map(String title, int color, String detail, String action, View.OnClickListener click) {
        mapTitle.setText(title);
        mapTitle.setTextColor(color);
        mapDetail.setText(detail);
        show(mapAction, action != null);
        mapAction.setText(action);
        mapAction.setOnClickListener(click);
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
        if (service != null) service.detach(this);
        searchHandler.removeCallbacksAndMessages(null);
        cancelActiveSearch();
        searches.shutdownNow();
        if(preview!=null)preview.release();
        if (bound) unbindService(link);
        super.onDestroy();
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private static void show(View view, boolean visible) { view.setVisibility(visible ? View.VISIBLE : View.GONE); }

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

    private int borderInk() { return darkMode ? 0x33ffffff : 0x1a152f2d; }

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
        GradientDrawable bg = main ? shape(ACCENT, 16) : shapeBorder(SOFT, borderInk(), 16);
        return new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(Color.argb(40, 0, 60, 60)), bg, null);
    }

    private Button button(String label, boolean main, View.OnClickListener click) {
        Button view = new Button(this);
        view.setText(label);
        view.setAllCaps(false);
        view.setTextSize(16);
        view.setGravity(Gravity.CENTER);
        view.setTextColor(main ? Color.WHITE : INK);
        view.setStateListAnimator(null);
        view.setBackground(face(main));
        view.setMinHeight(dp(50));
        view.setOnClickListener(click);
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
