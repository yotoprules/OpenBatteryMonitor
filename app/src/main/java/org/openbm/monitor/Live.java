package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import org.json.JSONObject;

/** What a monitor is doing right now, as reported by MonitorService. */
final class Live {
    String id = "", fw = "", syncError = "";
    int link, rssi, got, expect, soc, temp, st, acc, dec, model;
    boolean syncing, typePending;
    /** When the last reading came; 0 if there has been none. */
    long t, sync;
    double v;

    static Live from(JSONObject o) {
        Live s = new Live();
        s.id = o.optString("id");
        s.fw = o.optString("fw");
        s.syncError = o.optString("syncError");
        s.link = o.optInt("link");
        s.rssi = o.optInt("rssi");
        s.got = o.optInt("got");
        s.expect = o.optInt("expect");
        s.soc = o.optInt("soc");
        s.temp = o.optInt("temp");
        s.st = o.optInt("st");
        s.model = o.optInt("model");
        s.acc = o.optInt("acc");
        s.dec = o.optInt("dec");
        s.syncing = o.optBoolean("syncing");
        s.typePending = o.optBoolean("typePending");
        s.t = o.optLong("t");
        s.sync = o.optLong("sync");
        s.v = o.optDouble("v", 0);
        return s;
    }

    Live copy() {
        Live s = new Live();
        s.id = id; s.fw = fw; s.syncError = syncError; s.link = link; s.rssi = rssi; s.got = got; s.expect = expect; s.soc = soc;
        s.temp = temp; s.st = st; s.acc = acc; s.dec = dec; s.model = model; s.syncing = syncing; s.typePending = typePending; s.t = t; s.sync = sync; s.v = v;
        return s;
    }

    boolean has() { return t != 0; }
    boolean connected() { return link == 2; }
}
