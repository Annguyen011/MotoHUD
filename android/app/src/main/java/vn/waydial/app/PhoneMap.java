package vn.waydial.app;

import android.graphics.*;
import android.os.SystemClock;
import android.util.LruCache;
import java.util.*;
import java.util.concurrent.*;

/** North-up phone viewport with bounded parallel tile loading and zero-GC per-frame drawing. */
final class PhoneMap {
    private static final int SIDE = 896, N = 1 << MapPatch.ZOOM, MAX_FETCH_TILES = 12, MAX_HITS = 36;
    private static final class Tile {
        final Bitmap image;
        final List<MapTile.Label> labels;
        Tile(Bitmap b, List<MapTile.Label> l) { image = b; labels = l; }
    }
    private static final DriveApi.Destination[] CAMPUSES = new DriveApi.Destination[Campus.LAT.length];
    static {
        for (int i = 0; i < Campus.LAT.length; i++) {
            CAMPUSES[i] = new DriveApi.Destination(Campus.LAT[i], Campus.LON[i], Campus.LABEL[i] + " · Tâm khuôn viên");
        }
    }

    private final LruCache<Integer, Tile> cache = new LruCache<>(36);
    private final LruCache<Integer, Long> retry = new LruCache<>(64);
    private final Set<Integer> inFlight = new HashSet<>();
    private final ExecutorService worker = Executors.newFixedThreadPool(4);
    private final MapSource source;
    private final MapPreview view;
    private final float dp;
    private boolean darkMode;
    private volatile int themeGen;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final android.text.TextPaint textPaint = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tileDst = new RectF();
    private final float[] projBuf = new float[2];

    // Zero-allocation label collision & tap hit table rebuilt each draw without creating objects.
    private final float[] hitL = new float[MAX_HITS];
    private final float[] hitT = new float[MAX_HITS];
    private final float[] hitR = new float[MAX_HITS];
    private final float[] hitB = new float[MAX_HITS];
    private final float[] hitX = new float[MAX_HITS];
    private final float[] hitY = new float[MAX_HITS];
    private final String[] hitTitle = new String[MAX_HITS];
    private final boolean[] hitTappable = new boolean[MAX_HITS];
    private final DriveApi.Destination[] hitPreset = new DriveApi.Destination[MAX_HITS];
    private int hitCount;
    private final Set<String> names = new HashSet<>(48);
    private double left, top, span;

    PhoneMap(MapPreview v) {
        view = v;
        dp = v.getResources().getDisplayMetrics().density;
        source = new MapSource(v.getContext().getApplicationContext(), ignored -> {}, "phone14");
    }

    void close() { worker.shutdownNow(); source.close(); cache.evictAll(); inFlight.clear(); }
    void clear() { hitCount = 0; span = 0; }

    void setDarkMode(boolean dark) {
        if (darkMode == dark) return;
        darkMode = dark;
        themeGen++;
        cache.evictAll();
        inFlight.clear();
        retry.evictAll();
        view.postInvalidateOnAnimation();
    }

    private void load(int x, int y, double unit) {
        int key = y * N + x;
        Long wait = retry.get(key);
        if (inFlight.size() >= 8 || inFlight.contains(key) || worker.isShutdown()
            || (wait != null && wait > SystemClock.elapsedRealtime())) return;
        final int gen = themeGen;
        final int[] pal = darkMode ? MapPreview.PALETTE_DARK : MapPreview.PALETTE;
        inFlight.add(key);
        worker.execute(() -> {
            try {
                MapTile data = source.tile(x, y);
                Bitmap b = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.RGB_565);
                Canvas c = new Canvas(b);
                c.drawColor(pal[0]);
                Matrix matrix = new Matrix();
                matrix.setScale(SIDE, SIDE);
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);
                for (int kind : MapTile.ORDER) {
                    p.setColor(pal[kind]);
                    data.draw(c, p, matrix, (float) (SIDE / unit), kind);
                }
                Tile tile = new Tile(b, data.labels);
                view.post(() -> {
                    inFlight.remove(key);
                    if (!worker.isShutdown() && gen == themeGen) cache.put(key, tile);
                    else b.recycle();
                    view.postInvalidateOnAnimation();
                });
            } catch (Exception error) {
                view.post(() -> {
                    inFlight.remove(key);
                    retry.put(key, SystemClock.elapsedRealtime() + 15000);
                    view.postInvalidateOnAnimation();
                    view.postInvalidateDelayed(15100);
                });
            }
        });
    }

    NavEngine.Point point(float x, float y) {
        if (span <= 0) return null;
        double tx = left + x / span, ty = top + y / span;
        if (tx < 0 || ty < 0 || tx >= N || ty >= N) return null;
        return new NavEngine.Point(Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * ty / N)))), tx / N * 360 - 180);
    }

    float[] project(NavEngine.Point p) {
        projBuf[0] = (float) ((MapPatch.tileX(p.lon) - left) * span);
        projBuf[1] = (float) ((MapPatch.tileY(p.lat) - top) * span);
        return projBuf;
    }

    double leftTile() { return left; }
    double topTile() { return top; }
    double tileSpan() { return span; }

    DriveApi.Destination hit(float x, float y) {
        for (int i = 0; i < hitCount; i++) {
            if (x >= hitL[i] && x <= hitR[i] && y >= hitT[i] && y <= hitB[i]) {
                if (!hitTappable[i]) return null;
                if (hitPreset[i] != null) return hitPreset[i];
                NavEngine.Point p = point(hitX[i], hitY[i]);
                return p == null ? null : new DriveApi.Destination(p.lat, p.lon, hitTitle[i]);
            }
        }
        return null;
    }

    void draw(Canvas c, NavEngine.Point center, float ax, float ay, float scale) {
        double unit = MapPatch.pixelsPerTile(center.lat);
        int w = view.getWidth(), h = view.getHeight();
        span = unit * scale;
        left = MapPatch.tileX(center.lon) - ax / span;
        top = MapPatch.tileY(center.lat) - ay / span;
        hitCount = 0;
        names.clear();
        int x0 = Math.max(0, (int) Math.floor(left)), x1 = Math.min(N - 1, (int) (left + w / span));
        int y0 = Math.max(0, (int) Math.floor(top)), y1 = Math.min(N - 1, (int) (top + h / span));
        int tileCount = (x1 - x0 + 1) * (y1 - y0 + 1);
        boolean allowFetch = tileCount <= MAX_FETCH_TILES;
        int mx = (int) (left + w / (2 * span)), my = (int) (top + h / (2 * span));
        if (allowFetch && mx >= 0 && my >= 0 && mx < N && my < N && cache.get(my * N + mx) == null) load(mx, my, unit);
        boolean visible = false;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        float spanF = (float) span + 0.5f;
        for (int x = x0; x <= x1; x++) {
            float l = (float) ((x - left) * span);
            for (int y = y0; y <= y1; y++) {
                Tile t = cache.get(y * N + x);
                if (t == null) {
                    if (allowFetch) load(x, y, unit);
                    continue;
                }
                float u = (float) ((y - top) * span);
                tileDst.set(l, u, l + spanF, u + spanF);
                c.drawBitmap(t.image, null, tileDst, paint);
                visible = true;
            }
        }
        if (!allowFetch && !visible) {
            paint.setColor(darkMode ? 0xff16212a : 0xffd9e5df);
            paint.setStrokeWidth(dp);
            float step = 28 * dp;
            for (float gx = 0; gx < w; gx += step) c.drawLine(gx, 0, gx, h, paint);
            for (float gy = 0; gy < h; gy += step) c.drawLine(0, gy, w, gy, paint);
        }
        // Proactive 1-ring neighbor prefetch once viewport is visible so panning feels instant (0ms).
        if (visible && allowFetch && inFlight.size() <= 2 && tileCount <= 9) {
            int px0 = Math.max(0, x0 - 1), px1 = Math.min(N - 1, x1 + 1);
            int py0 = Math.max(0, y0 - 1), py1 = Math.min(N - 1, y1 + 1);
            for (int px = px0; px <= px1 && inFlight.size() < 4; px++) {
                for (int py = py0; py <= py1 && inFlight.size() < 4; py++) {
                    if (px >= x0 && px <= x1 && py >= y0 && py <= y1) continue;
                    if (cache.get(py * N + px) == null) load(px, py, unit);
                }
            }
        }
        NavEngine.Point ahead = view.upcoming;
        if (visible && inFlight.size() < 4 && ahead != null && tileCount < 10) {
            int x = (int) MapPatch.tileX(ahead.lon), y = (int) MapPatch.tileY(ahead.lat);
            if (x >= 0 && x < N && y >= 0 && y < N && cache.get(y * N + x) == null) {
                load(x, y, MapPatch.pixelsPerTile(ahead.lat));
            }
        }
        if (!visible && allowFetch) {
            paint.setTextSize(12 * dp);
            paint.setColor(darkMode ? 0xff8ea7a0 : 0xff48615a);
            c.drawText(!inFlight.isEmpty() ? "Đang tải bản đồ…" : "Chưa tải được nền · Kiểm tra mạng", 12 * dp, 22 * dp, paint);
        }
        if (!allowFetch) {
            paint.setTextSize(11 * dp);
            paint.setColor(darkMode ? 0xff8ea7a0 : 0xff48615a);
            c.drawText("Đang xem toàn tuyến · Phóng to để tải chi tiết nền", 12 * dp, 20 * dp, paint);
            return;
        }
        for (int i = 0; i < CAMPUSES.length; i++) {
            float[] pos = project(CAMPUSES[i]);
            label(c, w, h, pos[0], pos[1], Campus.LABEL[i], 0, CAMPUSES[i]);
        }
        for (int rank = 1; rank <= 3; rank++) {
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    Tile t = cache.get(y * N + x);
                    if (t == null) continue;
                    for (int li = 0, n = t.labels.size(); li < n; li++) {
                        if (hitCount >= MAX_HITS) return;
                        MapTile.Label l = t.labels.get(li);
                        if (l.rank == rank) {
                            label(c, w, h, (float) ((x + (double) l.x - left) * span),
                                (float) ((y + (double) l.y - top) * span), l.title, rank, null);
                        }
                    }
                }
            }
        }
    }

    private void label(Canvas c, int w, int h, float x, float y, String name, int rank, DriveApi.Destination preset) {
        if (hitCount >= MAX_HITS || x < 0 || x > w || y < 0 || y > h - 18 * dp || !names.add(name)) return;
        paint.setTextSize(dp * (rank == 0 ? 13 : rank == 2 ? 10 : 11));
        paint.setFakeBoldText(rank <= 1);
        float maxW = Math.min(w - 16 * dp, 170 * dp);
        String title = name;
        float tw = paint.measureText(title);
        if (tw > maxW) {
            textPaint.set(paint);
            title = android.text.TextUtils.ellipsize(name, textPaint, maxW, android.text.TextUtils.TruncateAt.END).toString();
            tw = paint.measureText(title);
        }
        float tx = Math.max(6 * dp, Math.min(w - tw - 6 * dp, x - tw * 0.5f));
        float ty = y + 16 * dp;
        if (ty > h - 20 * dp) ty = y - 8 * dp;
        float bL = tx - 5 * dp, bT = Math.min(y - 6 * dp, ty - 14 * dp);
        float bR = tx + tw + 5 * dp, bB = Math.max(ty + 6 * dp, y + 6 * dp);
        for (int i = 0; i < hitCount; i++) {
            if (bL < hitR[i] && bR > hitL[i] && bT < hitB[i] && bB > hitT[i]) return;
        }
        int idx = hitCount++;
        hitL[idx] = bL; hitT[idx] = bT; hitR[idx] = bR; hitB[idx] = bB;
        hitX[idx] = x; hitY[idx] = y;
        hitTitle[idx] = name;
        hitTappable[idx] = rank != 2;
        hitPreset[idx] = preset;

        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(darkMode ? 0xff091017 : Color.WHITE);
        paint.setStrokeWidth(dp * 3);
        c.drawText(title, tx, ty, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(darkMode
            ? (rank <= 1 ? 0xff6ee7b7 : rank == 2 ? 0xffa7b8c4 : 0xff5eead4)
            : (rank <= 1 ? 0xff244caa : rank == 2 ? 0xff586268 : 0xff00685e));
        c.drawText(title, tx, ty, paint);
        if (rank != 2) c.drawCircle(x, y, dp * (rank == 0 ? 5 : 3), paint);
    }
}
