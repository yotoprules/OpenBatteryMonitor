package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.content.res.ColorStateList;
import android.text.SpannableString;
import android.text.style.AbsoluteSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The battery being looked at, live. Swipe sideways for the next one. */
final class BatteriesScreen extends Screen {
    private String id;
    private BatteryView battery;
    private ChartView chart;
    private TextView link, status, volts, temp, pending;
    private ImageView sign;
    private ProgressBar bar;
    private LinearLayout details;

    BatteriesScreen(MainActivity a) { super(a); }
    @Override int tab() { return 0; }

    @Override void build() {
        Ui u = a.u;
        battery = null;
        if (a.cfg.devices.isEmpty()) {
            LinearLayout c = u.card(a.begin("Battery", null));
            u.heading(c, "Connect your battery monitor");
            u.para(c, "Stay within a few metres of the battery, and close the Ancel app first. The monitor only talks to one app at a time.");
            u.button(c, "Find my monitor", true, this::add);
            u.margin(u.button(c, "Try the demo", false, () -> a.boot(true)), 0, 10, 0, 0);
            return;
        }
        id = a.current().id;
        Device d = a.cfg.device(id);
        int many = a.cfg.devices.size();
        LinearLayout body = a.begin(d.name, id, many > 1 ? a.action(R.drawable.ic_grid, "All batteries", () -> a.open(new OverviewScreen(a))) : null,
                a.action(R.drawable.ic_edit, "Edit battery", () -> a.open(new EditScreen(a, id))));
        a.troubles(body);

        LinearLayout top = u.row(), words = u.column();
        LinearLayout first = u.row();
        sign = new ImageView(u.c);
        sign.setImageResource(R.drawable.ic_bt);
        first.addView(sign, Ui.size(u.dp(18), u.dp(18)));
        link = u.margin(u.text(first, "", 14, u.soft), 5, 0, 0, 0);
        link.setLayoutParams(Ui.share());
        words.addView(first, Ui.size(Ui.FILL, Ui.WRAP));
        status = Ui.medium(u.text(words, "", 20, u.go));
        top.addView(words, Ui.share());
        u.icon(top, R.drawable.ic_plus, "Add a battery", this::add);
        body.addView(top, Ui.size(Ui.FILL, Ui.WRAP));
        u.margin(top, 4, 6, -8, 0);

        battery = new BatteryView(u);
        body.addView(battery, Ui.size(Ui.FILL, Ui.WRAP));
        if (many > 1) dots(u, body, many);
        else u.margin(battery, 0, 0, 0, 10);
        bar = u.bar(body);
        pending = u.margin(u.text(body, "Battery type will be saved to the monitor when connected", 14, u.soft), 4, 0, 4, 10);

        LinearLayout p = u.pair(body), t = u.tile(p, R.drawable.ic_volt, u.dark ? 0xff2d6fd2 : 0xff1c77ff, null);
        u.text(t, "Voltage", 14, u.soft);
        volts = Ui.medium(u.text(t, "", 25, u.chg));
        t = u.tile(p, R.drawable.ic_temp, 0xff0f9f5b, null);
        u.text(t, "Temperature", 14, u.soft);
        temp = Ui.medium(u.text(t, "", 25, u.go));
        p = u.pair(body);
        Ui.medium(u.text(u.tile(p, R.drawable.ic_crank, 0xffe8703a, () -> a.open(new TestsScreen(a, false))), "Cranking test", 15, u.ink));
        Ui.medium(u.text(u.tile(p, R.drawable.ic_plug, 0xff7a3be8, () -> a.open(new TestsScreen(a, true))), "Charging test", 15, u.ink));

        LinearLayout c = u.card(body), h = u.row();
        c.setBackground(shaded(u));
        u.margin(u.heading(h, "Voltage"), 0, 0, 0, 0).setLayoutParams(Ui.share());
        u.icon(h, R.drawable.ic_expand, "Open history", () -> a.tab(1));
        c.addView(h, Ui.size(Ui.FILL, Ui.WRAP));
        u.margin(h, 0, -8, -10, 0);
        chart = new ChartView(u, "Voltage over the last ten minutes", 180);
        chart.span = .2;
        chart.gap = 10000;
        chart.empty = "Waiting for live readings";
        chart.tip = q -> Fmt.volts(q.y) + " at " + new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date((long) q.x));
        c.addView(chart);

        c = u.card(body);
        u.heading(c, "Details");
        details = u.column();
        c.addView(details);
        u.button(body, d.connect ? "Release the connection" : "Connect again", false, () -> {
            d.connect = !d.connect;
            a.save();
            build();
        });
        u.margin(u.small(body, d.connect ? "Release it when you want to use the Ancel app or another phone." : "OpenBM is leaving this monitor alone."), 0, 8, 0, 0);
        update();
    }

    private android.graphics.drawable.Drawable shaded(Ui u) {
        android.graphics.drawable.GradientDrawable g = Ui.blend(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                u.dark ? 0xff16302a : 0xffe6f7ee, u.dark ? u.card : 0xfff7fcf9);
        g.setCornerRadius(u.dp(14));
        return g;
    }

    private void dots(Ui u, LinearLayout body, int many) {
        LinearLayout r = u.row();
        r.setGravity(Gravity.CENTER);
        int at = a.cfg.devices.indexOf(a.cfg.device(id));
        for (int i = 0; i < many; i++) {
            View v = new View(u.c);
            v.setBackground(u.box(i == at ? u.go : u.soft & 0xffffff | 0x60000000, 4));
            r.addView(v, Ui.size(u.dp(i == at ? 18 : 7), u.dp(7)));
            u.margin(v, 3, 0, 3, 0);
        }
        r.setContentDescription("Battery " + (at + 1) + " of " + many);
        body.addView(r, Ui.size(Ui.FILL, Ui.WRAP));
        u.margin(r, 0, 0, 0, 14);
    }

    private void add() { a.open(new AddScreen(a)); }

    /** Updates in place, so a tap in progress is never lost. */
    private void update() {
        Ui u = a.u;
        Device d = a.cfg.device(id);
        if (d == null || battery == null) return;
        Live s = a.live.get(id);
        boolean has = s != null && s.has(), fresh = has && s.connected();
        String[] is = status(s);
        link.setText(linkText(d, s));
        sign.setImageTintList(ColorStateList.valueOf(s != null && s.connected() ? u.chg : u.soft));
        status.setText(is[1]);
        status.setTextColor(u.colour(is[0]));
        battery.set(d.volts, has, has ? s.soc : 0, has && s.st == 2, colour(u, s));
        volts.setText(big(has ? Fmt.f(s.v, 2) : "––", " V"));
        volts.setTextColor(has && s.st == 1 ? u.bad : u.chg);
        String t = has ? a.fmt.temp(s.temp) : "–– °" + a.cfg.temp;
        int gap = t.indexOf(' ') < 0 ? t.length() : t.indexOf(' ');
        temp.setText(big(t.substring(0, gap), t.substring(gap)));
        for (View v : new View[]{battery, volts, temp}) v.setAlpha(fresh ? 1 : .5f);
        pending.setVisibility(s != null && s.typePending ? View.VISIBLE : View.GONE);
        bar.setVisibility(s != null && s.syncing ? View.VISIBLE : View.GONE);
        if (s != null && s.syncing) bar.setProgress(s.expect > 0 ? Math.max(30, Math.min(1000, (int) (1000L * s.got / s.expect))) : 30);

        List<ChartView.P> r = a.recent.containsKey(id) ? new ArrayList<>(a.recent.get(id)) : new ArrayList<>();
        chart.clearTicks();
        if (!r.isEmpty()) {
            double end = r.get(r.size() - 1).x, start = Math.min(r.get(0).x, end - 60000);
            chart.tick(start, Math.round((end - start) / 60000) + " min ago");
            chart.tick(end, "now");
            chart.set(r, start, end);
        } else chart.set(r, null, null);
        details.removeAllViews();
        String signal = s != null && s.connected() && s.rssi != 0 ? s.rssi + " dBm" : "–";
        // The BM300 Pro has room for these counts, but seems to always send 0.
        if (has && s.acc + s.dec > 0) u.figures(details, "Signal", signal, "Hard accelerations", "" + s.acc, "Hard braking", "" + s.dec);
        else u.figures(details, "Signal", signal);
        if (s != null && !s.fw.isEmpty()) u.margin(u.text(details, "Monitor firmware " + s.fw, 14, u.soft), 0, 12, 0, 0);
    }

    private static CharSequence big(String n, String unit) {
        SpannableString s = new SpannableString(n + unit);
        s.setSpan(new AbsoluteSizeSpan(15, true), n.length(), s.length(), 0);
        return s;
    }

    static int colour(Ui u, Live s) { return u.colour(s == null || !s.has() ? "off" : s.soc >= 50 ? "ok" : s.soc >= 20 ? "warn" : "bad"); }

    static String[] status(Live s) {
        if (s == null || !s.has()) return new String[]{"off", "No reading yet"};
        if (s.st == 2) return new String[]{"chg", "Charging"};
        if (s.st == 1) return new String[]{"bad", "Low battery"};
        return s.soc < 20 ? new String[]{"bad", "Very low"} : s.soc < 50 ? new String[]{"warn", "Getting low"} : new String[]{"ok", "Battery healthy"};
    }

    static String linkText(Device d, Live s) {
        if (!d.connect) return "Released";
        if (s == null || s.link == Link.OFF) return s != null && s.has() ? "Not connected, seen " + Fmt.ago(s.t) : "Searching…";
        return s.link == Link.CONNECTING ? "Connecting…" : "Connected";
    }

    @Override boolean swipe(int by) {
        int n = a.cfg.devices.size();
        if (n < 2) return false;
        a.select(a.cfg.devices.get((a.cfg.devices.indexOf(a.current()) + by + n) % n).id);
        build();
        a.toTop();
        return true;
    }

    @Override void state(Live s) { if (s.id.equals(id)) update(); }
    @Override void changed() { build(); }
}
