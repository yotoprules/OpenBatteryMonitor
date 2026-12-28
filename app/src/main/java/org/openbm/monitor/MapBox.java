package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** A map to move about in, with its buttons. */
final class MapBox {
    private final MainActivity a;
    final MapView map;

    MapBox(MainActivity a, LinearLayout body, List<Data.Point> p, int height) {
        this.a = a;
        Ui u = a.u;
        FrameLayout f = new FrameLayout(u.c);
        f.setBackground(u.box(u.card, 14));
        f.setClipToOutline(true);
        map = new MapView(u, a.maps, p, height).movable();
        f.addView(map);
        LinearLayout side = u.column();
        side.setBackground(u.box(u.card, 12));
        side.setElevation(u.dp(2));
        key(side, R.drawable.ic_plus, "Zoom in", () -> map.zoom(1));
        key(side, R.drawable.ic_minus, "Zoom out", () -> map.zoom(-1));
        key(side, R.drawable.ic_target, "Centre the map", map::fit);
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.END | Gravity.TOP);
        at.setMargins(u.dp(10), u.dp(10), u.dp(10), u.dp(10));
        f.addView(side, at);
        body.addView(f, Ui.size(Ui.FILL, Ui.WRAP));
        u.margin(f, 0, 0, 0, 12);
    }

    private void key(LinearLayout side, int icon, String label, Runnable tap) {
        ImageView v = a.u.icon(side, icon, label, tap);
        v.setLayoutParams(Ui.size(a.u.dp(44), a.u.dp(44)));
    }

    /** The button that keeps this part of the map on the phone. */
    void saver(LinearLayout in) {
        Ui u = a.u;
        if (!a.cfg.map) {
            u.margin(u.small(in, "Maps are turned off in Settings."), 0, 12, 0, 0);
            return;
        }
        TextView[] b = new TextView[1];
        b[0] = u.button(in, "Save this area for offline use", false, () -> {
            double[] m = map.middle();
            if (m == null) return;
            b[0].setEnabled(false);
            b[0].setText("Saving the map…");
            a.maps.save(m[0], m[1], n -> b[0].setText("Saving the map, " + n + " %"), s -> {
                if (a.isDestroyed()) return;
                b[0].setEnabled(true);
                b[0].setText("Save this area for offline use");
                a.toast(s);
            });
        });
        b[0].setLayoutParams(Ui.size(Ui.FILL, Ui.WRAP));
        u.margin((View) b[0], 0, 12, 0, 0);
        u.margin(u.small(in, "About 25 km around the middle of the map. Up to 50 MB, so Wi-Fi is best."), 2, 6, 2, 0);
    }
}
