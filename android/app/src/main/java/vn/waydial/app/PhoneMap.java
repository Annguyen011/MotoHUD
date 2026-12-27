package vn.waydial.app;

import android.graphics.*;
import android.os.SystemClock;
import android.util.LruCache;
import java.util.*;
import java.util.concurrent.*;

/** North-up phone viewport with bounded parallel tile loading. */
final class PhoneMap {
    private static final int SIDE = 896, N = 1 << MapPatch.ZOOM, MAX_FETCH_TILES = 12;
    private static final class Tile {
        final Bitmap image;
        final List<MapTile.Label> labels;
        Tile(Bitmap b, List<MapTile.Label> l) { image = b; labels = l; }
    }
    private final LruCache<Integer, Tile> cache = new LruCache<>(14);
    private final LruCache<Integer, Long> retry = new LruCache<>(48);
    private final Set<Integer> inFlight = new HashSet<>();
    private final ExecutorService worker = Executors.newFixedThreadPool(2);
    private final MapSource source;
    private final MapPreview view;
    private final float dp;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final android.text.TextPaint textPaint = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Map<RectF, DriveApi.Destination> hits = new LinkedHashMap<>();
    private final Set<String> names = new HashSet<>();
    private double left, top, span;

    PhoneMap(MapPreview v) {
        view = v;
        dp = v.getResources().getDisplayMetrics().density;
        source = new MapSource(v.getContext().getApplicationContext(), ignored -> {}, "phone14");
    }

    void close() { worker.shutdownNow(); source.close(); cache.evictAll(); inFlight.clear(); }
    void clear() { hits.clear(); span = 0; }

    private void load(int x, int y, double unit) {
        int key = y * N + x;
        Long wait = retry.get(key);
        if (inFlight.size() >= 2 || inFlight.contains(key) || worker.isShutdown()
            || (wait != null && wait > SystemClock.elapsedRealtime())) return;
        inFlight.add(key);
        worker.execute(() -> {
            try {
                MapTile data = source.tile(x, y);
                Bitmap b = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.RGB_565);
                Canvas c = new Canvas(b);
                c.drawColor(MapPreview.PALETTE[0]);
                Matrix matrix = new Matrix();
                matrix.setScale(SIDE, SIDE);
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);
                for (int kind : MapTile.ORDER) {
                    p.setColor(MapPreview.PALETTE[kind]);
                    data.draw(c, p, matrix, (float) (SIDE / unit), kind);
                }
                Tile tile = new Tile(b, data.labels);
                view.post(() -> {
                    inFlight.remove(key);
                    if (!worker.isShutdown()) cache.put(key, tile);
                    view.invalidate();
                });
            } catch (Exception error) {
                view.post(() -> {
                    inFlight.remove(key);
                    retry.put(key, SystemClock.elapsedRealtime() + 20000);
                    view.invalidate();
                    view.postInvalidateDelayed(20100);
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
        return new float[]{(float) ((MapPatch.tileX(p.lon) - left) * span), (float) ((MapPatch.tileY(p.lat) - top) * span)};
    }

    double leftTile() { return left; }
    double topTile() { return top; }
    double tileSpan() { return span; }

    DriveApi.Destination hit(float x, float y) {
        for (Map.Entry<RectF, DriveApi.Destination> entry : hits.entrySet()) {
            if (entry.getKey().contains(x, y)) return entry.getValue();
        }
        return null;
    }

    void draw(Canvas c, NavEngine.Point center, float ax, float ay, float scale) {
        double unit = MapPatch.pixelsPerTile(center.lat);
        int w = view.getWidth(), h = view.getHeight();
        span = unit * scale;
        left = MapPatch.tileX(center.lon) - ax / span;
        top = MapPatch.tileY(center.lat) - ay / span;
        hits.clear();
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
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                Tile t = cache.get(y * N + x);
                if (t == null) {
                    if (allowFetch) load(x, y, unit);
                    continue;
                }
                float l = (float) ((x - left) * span), u = (float) ((y - top) * span);
                c.drawBitmap(t.image, null, new RectF(l, u, l + (float) span + .5f, u + (float) span + .5f), paint);
                visible = true;
            }
        }
        // Subtle grid when zoomed far out beyond tile fetch cap so long routes stay readable.
        if (!allowFetch && !visible) {
            paint.setColor(0xffd9e5df);
            paint.setStrokeWidth(dp);
            float step = 28 * dp;
            for (float gx = 0; gx < w; gx += step) c.drawLine(gx, 0, gx, h, paint);
            for (float gy = 0; gy < h; gy += step) c.drawLine(0, gy, w, gy, paint);
        }
        // One optional tile ahead on the actual route (unmetered Wi-Fi only).
        NavEngine.Point ahead = view.upcoming;
        if (visible && inFlight.isEmpty() && ahead != null && tileCount < 10) {
            int x = (int) MapPatch.tileX(ahead.lon), y = (int) MapPatch.tileY(ahead.lat);
            if (x >= 0 && x < N && y >= 0 && y < N && cache.get(y * N + x) == null) {
                load(x, y, MapPatch.pixelsPerTile(ahead.lat));
            }
        }
        if (!visible && allowFetch) {
            paint.setTextSize(12 * dp);
            paint.setColor(0xff48615a);
            c.drawText(!inFlight.isEmpty() ? "Đang tải bản đồ…" : "Chưa tải được nền · Kiểm tra mạng", 12 * dp, 22 * dp, paint);
        }
        if (!allowFetch) {
            paint.setTextSize(11 * dp);
            paint.setColor(0xff48615a);
            c.drawText("Đang xem toàn tuyến · Phóng to để tải chi tiết nền", 12 * dp, 20 * dp, paint);
            return;
        }
        for (int i = 0; i < Campus.LAT.length; i++) {
            DriveApi.Destination campus = new DriveApi.Destination(Campus.LAT[i], Campus.LON[i], Campus.LABEL[i] + " · Tâm khuôn viên");
            float[] pos = project(campus);
            label(c, pos[0], pos[1], Campus.LABEL[i], 0, campus);
        }
        for (int rank = 1; rank <= 3; rank++) {
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    Tile t = cache.get(y * N + x);
                    if (t == null) continue;
                    for (MapTile.Label l : t.labels) {
                        if (hits.size() >= 36) return;
                        if (l.rank == rank) {
                            label(c, (float) ((x + (double) l.x - left) * span),
                                (float) ((y + (double) l.y - top) * span), l.title, rank, null);
                        }
                    }
                }
            }
        }
    }

    private void label(Canvas c, float x, float y, String name, int rank, DriveApi.Destination target) {
        int w = view.getWidth(), h = view.getHeight();
        if (x < 0 || x > w || y < 0 || y > h - 18 * dp || names.contains(name)) return;
        paint.setTextSize(dp * (rank == 0 ? 13 : rank == 2 ? 10 : 11));
        paint.setFakeBoldText(rank <= 1);
        textPaint.set(paint);
        String title = android.text.TextUtils.ellipsize(name, textPaint,
            Math.min(w - 16 * dp, 170 * dp), android.text.TextUtils.TruncateAt.END).toString();
        float tw = paint.measureText(title), tx = Math.max(6 * dp, Math.min(w - tw - 6 * dp, x - tw / 2)), ty = y + 16 * dp;
        if (ty > h - 20 * dp) ty = y - 8 * dp;
        RectF bounds = new RectF(tx - 5 * dp, Math.min(y - 6 * dp, ty - 14 * dp), tx + tw + 5 * dp, Math.max(ty + 6 * dp, y + 6 * dp));
        for (RectF r : hits.keySet()) if (RectF.intersects(r, bounds)) return;
        if (rank != 2 && target == null) {
            NavEngine.Point p = point(x, y);
            if (p == null) return;
            target = new DriveApi.Destination(p.lat, p.lon, name);
        }
        hits.put(bounds, target);
        names.add(name);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(Color.WHITE);
        paint.setStrokeWidth(dp * 3);
        c.drawText(title, tx, ty, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(rank <= 1 ? 0xff244caa : rank == 2 ? 0xff586268 : 0xff00685e);
        c.drawText(title, tx, ty, paint);
        if (rank != 2) c.drawCircle(x, y, dp * (rank == 0 ? 5 : 3), paint);
    }
}
