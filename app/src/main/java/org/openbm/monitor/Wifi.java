package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.content.Context;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Notices when the phone joins or leaves one of the chosen Wi-Fi networks. */
final class Wifi {
    private final Context c;
    private final Handler h;
    private final Runnable changed;
    /** The networks the phone is on. Names are kept, because Android only gives them out while location is on. */
    private final Map<Network, String> on = new LinkedHashMap<Network, String>();
    private Set<String> chosen = new HashSet<String>();
    private ConnectivityManager.NetworkCallback watching;

    Wifi(Context c, Handler h, Runnable changed) { this.c = c; this.h = h; this.changed = changed; }

    /** Only watches when there is something to watch for. */
    void choose(JSONObject cfg) {
        chosen = names(cfg);
        if (chosen.isEmpty()) { stop(); return; }
        if (watching != null) return;
        final ConnectivityManager.NetworkCallback w = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network n) { tell(this, n, true); }
            @Override public void onLost(Network n) { tell(this, n, false); }
        };
        try {
            manager(c).registerNetworkCallback(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), w);
            watching = w;
        } catch (RuntimeException e) {
            MonitorService.log("Wi-Fi not watched: " + e);
        }
    }

    private void tell(final ConnectivityManager.NetworkCallback from, final Network n, final boolean here) {
        h.post(new Runnable() {
            @Override public void run() {
                if (watching != from) return;
                if (here) on.put(n, ""); else on.remove(n);
                changed.run();
            }
        });
    }

    void stop() {
        on.clear();
        if (watching == null) return;
        try { manager(c).unregisterNetworkCallback(watching); } catch (RuntimeException ignored) {}
        watching = null;
    }

    /** On one of the chosen networks. A network that cannot be named does not count. */
    boolean favourite() {
        if (on.isEmpty()) return false;
        String now = name(c);
        if (on.size() == 1 && now != null && !now.isEmpty()) on.put(on.keySet().iterator().next(), now);
        for (String s : on.values()) if (chosen.contains(s)) return true;
        return now != null && chosen.contains(now);
    }

    static Set<String> names(JSONObject cfg) {
        Set<String> s = new HashSet<String>();
        JSONArray a = cfg.optJSONArray("wifi");
        for (int i = 0; a != null && i < a.length(); i++) if (!a.optString(i).isEmpty()) s.add(a.optString(i));
        return s;
    }

    private static ConnectivityManager manager(Context c) { return (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE); }

    /** The name of the Wi-Fi in use; empty when Android keeps it back, and null without Wi-Fi. */
    static String name(Context c) {
        try {
            WifiManager m = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo i = m == null || !m.isWifiEnabled() ? null : m.getConnectionInfo();
            if (i == null || i.getNetworkId() == -1 && !joined(c)) return null;
            String s = i.getSSID();
            if (s == null || s.isEmpty() || s.equals("<unknown ssid>")) return "";
            return s.length() > 1 && s.startsWith("\"") && s.endsWith("\"") ? s.substring(1, s.length() - 1) : s;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean joined(Context c) {
        ConnectivityManager m = manager(c);
        for (Network n : m.getAllNetworks()) {
            NetworkCapabilities k = m.getNetworkCapabilities(n);
            if (k != null && k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return true;
        }
        return false;
    }

    /** The phone's own location switch. */
    static boolean locationOn(Context c) {
        LocationManager m = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        return m.isProviderEnabled(LocationManager.GPS_PROVIDER) || m.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
    }
}
