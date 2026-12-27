package vn.waydial.app;

import java.net.URLEncoder;
import java.util.Locale;

/** Only pass a user-selected origin. Maps obtains its own live position. */
final class MapsDirections {
    static String point(NavEngine.Point p) {
        return String.format(Locale.US,"%.6f,%.6f",p.lat,p.lon);
    }

    static String url(String destination, NavEngine.Point origin) {
        if(destination==null || destination.trim().isEmpty())throw new IllegalArgumentException();
        try {
            String base="https://www.google.com/maps/dir/?api=1&travelmode=driving&destination="
                + URLEncoder.encode(destination.trim(),"UTF-8");
            return origin==null ? base+"&dir_action=navigate"
                : base+"&origin="+URLEncoder.encode(point(origin),"UTF-8");
        } catch(java.io.UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
