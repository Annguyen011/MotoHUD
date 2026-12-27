package vn.waydial.app;

import java.text.Normalizer;
import java.util.Locale;

/** OSM campus centroids, not verified vehicle entrances. */
final class Campus {
    static final String[] LABEL={"VKU · 470 Trần Đại Nghĩa","VKU · Khu V"};
    static final double[] LAT={15.97504,15.97256}, LON={108.25236,108.24884};

    private static final String[] NEARBY_HINTS = {
        "cafe", "ca phe", "coffee", "quan", "tra", "sua", "xang", "atm", "thuoc",
        "benh vien", "cho", "bai do", "ktx", "ky tuc", "cong", "gan", "quanh",
        "nha hang", "com", "pho", "bun", "banh", "khach san", "nha nghi", "tiem",
        "cua hang", "sieu thi", "ngan hang", "photocopy", "in an", "gym"
    };

    private static String fold(String input) {
        return Normalizer.normalize(input.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "").replace('đ', 'd').replaceAll("[^a-z0-9]+", " ").trim();
    }

    static int match(String input) {
        String q = fold(input);
        if (q.equals("470 tran dai nghia") || q.startsWith("470 tran dai nghia da nang")) return 1;
        if (q.matches("(.* )?vku( .*)?") || q.matches("((truong |dai hoc |dh |cntt |cong nghe thong tin |va |truyen thong |tt )*)viet han( da nang| khu v| khu k)?")) {
            if (q.matches(".*\\bkhu v\\b.*")) return 2;
            if (q.matches(".*\\bkhu k\\b.*")) return 1;
            return 3;
        }
        return 0;
    }

    /** True only when the query asks for the campus itself, not a nearby shop or sub-location. */
    static boolean isSpecificCampusQuery(String input) {
        int mask = match(input);
        if (mask == 0) return false;
        String padded = " " + fold(input) + " ";
        for (String hint : NEARBY_HINTS) {
            if (padded.contains(" " + hint + " ")) return false;
        }
        return true;
    }

    /** Returns the campus centroid to bias searches like "cà phê gần VKU", or null. */
    static NavEngine.Point biasFor(String input) {
        int mask = match(input);
        if (mask == 0) return null;
        int idx = (mask == 2) ? 1 : 0;
        return new NavEngine.Point(LAT[idx], LON[idx]);
    }
}
