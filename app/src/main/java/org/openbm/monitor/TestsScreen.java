package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Engine starts the monitor recorded, or charging tests. */
final class TestsScreen extends Screen {
    private long picked = -1;
    private boolean all;

    private final boolean charging;

    TestsScreen(MainActivity a, boolean charging) { super(a); this.charging = charging; }

    @Override void build() {
        if (!a.haveDevice(charging ? "Charging test" : "Cranking test")) return;
        String id = a.cur;
        Data from = a.data;
        load(() -> {
            List<List<Data.Event>> r = new ArrayList<>();
            r.add(from.events(id, "crank", 50));
            r.add(from.events(id, "charge", 20));
            return r;
        }, r -> show(a.cfg.device(id), r.get(0), r.get(1)));
    }

    private static String cls(JSONObject c) { return c.optInt("st") == 2 ? "bad" : "ok"; }

    /** Charging tests saved by 1.0 hold {avg: ...} where later ones hold a number. */
    private static double volts(JSONObject d, String k) {
        JSONObject o = d.optJSONObject(k);
        return o == null ? d.optDouble(k, 0) : o.optDouble("avg", 0);
    }

    private void show(Device d, List<Data.Event> starts, List<Data.Event> charges) {
        Ui u = a.u;
        LinearLayout body = a.begin(charging ? "Charging test" : "Cranking test", a.cfg.device(a.cur).name, null, null);
        a.picker(body);
        if (d.volts == 6) {
            LinearLayout c = u.card(body);
            u.heading(c, "Not available for 6 V");
            u.text(c, "The monitor only runs cranking and charging tests on 12 V and 24 V systems.", 16, u.soft);
            return;
        }
        if (!charging && d.model == Proto.BM2) {
            LinearLayout c = u.card(body);
            u.heading(c, "Not available for the BM2");
            u.text(c, "OpenBM does not know how this monitor hands over its cranking results.", 16, u.soft);
            return;
        }
        if (charging) { charging(u, body, d, charges); return; }
        Data.Event sel = starts.isEmpty() ? null : starts.get(0);
        for (Data.Event e : starts) if (e.id == picked) sel = e;
        if (sel == null) {
            LinearLayout c = u.card(body);
            u.heading(c, "No engine starts yet");
            u.text(c, "Start the engine. The monitor records it by itself and the result appears here, even if your phone was away at the time.", 16, u.soft);
        } else {
            start(u, body, d, sel);
        }
        if (starts.size() > 1) {
            u.section(body, "All starts");
            LinearLayout l = u.list(body);
            for (int i = 0; i < starts.size() && (all || i < 5); i++) {
                Data.Event e = starts.get(i);
                LinearLayout r = u.item(l, a.fmt.when(e.ts), Fmt.f(e.d.optDouble("ms", 0) / 1000, 2) + " s", () -> { picked = e.id; build(); a.toTop(); });
                u.tag(r, cls(e.d), Fmt.volts(e.d.optDouble("v", 0)));
                r.setSelected(e == sel);
            }
            if (starts.size() > 5 && !all) u.item(l, "Show all " + starts.size(), null, () -> { all = true; build(); });
        }
    }

    private void charging(Ui u, LinearLayout body, Device d, List<Data.Event> charges) {
        LinearLayout c = u.card(body);
        u.para(c, "Checks the alternator at idle and with the engine revving, and looks for faulty diodes. Takes about a minute.");
        TextView go = u.button(c, "Start charging test", true, () -> a.open(new ChargeScreen(a, d.id)));
        go.setLayoutParams(Ui.size(Ui.FILL, Ui.WRAP));
        if (charges.isEmpty()) return;
        Data.Event last = charges.get(0);
        LinearLayout r = u.row();
        u.margin(u.tag(r, last.d.optString("cls"), last.d.optString("res")), 0, 0, 10, 0).setLayoutParams(Ui.share());
        u.text(r, a.fmt.when(last.ts), 14, u.soft);
        body.addView(r, Ui.size(Ui.FILL, Ui.WRAP));
        u.margin(r, 4, 4, 4, 12);
        double k = d.volts / 12.0;
        level(u, body, "Revving", u.chg, volts(last.d, "rev"), k);
        level(u, body, "Idle", u.go, volts(last.d, "idle"), k);
        if (!last.d.isNull("ripple")) u.margin(u.text(panel(u, body, "Diode ripple", u.warn), last.d.optInt("ripple") + " mV", 20, u.ink), 0, 0, 0, 0);
        if (charges.size() < 2) return;
        u.section(body, "Earlier tests");
        LinearLayout l = u.list(body);
        for (Data.Event e : charges.subList(1, charges.size())) {
            r = u.item(l, a.fmt.when(e.ts), "Idle " + Fmt.volts(volts(e.d, "idle")) + ", revving " + Fmt.volts(volts(e.d, "rev"))
                    + (e.d.isNull("ripple") ? "" : ", ripple " + e.d.optInt("ripple") + " mV"), null);
            u.tag(r, e.d.optString("cls"), e.d.optString("res")).setMaxWidth(u.dp(130));
        }
    }

    /** A card with a coloured strip for its title. */
    private LinearLayout panel(Ui u, LinearLayout body, String title, int colour) {
        LinearLayout c = u.card(body), in = u.column();
        c.setPadding(0, 0, 0, 0);
        c.setClipToOutline(true);
        TextView t = Ui.medium(u.text(c, title, 16, u.ink));
        t.setPadding(u.dp(16), u.dp(9), u.dp(16), u.dp(9));
        t.setBackgroundColor(colour & 0xffffff | (u.dark ? 0x40000000 : 0x2b000000));
        t.setAccessibilityDelegate(Ui.HEADING);
        in.setPadding(u.dp(16), u.dp(14), u.dp(16), u.dp(14));
        c.addView(in, Ui.size(Ui.FILL, Ui.WRAP));
        return in;
    }

    private void level(Ui u, LinearLayout body, String title, int colour, double v, double k) {
        LinearLayout in = panel(u, body, title, colour);
        u.text(in, Fmt.volts(v), 20, u.ink);
        in.addView(new StripeView(u, colour, (v / k - 11) / 5), Ui.size(Ui.FILL, Ui.WRAP));
    }

    private void start(Ui u, LinearLayout body, Device d, Data.Event e) {
        LinearLayout r = u.row();
        u.margin(u.tag(r, cls(e.d), e.d.optInt("st") == 2 ? "Weak start" : "Good start"), 0, 0, 10, 0).setLayoutParams(Ui.share());
        u.text(r, a.fmt.when(e.ts), 14, u.soft);
        body.addView(r, Ui.size(Ui.FILL, Ui.WRAP));
        u.margin(r, 4, 0, 4, 12);
        double volts = e.d.optDouble("v", 0), seconds = e.d.optDouble("ms", 0) / 1000;
        LinearLayout c = panel(u, body, "Cranking voltage", u.chg);
        u.text(c, Fmt.volts(volts), 20, u.ink);
        c.addView(new StripeView(u, u.colour(cls(e.d)), (volts * 12 / d.volts - 6) / 6), Ui.size(Ui.FILL, Ui.WRAP));
        c = panel(u, body, "Cranking time", 0xff7a3be8);
        u.text(c, Fmt.f(seconds, 2) + " s", 20, u.ink);
        c = panel(u, body, "Voltage while cranking", u.go);
        JSONArray s = e.d.optJSONArray("s");
        List<ChartView.P> p = new ArrayList<>();
        for (int i = 0; s != null && i < s.length(); i++) p.add(new ChartView.P(i / 100.0, s.optDouble(i, 0) / 100));
        ChartView v = new ChartView(u, "Voltage while cranking", 190);
        v.limit = (d.lithium() ? 8 : 9.6) * d.volts / 12;
        v.tip = q -> Fmt.volts(q.y) + " at " + Fmt.f(q.x, 2) + " s";
        for (int i = 0; i * 100 < p.size(); i++) v.tick(i, i + " s");
        v.set(p, null, null);
        c.addView(v);
        if (!p.isEmpty()) u.margin(u.text(c, "Before the start: " + Fmt.volts(p.get(0).y), 14, u.soft), 0, 10, 0, 0);
    }

    @Override void crank(String id) { if (id.equals(a.cur)) build(); }
}
