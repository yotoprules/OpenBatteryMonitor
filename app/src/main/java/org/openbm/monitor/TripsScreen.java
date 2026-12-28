package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Drives, worked out from the monitor's engine starts and stops. */
final class TripsScreen extends Screen {
    static final String[] KINDS = {"b", "p", ""}, KIND_NAMES = {"Business", "Personal", "Unsorted"};
    private int days = 7, most = 8;
    /** Which kind to show; null for all. */
    private String kind;

    TripsScreen(MainActivity a) { super(a); }
    @Override int tab() { return 2; }

    static String kindName(String k) { return k.equals("b") ? "Business" : k.equals("p") ? "Personal" : ""; }

    @Override void build() {
        if (!a.haveDevice("Trips")) return;
        Data from = a.data;
        Device d = a.cfg.device(a.cur).copy();
        long now = System.currentTimeMillis(), since = now - days * 86400000L;
        load(() -> {
            List<Trip> r = Trip.list(from.history(d.id, since, now), now);
            if (!r.isEmpty()) Trip.complete(r, from.track(d.id, r.get(r.size() - 1).from(), now), from.events(d.id, "trip", 5000), d);
            return r;
        }, r -> show(d, since, now, r));
    }

    private void show(Device d, long since, long now, List<Trip> found) {
        Ui u = a.u;
        List<Trip> trips = new ArrayList<>();
        double km = 0, min = 0, cost = 0;
        for (Trip t : found) {
            if (kind != null && !t.category().equals(kind)) continue;
            trips.add(t);
            km += t.km; min += t.minutes(); cost += t.total;
        }
        LinearLayout body = a.begin("Trips", a.action("Export", () -> export(d, since, trips)));
        a.picker(body);
        u.choice(body, new String[]{"7", "30", "72"}, new String[]{"Week", "Month", "72 days"}, "" + days, v -> { days = Integer.parseInt(v); most = 8; build(); });
        if (!a.cfg.gps && !a.data.demo()) {
            LinearLayout c = u.card(body);
            u.heading(c, "Add routes and distance");
            u.para(c, "Trip times come from the monitor. For the map, distance, fuel cost and your parking spot, OpenBM can also use your phone's location while the engine runs. The record stays on this phone.");
            u.button(c, "Use my location", false, () -> { a.cfg.gps = true; a.save(); a.ask("location"); build(); });
        }
        if (!found.isEmpty()) {
            String[] names = new String[4];
            names[0] = "All trips (" + found.size() + ")";
            int at = 0;
            for (int i = 0; i < 3; i++) {
                int n = 0;
                for (Trip t : found) if (t.category().equals(KINDS[i])) n++;
                names[i + 1] = KIND_NAMES[i] + " (" + n + ")";
                if (KINDS[i].equals(kind)) at = i + 1;
            }
            u.drop(body, "Kind of trip", names, at, u.card, i -> { kind = i == 0 ? null : KINDS[i - 1]; build(); });
        }
        if (trips.isEmpty()) {
            LinearLayout c = u.card(body);
            u.heading(c, found.isEmpty() ? "No trips in this period" : "None of this kind");
            u.text(c, found.isEmpty() ? "Trips appear after the monitor's history has been downloaded." : "Open a trip to mark it as business or personal.", 16, u.soft);
            return;
        }
        LinearLayout p = u.pair(body), t = u.tile(p, R.drawable.ic_road, 0xffe8703a, null);
        u.text(t, km > 0 ? "Total distance" : "Total time", 13, u.soft);
        Ui.medium(u.text(t, km > 0 ? a.fmt.distance(km, 0) : Fmt.duration(min), 20, u.ink));
        t = u.tile(p, R.drawable.ic_money, 0xff0f9f5b, null);
        u.text(t, "Total cost", 13, u.soft);
        Ui.medium(u.text(t, cost > 0 ? a.fmt.money(cost) : "–", 20, u.ink));
        bars(u, u.card(body), trips, since, now, km > 0);
        a.mapTrouble(body);
        for (int i = 0; i < trips.size() && i < most; i++) card(u, body, d, trips.get(i));
        if (trips.size() > most) {
            TextView more = u.button(body, "Show more trips", false, () -> { scroll = a.scrolled(); most += 12; build(); });
            more.setLayoutParams(Ui.size(Ui.FILL, Ui.WRAP));
            u.margin(more, 0, 0, 0, 12);
        }
        u.small(body, "The monitor spots trips by voltage, so a mains charger can show up as one.");
    }

    /** Distance, or time where there is no distance, for each day; for each week over the full 72 days. */
    private void bars(Ui u, LinearLayout c, List<Trip> trips, long since, long now, boolean far) {
        int step = days > 31 ? 7 : 1, n = (days + step - 1) / step;
        double[] v = new double[n];
        String[] names = new String[n];
        for (int i = 0; i < n; i++) {
            long day = now - (long) (n - 1 - i) * step * 86400000L;
            names[i] = days == 7 ? Fmt.weekday(day) : days == 30 && i % 7 != 1 || days > 31 && i % 3 != 1 ? "" : Fmt.shortDate(day);
        }
        java.util.Calendar k = java.util.Calendar.getInstance();
        k.setTimeInMillis(now);
        k.set(java.util.Calendar.HOUR_OF_DAY, 0);
        k.set(java.util.Calendar.MINUTE, 0);
        k.set(java.util.Calendar.SECOND, 0);
        k.add(java.util.Calendar.DAY_OF_YEAR, 1);
        for (Trip t : trips) {
            int i = n - 1 - (int) ((k.getTimeInMillis() - t.start) / 86400000L / step);
            if (i >= 0 && i < n) v[i] += far ? t.km : t.minutes();
        }
        String what = (far ? "Distance" : "Driving time") + (step == 1 ? " each day" : " each week");
        u.margin(u.heading(c, what), 0, 0, 0, 8);
        c.addView(new BarsView(u, what, v, names, far ? x -> a.fmt.distance(x, 0) : Fmt::duration));
    }

    /** One trip: its route on the map, when it was, and its figures. */
    private void card(Ui u, LinearLayout body, Device d, Trip t) {
        LinearLayout c = u.card(body), in = u.column();
        c.setPadding(0, 0, 0, 0);
        c.setClipToOutline(true);
        if (t.route.size() > 1) c.addView(new MapView(u, a.maps, t.route, 180), Ui.size(Ui.FILL, Ui.WRAP));
        in.setPadding(u.dp(14), u.dp(11), u.dp(14), u.dp(12));
        c.addView(in, Ui.size(Ui.FILL, Ui.WRAP));
        c.setForeground(u.pressable(null, 14));
        c.setOnClickListener(v -> a.open(new TripScreen(a, d.id, t)));
        c.setAccessibilityDelegate(Ui.BUTTON);
        String when = a.fmt.when(t.start) + (t.end == 0 ? "" : " to " + a.fmt.time(t.end));
        Ui.medium(u.text(in, when, 16, u.ink));
        if (!t.category().isEmpty() || !t.text().isEmpty()) {
            u.text(in, kindName(t.category()) + (t.category().isEmpty() || t.text().isEmpty() ? "" : ", ") + t.text(), 14, u.soft);
        }
        u.figures(in, "Distance", t.km > 0 ? a.fmt.distance(t.km, 1) : "–", "Time", t.end == 0 ? (t.open ? "Running" : "Not recorded") : Fmt.duration(t.minutes()),
                "Cost", t.total > 0 ? a.fmt.money(t.total) : "–");
        if (t.acc + t.dec > 0) u.margin(u.text(in, "Hard accelerations " + t.acc + ", hard braking " + t.dec, 14, u.soft), 0, 6, 0, 0);
    }

    private void export(Device d, long since, List<Trip> trips) {
        if (trips.isEmpty()) { a.toast("No trips to export."); return; }
        String m = " (" + a.cfg.currency + ")";
        StringBuilder b = new StringBuilder();
        String[] head = {"Start", "End", "Minutes", a.cfg.miles() ? "Distance (miles)" : "Distance (km)", "Category", "Purpose", "Fuel" + m, "Tolls" + m,
                "Parking" + m, "Total" + m, "Notes", "Average voltage (V)", "Hard accelerations", "Hard braking"};
        for (int i = 0; i < head.length; i++) b.append(i == 0 ? "" : ",").append(Fmt.csv(head[i], false));
        for (Trip t : trips) {
            b.append("\r\n").append(stamp(t.start)).append(',').append(stamp(t.end)).append(',').append(t.end == 0 ? "" : "" + Math.round(t.minutes()))
                    .append(',').append(t.km > 0 ? Fmt.f(a.cfg.miles() ? t.km * Fmt.MILES : t.km, 1) : "").append(',').append(kindName(t.category()))
                    .append(',').append(Fmt.csv(t.purpose(), true)).append(',').append(money(t.fuel)).append(',').append(money(t.tolls()))
                    .append(',').append(money(t.parking())).append(',').append(money(t.total)).append(',').append(Fmt.csv(t.text(), true))
                    .append(',').append(Fmt.f(t.avg, 2)).append(',').append(t.acc).append(',').append(t.dec);
        }
        a.saveFile(Fmt.fileName(d, "trips", since, ".csv"), "text/csv", b.toString());
    }

    private static String money(double v) { return v > 0 ? Fmt.f(v, 2) : ""; }
    private static String stamp(long t) { return t == 0 ? "" : Fmt.iso(t) + " " + Fmt.iso24(t); }

    @Override void history(String id) { if (id.equals(a.cur)) build(); }
}
