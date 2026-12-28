package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.View;

/** One bar for each day or week. The highest one carries its figure. */
@SuppressLint("ViewConstructor")
final class BarsView extends View {
    private final Ui u;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final double[] v;
    private final String[] names;
    private final String top;
    private int high;

    /** names may hold empty ones; top is how to write the highest figure. */
    BarsView(Ui u, String what, double[] v, String[] names, Ui.Turn<Double> write) {
        super(u.c);
        this.u = u;
        this.v = v;
        this.names = names;
        for (int i = 0; i < v.length; i++) if (v[i] > v[high]) high = i;
        top = write.of(v[high]);
        paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11, getResources().getDisplayMetrics()));
        setContentDescription(what + ". Highest: " + top);
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), u.dp(150)); }

    @Override protected void onDraw(Canvas c) {
        float text = paint.getTextSize(), up = text + u.dp(8), down = getHeight() - text - u.dp(9), step = (float) getWidth() / v.length, wide = Math.min(step * .62f, u.dp(26));
        paint.setColor(u.line);
        c.drawRect(0, down, getWidth(), down + Math.max(1, u.dp(1)), paint);
        float used = -1e9f;
        for (int i = 0; i < v.length; i++) {
            float mid = step * (i + .5f);
            if (v[i] > 0) {
                float y = Math.min(down - u.dp(2), (float) (down - (down - up) * v[i] / v[high])), r = Math.min(wide / 2, u.dp(5));
                Path p = new Path();
                p.addRoundRect(new RectF(mid - wide / 2, y, mid + wide / 2, down), new float[]{r, r, r, r, 0, 0, 0, 0}, Path.Direction.CW);
                paint.setColor(i == high ? u.go : u.go & 0xffffff | 0x80000000);
                c.drawPath(p, paint);
                if (i == high) {
                    paint.setColor(u.ink);
                    label(c, top, mid, up - u.dp(5));
                }
            }
            if (names[i].isEmpty()) continue;
            float half = paint.measureText(names[i]) / 2, at = Math.max(half, Math.min(getWidth() - half, mid));
            if (at - half < used + u.dp(6)) continue;
            used = at + half;
            paint.setColor(u.soft);
            label(c, names[i], mid, getHeight() - u.dp(3));
        }
    }

    private void label(Canvas c, String s, float mid, float y) {
        float w = paint.measureText(s);
        c.drawText(s, Math.max(0, Math.min(getWidth() - w, mid - w / 2)), y, paint);
    }
}
