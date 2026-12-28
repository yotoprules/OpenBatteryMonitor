package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One drive, from an engine start to the next stop. Times in milliseconds. */
final class Trip {
    static final long HOUR = 3600000, EDGE = 120000;

    long start, end; // end is 0 when it was not recorded
    boolean open;
    double avg, km, fuel, total;
    int acc, dec;
    Data.Event note;
    final List<Data.Point> route = new ArrayList<>();
    private double sum;
    private int n;

    double minutes() { return end == 0 ? 0 : (end - start) / 60000.0; }
    private JSONObject d() { return note == null ? new JSONObject() : note.d; }
    String category() { return d().optString("cat"); }
    String purpose() { return d().optString("why"); }
    String text() { return d().optString("text"); }
    double tolls() { return d().optDouble("toll", 0); }
    double parking() { return d().optDouble("park", 0); }
    /** The stretch of time to look for a route in. */
    long from() { return start - EDGE; }
    long to() { return (end != 0 ? end : start + 6 * HOUR) + EDGE; }

    static double distance(Data.Point a, Data.Point b) {
        double r = Math.PI / 180, x = (b.lon - a.lon) * r * Math.cos((a.lat + b.lat) / 2 * r), y = (b.lat - a.lat) * r;
        return Math.hypot(x, y) * 6371;
    }

    /** Pairs each engine start with the next stop. rows are oldest first; the result is newest first. */
    static List<Trip> list(List<Data.Row> rows, long now) {
        List<Trip> out = new ArrayList<>();
        Trip t = null;
        for (Data.Row r : rows) {
            if (r.ev == 1) {
                if (t != null) t.shut(out);
                t = new Trip();
                t.start = r.s * 1000;
            }
            if (t == null) continue;
            t.sum += r.cv / 100.0;
            t.n++;
            if (r.ev == 2) {
                t.end = r.s * 1000;
                t.acc = r.acc;
                t.dec = r.dec;
                t.shut(out);
                t = null;
            }
        }
        if (t != null) {
            t.open = now - rows.get(rows.size() - 1).s * 1000 < 40 * 60000;
            t.shut(out);
        }
        Collections.reverse(out);
        return out;
    }

    private void shut(List<Trip> out) { avg = sum / n; out.add(this); }

    /** Adds distances, costs and notes. trips newest first, track oldest first. */
    static void complete(List<Trip> trips, List<Data.Point> track, List<Data.Event> notes, Device d) {
        int i = 0;
        for (int k = trips.size() - 1; k >= 0; k--) {
            Trip q = trips.get(k);
            double km = 0;
            Data.Point p = null;
            while (i < track.size() && track.get(i).s * 1000 < q.from()) i++;
            for (; i < track.size() && track.get(i).s * 1000 <= q.to(); i++) {
                if (p != null) km += distance(p, track.get(i));
                p = track.get(i);
                q.route.add(p);
            }
            q.km = km > .1 ? km : 0;
            q.fuel = q.km * d.fuel / 100 * d.price;
            for (Data.Event e : notes) if (Math.abs(e.ts - q.start) <= 300000) { q.note = e; break; }
            q.total = q.fuel + q.tolls() + q.parking();
        }
    }
}
