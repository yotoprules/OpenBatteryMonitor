package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;

/** A big battery, filled as far as it is charged, with its own number of cells: 3, 6 or 12. */
@SuppressLint("ViewConstructor")
final class BatteryView extends View {
    private final Ui u;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path round = new Path();
    private int cells = 6, soc, colour;
    private boolean has, charging;

    BatteryView(Ui u) { super(u.c); this.u = u; }

    void set(int volts, boolean has, int soc, boolean charging, int colour) {
        cells = volts == 6 ? 3 : volts == 24 ? 12 : 6;
        this.has = has;
        this.soc = Math.max(0, Math.min(100, soc));
        this.charging = charging;
        this.colour = colour;
        setContentDescription(has ? soc + " % charged" + (charging ? ", charging" : "") : "No reading yet");
        invalidate();
    }

    private float sp(float v) { return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics()); }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), u.dp(214)); }

    @Override protected void onDraw(Canvas c) {
        float d = u.dp(100) / 100f, w = Math.min(getWidth() - 24 * d, 330 * d), l = (getWidth() - w) / 2, t = 26 * d, b = getHeight() - 12 * d, r = 18 * d;
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        // a soft shadow on the ground
        paint.setColor(u.dark ? 0x40000000 : 0x140e2749);
        c.drawOval(new RectF(l + 8 * d, b - 8 * d, l + w - 8 * d, b + 9 * d), paint);
        // terminals
        paint.setColor(u.dark ? 0xff44546d : 0xffb5c1d3);
        for (float x : new float[]{l + w * .16f, l + w * .84f}) {
            c.drawRoundRect(new RectF(x - 22 * d, t - 16 * d, x + 22 * d, t + 14 * d), 6 * d, 6 * d, paint);
        }
        paint.setColor(u.soft);
        paint.setStrokeWidth(2.4f * d);
        for (int i = 0; i < 2; i++) {
            float x = l + w * (i == 0 ? .16f : .84f), y = t - 7 * d;
            c.drawLine(x - 5 * d, y, x + 5 * d, y, paint);
            if (i == 1) c.drawLine(x, y - 5 * d, x, y + 5 * d, paint);
        }
        // the case, and the charge inside it
        RectF box = new RectF(l, t, l + w, b);
        paint.setColor(u.dark ? 0xff2a384d : 0xffcad5e4);
        c.drawRoundRect(box, r, r, paint);
        box.inset(5 * d, 5 * d);
        round.rewind();
        round.addRoundRect(box, r - 5 * d, r - 5 * d, Path.Direction.CW);
        c.save();
        c.clipPath(round);
        c.drawColor(u.dark ? 0xff141c28 : 0xfff7f9fc);
        if (has) {
            float top = box.bottom - box.height() * soc / 100;
            int light = u.dark ? 0x66 : 0x59, deep = u.dark ? 0xa0 : 0x99;
            paint.setShader(new LinearGradient(0, top, 0, box.bottom, colour & 0xffffff | light << 24, colour & 0xffffff | deep << 24, Shader.TileMode.CLAMP));
            c.drawRect(box.left, top, box.right, box.bottom, paint);
            paint.setShader(null);
            paint.setColor(colour);
            if (soc > 0 && soc < 100) c.drawRect(box.left, top, box.right, top + 2.5f * d, paint);
        }
        paint.setColor(u.dark ? 0x30ffffff : 0x260e2749);
        for (int i = 1; i < cells; i++) {
            float x = box.left + box.width() * i / cells;
            c.drawRect(x - .75f * d, box.top, x + .75f * d, box.top + 16 * d, paint);
            c.drawRect(x - .75f * d, box.bottom - 16 * d, x + .75f * d, box.bottom, paint);
        }
        c.restore();
        // what it says
        float mid = box.centerX(), y = box.centerY();
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(u.ink);
        paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        paint.setTextSize(Math.min(sp(16), 22 * d));
        c.drawText(charging ? "Charging" : "Charge", mid, box.top + 34 * d, paint);
        String n = has ? "" + soc : "––";
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        float big = Math.min(sp(66), 80 * d), small = big * .42f;
        paint.setTextSize(big);
        float nw = paint.measureText(n), at = y + big * .5f;
        paint.setTextSize(small);
        float pw = paint.measureText(" %");
        paint.setTextAlign(Paint.Align.LEFT);
        c.drawText(" %", mid - (nw + pw) / 2 + nw, at, paint);
        paint.setTextSize(big);
        c.drawText(n, mid - (nw + pw) / 2, at, paint);
    }
}
