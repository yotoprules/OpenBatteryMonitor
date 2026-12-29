package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Settings, kept as the same JSON document the screens use. */
final class Config {
    private Config() {}

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("openbm", Context.MODE_PRIVATE); }

    static String raw(Context c) { return prefs(c).getString("config", "{}"); }

    static JSONObject load(Context c) {
        try {
            return new JSONObject(raw(c));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    static void save(Context c, String json) throws JSONException {
        prefs(c).edit().putString("config", new JSONObject(json).toString()).apply();
    }

    static JSONArray devices(JSONObject cfg) {
        JSONArray a = cfg.optJSONArray("devices");
        return a == null ? new JSONArray() : a;
    }

    static final int LOOK = 5;

    /** Minutes between looks at the batteries while the app is closed; 0 stays connected. */
    static int look(JSONObject cfg) { return cfg.optBoolean("always", old(cfg) == 0) ? 0 : minutes(cfg); }

    /** The chosen minutes, also while the app stays connected instead. */
    static int minutes(JSONObject cfg) {
        int old = old(cfg);
        return Math.max(1, Math.min(60, cfg.optInt("look", old > 0 ? old : LOOK)));
    }

    /** From 1.5, which always wrote its own default of 15 down: only another number was chosen. -1 for none. */
    private static int old(JSONObject cfg) { int n = cfg.optInt("check", -1); return n == 15 ? -1 : n; }

    static boolean shouldRun(Context c) {
        return devices(load(c)).length() > 0 && Compat.canUseBluetooth(c);
    }
}
