package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** One battery and its settings. Kept in the same JSON form since 1.0, which MonitorService also reads. */
final class Device {
    static final class Limit { boolean on; double val; Limit(boolean on, double val) { this.on = on; this.val = val; } }

    static final String[] TYPES = {"monitor", "lead", "agm", "efb", "gel", "li", "leadc", "lic"};
    static final String[] TYPE_NAMES = {"Leave as set in the monitor", "Standard lead-acid", "AGM", "EFB", "Gel", "Lithium",
            "Custom lead-acid", "Custom lithium"};

    String id, name, type = "monitor", method = "volt", use = "car";
    /** Proto.BM7 and so on; UNKNOWN until the first connection. */
    int model = Proto.BM7;
    int volts = 12, code, delay = 30, repeat = 60, every;
    double[] table;
    boolean connect = true, crank = true;
    double fuel = 7, price = 1.45;
    long typeRev;
    final Map<String, Limit> limits = new LinkedHashMap<>();

    Device(String id, String name, int volts) {
        this.id = id; this.name = name; this.volts = volts;
        double k = volts / 12.0;
        limits.put("lowV", new Limit(true, round(11.8 * k)));
        limits.put("highV", new Limit(true, round(15.2 * k)));
        limits.put("lowSoc", new Limit(false, 30));
        limits.put("lowT", new Limit(false, -15));
        limits.put("highT", new Limit(false, 60));
    }

    static double round(double v) { return Math.round(v * 100) / 100.0; }

    static Device from(JSONObject o) {
        Device d = new Device(o.optString("id"), o.optString("name", o.optString("id")), o.optInt("volts", 12));
        d.model = o.optInt("model", Proto.BM7); // the only kind before 1.5
        d.type = o.optString("type", "monitor");
        d.method = o.optString("method", "volt");
        d.use = o.optString("use", "car");
        d.connect = o.optBoolean("connect", true);
        d.fuel = o.optDouble("fuel", 7);
        d.price = o.optDouble("price", 1.45);
        d.code = o.optInt("code");
        d.typeRev = o.optLong("typeRev");
        JSONArray t = o.optJSONArray("table");
        if (t != null && t.length() == 11) {
            d.table = new double[11];
            for (int i = 0; i < 11; i++) d.table[i] = t.optDouble(i, 0);
        }
        if (d.custom() && d.table == null) d.table = startTable(d.volts);
        JSONObject a = o.optJSONObject("alarms");
        if (a != null) {
            for (Map.Entry<String, Limit> e : d.limits.entrySet()) {
                JSONObject l = a.optJSONObject(e.getKey());
                if (l == null) continue;
                e.getValue().on = l.optBoolean("on");
                e.getValue().val = l.optDouble("val", e.getValue().val);
            }
            d.crank = a.optBoolean("crank", true);
            d.delay = a.optInt("delay", 30);
            d.repeat = a.optInt("repeat", 60);
            d.every = a.optInt("every", 0);
        }
        return d;
    }

    JSONObject json() {
        try {
            JSONObject a = new JSONObject().put("crank", crank).put("delay", delay).put("repeat", repeat).put("every", every);
            for (Map.Entry<String, Limit> e : limits.entrySet()) {
                a.put(e.getKey(), new JSONObject().put("on", e.getValue().on).put("val", e.getValue().val));
            }
            JSONObject o = new JSONObject().put("id", id).put("name", name).put("model", model).put("volts", volts).put("type", type)
                    .put("method", method).put("use", use).put("connect", connect).put("fuel", fuel).put("price", price)
                    .put("code", code).put("typeRev", typeRev).put("alarms", a);
            if (table != null) {
                JSONArray t = new JSONArray();
                for (double v : table) t.put(v);
                o.put("table", t);
            }
            return o;
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    Device copy() { return from(json()); }

    boolean lithium() { return type.equals("li") || type.equals("lic"); }
    boolean custom() { return type.equals("leadc") || type.equals("lic"); }

    /** The Ancel app's starting tables for a custom battery: 100 %, 90 % ... 0 %. */
    static double[] startTable(int volts) {
        if (volts == 6) return new double[]{6.35, 6.29, 6.26, 6.22, 6.19, 6.16, 6.13, 6.10, 6.07, 6.03, 6.00};
        if (volts == 24) return new double[]{25.40, 25.14, 25.02, 24.88, 24.76, 24.64, 24.50, 24.40, 24.26, 24.12, 24.00};
        return new double[]{12.90, 12.80, 12.70, 12.60, 12.50, 12.40, 12.30, 12.20, 12.10, 12.00, 11.90};
    }

    void setVolts(int v) {
        if (v == volts) return;
        for (String k : new String[]{"lowV", "highV"}) limits.get(k).val = round(limits.get(k).val * v / volts);
        volts = v;
        if (table != null) table = startTable(v);
    }

    void setType(String t) {
        type = t;
        table = custom() ? startTable(volts) : null;
    }

    boolean tableFalls() {
        for (int i = 1; table != null && i < table.length; i++) if (table[i] >= table[i - 1]) return false;
        return true;
    }

    /** The code the monitor expects: voltage digit, then battery kind. */
    int typeCode() {
        boolean volt = !method.equals("smart");
        int k = type.equals("agm") ? 2 : type.equals("leadc") ? (volt ? 4 : 3) : type.equals("li") ? 5
                : type.equals("lic") ? (volt ? 7 : 6) : 1;
        // The BM6 is for 12 V only and has no other uses
        if (model == Proto.BM6) return k;
        return (volts == 6 ? 1 : volts == 24 ? 3 : 2) * 16 + k + (use.equals("store") ? 7 : 0);
    }

    /** Marks the battery type for sending to the monitor if it differs from what was saved before. */
    void stampType(Device old, long now) {
        if (type.equals("monitor")) { typeRev = 0; return; }
        boolean same = old.type.equals(type) && old.method.equals(method) && old.use.equals(use) && old.volts == volts
                && Arrays.equals(old.table, table);
        if (same && typeRev != 0) return;
        code = typeCode();
        typeRev = now;
    }
}
