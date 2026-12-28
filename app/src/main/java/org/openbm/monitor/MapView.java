package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** A route, or one place, over the map. Without a connection it still shows the route's shape, north up. */
@SuppressLint("ViewConstructor")
final class MapView extends View {
    private static final double CLOSEST = 16.5;
    private final Ui u;
    private final Maps maps;
    private final int height;
    private final double[] x, y;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private Maps.Camera now, drawn;
    private Bitmap picture;
    private boolean waiting;
    private GestureDetector drag;
    private ScaleGestureDetector pinch;

    MapView(Ui u, Maps maps, List<Data.Point> p, int heightDp) {
        super(u.c);
        this.u = u;
        this.maps = maps;
        height = u.dp(heightDp);
        x = new double[p.size()];
        y = new double[p.size()];
        for (int i = 0; i < x.length; i++) { x[i] = Maps.x(p.get(i).lon); y[i] = Maps.y(p.get(i).lat); }
        setContentDescription(x.length == 1 ? "Where the car is parked" : "The route, from the green dot to the red pin");
    }

    /** Lets fingers move and zoom it. */
    MapView movable() {
        drag = new GestureDetector(u.c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (now == null) return true;
                go(new Maps.Camera(now.x + dx / world(now.zoom), now.y + dy / world(now.zoom), now.zoom));
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) { zoom(1, e.getX(), e.getY()); return true; }
        });
        pinch = new ScaleGestureDetector(u.c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                zoom(Math.log(d.getScaleFactor()) / Math.log(2), d.getFocusX(), d.getFocusY());
                return true;
            }
        });
        return this;
    }

    void zoom(double by) { zoom(by, getWidth() / 2f, getHeight() / 2f); }

    private void zoom(double by, float px, float py) {
        if (now == null) return;
        double z = Math.max(5, Math.min(CLOSEST, now.zoom + by)), dx = px - getWidth() / 2f, dy = py - getHeight() / 2f, k = 1 / world(now.zoom) - 1 / world(z);
        go(new Maps.Camera(now.x + dx * k, now.y + dy * k, z));
    }

    /** Back to the whole route. */
    void fit() { now = null; if (getWidth() > 0) { aim(); ask(); invalidate(); } }

    private void go(Maps.Camera c) {
        now = new Maps.Camera(Math.max(0, Math.min(1, c.x)), Math.max(0, Math.min(1, c.y)), c.zoom);
        ask();
        invalidate();
    }

    private double world(double zoom) { return 256.0 * u.dp(100) / 100 * Math.pow(2, zoom); }

    private void aim() {
        if (now != null || x.length == 0) return;
        double l = 1, r = 0, t = 1, b = 0;
        for (int i = 0; i < x.length; i++) { l = Math.min(l, x[i]); r = Math.max(r, x[i]); t = Math.min(t, y[i]); b = Math.max(b, y[i]); }
        double room = Math.min((getWidth() - u.dp(56)) / Math.max(r - l, 1e-9), (getHeight() - u.dp(80)) / Math.max(b - t, 1e-9));
        double z = Math.log(Math.max(1, room / world(0))) / Math.log(2);
        now = new Maps.Camera((l + r) / 2, (t + b) / 2, Math.max(5, Math.min(x.length == 1 ? 14 : 15, z)));
    }

    /** Has the map drawn for where we are now; at most one drawing at a time. */
    private void ask() {
        if (waiting || now == null || getWidth() == 0) return;
        final Maps.Camera at = now;
        waiting = true;
        maps.paint(at, getWidth(), getHeight(), u.dark, () -> at == now && isAttachedToWindow(), b -> {
            waiting = false;
            if (b != null && (at == now || picture == null)) { picture = b; drawn = at; invalidate(); }
            if (at != now && isAttachedToWindow()) ask();
        });
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), height); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (w == 0 || h == 0) return;
        if (ow != 0) { picture = null; }
        aim();
        ask();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (drag == null) return super.onTouchEvent(e);
        getParent().requestDisallowInterceptTouchEvent(true);
        pinch.onTouchEvent(e);
        if (!pinch.isInProgress()) drag.onTouchEvent(e);
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        c.drawColor(Maps.land(u.dark));
        if (now == null) return;
        double k = world(now.zoom);
        if (picture != null) {
            float s = (float) Math.pow(2, now.zoom - drawn.zoom), mx = (float) ((drawn.x - now.x) * k) + w / 2f, my = (float) ((drawn.y - now.y) * k) + h / 2f;
            paint.setFilterBitmap(true);
            c.drawBitmap(picture, null, new RectF(mx - w * s / 2, my - h * s / 2, mx + w * s / 2, my + h * s / 2), paint);
        } else {
            paint.setColor(u.dark ? 0xff222d3c : 0xffe9e6dd);
            paint.setStrokeWidth(u.dp(1));
            for (int i = u.dp(20); i < w; i += u.dp(40)) c.drawLine(i, 0, i, h, paint);
            for (int i = u.dp(20); i < h; i += u.dp(40)) c.drawLine(0, i, w, i, paint);
        }
        int n = x.length;
        if (n > 1) {
            path.rewind();
            for (int i = 0; i < n; i++) {
                float px = (float) ((x[i] - now.x) * k) + w / 2f, py = (float) ((y[i] - now.y) * k) + h / 2f;
                if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(u.dp(7));
            paint.setColor(u.dark ? 0xff0d131c : 0xffffffff);
            c.drawPath(path, paint);
            paint.setStrokeWidth(u.dp(4));
            paint.setColor(u.chg);
            c.drawPath(path, paint);
            float px = (float) ((x[0] - now.x) * k) + w / 2f, py = (float) ((y[0] - now.y) * k) + h / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xffffffff);
            c.drawCircle(px, py, u.dp(8), paint);
            paint.setColor(0xff0a9a55);
            c.drawCircle(px, py, u.dp(5.5), paint);
        }
        if (n > 0) pin(c, (float) ((x[n - 1] - now.x) * k) + w / 2f, (float) ((y[n - 1] - now.y) * k) + h / 2f);
        if (picture == null) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(u.dp(10));
        paint.setTextAlign(Paint.Align.RIGHT);
        float t = paint.measureText(Maps.CREDIT);
        paint.setColor(u.dark ? 0xb00d131c : 0xc0ffffff);
        c.drawRect(w - t - u.dp(10), h - u.dp(16), w, h, paint);
        paint.setColor(u.dark ? 0xffc6d0de : 0xff3a4657);
        c.drawText(Maps.CREDIT, w - u.dp(5), h - u.dp(4.5), paint);
    }

    /** A map pin with its point at x, y. */
    private void pin(Canvas c, float px, float py) {
        float r = u.dp(10), cy = py - u.dp(19);
        path.rewind();
        path.moveTo(px, py);
        path.cubicTo(px - r * .3f, py - r * .7f, px - r, cy + r * .75f, px - r, cy);
        path.arcTo(new RectF(px - r, cy - r, px + r, cy + r), 180, 180);
        path.cubicTo(px + r, cy + r * .75f, px + r * .3f, py - r * .7f, px, py);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(u.dp(3));
        paint.setColor(0xffffffff);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffe0393e);
        c.drawPath(path, paint);
        paint.setColor(0xffffffff);
        c.drawCircle(px, cy, u.dp(3.6), paint);
    }

    /** The middle of what is showing: latitude, longitude. */
    double[] middle() {
        if (now == null) return null;
        return new double[]{Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * now.y)))), now.x * 360 - 180};
    }

    boolean showsMap() { return picture != null; }

    static List<Data.Point> one(double lat, double lon) {
        List<Data.Point> p = new ArrayList<>();
        p.add(new Data.Point(0, lat, lon));
        return p;
    }
}
