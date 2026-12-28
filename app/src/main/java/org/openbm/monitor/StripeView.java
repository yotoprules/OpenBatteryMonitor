package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** A striped bar, filled to a fraction. The figure beside it says the same in words. */
@SuppressLint("ViewConstructor")
final class StripeView extends View {
    private final Ui u;
    private final int colour;
    private final float full;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    StripeView(Ui u, int colour, double full) {
        super(u.c);
        this.u = u;
        this.colour = colour;
        this.full = (float) Math.max(.02, Math.min(1, full));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), u.dp(24)); }

    @Override protected void onDraw(Canvas c) {
        float top = u.dp(8), r = (getHeight() - top) / 2, w = getWidth() * full;
        paint.setColor(u.well);
        c.drawRoundRect(new RectF(0, top, getWidth(), getHeight()), r, r, paint);
        Path p = new Path();
        p.addRoundRect(new RectF(0, top, w, getHeight()), r, r, Path.Direction.CW);
        c.save();
        c.clipPath(p);
        paint.setColor(colour);
        c.drawRect(0, top, w, getHeight(), paint);
        paint.setColor(0x33ffffff);
        paint.setStrokeWidth(u.dp(5));
        for (float x = -r; x < w + 2 * r; x += u.dp(14)) c.drawLine(x, getHeight() + r, x + 3 * r, top - r, paint);
        c.restore();
    }
}
