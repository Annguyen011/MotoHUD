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
 * Miniature real-time 172x320 ESP32-S3 LCD147 screen mirror framed inside a rounded bezel.
 * Renders all 6 ESP32-S3 views (0=Map, 1=Turn, 2=Bike 3D, 3=Clock 4-styles, 4=Weather, 5=Music)
 * with live theme palette, gauge style, rider tag, clock bar, and Rain Lock badge.
 */
final class HudPreviewCard extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bezelRect = new RectF();
    private final RectF screenRect = new RectF();
    private final RectF bannerRect = new RectF();
    private final RectF arcRect = new RectF();
    private final Path clipPath = new Path();
    private final Path routePath = new Path();
    private final Path arrowPath = new Path();
    private LinearGradient bgShader;

    // Matches the 6 RGB565 palettes on ESP32-S3 (custom.rs):
    // 0=Emerald Pro, 1=Cyber Neon, 2=Ducati Corsa, 3=Porsche Amber, 4=Ice Titanium, 5=Stealth Ghost
    private static final int[] THEME_BANNER = {0xff0d594e, 0xff3b0b5e, 0xff6e1010, 0xff5a3706, 0xff103666, 0xff0d2d1d};
    private static final int[] THEME_ACCENT = {0xff22c58b, 0xff00f0ff, 0xffff3b3b, 0xffffa62b, 0xff60a5fa, 0xff4ade80};
    private static final int[] THEME_SUB    = {0xff8be8ce, 0xfff472b6, 0xffffc857, 0xffffe5b4, 0xffbae6fd, 0xff86efac};

    private int activeView = -1; // -1 = legacy auto (Map if guiding else Clock), 0..5 = explicit ESP32 view
    private int hudTheme = 0;
    private int clockStyle = 0; // 0=Big, 1=Tacho, 2=Minimal, 3=Sport
    private int gaugeStyle = 0; // 0=16-bar Sport, 1=Neon bar, 2=Minimal
    private int vehicle = 0;    // 0=Moto, 1=Car, 2=Taxi
    private boolean unitMph = false;
    private boolean overspeedPulse = true;
    private boolean showClockBar = true;
    private boolean rainLock = false;
    private int speedWarnKmh = 0;
    private String riderTag = "";
    private String weatherTemp = "28°C";
    private String weatherDesc = "Quang đãng";
    private String songTitle = "Chưa phát nhạc";

    private short[] line;
    int turn = 0;
    String distanceText = "300m";
    String streetText = "Sẵn sàng";
    String nextText = "";
    String clockText = "12:00";
    String etaText = "";
    boolean guiding = false;

    HudPreviewCard(Context context) {
        super(context);
    }

    void setHudTheme(int theme, String tag) {
        int t = ((theme % THEME_BANNER.length) + THEME_BANNER.length) % THEME_BANNER.length;
        String cleanTag = tag == null ? "" : tag.trim();
        if (this.hudTheme == t && eq(this.riderTag, cleanTag)) return;
        this.hudTheme = t;
        this.riderTag = cleanTag;
        invalidate();
    }

    void setHudState(int view, int theme, int clockStyle, int gaugeStyle, int vehicle,
                     boolean unitMph, boolean overspeedPulse, boolean showClockBar,
                     boolean rainLock, int speedWarnKmh, String riderTag) {
        int v = (view >= 0 && view <= 5) ? view : -1;
        int t = ((theme % THEME_BANNER.length) + THEME_BANNER.length) % THEME_BANNER.length;
        int cs = ((clockStyle % 4) + 4) % 4;
        int gs = ((gaugeStyle % 3) + 3) % 3;
        int vh = ((vehicle % 3) + 3) % 3;
        String cleanTag = riderTag == null ? "" : riderTag.trim();
        if (this.activeView == v && this.hudTheme == t && this.clockStyle == cs
            && this.gaugeStyle == gs && this.vehicle == vh && this.unitMph == unitMph
            && this.overspeedPulse == overspeedPulse && this.showClockBar == showClockBar
            && this.rainLock == rainLock && this.speedWarnKmh == speedWarnKmh
            && eq(this.riderTag, cleanTag)) return;
        this.activeView = v;
        this.hudTheme = t;
        this.clockStyle = cs;
        this.gaugeStyle = gs;
        this.vehicle = vh;
        this.unitMph = unitMph;
        this.overspeedPulse = overspeedPulse;
        this.showClockBar = showClockBar;
        this.rainLock = rainLock;
        this.speedWarnKmh = speedWarnKmh;
        this.riderTag = cleanTag;
        invalidate();
    }

    void setExtrasInfo(String weatherTemp, String weatherDesc, String songTitle) {
        String wt = (weatherTemp == null || weatherTemp.isEmpty()) ? "28°C" : weatherTemp;
        String wd = (weatherDesc == null || weatherDesc.isEmpty()) ? "Thời tiết" : weatherDesc;
        String st = (songTitle == null || songTitle.isEmpty()) ? "Chưa phát nhạc" : songTitle;
        if (eq(this.weatherTemp, wt) && eq(this.weatherDesc, wd) && eq(this.songTitle, st)) return;
        this.weatherTemp = wt;
        this.weatherDesc = wd;
        this.songTitle = st;
        invalidate();
    }

    void setLine(short[] points) {
        if (!java.util.Arrays.equals(line, points)) {
            line = points;
            invalidate();
        }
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

    private static boolean eq(String a, String b) { return a == null ? b == null : a.equals(b); }
    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (h > 0) {
            float inset = dp(7);
            bgShader = new LinearGradient(0, inset, 0, h - inset, 0xff091119, 0xff101c28, Shader.TileMode.CLAMP);
        }
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        float pad = dp(2);
        float bezelRadius = dp(18);
        bezelRect.set(pad, pad, w - pad, h - pad);

        // Outer metallic bezel frame (red pulse ring preview when overspeedPulse + warn set)
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff0c1014);
        c.drawRoundRect(bezelRect, bezelRadius, bezelRadius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2.2f));
        paint.setColor(0xff38434a);
        c.drawRoundRect(bezelRect, bezelRadius, bezelRadius, paint);

        float inset = dp(5);
        float screenRadius = dp(13);
        screenRect.set(bezelRect.left + inset, bezelRect.top + inset, bezelRect.right - inset, bezelRect.bottom - inset);
        float sw = screenRect.width(), sh = screenRect.height();
        float cx = screenRect.centerX();

        c.save();
        clipPath.reset();
        clipPath.addRoundRect(screenRect, screenRadius, screenRadius, Path.Direction.CW);
        c.clipPath(clipPath);

        paint.setStyle(Paint.Style.FILL);
        paint.setShader(bgShader);
        if (bgShader == null) paint.setColor(0xff0c141d);
        c.drawRect(screenRect, paint);
        paint.setShader(null);

        int viewToDraw = activeView >= 0 ? activeView : (guiding ? 0 : 3);
        switch (viewToDraw) {
            case 1: drawTurnView(c, sw, sh, cx); break;
            case 2: drawBikeView(c, sw, sh, cx); break;
            case 3: drawClockView(c, sw, sh, cx); break;
            case 4: drawWeatherView(c, sw, sh, cx); break;
            case 5: drawMusicView(c, sw, sh, cx); break;
            default: drawMapView(c, sw, sh, cx); break;
        }

        // Bottom clock & ETA strip when showClockBar is on
        if (showClockBar) {
            float barTop = screenRect.bottom - sh * 0.12f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xe6070a0e);
            c.drawRect(screenRect.left, barTop, screenRect.right, screenRect.bottom, paint);
            paint.setColor(0xffd0dae2);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setTextSize(dp(8.2f));
            c.drawText(clockText, screenRect.left + dp(6), screenRect.bottom - dp(4.5f), paint);
            String rightTxt = !etaText.isEmpty() ? truncate(etaText, 9) : (speedWarnKmh > 0 ? ("≤" + speedWarnKmh) : "BLE");
            paint.setColor(THEME_ACCENT[hudTheme]);
            paint.setTextAlign(Paint.Align.RIGHT);
            c.drawText(rightTxt, screenRect.right - dp(6), screenRect.bottom - dp(4.5f), paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }

        // Subtle Rain Lock pill in top-right if enabled
        if (rainLock) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xcc1e293b);
            c.drawRoundRect(screenRect.right - dp(30), screenRect.top + dp(3), screenRect.right - dp(3), screenRect.top + dp(14), dp(4), dp(4), paint);
            paint.setColor(0xfffbbf24);
            paint.setTextSize(dp(6.5f));
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.CENTER);
            c.drawText("MƯA", screenRect.right - dp(16.5f), screenRect.top + dp(11), paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }

        c.restore();
    }

    private void drawMapView(Canvas c, float sw, float sh, float cx) {
        float mapTop = screenRect.top + sh * 0.30f;
        float mapBot = screenRect.bottom - sh * (showClockBar ? 0.24f : 0.14f);
        float riderY = mapBot - sh * 0.10f;

        // Top themed turn banner
        bannerRect.set(screenRect.left, screenRect.top, screenRect.right, mapTop);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(THEME_BANNER[hudTheme]);
        c.drawRect(bannerRect, paint);

        paint.setColor(0xffffffff);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(dp(15));
        String glyph = !guiding ? "↑" : turn == 1 ? "↰" : turn == 2 ? "↱" : turn == 3 ? "↻" : turn == 4 ? "⚑" : "↑";
        c.drawText(glyph, screenRect.left + dp(7), screenRect.top + dp(20), paint);
        paint.setTextSize(dp(11.5f));
        c.drawText(truncate(guiding ? distanceText : "250m", 8), screenRect.left + dp(23), screenRect.top + dp(18), paint);
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(dp(8.0f));
        paint.setColor(THEME_SUB[hudTheme]);
        c.drawText(truncate(guiding ? streetText : "Bản đồ 3D", 14), screenRect.left + dp(23), screenRect.top + dp(30), paint);

        // Route line (live or clean preview curve when inspecting Map in Settings)
        c.save();
        c.clipRect(screenRect.left, mapTop, screenRect.right, mapBot);
        routePath.reset();
        if (guiding && line != null && line.length >= 4) {
            float scale = (riderY - mapTop) / 240f;
            for (int i = 0; i + 1 < line.length; i += 2) {
                scale = Math.min(scale, sw * .43f / Math.max(1f, Math.abs(line[i])));
                scale = Math.min(scale, (riderY - mapTop) * .93f / Math.max(1f, line[i + 1]));
            }
            routePath.moveTo(cx + line[0] * scale, riderY - line[1] * scale);
            for (int i = 2; i + 1 < line.length; i += 2)
                routePath.lineTo(cx + line[i] * scale, riderY - line[i + 1] * scale);
        } else {
            routePath.moveTo(cx, riderY);
            routePath.lineTo(cx, mapTop + (riderY - mapTop) * 0.42f);
            routePath.lineTo(cx + sw * 0.24f, mapTop + dp(6));
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(THEME_ACCENT[hudTheme]);
        paint.setStrokeWidth(dp(4.5f));
        c.drawPath(routePath, paint);
        paint.setColor(0xffffffff);
        paint.setStyle(Paint.Style.FILL);
        c.drawCircle(cx, riderY, dp(4.5f), paint);
        c.restore();

        drawSpeedGaugeStrip(c, sw, mapBot, sh * 0.11f);
    }

    private void drawTurnView(Canvas c, float sw, float sh, float cx) {
        float bannerH = sh * 0.46f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(THEME_BANNER[hudTheme]);
        c.drawRect(screenRect.left, screenRect.top, screenRect.right, screenRect.top + bannerH, paint);

        paint.setColor(0xffffffff);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(dp(30));
        String glyph = turn == 1 ? "↰" : turn == 2 ? "↱" : turn == 3 ? "↻" : "↱";
        c.drawText(glyph, cx, screenRect.top + bannerH * 0.50f, paint);

        paint.setTextSize(dp(14));
        c.drawText(truncate(guiding ? distanceText : "180 m", 9), cx, screenRect.top + bannerH * 0.78f, paint);
        paint.setTextSize(dp(8.5f));
        paint.setColor(THEME_SUB[hudTheme]);
        c.drawText(truncate(guiding ? streetText : "Rẽ phải · Điện Biên Phủ", 16), cx, screenRect.top + bannerH * 0.93f, paint);

        // Big speed readout
        float spdY = screenRect.top + sh * 0.69f;
        paint.setColor(overspeedPulse && speedWarnKmh > 0 ? 0xffff5a5f : 0xffffffff);
        paint.setTextSize(dp(26));
        c.drawText(unitMph ? "32" : "52", cx, spdY, paint);
        paint.setTextSize(dp(8));
        paint.setColor(THEME_ACCENT[hudTheme]);
        c.drawText(unitMph ? "MPH" : "KM/H", cx, spdY + dp(11), paint);
        paint.setTextAlign(Paint.Align.LEFT);

        drawSpeedGaugeStrip(c, sw, screenRect.bottom - sh * (showClockBar ? 0.22f : 0.12f), sh * 0.09f);
    }

    private void drawBikeView(Canvas c, float sw, float sh, float cx) {
        // Perspective road lines
        float topY = screenRect.top + sh * 0.14f;
        float botY = screenRect.bottom - sh * (showClockBar ? 0.24f : 0.14f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.6f));
        paint.setColor(THEME_ACCENT[hudTheme]);
        c.drawLine(cx - sw * 0.10f, topY, cx - sw * 0.44f, botY, paint);
        c.drawLine(cx + sw * 0.10f, topY, cx + sw * 0.44f, botY, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(dp(26));
        paint.setColor(0xffffffff);
        String vehGlyph = vehicle == 1 ? "🚗" : vehicle == 2 ? "🚕" : "🏍";
        c.drawText(vehGlyph, cx, topY + (botY - topY) * 0.56f, paint);

        paint.setTextSize(dp(9.5f));
        paint.setColor(THEME_SUB[hudTheme]);
        String vehName = vehicle == 1 ? "Ô tô 3D" : vehicle == 2 ? "Taxi 3D" : "Xe máy 3D";
        c.drawText(vehName, cx, topY + (botY - topY) * 0.78f, paint);
        if (!riderTag.isEmpty()) {
            paint.setTextSize(dp(8));
            paint.setColor(THEME_ACCENT[hudTheme]);
            c.drawText(truncate(riderTag, 14), cx, topY + (botY - topY) * 0.92f, paint);
        }
        paint.setTextAlign(Paint.Align.LEFT);
        drawSpeedGaugeStrip(c, sw, botY, sh * 0.10f);
    }

    private void drawClockView(Canvas c, float sw, float sh, float cx) {
        float cy = screenRect.top + sh * 0.44f;
        paint.setTextAlign(Paint.Align.CENTER);
        String[] parts = clockText.contains(":") ? clockText.split(":") : new String[]{"12", "00"};
        String hh = parts[0], mm = parts.length > 1 ? parts[1] : "00";

        if (clockStyle == 1) {
            // Tachometer dial arc
            float r = Math.min(sw, sh) * 0.36f;
            arcRect.set(cx - r, cy - r, cx + r, cy + r);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(4.5f));
            paint.setColor(0xff1e293b);
            c.drawArc(arcRect, 135, 270, false, paint);
            paint.setColor(THEME_ACCENT[hudTheme]);
            c.drawArc(arcRect, 135, 195, false, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xffffffff);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(dp(17));
            c.drawText(clockText, cx, cy + dp(6), paint);
        } else if (clockStyle == 2) {
            // Minimal centered
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xffffffff);
            paint.setTypeface(Typeface.DEFAULT);
            paint.setTextSize(dp(22));
            c.drawText(clockText, cx, cy + dp(4), paint);
            paint.setColor(THEME_ACCENT[hudTheme]);
            c.drawRect(cx - sw * 0.24f, cy + dp(12), cx + sw * 0.24f, cy + dp(14), paint);
        } else if (clockStyle == 3) {
            // Sport italic banner
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(THEME_BANNER[hudTheme]);
            c.drawRect(screenRect.left, cy - dp(24), screenRect.right, cy + dp(20), paint);
            paint.setColor(THEME_ACCENT[hudTheme]);
            c.drawRect(screenRect.left, cy + dp(18), screenRect.right, cy + dp(21), paint);
            paint.setColor(0xffffffff);
            paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC));
            paint.setTextSize(dp(22));
            c.drawText(clockText, cx, cy + dp(7), paint);
            paint.setTypeface(Typeface.DEFAULT);
        } else {
            // Style 0: Giant stacked Big Digital
            paint.setStyle(Paint.Style.FILL);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setColor(0xffffffff);
            paint.setTextSize(dp(28));
            c.drawText(hh, cx, cy - dp(4), paint);
            paint.setColor(THEME_ACCENT[hudTheme]);
            c.drawText(mm, cx, cy + dp(26), paint);
        }

        if (!riderTag.isEmpty()) {
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(dp(8.5f));
            paint.setColor(THEME_SUB[hudTheme]);
            c.drawText(truncate(riderTag, 14), cx, screenRect.bottom - sh * (showClockBar ? 0.18f : 0.08f), paint);
        }
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawWeatherView(Canvas c, float sw, float sh, float cx) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(THEME_BANNER[hudTheme]);
        c.drawRect(screenRect.left, screenRect.top, screenRect.right, screenRect.top + sh * 0.24f, paint);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(THEME_SUB[hudTheme]);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(dp(9));
        c.drawText("THỜI TIẾT", cx, screenRect.top + sh * 0.16f, paint);

        paint.setTextSize(dp(26));
        paint.setColor(0xfffbbf24);
        c.drawText("☀", cx, screenRect.top + sh * 0.44f, paint);
        paint.setColor(0xffffffff);
        paint.setTextSize(dp(20));
        c.drawText(truncate(weatherTemp, 8), cx, screenRect.top + sh * 0.61f, paint);
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(dp(9));
        paint.setColor(THEME_ACCENT[hudTheme]);
        c.drawText(truncate(weatherDesc, 15), cx, screenRect.top + sh * 0.74f, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawMusicView(Canvas c, float sw, float sh, float cx) {
        float discY = screenRect.top + sh * 0.34f;
        float r = sw * 0.24f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(3));
        paint.setColor(THEME_ACCENT[hudTheme]);
        c.drawCircle(cx, discY, r, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(dp(18));
        paint.setColor(0xffffffff);
        c.drawText("♪", cx, discY + dp(6), paint);

        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(dp(9.5f));
        c.drawText(truncate(songTitle, 15), cx, screenRect.top + sh * 0.60f, paint);
        paint.setColor(THEME_ACCENT[hudTheme]);
        paint.setTextSize(dp(13));
        c.drawText("⏮  ⏯  ⏭", cx, screenRect.top + sh * 0.76f, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawSpeedGaugeStrip(Canvas c, float sw, float top, float h) {
        float left = screenRect.left + dp(6);
        float right = screenRect.right - dp(6);
        float w = right - left;
        float midY = top + h * 0.5f;
        paint.setStyle(Paint.Style.FILL);
        if (gaugeStyle == 0) {
            // 16-bar Sport segments
            int bars = 12;
            float bw = (w - (bars - 1) * dp(1.5f)) / bars;
            for (int i = 0; i < bars; i++) {
                paint.setColor(i < 7 ? THEME_ACCENT[hudTheme] : (i < 9 ? 0xfff59e0b : 0xff1e293b));
                float bx = left + i * (bw + dp(1.5f));
                c.drawRect(bx, midY - dp(3.5f), bx + bw, midY + dp(3.5f), paint);
            }
        } else if (gaugeStyle == 1) {
            // Smooth Neon bar
            paint.setColor(0xff1e293b);
            c.drawRoundRect(left, midY - dp(3), right, midY + dp(3), dp(3), dp(3), paint);
            paint.setColor(THEME_ACCENT[hudTheme]);
            c.drawRoundRect(left, midY - dp(3), left + w * 0.65f, midY + dp(3), dp(3), dp(3), paint);
        } else {
            // Minimal hairline
            paint.setColor(THEME_SUB[hudTheme]);
            c.drawRect(left, midY - dp(1), left + w * 0.5f, midY + dp(1), paint);
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, Math.max(1, max - 1)) + "…";
    }
}
