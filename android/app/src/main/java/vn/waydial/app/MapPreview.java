package vn.waydial.app;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import java.io.IOException;
import java.util.List;

/** Independent phone map with full-precision route preview, alternate routes and shared HUD patch. */
final class MapPreview extends View {
    static final int[] PALETTE = {
        0xffedf2ef,0xffcce7d5,0xffaddbe4,0xffd8ddd8,0xfffcfcfa,0xffffffff,
        0xfff8fbfa,0xfff7dc9f,0xffbbc6c2,0xffbec9c4,0xffe4eae6,0xffe4eae6,
        0xffedf2ef,0xffedf2ef,0xffedf2ef,0xffedf2ef
    };
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final DashPathEffect dashEffect;
    private final ScaleGestureDetector scaleDetector;
    private final PhoneMap phone;
    private MapPatch patch, requested;
    private Bitmap bitmap;
    private final java.util.concurrent.ExecutorService decoder = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private volatile int generation;

    void release() {
        generation++;
        phone.close();
        decoder.shutdownNow();
        bitmap = null;
    }

    private NavEngine.Frame frame;
    private short[] route;
    private boolean demo;
    private boolean following;
    private double yawBias, dxBias, dyBias;
    private long movedAt;
    private int blendMs = 1;

    private double remaining(long now) {
        double t = Math.max(0, Math.min(1, (now - movedAt) / (double) blendMs));
        return (1 - t) * (1 - t) * (1 + 2 * t);
    }

    int routeColor = 0xff2169ea;
    DriveApi.Destination destination;
    NavEngine.Point upcoming;
    boolean inspecting;
    DriveRoute activeRoute;
    boolean routeDimmed;
    List<DriveRoute> routeOptions;
    int selectedOption;
    private DriveRoute autoFittedRoute;
    private boolean pendingFit;

    java.util.function.Consumer<DriveApi.Destination> onPin;
    Runnable onTap;
    private final android.view.GestureDetector gestures;
    private float drawScale;
    private float zoom = 1, shiftX, shiftY, downX, downY;

    MapPreview(Context c) {
        super(c);
        phone = new PhoneMap(this);
        dashEffect = new DashPathEffect(new float[]{dp(6), dp(5)}, 0);
        setContentDescription("Bản đồ MotoHUD, chụm hai ngón để thu phóng");
        gestures = new android.view.GestureDetector(c, new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (!following && onPin != null) {
                    DriveApi.Destination target = phone.hit(e.getX(), e.getY());
                    if (target != null) {
                        onPin.accept(target);
                        return true;
                    }
                }
                if (onTap != null) {
                    onTap.run();
                    return true;
                }
                return false;
            }
            @Override public void onLongPress(MotionEvent e) {
                if (following || onPin == null || scaleDetector.isInProgress()) return;
                NavEngine.Point p = phone.point(e.getX(), e.getY());
                if (p == null) return;
                onPin.accept(new DriveApi.Destination(p.lat, p.lon,
                    String.format(java.util.Locale.US, "Ghim · %.5f, %.5f", p.lat, p.lon)));
            }
        });
        scaleDetector = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                zoomBy(d.getScaleFactor());
                return true;
            }
        });
    }

    void show(MapPatch input, NavEngine.Frame place, short[] path, boolean demo) {
        following = demo || (!inspecting && input != null && place != null && path != null && input.pose(place) != null);
        final MapPatch next = following ? input : null;
        if (place != frame) {
            long now = android.os.SystemClock.elapsedRealtime();
            double k = remaining(now);
            if (following && frame != null && place != null && this.demo == demo && now - movedAt < 2100
                && NavEngine.distance(frame.origin, place.origin) < 50) {
                yawBias = NavEngine.shortArc(frame.heading + k * yawBias - place.heading);
                double unit = MapPatch.pixelsPerTile(place.origin.lat);
                dxBias = (MapPatch.tileX(frame.origin.lon) - MapPatch.tileX(place.origin.lon)) * unit + k * dxBias;
                dyBias = (MapPatch.tileY(frame.origin.lat) - MapPatch.tileY(place.origin.lat)) * unit + k * dyBias;
                blendMs = demo ? 185 : (int) Math.max(180, Math.min(720, (now - movedAt) * .90));
            } else {
                yawBias = dxBias = dyBias = 0;
            }
            movedAt = now;
        }
        this.demo = demo;
        this.frame = place;
        this.route = path;
        if (inspecting && activeRoute != null && activeRoute != autoFittedRoute) {
            autoFittedRoute = activeRoute;
            pendingFit = true;
        } else if (!inspecting || activeRoute == null) {
            autoFittedRoute = null;
            pendingFit = false;
        }
        if (next != requested) {
            requested = next;
            int request = ++generation;
            boolean continuous = next != null && patch != null && bitmap != null && !demo && !inspecting
                && frame != null && NavEngine.distance(next.center, patch.center) < MapPatch.SIZE / 2;
            if (!continuous) { bitmap = null; patch = null; drawScale = 0; recenter(); }
            if (following) shiftX = shiftY = 0;
            if (next != null && !decoder.isShutdown()) decoder.execute(() -> {
                if (request != generation) return;
                try {
                    Bitmap decoded = next.preview(PALETTE);
                    ui.post(() -> {
                        if (request != generation) { decoded.recycle(); return; }
                        patch = next;
                        bitmap = decoded;
                        drawScale = 0;
                        postInvalidateOnAnimation();
                    });
                } catch (IOException ignored) {
                    ui.post(() -> {
                        if (request == generation) { bitmap = null; patch = null; drawScale = 0; invalidate(); }
                    });
                }
            });
        }
        invalidate();
    }

    void fitRoute() {
        if (activeRoute == null) { recenter(); return; }
        pendingFit = true;
        invalidate();
    }

    private void applyFit(float w, float h) {
        pendingFit = false;
        if (activeRoute == null || destination == null || w < 40 || h < 40) return;
        double minTx = MapPatch.tileX(destination.lon), maxTx = minTx;
        double minTy = MapPatch.tileY(destination.lat), maxTy = minTy;
        if (routeOptions != null && !routeOptions.isEmpty() && inspecting) {
            for (DriveRoute r : routeOptions) {
                for (NavEngine.Point pt : r.road.points) {
                    double tx = MapPatch.tileX(pt.lon), ty = MapPatch.tileY(pt.lat);
                    if (tx < minTx) minTx = tx;
                    if (tx > maxTx) maxTx = tx;
                    if (ty < minTy) minTy = ty;
                    if (ty > maxTy) maxTy = ty;
                }
            }
        } else {
            for (NavEngine.Point pt : activeRoute.road.points) {
                double tx = MapPatch.tileX(pt.lon), ty = MapPatch.tileY(pt.lat);
                if (tx < minTx) minTx = tx;
                if (tx > maxTx) maxTx = tx;
                if (ty < minTy) minTy = ty;
                if (ty > maxTy) maxTy = ty;
            }
        }
        double midTx = (minTx + maxTx) * 0.5;
        double midTy = (minTy + maxTy) * 0.5;
        double unit = MapPatch.pixelsPerTile(destination.lat);
        double availW = Math.max(80, w - dp(96));
        double availH = Math.max(80, h - dp(96));
        double spanTx = Math.max(0.02, (maxTx - minTx));
        double spanTy = Math.max(0.02, (maxTy - minTy));
        double desiredSpan = Math.min(availW / spanTx, availH / spanTy);
        double desiredScale = desiredSpan / unit;
        float baseScale = (float) Math.max(Math.min(w, h) / 800f, Math.max(w, h) / unit * .56);
        zoom = Math.max(0.04f, Math.min(3.0f, (float) (desiredScale / baseScale)));
        float actualSpan = (float) (unit * baseScale * zoom);
        shiftX = (float) ((MapPatch.tileX(destination.lon) - midTx) * actualSpan) - dp(18);
        shiftY = (float) ((MapPatch.tileY(destination.lat) - midTy) * actualSpan) + dp(8);
    }

    void recenter() {
        zoom = 1;
        shiftX = shiftY = 0;
        pendingFit = false;
        invalidate();
    }

    void zoomBy(float f) {
        float old = zoom;
        float minZoom = demo ? 0.8f : inspecting ? 0.04f : 0.25f;
        zoom = Math.max(minZoom, Math.min(demo ? 3.5f : 6f, zoom * f));
        shiftX *= zoom / old;
        shiftY *= zoom / old;
        invalidate();
    }

    private float dp(float n) { return n * getResources().getDisplayMetrics().density; }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(PALETTE[0]);
        float w = getWidth(), h = getHeight();
        if (pendingFit && inspecting && activeRoute != null) {
            applyFit(w, h);
        }
        NavEngine.Point center = inspecting ? destination : frame == null ? null : frame.origin;
        boolean shared = following && patch != null && bitmap != null && frame != null && patch.pose(frame) != null;
        boolean live = !shared && !demo && center != null && Math.abs(center.lat) < 85;
        if (!live) phone.clear();
        boolean ground = live || shared;
        if (!ground) {
            paint.setColor(0xffd9e5df);
            paint.setStrokeWidth(dp(1));
            for (float i = 0; i < w; i += dp(28)) canvas.drawLine(i, 0, i, h, paint);
            for (float i = 0; i < h; i += dp(28)) canvas.drawLine(0, i, w, i, paint);
            paint.setColor(0xff48615a);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(dp(14));
            if (inspecting && destination != null) {
                pin(canvas, w / 2, h / 2, 1);
                canvas.drawText(String.format(java.util.Locale.US, "%.5f, %.5f", destination.lat, destination.lon), w / 2, h / 2 + dp(24), paint);
            } else {
                canvas.drawText("Đang chờ bản đồ GPS", w / 2, frame == null ? h / 2 : dp(24), paint);
            }
            if (frame == null) return;
        }
        float scale = live
            ? Math.max(Math.min(w, h) * zoom / 800f, (float) (Math.max(w, h) / MapPatch.pixelsPerTile(center.lat) * .56 * (inspecting ? Math.min(1f, zoom) : 1f)))
            : Math.max(w, h) / (demo ? 250f : 260f) * zoom;
        float[] p = live || frame == null || !ground ? new float[]{224, 224} : patch.pixel(frame.origin);
        double k = shared ? remaining(android.os.SystemClock.elapsedRealtime()) : 0;
        if (k > 0) postInvalidateOnAnimation();
        float riderX = p[0] + (float) (dxBias * k), riderY = p[1] + (float) (dyBias * k);
        float bearing = frame == null ? 0 : (float) Math.toDegrees(frame.heading + yawBias * k);
        float left = w / 2 - riderX * scale + shiftX, top = h * .62f - riderY * scale + shiftY;
        if (inspecting) { left = w / 2 - 224 * scale + shiftX; top = h / 2 - 224 * scale + shiftY; }
        if (live) phone.draw(canvas, center, left + 224 * scale, top + 224 * scale, scale);
        drawScale = scale;

        if (live && activeRoute != null) {
            drawLiveRoutes(canvas);
        }

        canvas.save();
        if (shared) canvas.rotate(-bearing, left + riderX * scale, top + riderY * scale);
        canvas.translate(left, top);
        canvas.scale(scale, scale);
        if (shared) {
            canvas.drawBitmap(bitmap, 0, 0, paint);
            if (!demo && activeRoute != null) {
                drawRouteOnPatch(canvas, activeRoute, scale);
            }
            if (!demo && destination != null) {
                float[] dest = patch.pixel(destination);
                if (dest[0] >= -20 && dest[0] < 468 && dest[1] >= -20 && dest[1] < 468) {
                    pin(canvas, dest[0], dest[1], scale);
                }
            }
        }
        if ((demo || (!shared && activeRoute == null) || (shared && activeRoute == null))
            && frame != null && route != null && route.length >= 4) {
            Path aheadLine = new Path();
            double cs = Math.cos(frame.heading), sn = Math.sin(frame.heading);
            // Project the smoothly-interpolated rider onto the route's forward axis so
            // the bright blue line starts cleanly at the arrow with no trailing tail behind it.
            double dxRider = riderX - p[0], dyRider = riderY - p[1];
            double riderForward = dxRider * sn - dyRider * cs;
            boolean started = false;
            float prevX = 0, prevY = 0;
            double prevF = 0;
            for (int i = 0; i < route.length; i += 2) {
                double right = route[i] / 2.0, forward = route[i + 1] / 2.0;
                float x = p[0] + (float) (right * cs + forward * sn);
                float y = p[1] - (float) (forward * cs - right * sn);
                if (forward >= riderForward) {
                    if (!started) {
                        if (i > 0 && prevF < riderForward && forward > prevF) {
                            float t = (float) ((riderForward - prevF) / (forward - prevF));
                            aheadLine.moveTo(prevX + (x - prevX) * t, prevY + (y - prevY) * t);
                            aheadLine.lineTo(x, y);
                        } else {
                            aheadLine.moveTo(x, y);
                        }
                        started = true;
                    } else {
                        aheadLine.lineTo(x, y);
                    }
                }
                prevX = x;
                prevY = y;
                prevF = forward;
            }
            if (started) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setColor(0xfff8fffc);
                paint.setStrokeWidth(dp(10) / scale);
                canvas.drawPath(aheadLine, paint);
                paint.setColor(routeColor);
                paint.setStrokeWidth(dp(6) / scale);
                canvas.drawPath(aheadLine, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
        if (live && destination != null) {
            float[] at = phone.project(destination);
            pin(canvas, (at[0] - left) / scale, (at[1] - top) / scale, scale);
        }
        if (frame != null) {
            canvas.save();
            canvas.translate(riderX, riderY);
            canvas.rotate(bearing);
            float r = dp(14) / scale;
            paint.setColor(Color.WHITE);
            canvas.drawCircle(0, 0, r, paint);
            paint.setColor(0xff006e78);
            Path arrow = new Path();
            arrow.moveTo(0, -r * .82f);
            arrow.lineTo(r * .62f, r * .64f);
            arrow.lineTo(0, r * .32f);
            arrow.lineTo(-r * .62f, r * .64f);
            arrow.close();
            canvas.drawPath(arrow, paint);
            canvas.restore();
        }
        canvas.restore();
    }

    private void drawLiveRoutes(Canvas canvas) {
        if (inspecting && routeOptions != null && routeOptions.size() > 1) {
            for (int i = 0; i < routeOptions.size(); i++) {
                if (i == selectedOption) continue;
                drawProjectedRoute(canvas, routeOptions.get(i).road, 0xc87f908d, 5f, 0xe8ffffff, 7.5f);
            }
        }
        int mainColor = routeDimmed ? withAlpha(routeColor, 115) : routeColor;
        int casing = routeDimmed ? 0x99f8fffc : 0xfff8fffc;
        drawProjectedRoute(canvas, activeRoute.road, mainColor, 6.2f, casing, 9.8f);

        // Dashed connector when destination pin sits off the routed road.
        if (destination != null && activeRoute.endSnapMeters > 15) {
            float[] a = phone.project(activeRoute.road.points[activeRoute.road.points.length - 1]);
            float[] b = phone.project(destination);
            paint.setStyle(Paint.Style.STROKE);
            paint.setPathEffect(dashEffect);
            paint.setStrokeWidth(dp(2.5f));
            paint.setColor(0xffd6333e);
            canvas.drawLine(a[0], a[1], b[0], b[1], paint);
            paint.setPathEffect(null);
            paint.setStyle(Paint.Style.FILL);
        }
        if (inspecting) {
            float[] start = phone.project(activeRoute.road.points[0]);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(start[0], start[1], dp(7.5f), paint);
            paint.setColor(0xff168455);
            canvas.drawCircle(start[0], start[1], dp(5f), paint);
        }
    }

    private void drawProjectedRoute(Canvas canvas, NavEngine.Route r, int color, float widthDp,
                                    int casingColor, float casingDp) {
        Path path = new Path();
        double leftT = phone.leftTile(), topT = phone.topTile(), span = phone.tileSpan();
        float lastX = Float.NaN, lastY = Float.NaN;
        boolean started = false;
        NavEngine.Point[] pts = r.points;
        for (int i = 0; i < pts.length; i++) {
            float x = (float) ((MapPatch.tileX(pts[i].lon) - leftT) * span);
            float y = (float) ((MapPatch.tileY(pts[i].lat) - topT) * span);
            if (!started) {
                path.moveTo(x, y);
                lastX = x;
                lastY = y;
                started = true;
            } else if (i == pts.length - 1 || Math.hypot(x - lastX, y - lastY) >= 1.5f) {
                path.lineTo(x, y);
                lastX = x;
                lastY = y;
            }
        }
        if (!started) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(casingColor);
        paint.setStrokeWidth(dp(casingDp));
        canvas.drawPath(path, paint);
        paint.setColor(color);
        paint.setStrokeWidth(dp(widthDp));
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawRouteOnPatch(Canvas canvas, DriveRoute r, float scale) {
        NavEngine.Point[] pts = r.road.points;
        int startIdx = Math.max(0, r.road.lowerBound(r.along - 30) - 1);
        Path line = new Path();
        boolean started = false;
        float lastX = 0, lastY = 0;
        for (int i = startIdx; i < pts.length; i++) {
            double dist = r.road.cumulative[i] - r.along;
            if (dist > 1500 && i > startIdx + 1) break;
            float[] xy = patch.pixel(pts[i]);
            if (!started) {
                line.moveTo(xy[0], xy[1]);
                lastX = xy[0];
                lastY = xy[1];
                started = true;
            } else if (i == pts.length - 1 || Math.hypot(xy[0] - lastX, xy[1] - lastY) >= 0.4f) {
                line.lineTo(xy[0], xy[1]);
                lastX = xy[0];
                lastY = xy[1];
            }
        }
        if (!started) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(0xfff8fffc);
        paint.setStrokeWidth(dp(10) / scale);
        canvas.drawPath(line, paint);
        paint.setColor(routeColor);
        paint.setStrokeWidth(dp(6) / scale);
        canvas.drawPath(line, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00ffffff) | ((Math.max(0, Math.min(255, alpha))) << 24);
    }

    private void pin(Canvas canvas, float x, float y, float scale) {
        float r = dp(12) / scale;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffd6333e);
        Path tip = new Path();
        tip.moveTo(x, y);
        tip.lineTo(x - r * .85f, y - r * 1.25f);
        tip.lineTo(x + r * .85f, y - r * 1.25f);
        tip.close();
        canvas.drawPath(tip, paint);
        canvas.drawCircle(x, y - r * 1.7f, r, paint);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(x, y - r * 1.7f, r * .38f, paint);
        paint.setColor(0xff48615a);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        scaleDetector.onTouchEvent(e);
        gestures.onTouchEvent(e);
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { downX = e.getX(); downY = e.getY(); return true; }
        if (e.getActionMasked() == MotionEvent.ACTION_POINTER_UP) {
            int i = e.getActionIndex() == 0 ? 1 : 0;
            downX = e.getX(i);
            downY = e.getY(i);
        }
        if (!following && e.getActionMasked() == MotionEvent.ACTION_MOVE && e.getPointerCount() == 1 && !scaleDetector.isInProgress()) {
            float cap = demo ? Math.max(getWidth(), getHeight()) : 20000 * drawScale;
            shiftX = Math.max(-cap, Math.min(cap, shiftX + e.getX() - downX));
            shiftY = Math.max(-cap, Math.min(cap, shiftY + e.getY() - downY));
            downX = e.getX();
            downY = e.getY();
            invalidate();
        }
        return true;
    }
}
