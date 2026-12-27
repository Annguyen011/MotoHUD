package vn.waydial.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/**
 * Miniature live preview of the 172x320 ESP32-S3 LCD147 screen framed inside a sleek rounded
 * hardware bezel. Pure Canvas drawing with zero external bitmaps.
 */
final class HudPreviewCard extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bezelRect = new RectF();
    private final RectF screenRect = new RectF();
    private final RectF bannerRect = new RectF();
    private final Path clipPath = new Path();
    private final Path routePath = new Path();
    private final Path arrowPath = new Path();
    private LinearGradient bgShader;

    // Matches the 6 RGB565 palettes on ESP32-S3 (custom.rs):
    // 0=Emerald Pro, 1=Cyber Neon, 2=Ducati Corsa, 3=Porsche Amber, 4=Ice Titanium, 5=Stealth Ghost
    private static final int[] THEME_BANNER = {0xff0d594e, 0xff3b0b5e, 0xff6e1010, 0xff5a3706, 0xff103666, 0xff0d2d1d};
    private static final int[] THEME_ACCENT = {0xff22c58b, 0xff00f0ff, 0xffff3b3b, 0xffffa62b, 0xff60a5fa, 0xff4ade80};
    private static final int[] THEME_SUB    = {0xff8be8ce, 0xfff472b6, 0xffffc857, 0xffffe5b4, 0xffbae6fd, 0xff86efac};
    private int hudTheme;
    private String riderTag = "";

    void setHudTheme(int theme, String tag) {
        int t = ((theme % THEME_BANNER.length) + THEME_BANNER.length) % THEME_BANNER.length;
        String cleanTag = tag == null ? "" : tag.trim();
        if (this.hudTheme == t && eq(this.riderTag, cleanTag)) return;
        this.hudTheme = t;
        this.riderTag = cleanTag;
        invalidate();
    }

    private short[] line;

    void setLine(short[] points) {
        if (!java.util.Arrays.equals(line, points)) {
            line = points;
            invalidate();
        }
    }

    int turn = 0; // 0=straight, 1=left, 2=right, 3=roundabout, 4=arrived
    String distanceText = "300m";
    String streetText = "Sẵn sàng";
    String nextText = "";
    String clockText = "12:00";
    String etaText = "";
    boolean guiding = false;

    HudPreviewCard(Context context) {
        super(context);
    }

    void update(boolean guiding, int turn, String distanceText, String streetText,
                String nextText, String clockText, String etaText) {
        boolean same = this.guiding == guiding && this.turn == turn
            && eq(this.distanceText, distanceText) && eq(this.streetText, streetText)
            && eq(this.nextText, nextText) && eq(this.clockText, clockText) && eq(this.etaText, etaText);
        if (same) return;
        this.guiding = guiding;
        this.turn = turn;
        this.distanceText = distanceText == null ? "" : distanceText;
        this.streetText = streetText == null ? "" : streetText;
        this.nextText = nextText == null ? "" : nextText;
        this.clockText = clockText == null ? "" : clockText;
        this.etaText = etaText == null ? "" : etaText;
        invalidate();
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (h > 0) {
            float inset = dp(7);
            bgShader = new LinearGradient(0, inset, 0, h - inset,
                0xff0c141d, 0xff111c27, Shader.TileMode.CLAMP);
        }
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        float pad = dp(2);
        float bezelRadius = dp(18);
        bezelRect.set(pad, pad, w - pad, h - pad);

        // Outer metallic bezel frame
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff101417);
        c.drawRoundRect(bezelRect, bezelRadius, bezelRadius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2.2f));
        paint.setColor(0xff38434a);
        c.drawRoundRect(bezelRect, bezelRadius, bezelRadius, paint);

        // Inner OLED screen viewport
        float inset = dp(5);
        float screenRadius = dp(13);
        screenRect.set(bezelRect.left + inset, bezelRect.top + inset,
            bezelRect.right - inset, bezelRect.bottom - inset);
        float sw = screenRect.width(), sh = screenRect.height();

        c.save();
        clipPath.reset();
        clipPath.addRoundRect(screenRect, screenRadius, screenRadius, Path.Direction.CW);
        c.clipPath(clipPath);

        // Deep obsidian map background (cached shader — zero allocations per draw)
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(bgShader);
        if (bgShader == null) paint.setColor(0xff0e1822);
        c.drawRect(screenRect, paint);
        paint.setShader(null);

        // Same local half-metre coordinates as the BLE packet. No synthetic streets.
        float mapTop = screenRect.top + sh * 0.34f;
        float mapBot = screenRect.bottom - sh * 0.14f;
        float cx = screenRect.centerX();
        float riderY = mapBot - sh * 0.10f;
        if (guiding && line != null && line.length >= 4) {
            c.save();
            c.clipRect(screenRect.left, mapTop, screenRect.right, mapBot);
            float scale = (riderY - mapTop) / 240f;
            for (int i = 0; i + 1 < line.length; i += 2) {
                float dx = line[i], dy = line[i+1];
                scale = Math.min(scale, sw * .43f / Math.max(1f, Math.abs(dx)));
                scale = Math.min(scale, (riderY - mapTop) * .93f / Math.max(1f, dy));
                if (dy < 0) scale = Math.min(scale, (mapBot - riderY) * .85f / -dy);
            }
            routePath.reset();
            routePath.moveTo(cx + line[0]*scale, riderY - line[1]*scale);
            for (int i = 2; i + 1 < line.length; i += 2)
                routePath.lineTo(cx + line[i]*scale, riderY - line[i+1]*scale);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(0xff2d7ff9);
            paint.setStrokeWidth(dp(5f));
            c.drawPath(routePath, paint);
            paint.setColor(0xff67b3ff);
            paint.setStrokeWidth(dp(2.5f));
            c.drawPath(routePath, paint);

            // Rider cursor disc + chevron
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xffffffff);
            c.drawCircle(cx, riderY, dp(5.5f), paint);
            paint.setColor(0xff0d7a5f);
            arrowPath.reset();
            arrowPath.moveTo(cx, riderY - dp(3.6f));
            arrowPath.lineTo(cx + dp(3f), riderY + dp(2.8f));
            arrowPath.lineTo(cx, riderY + dp(1.2f));
            arrowPath.lineTo(cx - dp(3f), riderY + dp(2.8f));
            arrowPath.close();
            c.drawPath(arrowPath, paint);

            c.restore();
        } else {
            paint.setColor(THEME_SUB[hudTheme]);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(dp(14));
            c.drawText(guiding ? (turn == 4 ? "⚑" : "HUD") : clockText, cx, (mapTop+mapBot)*.5f, paint);
            if (!riderTag.isEmpty()) {
                paint.setTextSize(dp(7.5f));
                paint.setColor(THEME_ACCENT[hudTheme]);
                c.drawText(truncate(riderTag, 14), cx, (mapTop+mapBot)*.5f + dp(14), paint);
            }
            paint.setTextAlign(Paint.Align.LEFT);
        }

        // Top themed turn banner inside the miniature LCD147
        bannerRect.set(screenRect.left, screenRect.top, screenRect.right, mapTop);
        paint.setColor(guiding ? THEME_BANNER[hudTheme] : 0xff13222b);
        c.drawRect(bannerRect, paint);

        // Turn glyph
        paint.setColor(0xffffffff);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(dp(15));
        String glyph = !guiding ? "·" : turn == 1 ? "↰" : turn == 2 ? "↱" : turn == 3 ? "↻" : turn == 4 ? "⚑" : turn == 5 ? "↶" : turn == 6 ? "↷" : "↑";
        c.drawText(glyph, screenRect.left + dp(7), screenRect.top + dp(20), paint);

        // Distance & street
        paint.setTextSize(dp(12));
        c.drawText(truncate(distanceText, 8), screenRect.left + dp(24), screenRect.top + dp(18), paint);
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(dp(8.5f));
        paint.setColor(0xffcbece4);
        c.drawText(truncate(streetText, 14), screenRect.left + dp(24), screenRect.top + dp(30), paint);

        if (!nextText.isEmpty()) {
            paint.setColor(0xff093e37);
            c.drawRect(screenRect.left, mapTop - dp(13), screenRect.right, mapTop, paint);
            paint.setColor(0xff8be8ce);
            paint.setTextSize(dp(7.5f));
            c.drawText(truncate("Sau đó " + nextText, 18), screenRect.left + dp(6), mapTop - dp(4), paint);
        }

        // Bottom clock & ETA strip inside miniature LCD147
        paint.setColor(0xe6090c10);
        c.drawRect(screenRect.left, mapBot, screenRect.right, screenRect.bottom, paint);
        paint.setColor(0xffd0dae2);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(dp(8.5f));
        c.drawText(clockText, screenRect.left + dp(6), screenRect.bottom - dp(5), paint);
        if (!etaText.isEmpty()) {
            paint.setColor(THEME_ACCENT[hudTheme]);
            paint.setTextAlign(Paint.Align.RIGHT);
            c.drawText(truncate(etaText, 10), screenRect.right - dp(6), screenRect.bottom - dp(5), paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }
        c.restore();
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, Math.max(1, max - 1)) + "…";
    }
}
