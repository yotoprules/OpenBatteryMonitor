package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.text.InputFilter;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** One drive: figures, notes and costs, and its route. */
final class TripScreen extends Screen {
    private static final String[] WHY = {"", "Commuting", "Office", "Meeting", "Customer visit", "Airport or travel", "Delivery", "Errands", "Leisure", "Other"};
    private final String id;
    private final Trip t;
    private List<Data.Point> track;
    private String kind, why, tolls, parking, text;
    private EditText tollBox, parkBox, textBox;

    TripScreen(MainActivity a, String id, Trip t) {
        super(a);
        this.id = id;
        this.t = t;
        kind = t.category();
        why = t.purpose();
        tolls = t.tolls() > 0 ? Fmt.f(t.tolls(), 2) : "";
        parking = t.parking() > 0 ? Fmt.f(t.parking(), 2) : "";
        text = t.text();
    }

    @Override void build() {
        Data from = a.data;
        if (track != null) show();
        else load(() -> from.track(id, t.from(), t.to()), r -> { track = r; show(); });
    }

    private void show() {
        Ui u = a.u;
        LinearLayout body = a.begin("Trip", null), c;
        a.mapTrouble(body);
        MapBox map = track.size() > 1 ? new MapBox(a, body, track, 304) : null;
        c = u.card(body);
        u.heading(c, Fmt.date(t.start));
        u.text(c, a.fmt.time(t.start) + (t.end != 0 ? " to " + a.fmt.time(t.end) : ""), 16, u.soft);
        u.figures(c, "Time", t.end == 0 ? "–" : Fmt.duration(t.minutes()), "Distance", t.km > 0 ? a.fmt.distance(t.km, 1) : "–",
                "Fuel cost", t.km > 0 ? a.fmt.money(t.fuel) : "–", "Average voltage", Fmt.volts(t.avg));
        if (t.acc + t.dec > 0) u.figures(c, "Hard accelerations", "" + t.acc, "Hard braking", "" + t.dec);

        c = u.card(body);
        u.margin(u.heading(c, "Notes and costs"), 0, 0, 0, 10);
        u.choice(c, TripsScreen.KINDS, TripsScreen.KIND_NAMES, kind, v -> kind = v);
        u.margin(u.text(c, "Purpose", 14, u.soft), 0, 0, 0, 4);
        List<String> names = new ArrayList<>(java.util.Arrays.asList(WHY));
        if (!names.contains(why)) names.add(why);
        int at = names.indexOf(why);
        String[] shown = names.toArray(new String[0]);
        shown[0] = "None";
        u.drop(c, "Purpose", shown, at, u.page, i -> why = names.get(i));
        LinearLayout two = u.row(), l = u.column(), r = u.column();
        c.addView(two, Ui.size(Ui.FILL, Ui.WRAP));
        two.addView(l, Ui.share());
        two.addView(r, Ui.share());
        u.margin(l, 0, 0, 6, 0);
        u.margin(r, 6, 0, 0, 0);
        tollBox = u.field(l, "Tolls (" + a.cfg.currency + ")", tolls, true);
        parkBox = u.field(r, "Parking (" + a.cfg.currency + ")", parking, true);
        tollBox.setHint("0.00");
        parkBox.setHint("0.00");
        textBox = u.field(c, "Notes", text, false);
        textBox.setFilters(new InputFilter[]{new InputFilter.LengthFilter(300)});
        if (t.total > 0) u.para(c, "Total cost " + a.fmt.money(t.total));
        u.button(c, "Save", true, this::save);

        if (map == null) return;
        c = u.card(body);
        u.margin(u.heading(c, "Route"), 0, 0, 0, 10);
        u.button(c, "Export route (GPX)", false, this::export).setLayoutParams(Ui.size(Ui.FILL, Ui.WRAP));
        map.saver(c);
    }

    @Override void keep() {
        if (tollBox == null) return;
        tolls = tollBox.getText().toString();
        parking = parkBox.getText().toString();
        text = textBox.getText().toString();
    }

    void save() {
        keep();
        double toll = Math.max(0, Fmt.num(tolls, 0)), park = Math.max(0, Fmt.num(parking, 0));
        JSONObject o = new JSONObject();
        try { o.put("cat", kind).put("why", why).put("toll", toll).put("park", park).put("text", text.trim()); }
        catch (JSONException e) { throw new IllegalStateException(e); }
        boolean any = !kind.isEmpty() || !why.isEmpty() || toll > 0 || park > 0 || !text.trim().isEmpty();
        Data to = a.data;
        a.load(() -> {
            if (t.note != null) to.deleteEvent(t.note.id);
            if (any) to.addEvent(id, "trip", t.note != null ? t.note.ts : t.start, o);
            return null;
        }, r -> a.toast("Saved"));
        a.back();
    }

    private void export() {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\"?>\n<gpx version=\"1.1\" creator=\"OpenBM\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><trkseg>\n");
        for (Data.Point p : track) {
            b.append("<trkpt lat=\"").append(p.lat).append("\" lon=\"").append(p.lon).append("\"><time>").append(f.format(new java.util.Date(p.s * 1000))).append("</time></trkpt>\n");
        }
        a.saveFile(Fmt.fileName(a.cfg.device(id), "route", t.start, ".gpx"), "application/gpx+xml", b.append("</trkseg></trk></gpx>").toString());
    }
}
