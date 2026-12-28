package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/** Every battery at once, each in its own colour. */
final class OverviewScreen extends Screen {
    private static final int[][] COLOURS = {{0xff12975a, 0xff077044}, {0xff8a3fe6, 0xff6622c4}, {0xff2b77ea, 0xff1553b5}, {0xffd0640f, 0xffa84a00}};
    private final Map<String, TextView[]> tiles = new HashMap<>();

    OverviewScreen(MainActivity a) { super(a); }

    @Override void build() {
        Ui u = a.u;
        tiles.clear();
        LinearLayout body = a.begin("All batteries", null), row = null;
        a.troubles(body);
        int n = a.cfg.devices.size();
        for (int i = 0; i <= n; i++) {
            if (i % 2 == 0) row = u.pair(body);
            LinearLayout t = u.column();
            LinearLayout.LayoutParams p = Ui.share();
            p.height = Ui.FILL;
            p.setMarginStart(i % 2 == 0 ? 0 : u.dp(12));
            row.addView(t, p);
            t.setMinimumHeight(u.dp(160));
            t.setPadding(u.dp(14), u.dp(12), u.dp(12), u.dp(12));
            t.setAccessibilityDelegate(Ui.BUTTON);
            if (i == n) {
                t.setBackground(u.pressable(u.box(u.well, 16), 16));
                t.setGravity(Gravity.CENTER);
                ImageView plus = new ImageView(u.c);
                plus.setImageResource(R.drawable.ic_plus);
                plus.setImageTintList(android.content.res.ColorStateList.valueOf(u.ink));
                t.addView(plus, Ui.size(u.dp(36), u.dp(36)));
                u.text(t, "Add a battery", 15, u.ink).setGravity(Gravity.CENTER);
                t.setOnClickListener(v -> a.open(new AddScreen(a)));
                if (i % 2 == 0) {
                    LinearLayout.LayoutParams q = Ui.share();
                    q.height = Ui.FILL;
                    q.setMarginStart(u.dp(12));
                    row.addView(new View(u.c), q);
                }
                break;
            }
            Device d = a.cfg.devices.get(i);
            GradientDrawable g = Ui.blend(GradientDrawable.Orientation.TL_BR, COLOURS[i % 4]);
            g.setCornerRadius(u.dp(16));
            t.setBackground(u.pressable(g, 16));
            t.setOnClickListener(v -> { a.select(d.id); a.tab(0); });
            TextView name = Ui.medium(u.text(t, d.name, 16, 0xffffffff));
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            tiles.put(d.id, new TextView[]{Ui.medium(u.text(t, "", 36, 0xffffffff)), u.text(t, "", 15, 0xffffffff), u.text(t, "", 14, 0xffffffff)});
            update(d);
        }
    }

    private void update(Device d) {
        TextView[] t = tiles.get(d.id);
        if (t == null) return;
        Live s = a.live.get(d.id);
        boolean has = s != null && s.has();
        t[0].setText(has ? s.soc + " %" : "–– %");
        t[1].setText(has ? Fmt.volts(s.v) + "\n" + a.fmt.temp(s.temp) : "–– V");
        t[2].setText(has && s.connected() ? BatteriesScreen.status(s)[1] : BatteriesScreen.linkText(d, s));
    }

    @Override void state(Live s) { Device d = a.cfg.device(s.id); if (d != null) update(d); }
    @Override void changed() { build(); }
}
