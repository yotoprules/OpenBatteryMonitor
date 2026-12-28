package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Side by side while there is room, then on to the next line. */
final class Flow extends ViewGroup {
    private final int gapX, gapY;

    Flow(Context c, int gapX, int gapY) { super(c); this.gapX = gapX; this.gapY = gapY; }

    private int run(int width, boolean place) {
        int x = 0, y = 0, tall = 0;
        boolean back = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
            if (x > 0 && x + w > width) { x = 0; y += tall + gapY; tall = 0; }
            if (place) v.layout(back ? width - x - w : x, y, back ? width - x : x + w, y + h);
            x += w + gapX;
            tall = Math.max(tall, h);
        }
        return y + tall;
    }

    @Override protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }
        setMeasuredDimension(w, run(w, false));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) { run(r - l, true); }
}
