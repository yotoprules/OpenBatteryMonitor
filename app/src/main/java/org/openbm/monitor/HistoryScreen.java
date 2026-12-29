package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Everything the monitor has remembered: a day, a week, a month or all 72 days. */
final class HistoryScreen extends Screen {
    private int days = 1, back;
    private String what = "v";
    private boolean allEvents;
    private TextView sync;
    private boolean wasSyncing;

    HistoryScreen(MainActivity a) { super(a); }
    @Override int tab() { return 1; }

    /** Midnight, days from today; steps over changes to and from summer time. */
    private static long midnight(int days) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_YEAR, days);
        return c.getTimeInMillis();
    }

    private static final class Result { List<Data.Row> rows; List<ChartView.P> pts = new ArrayList<>(); double lo = 1e9, hi = -1e9, avg; }

    @Override void build() {
        if (!a.haveDevice("History")) return;
        // The BM2 keeps only voltages
        if (a.current().model == Proto.BM2) what = "v";
        String id = a.cur, w = what;
        Data from = a.data;
        int first = 1 - (back + 1) * days, span = days;
        long start = midnight(first), end = midnight(first + days);
        boolean f = a.cfg.fahrenheit();
        load(() -> {
            Result r = new Result();
            r.rows = from.history(id, start, end - 1);
            double size = span * 86400000.0 / 360, sum = 0, lo = 0, hi = 0, total = 0;
            long at = -1;
            int n = 0;
            for (Data.Row x : r.rows) {
                double v = w.equals("v") ? x.cv / 100.0 : w.equals("s") ? x.soc : f ? x.temp * 1.8 + 32 : x.temp;
                long i = (long) ((x.s * 1000 - start) / size);
                if (i != at) {
                    if (n > 0) r.pts.add(new ChartView.P(start + (at + .5) * size, sum / n, lo, hi));
                    at = i; n = 0; sum = 0; lo = hi = v;
                }
                n++; sum += v; total += v;
                lo = Math.min(lo, v); hi = Math.max(hi, v);
                r.lo = Math.min(r.lo, v); r.hi = Math.max(r.hi, v);
            }
            if (n > 0) r.pts.add(new ChartView.P(start + (at + .5) * size, sum / n, lo, hi));
            r.avg = total / Math.max(1, r.rows.size());
            return r;
        }, r -> show(a.cfg.device(id), first, start, end, r));
    }

    private void show(Device d, int first, long start, long end, Result r) {
        Ui u = a.u;
        LinearLayout body = a.begin("History", a.action("Export", () -> export(d, start, r.rows)));
        a.picker(body);
        u.choice(body, new String[]{"1", "7", "30", "72"}, new String[]{"Day", "Week", "Month", "72 days"}, "" + days, v -> { days = Integer.parseInt(v); back = 0; build(); });
        LinearLayout c = u.card(body), when = u.row();
        u.icon(when, R.drawable.ic_back, "Earlier", () -> { back++; build(); });
        TextView t = Ui.medium(u.text(when, days == 1 ? (back == 0 ? "Today" : Fmt.date(start)) : Fmt.shortDate(start) + " – " + Fmt.shortDate(end - 1), 16, u.ink));
        t.setGravity(android.view.Gravity.CENTER);
        t.setLayoutParams(Ui.share());
        ImageView next = u.icon(when, R.drawable.ic_next, "Later", () -> { back--; build(); });
        next.setEnabled(back > 0);
        next.setAlpha(back > 0 ? 1 : .25f);
        c.addView(when);
        u.margin(when, -8, -8, -8, 4);
        if (d.model != Proto.BM2) u.choice(c, new String[]{"v", "s", "t"}, new String[]{"Voltage", "Charge", "Temperature"}, what, v -> { what = v; build(); });

        boolean v = what.equals("v");
        String unit = v ? " V" : what.equals("s") ? " %" : a.cfg.fahrenheit() ? " °F" : " °C";
        int places = v ? 2 : 0;
        ChartView p = new ChartView(u, "Battery history", 220);
        p.gap = Math.max(days * 86400000.0 / 360 * 2.5, 600000);
        p.span = v ? .5 : 10;
        if (what.equals("s")) p.top = 100.0;
        p.empty = "Nothing recorded for this period";
        p.tip = q -> (q.hi - q.lo >= (v ? .015 : 1) ? Fmt.f(q.lo, places) + "–" + Fmt.f(q.hi, places) : Fmt.f(q.y, places)) + unit + ", "
                + (days == 1 ? a.fmt.time((long) q.x) : a.fmt.when((long) q.x));
        if (days == 1) for (int i = 0; i <= 24; i += 6) p.tick(start + i * 3600000.0, String.format(java.util.Locale.US, "%02d:00", i % 24));
        else for (int i = 0; i < days; i += days == 7 ? 1 : days == 30 ? 6 : 14) {
            long m = midnight(first + i);
            p.tick(m, days == 7 ? Fmt.weekday(m) : Fmt.shortDate(m));
        }
        p.set(r.pts, (double) start, (double) end);
        c.addView(p);
        if (!r.rows.isEmpty()) {
            u.figures(c, "Lowest", Fmt.f(r.lo, places) + unit, "Average", Fmt.f(r.avg, places) + unit, "Highest", Fmt.f(r.hi, places) + unit);
        }

        c = u.card(body);
        u.heading(c, "Download from the monitor");
        sync = u.small(c, "");
        syncLine();
        Flow b = u.flow(c, 10, 10);
        u.button(b, "Update now", false, () -> pull(false));
        u.button(b, "Fetch all 72 days", false, () -> pull(true));

        List<Data.Row> evs = new ArrayList<>();
        for (int i = r.rows.size() - 1; i >= 0; i--) if (r.rows.get(i).ev != 0) evs.add(r.rows.get(i));
        if (days > 7 || evs.isEmpty()) return;
        u.section(body, "Engine starts and stops");
        LinearLayout l = u.list(body);
        for (int i = 0; i < evs.size() && (allEvents || i < 10); i++) {
            Data.Row x = evs.get(i);
            u.text(u.item(l, x.ev == 1 ? "Started" : "Stopped", a.fmt.when(x.s * 1000), null), Fmt.volts(x.cv / 100.0), 16, u.ink);
        }
        if (evs.size() > 10 && !allEvents) u.item(l, "Show all " + evs.size(), null, () -> { allEvents = true; build(); });
    }

    private void pull(boolean full) {
        Live s = a.live.get(a.cur);
        if (s == null || !s.connected()) { a.toast("Connect to the monitor first."); return; }
        a.data.sync(a.cur, full);
        a.toast(full ? "Fetching. This can take a minute." : "Updating");
    }

    private void syncLine() {
        Live s = a.live.get(a.cur);
        wasSyncing = s != null && s.syncing;
        if (sync == null) return;
        sync.setText(s == null ? "Nothing downloaded yet." : s.syncing ? String.format(java.util.Locale.getDefault(), "Downloading: %,d readings so far", s.got)
                : !s.syncError.isEmpty() ? s.syncError : s.sync != 0 ? "Last updated " + Fmt.ago(s.sync) + "." : "Nothing downloaded yet.");
    }

    @Override void state(Live s) { if (s.id.equals(a.cur) && (s.syncing || wasSyncing)) syncLine(); }
    @Override void history(String id) { if (id.equals(a.cur)) build(); }

    private void export(Device d, long start, List<Data.Row> rows) {
        if (rows.isEmpty()) { a.toast("Nothing to export for this period."); return; }
        load(() -> {
            StringBuilder b = new StringBuilder("Date,Time,Voltage (V),Charge (%),Temperature (C),Event");
            java.text.SimpleDateFormat day = new java.text.SimpleDateFormat("yyyy-MM-dd,HH:mm", java.util.Locale.US);
            for (Data.Row r : rows) {
                b.append("\r\n").append(day.format(new java.util.Date(r.s * 1000))).append(',').append(r.cv / 100).append('.')
                        .append(r.cv / 10 % 10).append(r.cv % 10).append(',').append(d.model == Proto.BM2 ? "" : "" + r.soc).append(',').append(d.model == Proto.BM2 ? "" : "" + r.temp).append(',')
                        .append(r.ev == 1 ? "Engine start" : r.ev == 2 ? "Engine stop" : "");
            }
            return b.toString();
        }, s -> a.saveFile(Fmt.fileName(d, "history", start, ".csv"), "text/csv", s));
    }
}
