package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pretend monitors for "Try the demo". Nothing here is saved or sent anywhere. */
final class DemoData implements Data {
    private static final String[] IDS = {"D0:00:00:00:00:01", "D0:00:00:00:00:02", "D0:00:00:00:00:03"};
    private static final int[] VOLTS = {12, 24, 6};

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Listener out;
    private final Map<String, List<Row>> hist = new HashMap<>();
    private final Map<String, List<long[]>> drives = new HashMap<>();
    private final Map<String, List<Event>> events = new HashMap<>();
    private final Map<String, Live> live = new HashMap<>();
    private Settings cfg = new Settings();
    private long seed = 7, nextId = 1;
    private boolean ended, finding;
    /** Pretends that the engine is running. */
    boolean engine;

    DemoData(Listener out) {
        this.out = out;
        String[] names = {"Demo car", "Demo lorry"};
        for (int i = 0; i < 2; i++) cfg.devices.add(new Device(IDS[i], names[i], VOLTS[i]));
        for (int i = 0; i < 3; i++) build(IDS[i], VOLTS[i]);
        h.postDelayed(beat, 1000);
    }

    private double rnd() { seed = seed * 16807 % 2147483647; return seed / 2147483647.0; }

    private void build(String id, int volts) {
        double k = volts / 12.0, soc = 88;
        List<Row> rows = new ArrayList<>(52000);
        List<long[]> trips = new ArrayList<>();
        long now = System.currentTimeMillis() / 120000 * 120, started = 0;
        int drive = 0;
        Calendar c = Calendar.getInstance();
        for (long t = now - 72 * 86400; t <= now; t += 120) {
            c.setTimeInMillis(t * 1000);
            double hr = c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60.0;
            int day = c.get(Calendar.DAY_OF_WEEK);
            boolean work = day != Calendar.SATURDAY && day != Calendar.SUNDAY;
            int temp = (int) Math.round(7 + 5 * Math.sin((hr - 9) / 24 * 6.28) + 3 * Math.sin(t / 5e5));
            if (drive == 0 && (work ? Math.abs(hr - 8.1) < .02 || Math.abs(hr - 17.6) < .02 : Math.abs(hr - 11.2) < .02)) {
                drive = 9 + (int) (rnd() * 16);
                rows.add(new Row(t, (int) Math.round(1412 * k), (int) Math.round(soc), temp, 1, 0, 0));
                started = t;
            } else if (drive > 0) {
                soc = Math.min(98, soc + .55);
                if (--drive == 0) {
                    rows.add(new Row(t, (int) Math.round(1290 * k), (int) Math.round(soc), temp, 2, (int) (rnd() * 5), (int) (rnd() * 6)));
                    trips.add(new long[]{started, t});
                } else {
                    rows.add(new Row(t, (int) Math.round((1418 + rnd() * 18) * k), (int) Math.round(soc), temp, 0, 0, 0));
                }
            } else {
                soc = Math.max(42, soc - .0085);
                rows.add(new Row(t, (int) Math.round((1190 + soc + rnd() * 3) * k), (int) Math.round(soc), temp, 0, 0, 0));
            }
        }
        hist.put(id, rows);
        drives.put(id, trips);
        int n = 0;
        for (int i = trips.size() - 1; volts > 6 && i >= 0 && n < 6; i--, n++) {
            double low = n == 4 ? 9.1 : 9.9 + rnd() * .5;
            try {
                put(id, "crank", trips.get(i)[0] * 1000, new JSONObject().put("v", Device.round(low * k))
                        .put("ms", 760 + (int) (rnd() * 300)).put("st", low < 9.6 ? 2 : 1).put("s", wave(k, low)));
            } catch (JSONException e) { throw new IllegalStateException(e); }
        }
        try {
            if (!trips.isEmpty()) put(id, "park", trips.get(trips.size() - 1)[1] * 1000, new JSONObject().put("lat", 51.4779).put("lon", -.0015));
        } catch (JSONException e) { throw new IllegalStateException(e); }
        Row l = rows.get(rows.size() - 1);
        Live s = new Live();
        s.id = id; s.link = 2; s.rssi = -61; s.fw = "2.2"; s.sync = System.currentTimeMillis() - 240000; s.t = System.currentTimeMillis();
        s.v = l.cv / 100.0; s.soc = l.soc; s.temp = l.temp; s.acc = 3; s.dec = 2;
        live.put(id, s);
    }

    private JSONArray wave(double k, double low) {
        JSONArray a = new JSONArray();
        for (int i = 0; i < 352; i++) {
            double v = i < 8 ? 12.48 : i < 90 ? low + 1.1 * (1 - Math.exp(-(i - 8) / 30.0)) + .28 * Math.sin(i / 2.6)
                    : 12.2 + 1.7 * (1 - Math.exp(-(i - 90) / 90.0));
            a.put(Math.round((v + rnd() * .04) * 100 * k));
        }
        return a;
    }

    private final Runnable beat = new Runnable() {
        @Override public void run() {
            if (ended) return;
            for (Device d : cfg.devices) {
                Live s = live.get(d.id);
                if (s == null || !d.connect) continue;
                List<Row> r = hist.get(d.id);
                s.t = System.currentTimeMillis();
                s.v = Device.round((engine ? 14.2 * d.volts / 12 : r.get(r.size() - 1).cv / 100.0) + (rnd() - .5) * .03);
                s.st = engine ? 2 : 0;
                out.state(s.copy());
            }
            h.postDelayed(this, 1000);
        }
    };

    private final Runnable search = new Runnable() {
        @Override public void run() {
            if (ended || !finding) return;
            for (String id : IDS) out.found(new Found(id, "BM300 Pro", -50 - (int) (rnd() * 30), true));
            out.found(new Found("AA:BB:CC:11:22:33", "Headphones", -70, false));
            h.postDelayed(this, 600);
        }
    };

    @Override public boolean demo() { return true; }
    @Override public String config() { return cfg.json(); }
    @Override public void saveConfig(String json) { cfg = Settings.from(json); }

    @Override public Env env() {
        Env e = new Env();
        e.bt = e.btPerm = e.note = e.loc = e.locAlways = true;
        e.sdk = 34;
        e.wifi = "Home";
        return e;
    }

    @Override public Map<String, Live> states() {
        Map<String, Live> m = new LinkedHashMap<>();
        for (Device d : cfg.devices) {
            if (!live.containsKey(d.id)) continue;
            Live s = live.get(d.id).copy();
            if (!d.connect) s.link = 0;
            m.put(d.id, s);
        }
        return m;
    }

    @Override public void find(boolean on) {
        h.removeCallbacks(search);
        finding = on;
        if (on) h.postDelayed(search, 600);
    }

    @Override public void sync(final String id, boolean full) {
        final Live s = live.get(id);
        s.syncing = true; s.got = 0; s.expect = Proto.MAX_RECORDS;
        out.state(s.copy());
        h.postDelayed(new Runnable() {
            @Override public void run() {
                if (ended) return;
                s.got += 4000;
                if (s.got >= s.expect) { s.syncing = false; s.sync = System.currentTimeMillis(); }
                out.state(s.copy());
                if (s.syncing) h.postDelayed(this, 150); else out.history(id);
            }
        }, 150);
    }

    @Override public void chargeStep(String id, int step) {
        if (step != 3) return;
        h.postDelayed(() -> {
            if (ended) return;
            Proto.Charge c = new Proto.Charge();
            double k = cfg.device(id) == null ? 1 : cfg.device(id).volts / 12.0;
            c.status = 1; c.idle = 14.12 * k; c.load = 14.26 * k; c.rippleMv = 12;
            out.charge(id, c);
        }, 2000);
    }

    @Override public void stop() { ended = true; h.removeCallbacksAndMessages(null); }

    @Override public List<Row> history(String id, long from, long to) {
        List<Row> r = new ArrayList<>();
        if (hist.containsKey(id)) for (Row x : hist.get(id)) if (x.s * 1000 >= from && x.s * 1000 <= to) r.add(x);
        return r;
    }

    private synchronized void put(String id, String kind, long ts, JSONObject d) {
        List<Event> l = events.get(id + kind);
        if (l == null) events.put(id + kind, l = new ArrayList<>());
        l.add(new Event(nextId++, ts, d));
        Collections.sort(l, (a, b) -> Long.compare(b.ts, a.ts));
    }

    @Override public synchronized List<Event> events(String id, String kind, int limit) {
        List<Event> l = events.get(id + kind);
        return l == null ? new ArrayList<>() : new ArrayList<>(l.subList(0, Math.min(limit, l.size())));
    }

    @Override public void addEvent(String id, String kind, long ts, JSONObject d) { put(id, kind, ts, d); }

    @Override public synchronized void deleteEvent(long row) {
        for (List<Event> l : events.values()) for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).id == row) l.remove(i);
    }

    @Override public List<Point> track(String id, long from, long to) {
        List<Point> r = new ArrayList<>();
        if (drives.containsKey(id)) for (long[] d : drives.get(id)) {
            if (d[0] * 1000 < from - 60000 || d[1] * 1000 > to + 60000) continue;
            double lat = 51.4779, lon = -.0015;
            int i = 0;
            for (long t = d[0]; t <= d[1]; t += 20, i++) {
                r.add(new Point(t, lat, lon));
                lat += .0014 * Math.cos(i / 17.0 + d[0] % 6);
                lon += .0022 * Math.sin(.6 + i / 29.0 + d[0] % 6);
            }
        }
        return r;
    }

    @Override public void forget(String id) {}
}
