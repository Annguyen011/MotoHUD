package vn.waydial.app;

import java.text.Normalizer;
import java.util.Locale;

/** OSM campus centroids, not verified vehicle entrances. */
final class Campus {
    static final String[] LABEL={"VKU · 470 Trần Đại Nghĩa","VKU · Khu V"};
    static final double[] LAT={15.97504,15.97256}, LON={108.25236,108.24884};
    static int match(String input){
        String q=Normalizer.normalize(input.toLowerCase(Locale.ROOT),Normalizer.Form.NFD)
            .replaceAll("\\p{M}+","").replace('đ','d').replaceAll("[^a-z0-9]+"," ").trim();
        if(q.equals("470 tran dai nghia") || q.startsWith("470 tran dai nghia da nang"))return 1;
        if(q.matches("(.* )?vku( .*)?") || q.matches("((truong |dai hoc |dh |cntt |cong nghe thong tin |va |truyen thong |tt )*)viet han( da nang| khu v| khu k)?")){
            if(q.matches(".*\\bkhu v\\b.*"))return 2;
            if(q.matches(".*\\bkhu k\\b.*"))return 1;
            return 3;
        }
        return 0;
    }
}
