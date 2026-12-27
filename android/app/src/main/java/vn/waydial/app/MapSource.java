package vn.waydial.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Prepares map patches around the rider from OpenFreeMap vector tiles (OpenStreetMap data).
 * update() runs on the main thread; downloads and drawing run on one worker.
 */
final class MapSource {
    private static final String TILE_INDEX = "https://tiles.openfreemap.org/planet";
    private static final double MOVE_METERS = 80;
    private static final long RETRY_MS = 5000;
    private static final int TILES_IN_MEMORY = 16, TILES_ON_DISK = 256, MAX_TILE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_PREFETCH_TILES = 28;

    private final File folder;
    private final Consumer<MapPatch> ready;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService prefetcher = Executors.newSingleThreadExecutor();
    private volatile int prefetchGen;
    /** Worker only. */
    private final Map<String, MapTile> tiles = new LinkedHashMap<String, MapTile>(8, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, MapTile> eldest) { return size() > TILES_IN_MEMORY; }
    };
    private volatile String address;

    private NavEngine.Point center;
    private boolean drawing;
    private long failedAt = -RETRY_MS;
    private static final java.util.concurrent.atomic.AtomicInteger serial=
        new java.util.concurrent.atomic.AtomicInteger((int)System.nanoTime());
    static int nextId(){return serial.getAndIncrement()&255;}

    MapSource(Context context, Consumer<MapPatch> ready) {
        this(context,ready,"map14");
    }

    MapSource(Context context, Consumer<MapPatch> ready, String cache) {
        folder = new File(context.getCacheDir(), cache);
        this.ready = ready;
    }

    void update(NavEngine.Frame frame) {
        update(frame, 0);
    }

    /** Speed-adaptive patch placement: looks further ahead at higher riding speeds. */
    void update(NavEngine.Frame frame, double speedMs) {
        double lead = MapPatch.LEAD_METERS + (Double.isFinite(speedMs) && speedMs > 8.0
            ? Math.min(70.0, (speedMs - 8.0) * 7.0) : 0.0);
        double minMove = Double.isFinite(speedMs) && speedMs >= 14.0 ? 60.0 : MOVE_METERS;
        centerOn(frame.ahead(lead), minMove);
    }

    void centerOn(NavEngine.Point wanted) {
        centerOn(wanted, MOVE_METERS);
    }

    private void centerOn(NavEngine.Point wanted, double minMove) {
        long now = SystemClock.elapsedRealtime();
        if (worker.isShutdown() || drawing || now - failedAt < RETRY_MS) return;
        if (center != null && NavEngine.distance(center, wanted) < minMove) return;
        drawing = true;
        int id = nextId();
        worker.submit(() -> {
            MapPatch patch = null;
            try { patch = MapPatch.draw(id, wanted, this::tile); }
            catch (IOException | JSONException | RuntimeException error) { Log.w("WayDialMap", "No map patch", error); }
            MapPatch result = patch;
            main.post(() -> {
                if (worker.isShutdown()) return;
                drawing = false;
                if (result == null) {
                    failedAt = SystemClock.elapsedRealtime();
                    return;
                }
                center = wanted;
                ready.accept(result);
            });
        });
    }

    /** Warms disk cache along the active route corridor so brief 4G dropouts keep the HUD map full. */
    void prefetchRoute(NavEngine.Route route) {
        if (route == null || route.meters <= 0) return;
        final int token = ++prefetchGen;
        java.util.LinkedHashSet<Long> coords = new java.util.LinkedHashSet<>();
        double step = 450.0;
        for (double d = 0; d <= route.meters && coords.size() < MAX_PREFETCH_TILES; d += step) {
            NavEngine.Point p = route.at(d);
            int tx = (int) Math.floor(MapPatch.tileX(p.lon));
            int ty = (int) Math.floor(MapPatch.tileY(p.lat));
            coords.add((((long) tx) << 32) | (ty & 0xffffffffL));
        }
        NavEngine.Point end = route.at(route.meters);
        if (coords.size() < MAX_PREFETCH_TILES) {
            int tx = (int) Math.floor(MapPatch.tileX(end.lon));
            int ty = (int) Math.floor(MapPatch.tileY(end.lat));
            coords.add((((long) tx) << 32) | (ty & 0xffffffffL));
        }
        prefetcher.submit(() -> {
            for (long key : coords) {
                if (token != prefetchGen || Thread.currentThread().isInterrupted()) return;
                int tx = (int) (key >> 32);
                int ty = (int) key;
                try { tile(tx, ty); }
                catch (IOException | JSONException | RuntimeException ignored) { return; }
            }
        });
    }

    void stopPrefetch() { prefetchGen++; }

    void close() {
        prefetchGen++;
        prefetcher.shutdownNow();
        worker.shutdownNow();
    }

    MapTile tile(int x, int y) throws IOException, JSONException {
        String name = x + "_" + y + ".pbf";
        synchronized (tiles) {
            MapTile cached = tiles.get(name);
            if (cached != null) return cached;
        }
        MapTile tile = null;
        File file = new File(folder, name);
        if (file.isFile()) {
            try {
                tile = new MapTile(Files.readAllBytes(file.toPath()),"phone14".equals(folder.getName()));
                file.setLastModified(System.currentTimeMillis());
            } catch (IOException broken) { file.delete(); }
        }
        if (tile == null) {
            String base = address;
            if (base == null) {
                base = new JSONObject(new String(download(TILE_INDEX), "UTF-8")).getJSONArray("tiles").getString(0);
                address = base;
            }
            byte[] data = download(base.replace("{z}", String.valueOf(MapPatch.ZOOM))
                .replace("{x}", String.valueOf(x)).replace("{y}", String.valueOf(y)));
            tile = new MapTile(data,"phone14".equals(folder.getName()));
            store(file, data, x + "_" + y + ".part");
        }
        synchronized (tiles) {
            tiles.put(name, tile);
        }
        return tile;
    }

    private synchronized void store(File file, byte[] data, String tempName) {
        try {
            Files.createDirectories(folder.toPath());
            File part = new File(folder, tempName);
            Files.write(part.toPath(), data);
            if (!part.renameTo(file)) part.delete();
            File[] files = folder.listFiles();
            if (files == null || files.length <= TILES_ON_DISK) return;
            Arrays.sort(files, Comparator.comparingLong(File::lastModified));
            for (int i = 0; i < files.length - TILES_ON_DISK; i++) files[i].delete();
        } catch (IOException full) { Log.w("WayDialMap", "Map tile not cached", full); }
    }

    static byte[] download(String address) throws IOException {
        URL url = new URL(address);
        try { return downloadTile(url,false); }
        catch (javax.net.ssl.SSLException error) {
            if(!NavigationHttps.available() || Thread.currentThread().isInterrupted())throw error;
            return downloadTile(url,true);
        }
    }

    private static byte[] downloadTile(URL url,boolean alternateTls) throws IOException {
        if (!"https".equals(url.getProtocol())) throw new IOException("Map source is not HTTPS");
        HttpsURLConnection connection = NavigationHttps.open(url,alternateTls);
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(12000);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("User-Agent", "MotoHUD/0.9 (github.com/Annguyen011/MotoHUD)");
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Map server said " + connection.getResponseCode());
            try (InputStream stream = connection.getInputStream(); ByteArrayOutputStream body = new ByteArrayOutputStream()) {
                byte[] block = new byte[16384];
                for (int size; (size = stream.read(block)) != -1;) {
                    if (body.size() + size > MAX_TILE_BYTES) throw new IOException("Map tile too large");
                    body.write(block, 0, size);
                }
                return body.toByteArray();
            }
        } finally { connection.disconnect(); }
    }
}
