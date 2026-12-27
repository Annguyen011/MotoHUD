package vn.waydial.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Public search (Photon, with Nominatim fallback on explicit submit) and
 * routing (OSRM with automatic failover to routing.openstreetmap.de).
 */
final class DriveApi {
    private static final String USER_AGENT = "MotoHUD/0.18 (github.com/Annguyen011/MotoHUD)";
    private static final int MAX_SEARCH_BYTES = 2 * 1024 * 1024;
    private static final int MAX_ROUTE_BYTES = 6 * 1024 * 1024;
    private static final Object NOMINATIM_LOCK = new Object();
    private static long lastNominatimMs;

    static final class CancelledException extends InterruptedIOException {
        CancelledException() { super("cancelled"); }
    }

    static final class CancelToken {
        private boolean cancelled;
        private HttpsURLConnection active;

        synchronized boolean isCancelled() {
            return cancelled || Thread.currentThread().isInterrupted();
        }

        synchronized void attach(HttpsURLConnection conn) throws CancelledException {
            if (cancelled || Thread.currentThread().isInterrupted()) {
                conn.disconnect();
                throw new CancelledException();
            }
            active = conn;
        }

        synchronized void detach(HttpsURLConnection conn) {
            if (active == conn) active = null;
        }

        void cancel() {
            HttpsURLConnection toClose;
            synchronized (this) {
                cancelled = true;
                toClose = active;
                active = null;
            }
            if (toClose != null) {
                try { toClose.disconnect(); } catch (RuntimeException ignored) {}
            }
        }
    }

    static final class Destination extends NavEngine.Point {
        final String label;
        final String subtitle;

        Destination(double lat, double lon, String label) {
            this(lat, lon, label, "");
        }

        Destination(double lat, double lon, String label, String subtitle) {
            super(lat, lon);
            this.label = label;
            if (subtitle == null || subtitle.isEmpty()) {
                int comma = label.indexOf(", ");
                this.subtitle = comma < 0 ? "" : label.substring(comma + 2);
            } else {
                this.subtitle = subtitle;
            }
        }

        String title() {
            return PlaceSearch.splitTitle(label);
        }

        public String toString() { return label; }
    }

    static final class RouteError extends IOException {
        final boolean noSegment;
        final boolean retryAlternate;

        RouteError(String reason) { this(reason, false, true); }

        RouteError(String reason, boolean noSegment, boolean retryAlternate) {
            super(reason);
            this.noSegment = noSegment;
            this.retryAlternate = retryAlternate;
        }
    }

    static final class SearchError extends IOException {
        SearchError(String reason) { super(reason); }
    }

    static final class SearchResult {
        final ArrayList<Destination> items;
        final String source;
        final boolean instantExact;

        SearchResult(ArrayList<Destination> items, String source, boolean instantExact) {
            this.items = items;
            this.source = source;
            this.instantExact = instantExact;
        }
    }

    private static String readBody(String address, int connectMs, int readMs, int maxBytes,
                                   boolean allowBadRequest, CancelToken token) throws IOException {
        try {
            return fetch(address,connectMs,readMs,maxBytes,allowBadRequest,token,false);
        } catch(javax.net.ssl.SSLException failure) {
            if(token!=null && token.isCancelled())throw new CancelledException();
            if(!NavigationHttps.available())throw failure;
            return fetch(address,connectMs,readMs,maxBytes,allowBadRequest,token,true);
        }
    }

    private static String fetch(String address,int connectMs,int readMs,int maxBytes,
                                boolean allowBadRequest,CancelToken token,boolean alternateTls) throws IOException {
        if (token != null && token.isCancelled()) throw new CancelledException();
        URL url = new URL(address);
        if (!"https".equals(url.getProtocol())) throw new IOException("Endpoint is not HTTPS");
        HttpsURLConnection conn = NavigationHttps.open(url,alternateTls);
        if (token != null) token.attach(conn);
        try {
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept", "application/json");
            if ("valhalla1.openstreetmap.de".equals(url.getHost()))
                conn.setRequestProperty("X-Client-Id","github.com/Annguyen011/MotoHUD");
            int status = conn.getResponseCode();
            if (status == 429) throw new RouteError("Máy chủ giới hạn lượt tìm · Chờ rồi thử lại (429)", false, true);
            if (status != 200 && !(allowBadRequest && status == 400)) {
                throw new RouteError("Máy chủ trả HTTP " + status, false, status >= 500 || status == 408 || status == 404);
            }
            try (InputStream in = (status == 400 ? conn.getErrorStream() : conn.getInputStream());
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                if (in == null) throw new RouteError("Máy chủ không trả dữ liệu · HTTP " + status);
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) != -1; ) {
                    if (token != null && token.isCancelled()) throw new CancelledException();
                    if (out.size() + n > maxBytes) throw new RouteError("Phản hồi quá lớn · Thu gọn truy vấn", false, false);
                    out.write(buf, 0, n);
                }
                return out.toString("UTF-8");
            }
        } finally {
            if (token != null) token.detach(conn);
            conn.disconnect();
        }
    }

    static String describeNetworkError(Throwable error) {
        if (error instanceof SearchError || error instanceof RouteError) return error.getMessage();
        if (error instanceof UnknownHostException) return "Không phân giải được tên máy chủ · DNS";
        String tls=RouteTls.explain(error);
        if(tls!=null)return tls;
        if (error instanceof SocketTimeoutException) return "Máy chủ phản hồi chậm · Quá thời gian";
        if (error instanceof IOException) return "Lỗi mạng · Kiểm tra kết nối";
        return "Không thể tải dữ liệu · Thử lại";
    }

    static SearchResult search(String input, NavEngine.Point userBias, boolean allowFallback,
                               CancelToken token) throws IOException {
        String trimmed = input == null ? "" : input.trim();
        if (trimmed.isEmpty()) return new SearchResult(new ArrayList<>(), "", false);

        // 1. Instant local coordinates / Google Maps URL parsing.
        NavEngine.Point coords = PlaceSearch.parseCoords(trimmed);
        if (coords != null) {
            ArrayList<Destination> exact = new ArrayList<>(1);
            String formatted = String.format(Locale.US, "%.5f, %.5f", coords.lat, coords.lon);
            exact.add(new Destination(coords.lat, coords.lon, formatted, "Tọa độ trực tiếp"));
            return new SearchResult(exact, "Tọa độ", true);
        }

        // 2. Campus quick aliases for exact campus lookups only; nearby queries like "Cà phê gần VKU" still search.
        int campuses = Campus.match(trimmed);
        if (campuses != 0 && Campus.isSpecificCampusQuery(trimmed)) {
            ArrayList<Destination> campusList = new ArrayList<>(2);
            for (int i = 0; i < 2; i++) {
                if ((campuses & (1 << i)) != 0) {
                    campusList.add(new Destination(
                        Campus.LAT[i], Campus.LON[i],
                        Campus.LABEL[i] + ", Đại học Việt Hàn, Đà Nẵng · Tâm khuôn viên",
                        "Đại học Việt Hàn, Đà Nẵng · Tâm khuôn viên"));
                }
            }
            return new SearchResult(campusList, "VKU", true);
        }

        NavEngine.Point campusBias = Campus.biasFor(trimmed);
        NavEngine.Point bias = campusBias != null ? campusBias : userBias;
        PlaceSearch.Category category = PlaceSearch.categoryFor(trimmed);
        boolean tightBox = category != null && bias != null;

        ArrayList<PlaceSearch.Candidate> collected = new ArrayList<>();
        IOException photonError = null;
        String source = "Photon";
        try {
            String url = PlaceSearch.photonUrl(category != null ? category.query : trimmed, bias, 22, tightBox);
            parsePhoton(readBody(url, 4000, 5500, MAX_SEARCH_BYTES, false, token), collected);
        } catch (CancelledException cancelled) {
            throw cancelled;
        } catch (IOException err) {
            photonError = err;
        } catch (JSONException bad) {
            photonError = new SearchError("Dữ liệu tìm kiếm không hợp lệ");
        }

        // If a tight category bbox returned very few matches, broaden once to soft bias on Photon.
        if (tightBox && collected.size() < 3 && (token == null || !token.isCancelled()) && photonError == null) {
            try {
                String broadUrl = PlaceSearch.photonUrl(category.query, bias, 18, false);
                parsePhoton(readBody(broadUrl, 3500, 5000, MAX_SEARCH_BYTES, false, token), collected);
            } catch (CancelledException cancelled) {
                throw cancelled;
            } catch (IOException | JSONException ignored) {}
        }

        // 3. Nominatim fallback only on explicit user submit (never live typing).
        if (allowFallback && (token == null || !token.isCancelled())) {
            boolean needCategoryFallback = category != null && bias != null && collected.size() < 3;
            boolean needGeneralFallback = collected.isEmpty();
            if (needCategoryFallback || needGeneralFallback) {
                try {
                    String nomQuery = needCategoryFallback ? category.nominatimTag : trimmed;
                    boolean bounded = needCategoryFallback;
                    String body = queryNominatim(PlaceSearch.nominatimUrl(nomQuery, bias, bounded), token);
                    int before = collected.size();
                    parseNominatim(body, collected);
                    if (collected.size() > before) {
                        source = before == 0 ? "Nominatim" : "Photon + Nominatim";
                    }
                    photonError = null;
                } catch (CancelledException cancelled) {
                    throw cancelled;
                } catch (IOException | JSONException nomErr) {
                    if (photonError == null && collected.isEmpty()) {
                        photonError = nomErr instanceof IOException ? (IOException) nomErr
                            : new SearchError("Dữ liệu tìm kiếm không hợp lệ");
                    }
                }
            }
        }

        if (collected.isEmpty() && photonError != null) {
            throw new SearchError(describeNetworkError(photonError));
        }

        List<PlaceSearch.Candidate> ranked = PlaceSearch.rankAndDedupe(collected, trimmed, bias);
        ArrayList<Destination> out = new ArrayList<>(ranked.size());
        for (PlaceSearch.Candidate c : ranked) {
            out.add(new Destination(c.lat, c.lon, c.label, c.subtitle));
        }
        return new SearchResult(out, source, false);
    }

    private static String queryNominatim(String url, CancelToken token) throws IOException {
        synchronized (NOMINATIM_LOCK) {
            long waitMs = lastNominatimMs + 1100L - System.currentTimeMillis();
            if (waitMs > 0) {
                try { Thread.sleep(waitMs); }
                catch (InterruptedException interrupted) { throw new CancelledException(); }
            }
            if (token != null && token.isCancelled()) throw new CancelledException();
            lastNominatimMs = System.currentTimeMillis();
        }
        return readBody(url, 4500, 6000, MAX_SEARCH_BYTES, false, token);
    }

    private static void parsePhoton(String body, List<PlaceSearch.Candidate> out) throws JSONException {
        JSONArray features = new JSONObject(body).getJSONArray("features");
        for (int i = 0; i < features.length(); i++) {
            JSONObject item = features.getJSONObject(i);
            JSONObject p = item.getJSONObject("properties");
            JSONArray c = item.getJSONObject("geometry").getJSONArray("coordinates");
            String[] addr = PlaceSearch.formatAddress(
                p.optString("name", ""),
                p.optString("housenumber", ""),
                p.optString("street", ""),
                p.optString("locality", ""),
                p.optString("district", ""),
                p.optString("city", ""),
                p.optString("county", ""),
                p.optString("state", ""),
                p.optString("country", ""));
            if (addr[2].isEmpty()) continue;
            out.add(new PlaceSearch.Candidate(
                c.getDouble(1), c.getDouble(0), addr[2], addr[1],
                p.optString("osm_key", ""), p.optString("osm_value", "")));
        }
    }

    private static void parseNominatim(String body, List<PlaceSearch.Candidate> out) throws JSONException {
        JSONArray list = new JSONArray(body);
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.getJSONObject(i);
            double lat = item.getDouble("lat"), lon = item.getDouble("lon");
            JSONObject a = item.optJSONObject("address");
            String name = item.optString("name", "");
            String[] addr;
            if (a != null) {
                addr = PlaceSearch.formatAddress(
                    name,
                    a.optString("house_number", ""),
                    a.optString("road", ""),
                    firstNonEmpty(a, "suburb", "quarter", "neighbourhood", "village"),
                    firstNonEmpty(a, "city_district", "district", "town"),
                    firstNonEmpty(a, "city", "municipality"),
                    a.optString("county", ""),
                    a.optString("state", ""),
                    a.optString("country", ""));
            } else {
                String display = item.optString("display_name", "").trim();
                int comma = display.indexOf(", ");
                addr = new String[]{comma < 0 ? display : display.substring(0, comma),
                    comma < 0 ? "" : display.substring(comma + 2), display};
            }
            if (addr[2].isEmpty()) continue;
            out.add(new PlaceSearch.Candidate(
                lat, lon, addr[2], addr[1],
                item.optString("category", ""), item.optString("type", "")));
        }
    }

    private static String firstNonEmpty(JSONObject obj, String... keys) {
        for (String k : keys) {
            String v = obj.optString(k, "").trim();
            if (!v.isEmpty()) return v;
        }
        return "";
    }

    static DriveRoute route(NavEngine.Point from, Destination to, boolean alternate) throws Exception {
        return routes(from, to, alternate, Double.NaN, null).get(0);
    }

    static ArrayList<DriveRoute> routes(NavEngine.Point from, Destination to, boolean preferAlternate,
                                        double bearingDeg, CancelToken token) throws IOException {
        boolean[] order = {preferAlternate, !preferAlternate};
        IOException lastError = null;
        String firstFailure=null;
        for (boolean alt : order) {
            if (token != null && token.isCancelled()) throw new CancelledException();
            boolean useBearing = alt == preferAlternate && Double.isFinite(bearingDeg);
            try {
                return fetchRoutes(from, to, alt, useBearing ? bearingDeg : Double.NaN, token);
            } catch (CancelledException cancelled) {
                throw cancelled;
            } catch (RouteError err) {
                // If heading constraint prevented snapping, retry once without heading on the same server.
                if (useBearing && err.noSegment) {
                    try {
                        return fetchRoutes(from, to, alt, Double.NaN, token);
                    } catch (CancelledException cancelled) {
                        throw cancelled;
                    } catch (IOException retryErr) {
                        lastError = retryErr;
                        continue;
                    }
                }
                lastError = err;
                if (!err.retryAlternate) break;
            } catch (IOException io) {
                lastError = io;
            }
            if (alt==preferAlternate) firstFailure=(alt?"OSM DE":"OSRM")+" · "+describeNetworkError(lastError);
        }
        if (lastError instanceof RouteError && !((RouteError)lastError).retryAlternate) throw lastError;
        throw new RouteError((firstFailure==null?"":firstFailure+"\n")+
            (preferAlternate?"OSRM":"OSM DE")+" · "+describeNetworkError(lastError));
    }

    static ArrayList<DriveRoute> valhalla(NavEngine.Point from, Destination to, CancelToken token) throws IOException {
        return valhalla(from, to, false, false, token);
    }

    static ArrayList<DriveRoute> valhalla(NavEngine.Point from, Destination to,
                                          boolean motorcycle, boolean avoidHighways,
                                          CancelToken token) throws IOException {
        return valhalla(from, to, motorcycle, avoidHighways, Double.NaN, token);
    }

    static String valhallaRequestJson(NavEngine.Point from, Destination to,
                                      boolean motorcycle, boolean avoidHighways,
                                      double bearingDeg) {
        String costing = motorcycle ? "motorcycle" : "auto";
        String options = motorcycle
            ? (avoidHighways
                ? ",\"costing_options\":{\"motorcycle\":{\"use_highways\":0.05,\"use_tolls\":0.05,\"use_trails\":0.0}}"
                : ",\"costing_options\":{\"motorcycle\":{\"use_highways\":0.6,\"use_tolls\":0.5}}")
            : (avoidHighways
                ? ",\"costing_options\":{\"auto\":{\"use_highways\":0.1,\"use_tolls\":0.1}}"
                : "");
        String origin;
        if (Double.isFinite(bearingDeg)) {
            int heading = (((int) Math.round(bearingDeg)) % 360 + 360) % 360;
            origin = String.format(Locale.US, "{\"lat\":%.6f,\"lon\":%.6f,\"heading\":%d,\"heading_tolerance\":55}",
                from.lat, from.lon, heading);
        } else {
            origin = String.format(Locale.US, "{\"lat\":%.6f,\"lon\":%.6f}", from.lat, from.lon);
        }
        return String.format(Locale.US,
            "{\"locations\":[%s,{\"lat\":%.6f,\"lon\":%.6f}]," +
            "\"costing\":\"%s\"%s,\"alternates\":2,\"format\":\"osrm\",\"shape_format\":\"geojson\"}",
            origin, to.lat, to.lon, costing, options);
    }

    static ArrayList<DriveRoute> valhalla(NavEngine.Point from, Destination to,
                                          boolean motorcycle, boolean avoidHighways,
                                          double bearingDeg, CancelToken token) throws IOException {
        String label = motorcycle ? (avoidHighways ? "Xe máy · ưu tiên tránh cao tốc" : "Xe máy · Valhalla") : "Valhalla";
        boolean useHeading = Double.isFinite(bearingDeg);
        for (int attempt = 0; attempt < (useHeading ? 2 : 1); attempt++) {
            double h = attempt == 0 && useHeading ? bearingDeg : Double.NaN;
            String request = valhallaRequestJson(from, to, motorcycle, avoidHighways, h);
            String url = "https://valhalla1.openstreetmap.de/route?json=" + java.net.URLEncoder.encode(request, "UTF-8");
            try {
                return parseRoutes(readBody(url, 4000, 7500, MAX_ROUTE_BYTES, true, token), from, to, label, h);
            } catch (CancelledException stop) {
                throw stop;
            } catch (RouteError err) {
                if (attempt == 0 && useHeading) continue;
                throw err;
            } catch (IOException error) {
                throw new RouteError((motorcycle ? "Chưa có tuyến xe máy · " : "Valhalla · ") + describeNetworkError(error), false, true);
            }
        }
        throw new RouteError("Không có tuyến khả dụng nối hai điểm", false, true);
    }

    private static ArrayList<DriveRoute> fetchRoutes(NavEngine.Point from, Destination to, boolean alternate,
                                                     double bearingDeg, CancelToken token) throws IOException {
        String label = alternate ? "OSM DE" : "OSRM";
        String body = readBody(DriveRoute.address(from, to, alternate, bearingDeg, true),
            2800, 4500, MAX_ROUTE_BYTES, true, token);
        return parseRoutes(body,from,to,label,bearingDeg);
    }

    static ArrayList<DriveRoute> parseRoutes(String body, NavEngine.Point from, Destination to,
                                             String label, double bearingDeg) throws IOException {
        JSONObject json;
        try {
            json = new JSONObject(body);
        } catch (JSONException bad) {
            throw new RouteError("Phản hồi không phải dữ liệu tuyến", false, true);
        }
        String code = json.optString("code");
        if (Double.isFinite(bearingDeg) && ("InvalidOptions".equals(code) || "InvalidValue".equals(code)
            || "InvalidQuery".equals(code) || "NoRoute".equals(code))) {
            throw new RouteError("Thử lại không giới hạn hướng đi", true, true);
        }
        if ("NoSegment".equals(code)) {
            throw new RouteError("Không khớp đường · Ghim lại gần đường", true, true);
        }
        if ("NoRoute".equals(code)) {
            throw new RouteError("Không có tuyến nối hai điểm", false, true);
        }
        if (!"Ok".equals(code)) {
            throw new RouteError("Yêu cầu tuyến bị từ chối (" + code + ")", false, true);
        }

        JSONArray list;
        try {
            list = json.getJSONArray("routes");
        } catch (JSONException missing) {
            throw new RouteError("Thiếu dữ liệu tuyến từ " + label, false, true);
        }
        ArrayList<DriveRoute> parsed = new ArrayList<>();
        double startAcc = from instanceof NavEngine.Fix ? ((NavEngine.Fix) from).accuracy : 25;
        double maxStartSnap = Math.max(250, startAcc * 3.0);

        for (int r = 0; r < Math.min(3, list.length()); r++) {
            try {
                DriveRoute candidate = parseOneRoute(list.getJSONObject(r), from, to, label);
                if (candidate.startSnapMeters > maxStartSnap) continue;
                if (candidate.endSnapMeters > 1000) continue;
                boolean duplicate = false;
                for (DriveRoute prior : parsed) {
                    if (Math.abs(prior.road.meters - candidate.road.meters) < 15
                        && Math.abs(prior.durationSec - candidate.durationSec) < 5
                        && prior.road.points.length == candidate.road.points.length) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) parsed.add(candidate);
            } catch (JSONException | IllegalArgumentException skipped) {
                if (parsed.isEmpty() && r == list.length() - 1) {
                    throw new RouteError("Dữ liệu tuyến lỗi từ " + label, false, true);
                }
            }
        }
        if (parsed.isEmpty()) {
            // Check exact reason on the first route for clearer feedback.
            try {
                DriveRoute first = parseOneRoute(list.getJSONObject(0), from, to, label);
                if (first.endSnapMeters > 1000) {
                    throw new RouteError("Đích cách đường hơn 1 km · Ghim tại đường vào", false, false);
                }
                if (first.startSnapMeters > maxStartSnap) {
                    throw new RouteError("Điểm đầu cách đường quá xa · Di chuyển gần đường hơn", true, false);
                }
            } catch (JSONException | IllegalArgumentException ignored) {}
            throw new RouteError("Không có tuyến khả dụng nối hai điểm", false, true);
        }
        return parsed;
    }

    private static DriveRoute parseOneRoute(JSONObject routeObj, NavEngine.Point from,
                                            Destination to, String serverLabel) throws JSONException {
        double totalDuration = routeObj.optDouble("duration", 0);
        JSONArray steps = routeObj.getJSONArray("legs").getJSONObject(0).getJSONArray("steps");
        ArrayList<double[]> points = new ArrayList<>();
        ArrayList<DriveRoute.Step> turns = new ArrayList<>();
        for (int i = 0; i < steps.length(); i++) {
            JSONObject s = steps.getJSONObject(i);
            JSONObject m = s.getJSONObject("maneuver");
            String type = m.getString("type");
            String modifier = m.optString("modifier", "");
            double stepDur = s.optDouble("duration", 0);
            int previousCount = turns.size();
            JSONArray line = s.getJSONObject("geometry").getJSONArray("coordinates");
            for (int j = 0; j < line.length(); j++) {
                JSONArray p = line.getJSONArray(j);
                double lat = p.getDouble(1), lon = p.getDouble(0);
                double[] last = points.isEmpty() ? null : points.get(points.size() - 1);
                if (last == null || last[0] != lat || last[1] != lon) points.add(new double[]{lat, lon});
                if (points.size() > 40000) throw new IllegalArgumentException("Route too long");
                if (j == 0 && !type.equals("depart") && !type.equals("arrive")) {
                    String street = s.optString("name", "").trim();
                    if (street.isEmpty()) street = s.optString("ref", "").trim();
                    int exit = m.optInt("exit", 0);
                    int turn = DriveRoute.maneuver(type, modifier);
                    String instr = DriveRoute.instruction(type, modifier, exit, street);
                    String displayStreet = (turn == 3 && exit > 0)
                        ? ("Lối ra " + exit + (street.isEmpty() ? "" : " " + street))
                        : street;
                    if (turn != 0 || "fork".equals(type) || "merge".equals(type)
                        || "exit roundabout".equals(type) || "exit rotary".equals(type)) {
                        turns.add(new DriveRoute.Step(points.size() - 1, turn, displayStreet, instr, stepDur));
                    }
                }
            }
            // Straight continuations still consume time after the preceding turn.
            if (previousCount > 0 && previousCount == turns.size() && stepDur > 0) {
                int k = previousCount - 1;
                DriveRoute.Step prev = turns.get(k);
                turns.set(k, new DriveRoute.Step(prev.index, prev.turn, prev.street,
                    prev.instruction, prev.durationSec + stepDur));
            }
        }
        if (points.size() < 2) throw new IllegalArgumentException("Coincident endpoints");
        double[][] raw = points.toArray(new double[0][]);
        double startSnap = NavEngine.distance(from, new NavEngine.Point(raw[0][0], raw[0][1]));
        double endSnap = NavEngine.distance(to, new NavEngine.Point(raw[raw.length - 1][0], raw[raw.length - 1][1]));
        return new DriveRoute(raw, turns, totalDuration, startSnap, endSnap, serverLabel, to);
    }
}
