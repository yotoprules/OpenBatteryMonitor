package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import org.json.JSONObject;

import java.util.List;
import java.util.Map;

/** Where the screens get everything from: the phone, or the demo. */
interface Data {
    /** One saved reading. ev: 1 engine start, 2 engine stop. */
    final class Row {
        final long s; final int cv, soc, temp, ev, acc, dec;
        Row(long s, int cv, int soc, int temp, int ev, int acc, int dec) {
            this.s = s; this.cv = cv; this.soc = soc; this.temp = temp; this.ev = ev; this.acc = acc; this.dec = dec;
        }
    }

    final class Event {
        final long id, ts; final JSONObject d;
        Event(long id, long ts, JSONObject d) { this.id = id; this.ts = ts; this.d = d; }
    }

    final class Point {
        final long s; final double lat, lon;
        Point(long s, double lat, double lon) { this.s = s; this.lat = lat; this.lon = lon; }
    }

    final class Found {
        final String id, name; final int rssi; final boolean likely;
        Found(String id, String name, int rssi, boolean likely) { this.id = id; this.name = name; this.rssi = rssi; this.likely = likely; }
    }

    final class Env { boolean bt, btPerm, note, loc, locAlways, locOff, exempt; int sdk;
        /** The Wi-Fi in use; empty when its name is kept back, null for none. */
        String wifi;
        boolean locSwitch = true; }

    /** News for the screens, always on the main thread. */
    interface Listener {
        void state(Live s);
        void changed();
        void found(Found f);
        void history(String id);
        void crank(String id);
        void charge(String id, Proto.Charge c);
        void code(String id);
        void toast(String text);
    }

    boolean demo();
    String config();
    void saveConfig(String json);
    Env env();
    Map<String, Live> states();
    void find(boolean on);
    void sync(String id, boolean full);
    void chargeStep(String id, int step);
    void stop();

    // Called off the main thread.
    List<Row> history(String id, long from, long to);
    List<Event> events(String id, String kind, int limit);
    void addEvent(String id, String kind, long ts, JSONObject d);
    void deleteEvent(long row);
    List<Point> track(String id, long from, long to);
    void forget(String id);
}
