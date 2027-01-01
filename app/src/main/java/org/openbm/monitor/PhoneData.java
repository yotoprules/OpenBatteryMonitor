package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The real thing: MonitorService for what is happening now, Store for what has been. */
@SuppressLint("MissingPermission") // checked in Compat.canUseBluetooth
final class PhoneData implements Data, MonitorService.Ui {
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Context c;
    private final Listener out;
    private final Runnable settingsChanged;
    private ScanCallback finder;
    /** Set while the demo is showing; only notices get through. */
    boolean muted;

    PhoneData(Context c, Listener out, Runnable settingsChanged) { this.c = c; this.out = out; this.settingsChanged = settingsChanged; }

    @Override public void push(final String type, final String json) {
        h.post(() -> {
            if (muted && !type.equals("toast")) return;
            try {
                if (type.equals("env")) { out.changed(); return; }
                if (type.equals("state") || type.equals("charge")) {
                    JSONObject o = new JSONObject(json);
                    if (type.equals("state")) { out.state(Live.from(o)); return; }
                    Proto.Charge r = new Proto.Charge();
                    r.status = o.optInt("st"); r.idle = o.optDouble("idle", 0); r.load = o.optDouble("rev", 0); r.rippleMv = o.optInt("ripple");
                    out.charge(o.optString("id"), r);
                    return;
                }
                String text = new JSONArray("[" + json + "]").getString(0);
                if (type.equals("history")) out.history(text);
                else if (type.equals("crank")) out.crank(text);
                else if (type.equals("toast")) out.toast(text);
            } catch (JSONException e) {
                android.util.Log.w("OpenBM", "unreadable " + type, e);
            }
        });
    }

    @Override public boolean demo() { return false; }
    @Override public String config() { return Config.raw(c); }

    @Override public void saveConfig(String json) {
        try { Config.save(c, json); } catch (JSONException e) { throw new IllegalStateException(e); }
        settingsChanged.run();
    }

    private BluetoothAdapter adapter() {
        BluetoothManager m = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    @Override public Env env() {
        Env e = new Env();
        BluetoothAdapter a = adapter();
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        e.sdk = Build.VERSION.SDK_INT;
        e.bt = a != null && a.isEnabled();
        e.btPerm = Compat.canUseBluetooth(c);
        e.note = e.sdk < 33 || Compat.has(c, "android.permission.POST_NOTIFICATIONS");
        e.loc = Compat.has(c, "android.permission.ACCESS_FINE_LOCATION");
        e.locAlways = e.sdk < 29 || Compat.has(c, "android.permission.ACCESS_BACKGROUND_LOCATION");
        e.locOff = e.sdk < 31 && !lm.isProviderEnabled(LocationManager.GPS_PROVIDER) && !lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        e.exempt = ((android.os.PowerManager) c.getSystemService(Context.POWER_SERVICE)).isIgnoringBatteryOptimizations(c.getPackageName());
        e.wifi = Wifi.name(c);
        e.locSwitch = Wifi.locationOn(c);
        return e;
    }

    @Override public Map<String, Live> states() {
        Map<String, Live> m = new LinkedHashMap<>();
        if (MonitorService.me == null) return m;
        try {
            JSONObject o = new JSONObject(MonitorService.me.stateJson());
            for (Iterator<String> i = o.keys(); i.hasNext(); ) { String id = i.next(); m.put(id, Live.from(o.getJSONObject(id))); }
        } catch (JSONException ignored) {}
        return m;
    }

    @Override public void find(boolean on) {
        BluetoothAdapter a = adapter();
        BluetoothLeScanner s = a == null || !Compat.canUseBluetooth(c) ? null : a.getBluetoothLeScanner();
        if (finder != null && s != null) {
            try { s.stopScan(finder); } catch (RuntimeException ignored) {}
        }
        finder = null;
        if (!on || s == null) return;
        finder = new ScanCallback() {
            @Override public void onScanResult(int t, ScanResult r) {
                String name = r.getScanRecord() == null ? null : r.getScanRecord().getDeviceName();
                List<ParcelUuid> u = r.getScanRecord() == null ? null : r.getScanRecord().getServiceUuids();
                if (name != null && Proto.jumpStarter(name)) return;
                boolean likely = name != null && Proto.monitorName(name)
                        || u != null && u.contains(new ParcelUuid(Link.SERVICE));
                Found f = new Found(r.getDevice().getAddress(), name == null ? "" : name, r.getRssi(), likely);
                h.post(() -> { if (finder != null) out.found(f); });
            }
            @Override public void onScanFailed(int code) {
                h.post(() -> out.toast("Bluetooth search failed (" + code + "). Wait a moment and try again."));
            }
        };
        try {
            s.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), finder);
        } catch (RuntimeException e) {
            finder = null;
            out.toast("Bluetooth search could not start. Wait a moment and try again.");
        }
    }

    @Override public void sync(String id, boolean full) { if (MonitorService.me != null) MonitorService.me.sync(id, full); }
    @Override public void chargeStep(String id, int step) { if (MonitorService.me != null) MonitorService.me.chargeStep(id, step); }
    @Override public void stop() { find(false); }

    @Override public List<Row> history(String id, long from, long to) { return Store.get(c).history(id, from, to); }
    @Override public List<Event> events(String id, String kind, int limit) { return Store.get(c).events(id, kind, limit); }
    @Override public void addEvent(String id, String kind, long ts, JSONObject d) { Store.get(c).addEvent(id, kind, ts, d.toString()); }
    @Override public void deleteEvent(long row) { Store.get(c).deleteEvent(row); }
    @Override public List<Point> track(String id, long from, long to) { return Store.get(c).track(id, from, to); }

    @Override public void forget(String id) {
        Store.get(c).forget(id);
        Config.prefs(c).edit().remove("sync2_" + id).remove("type_" + id).remove("model_" + id).apply();
    }
}
