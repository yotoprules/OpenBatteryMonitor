package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Everything chosen in the app. */
final class Settings {
    String temp = "C", theme = "auto", currency = "£", dist = "km";
    boolean background = true, gps, map = true, migrated;
    /** Minutes between looks at the batteries while the app is closed, unless it is always connected. */
    int look = Config.LOOK;
    boolean always, awake;
    /** Names of the Wi-Fi networks to pause on. */
    final List<String> wifi = new ArrayList<>();
    final List<Device> devices = new ArrayList<>();

    static Settings from(String json) {
        Settings s = new Settings();
        JSONObject o;
        try { o = new JSONObject(json); } catch (JSONException e) { return s; }
        s.temp = o.optString("temp", s.temp);
        s.theme = o.optString("theme", s.theme);
        s.currency = o.optString("currency", s.currency);
        s.dist = o.optString("dist", s.dist);
        s.background = o.optBoolean("background", true);
        s.look = Config.minutes(o);
        s.always = Config.look(o) == 0;
        s.awake = o.optBoolean("awake");
        s.gps = o.optBoolean("gps");
        s.map = o.optBoolean("map", true);
        s.wifi.addAll(new java.util.TreeSet<>(Wifi.names(o)));
        JSONArray a = Config.devices(o);
        for (int i = 0; i < a.length(); i++) {
            if (a.optJSONObject(i) == null) continue;
            Device d = Device.from(a.optJSONObject(i));
            // 1.0 kept the battery type in the app only, with other meanings.
            if (o.optInt("v") != 2) { d.type = "monitor"; d.method = "volt"; d.use = "car"; d.table = null; d.typeRev = 0; s.migrated = true; }
            s.devices.add(d);
        }
        return s;
    }

    String json() {
        try {
            JSONArray a = new JSONArray();
            for (Device d : devices) a.put(d.json());
            return new JSONObject().put("v", 2).put("temp", temp).put("theme", theme).put("currency", currency).put("dist", dist)
                    .put("background", background).put("look", look).put("always", always).put("awake", awake).put("gps", gps).put("map", map).put("wifi", new JSONArray(wifi)).put("devices", a).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    Device device(String id) {
        for (Device d : devices) if (d.id.equals(id)) return d;
        return null;
    }

    boolean miles() { return dist.equals("mi"); }
    boolean fahrenheit() { return temp.equals("F"); }
}
