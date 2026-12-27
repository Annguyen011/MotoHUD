package vn.waydial.app;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure Java search parsing, query building, address formatting, ranking and deduplication. */
final class PlaceSearch {
    private static final Pattern NUMBER_PAIR = Pattern.compile(
        "^\\s*([+-]?\\d+(?:\\.\\d+)?)\\s*(?:°\\s*([NSns]))?\\s*[,;\\s]\\s*([+-]?\\d+(?:\\.\\d+)?)\\s*(?:°\\s*([EWew]))?\\s*$");
    private static final Pattern URL_AT = Pattern.compile("@([+-]?\\d+\\.\\d+),([+-]?\\d+\\.\\d+)");
    private static final Pattern URL_PARAM = Pattern.compile("[?&](?:q|query|ll|destination|daddr)=([+-]?\\d+\\.\\d+)(?:,|%2C)([+-]?\\d+\\.\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern URL_SEARCH = Pattern.compile("/search/([+-]?\\d+\\.\\d+)(?:,|%2C)([+-]?\\d+\\.\\d+)", Pattern.CASE_INSENSITIVE);

    static final class Candidate {
        final double lat, lon;
        final String label, subtitle, osmKey, osmValue;
        final double score;

        Candidate(double lat, double lon, String label, String subtitle, String osmKey, String osmValue) {
            this(lat, lon, label, subtitle, osmKey, osmValue, 0);
        }

        Candidate(double lat, double lon, String label, String subtitle, String osmKey, String osmValue, double score) {
            this.lat = lat;
            this.lon = lon;
            this.label = label;
            this.subtitle = subtitle == null ? "" : subtitle;
            this.osmKey = osmKey == null ? "" : osmKey;
            this.osmValue = osmValue == null ? "" : osmValue;
            this.score = score;
        }
    }

    static final class Category {
        final String label, query, nominatimTag;
        Category(String label, String query, String nominatimTag) {
            this.label = label;
            this.query = query;
            this.nominatimTag = nominatimTag;
        }
    }

    static final Category[] CATEGORIES = {
        new Category("Trạm xăng", "trạm xăng", "[amenity=fuel]"),
        new Category("Cà phê", "cà phê", "[amenity=cafe]"),
        new Category("Sửa xe", "sửa xe máy", "[shop=motorcycle_repair]"),
        new Category("Nhà thuốc", "nhà thuốc", "[amenity=pharmacy]"),
        new Category("Bãi đỗ xe", "bãi đỗ xe", "[amenity=parking]"),
        new Category("Bệnh viện", "bệnh viện", "[amenity=hospital]"),
        new Category("ATM", "ATM", "[amenity=atm]")
    };

    static Category categoryFor(String query) {
        String norm = normalize(query);
        for (Category c : CATEGORIES) {
            if (norm.equals(normalize(c.label)) || norm.equals(normalize(c.query))) return c;
        }
        return null;
    }

    static String normalize(String input) {
        if (input == null) return "";
        String plain = Normalizer.normalize(input.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .replace('đ', 'd')
            .replaceAll("[^a-z0-9/]+", " ")
            .trim();
        if (plain.isEmpty()) return "";
        String[] tokens = plain.split(" ");
        StringBuilder out = new StringBuilder(plain.length() + 8);
        for (int i = 0; i < tokens.length; i++) {
            String t = tokens[i];
            if (i > 0) out.append(' ');
            switch (t) {
                case "dh": out.append("dai hoc"); break;
                case "tp": out.append("thanh pho"); break;
                case "bv": out.append("benh vien"); break;
                case "ktx": out.append("ky tuc xa"); break;
                case "tt": out.append("trung tam"); break;
                default: out.append(t); break;
            }
        }
        return out.toString();
    }

    /** Parses coordinates ("lat, lon", "lat lon", "15.9N, 108.2E") or Google Maps links. */
    static NavEngine.Point parseCoords(String input) {
        if (input == null) return null;
        String text = input.trim();
        if (text.isEmpty()) return null;
        NavEngine.Point fromUrl = matchPair(URL_PARAM, text);
        if (fromUrl == null) fromUrl = matchPair(URL_SEARCH, text);
        if (fromUrl == null) fromUrl = matchPair(URL_AT, text);
        if (fromUrl != null) return fromUrl;

        Matcher m = NUMBER_PAIR.matcher(text);
        if (!m.matches()) return null;
        try {
            double first = Double.parseDouble(m.group(1));
            String ns = m.group(2);
            double second = Double.parseDouble(m.group(3));
            String ew = m.group(4);
            if (ns != null && (ns.equalsIgnoreCase("S"))) first = -Math.abs(first);
            if (ew != null && (ew.equalsIgnoreCase("W"))) second = -Math.abs(second);
            // Only swap when first is unambiguously a longitude (> 90) and second fits latitude.
            if (ns == null && ew == null && Math.abs(first) > 90 && Math.abs(second) <= 90 && Math.abs(first) <= 180) {
                return new NavEngine.Point(second, first);
            }
            return new NavEngine.Point(first, second);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static NavEngine.Point matchPair(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        if (!m.find()) return null;
        try {
            return new NavEngine.Point(Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2)));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    /** Builds a Photon forward-search URL using rounded 0.01-degree location bias when provided. */
    static String photonUrl(String query, NavEngine.Point bias, int limit, boolean tightBox) {
        try {
            StringBuilder url = new StringBuilder("https://photon.komoot.io/api/?limit=")
                .append(Math.max(1, Math.min(30, limit)));
            if (bias != null) {
                double lat = Math.rint(bias.lat * 100.0) / 100.0;
                double lon = Math.rint(bias.lon * 100.0) / 100.0;
                url.append(String.format(Locale.US,
                    "&lat=%.2f&lon=%.2f&zoom=%d&location_bias_scale=%.2f",
                    lat, lon, tightBox ? 15 : 13, tightBox ? 0.10 : 0.20));
                if (tightBox) {
                    double dLat = 0.14;
                    double dLon = 0.14 / Math.max(0.25, Math.cos(Math.toRadians(lat)));
                    url.append(String.format(Locale.US, "&bbox=%.3f,%.3f,%.3f,%.3f",
                        Math.max(-180, lon - dLon), Math.max(-90, lat - dLat),
                        Math.min(180, lon + dLon), Math.min(90, lat + dLat)));
                }
            }
            url.append("&q=").append(URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name()));
            return url.toString();
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** Builds a Nominatim fallback search URL (explicit submit only, never autocomplete). */
    static String nominatimUrl(String query, NavEngine.Point bias, boolean bounded) {
        try {
            StringBuilder url = new StringBuilder(
                "https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&limit=12&accept-language=vi");
            if (bias != null) {
                double lat = Math.rint(bias.lat * 100.0) / 100.0;
                double lon = Math.rint(bias.lon * 100.0) / 100.0;
                double dLat = bounded ? 0.14 : 0.25;
                double dLon = dLat / Math.max(0.25, Math.cos(Math.toRadians(lat)));
                url.append(String.format(Locale.US, "&viewbox=%.3f,%.3f,%.3f,%.3f&bounded=%d",
                    Math.max(-180, lon - dLon), Math.min(90, lat + dLat),
                    Math.min(180, lon + dLon), Math.max(-90, lat - dLat),
                    bounded ? 1 : 0));
            }
            url.append("&q=").append(URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name()));
            return url.toString();
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** Builds a clean title + subtitle label including ward/locality and county for VN disambiguation. */
    static String[] formatAddress(String name, String housenumber, String street,
                                  String locality, String district, String city,
                                  String county, String state, String country) {
        String title = nonEmpty(name);
        String addrStreet = joinNonEmpty(" ", nonEmpty(housenumber), nonEmpty(street));
        if (title.isEmpty()) title = addrStreet;
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        String titleNorm = normalize(title);
        if (!titleNorm.isEmpty()) seen.add(titleNorm);

        ArrayList<String> parts = new ArrayList<>();
        String[] candidates = {addrStreet, locality, district, city, county, state, country};
        for (String raw : candidates) {
            String value = nonEmpty(raw);
            if (value.isEmpty()) continue;
            String norm = normalize(value);
            if (norm.isEmpty() || !seen.add(norm)) continue;
            // Skip duplicate city/province prefix such as "Huế" vs "Thành phố Huế" or "Đà Nẵng" vs "Thành phố Đà Nẵng".
            boolean redundant = false;
            if (raw != addrStreet && !value.equals(country)) {
                for (String existing : seen) {
                    if (existing.equals(norm)) continue;
                    if (existing.equals("thanh pho " + norm) || norm.equals("thanh pho " + existing)
                        || existing.equals("tinh " + norm) || norm.equals("tinh " + existing)) {
                        redundant = true;
                        break;
                    }
                }
            }
            if (!redundant) parts.add(value);
        }
        String subtitle = String.join(", ", parts);
        if (title.isEmpty()) title = subtitle;
        String label = subtitle.isEmpty() ? title : title + ", " + subtitle;
        return new String[]{title, subtitle, label};
    }

    static List<Candidate> rankAndDedupe(List<Candidate> raw, String query, NavEngine.Point bias) {
        String qNorm = normalize(query);
        String[] tokens = qNorm.isEmpty() ? new String[0] : qNorm.split(" ");
        boolean hasDigit = false;
        for (int i = 0; i < qNorm.length(); i++) {
            if (Character.isDigit(qNorm.charAt(i))) { hasDigit = true; break; }
        }
        ArrayList<Candidate> scored = new ArrayList<>(raw.size());
        for (Candidate c : raw) {
            double s = score(c, qNorm, tokens, hasDigit, bias);
            scored.add(new Candidate(c.lat, c.lon, c.label, c.subtitle, c.osmKey, c.osmValue, s));
        }
        scored.sort(Comparator.comparingDouble((Candidate c) -> c.score).reversed());
        ArrayList<Candidate> out = new ArrayList<>();
        for (Candidate c : scored) {
            String titleNorm = normalize(splitTitle(c.label));
            String fullNorm = normalize(c.label);
            boolean dup = false;
            for (Candidate prior : out) {
                double dist = NavEngine.distance(new NavEngine.Point(prior.lat, prior.lon), new NavEngine.Point(c.lat, c.lon));
                String priorTitle = normalize(splitTitle(prior.label));
                String priorFull = normalize(prior.label);
                if (dist < 40 && (priorTitle.equals(titleNorm) || priorFull.equals(fullNorm))) {
                    dup = true;
                    break;
                }
                if (dist < 10 && priorFull.equals(fullNorm)) {
                    dup = true;
                    break;
                }
            }
            if (!dup) out.add(c);
        }
        return out;
    }

    private static double score(Candidate c, String qNorm, String[] tokens, boolean hasDigit, NavEngine.Point bias) {
        String title = normalize(splitTitle(c.label));
        String full = normalize(c.label);
        double score = 0;
        if (!qNorm.isEmpty()) {
            if (title.equals(qNorm)) score += 60;
            else if (title.startsWith(qNorm)) score += 42;
            else if (title.contains(qNorm)) score += 28;
            else if (full.contains(qNorm)) score += 18;

            int matched = 0, titleMatched = 0;
            for (String t : tokens) {
                if (t.isEmpty()) continue;
                if (full.contains(t)) matched++;
                if (title.contains(t)) titleMatched++;
            }
            if (tokens.length > 0) {
                score += 26.0 * matched / tokens.length;
                score += 12.0 * titleMatched / tokens.length;
            }
            if (hasDigit && !c.osmKey.isEmpty() && ("building".equals(c.osmKey) || "place".equals(c.osmKey))) {
                score += 4;
            }
        }
        if ("amenity".equals(c.osmKey) || "shop".equals(c.osmKey) || "tourism".equals(c.osmKey)
            || "highway".equals(c.osmKey)) {
            score += 4;
        }
        if (bias != null) {
            double km = NavEngine.distance(bias, new NavEngine.Point(c.lat, c.lon)) / 1000.0;
            // Smooth proximity boost: +35 right next to user, +20 at ~5 km, +10 at ~25 km, ~0 past 100 km.
            score += 35.0 / (1.0 + km * 0.14);
        }
        return score;
    }

    static String splitTitle(String label) {
        if (label == null) return "";
        int comma = label.indexOf(", ");
        return comma < 0 ? label : label.substring(0, comma);
    }

    static String distanceLabel(double meters) {
        if (!Double.isFinite(meters) || meters < 0) return "";
        if (meters < 950) return Math.max(0, Math.round(meters / 10.0) * 10) + " m";
        if (meters < 10000) return String.format(Locale.US, "%.1f km", meters / 1000.0);
        return Math.round(meters / 1000.0) + " km";
    }

    static String durationLabel(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0) return "";
        int totalMin = (int) Math.round(seconds / 60.0);
        if (totalMin < 1) return Math.max(1, (int) Math.round(seconds)) + " giây";
        if (totalMin < 60) return totalMin + " phút";
        int h = totalMin / 60, m = totalMin % 60;
        return m == 0 ? h + " giờ" : h + " g " + m + " ph";
    }

    private static String nonEmpty(String s) { return s == null ? "" : s.trim(); }
    private static String joinNonEmpty(String sep, String a, String b) {
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;
        return a + sep + b;
    }

    private PlaceSearch() {}
}
