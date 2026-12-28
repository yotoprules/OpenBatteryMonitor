package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;
import java.util.List;

/** One line over time, with an optional band from lowest to highest. Touch it to read a value. */
@SuppressLint("ViewConstructor")
final class ChartView extends View {
    interface Tip { String of(P p); }

    static final class P {
        final double x, y, lo, hi;
        P(double x, double y) { this(x, y, y, y); }
        P(double x, double y, double lo, double hi) { this.x = x; this.y = y; this.lo = lo; this.hi = hi; }
    }

    private final Ui u;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final int height;
    private final float slop;
    private final String name;
    private List<P> pts = new ArrayList<>();
    private final List<Object[]> ticks = new ArrayList<>();
    private Double from, to;
    private float touch = -1, downX, downY;
    private final Runnable hide = () -> { touch = -1; invalidate(); };

    /** The smallest range the vertical axis shows, and the longest gap a line may bridge. */
    double span = 1, gap;
    Double limit, top;
    String empty = "No readings here";
    Tip tip = p -> "";

    ChartView(Ui u, String name, int heightDp) {
        super(u.c);
        this.u = u;
        this.name = name;
        height = u.dp(heightDp);
        slop = ViewConfiguration.get(u.c).getScaledTouchSlop();
        paint.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 11, getResources().getDisplayMetrics()));
        paint.setFontFeatureSettings("tnum");
        setContentDescription(name);
    }

    void tick(double x, String label) { ticks.add(new Object[]{x, label}); }

    void clearTicks() { ticks.clear(); }

    void set(List<P> p, Double x0, Double x1) {
        pts = p; from = x0; to = x1;
        setContentDescription(p.isEmpty() ? name + ". " + empty : name + ". Latest: " + tip.of(p.get(p.size() - 1)));
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), height);
    }

    private double x0() { return from != null ? from : pts.get(0).x; }
    private double x1() { return Math.max(x0() + 1e-3, to != null ? to : pts.get(pts.size() - 1).x); }

    @Override protected void onDraw(Canvas c) {
        float text = paint.getTextSize();
        paint.setPathEffect(null);
        if (pts.isEmpty()) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(u.soft);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(text * 1.35f);
            c.drawText(empty, getWidth() / 2f, getHeight() / 2f, paint);
            paint.setTextSize(text);
            return;
        }
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (P p : pts) { lo = Math.min(lo, p.lo); hi = Math.max(hi, p.hi); }
        if (limit != null) { lo = Math.min(lo, limit); hi = Math.max(hi, limit); }
        if (hi - lo < span) { double m = (hi + lo) / 2; lo = m - span / 2; hi = m + span / 2; }
        double raw = (hi - lo) / 4, mag = Math.pow(10, Math.floor(Math.log10(raw))), step = 10 * mag;
        for (double k : new double[]{10, 5, 2.5, 2, 1}) if (k * mag >= raw * .999) step = k * mag;
        lo = Math.floor(lo / step + 1e-9) * step;
        hi = Math.ceil(hi / step - 1e-9) * step;
        if (top != null) hi = Math.min(hi, top);
        int places = 0;
        for (double s = step; places < 3 && Math.abs(s - Math.rint(s)) > 1e-6; s *= 10) places++;

        paint.setStyle(Paint.Style.FILL);
        float left = 0;
        for (double y = lo; y <= hi + step / 1000; y += step) left = Math.max(left, paint.measureText(Fmt.f(y, places)));
        left += u.dp(8);
        float right = getWidth() - u.dp(4), up = u.dp(12), down = getHeight() - text - u.dp(10);
        double x0 = x0(), x1 = x1(), kx = (right - left) / (x1 - x0), ky = (down - up) / (hi - lo);

        for (double y = lo; y <= hi + step / 1000; y += step) {
            float at = (float) (down - (y - lo) * ky);
            paint.setColor(u.line);
            paint.setStrokeWidth(Math.max(1, u.dp(1)));
            c.drawLine(left, at, right, at, paint);
            paint.setColor(u.soft);
            paint.setTextAlign(Paint.Align.RIGHT);
            c.drawText(Fmt.f(y, places), left - u.dp(6), at + text * .36f, paint);
        }
        paint.setTextAlign(Paint.Align.LEFT);
        float used = -1e9f;
        for (Object[] t : ticks) {
            float w = paint.measureText((String) t[1]), at = (float) (left + ((Double) t[0] - x0) * kx) - w / 2;
            at = Math.max(left, Math.min(right - w, at));
            if (at < used + u.dp(6)) continue; // no room beside the one before
            c.drawText((String) t[1], at, getHeight() - u.dp(4), paint);
            used = at + w;
        }

        c.save();
        c.clipRect(0, up - u.dp(3), getWidth(), down + u.dp(3));
        for (int a = 0, b; a < pts.size(); a = b) {
            for (b = a + 1; b < pts.size() && (gap == 0 || pts.get(b).x - pts.get(b - 1).x <= gap); ) b++;
            boolean band = false;
            for (int i = a; i < b && !band; i++) band = pts.get(i).hi > pts.get(i).lo;
            if (band) {
                path.rewind();
                for (int i = a; i < b; i++) to(i == a, left + (pts.get(i).x - x0) * kx, down - (pts.get(i).hi - lo) * ky);
                for (int i = b - 1; i >= a; i--) to(false, left + (pts.get(i).x - x0) * kx, down - (pts.get(i).lo - lo) * ky);
                path.close();
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(u.band);
                c.drawPath(path, paint);
            }
            paint.setColor(u.go);
            if (b - a == 1) {
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle((float) (left + (pts.get(a).x - x0) * kx), (float) (down - (pts.get(a).y - lo) * ky), u.dp(3), paint);
                continue;
            }
            path.rewind();
            for (int i = a; i < b; i++) to(i == a, left + (pts.get(i).x - x0) * kx, down - (pts.get(i).y - lo) * ky);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(u.dp(2));
            c.drawPath(path, paint);
        }
        c.restore();
        if (limit != null) {
            float at = (float) (down - (limit - lo) * ky);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(u.dp(1));
            paint.setColor(u.bad);
            paint.setPathEffect(new DashPathEffect(new float[]{u.dp(4), u.dp(4)}, 0));
            path.rewind();
            path.moveTo(left, at);
            path.lineTo(right, at);
            c.drawPath(path, paint);
            paint.setPathEffect(null);
        }
        paint.setStyle(Paint.Style.FILL);
        if (touch < 0) return;

        P p = nearest(x0 + (touch - left) / kx);
        float px = (float) (left + (p.x - x0) * kx), py = (float) (down - (p.y - lo) * ky);
        paint.setColor(u.soft);
        paint.setStrokeWidth(u.dp(1));
        c.drawLine(px, up, px, down, paint);
        paint.setColor(u.card);
        c.drawCircle(px, py, u.dp(7), paint);
        paint.setColor(u.go);
        c.drawCircle(px, py, u.dp(5), paint);
        String s = tip.of(p);
        paint.setTextSize(text * 1.2f);
        float w = paint.measureText(s) + u.dp(18), l = Math.max(0, Math.min(getWidth() - w, px - w / 2)), h = text * 1.2f + u.dp(13);
        paint.setColor(u.ink);
        c.drawRoundRect(l, 0, l + w, h, u.dp(8), u.dp(8), paint);
        paint.setColor(u.page);
        c.drawText(s, l + u.dp(9), h / 2 + text * .43f, paint);
        paint.setTextSize(text);
    }

    private void to(boolean first, double x, double y) { if (first) path.moveTo((float) x, (float) y); else path.lineTo((float) x, (float) y); }

    private P nearest(double x) {
        int a = 0, z = pts.size() - 1;
        while (a < z) { int m = (a + z) / 2; if (pts.get(m).x < x) a = m + 1; else z = m; }
        if (a > 0 && x - pts.get(a - 1).x < pts.get(a).x - x) a--;
        return pts.get(a);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (pts.isEmpty()) return false;
        int act = e.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) { downX = e.getX(); downY = e.getY(); }
        // Sideways reads the chart; up and down still scrolls the page.
        if (act == MotionEvent.ACTION_MOVE && Math.abs(e.getX() - downX) > slop && Math.abs(e.getX() - downX) > Math.abs(e.getY() - downY)) {
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        removeCallbacks(hide);
        if (act == MotionEvent.ACTION_CANCEL) { hide.run(); return true; }
        touch = Math.max(0, e.getX());
        if (act == MotionEvent.ACTION_UP) postDelayed(hide, 3000);
        invalidate();
        return true;
    }
}
