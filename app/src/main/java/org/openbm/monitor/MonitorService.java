package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.TriggerEvent;
import android.hardware.TriggerEventListener;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Connects to the monitors, saves what they send, and raises alarms. */
public class MonitorService extends Service {
    interface Ui { void push(String type, String json); }

    static MonitorService me;
    static Ui ui;
    private static final ArrayDeque<String> LOG = new ArrayDeque<String>();
    private static final int NOTE = 1;
    private static final long SYNC_EVERY = 30 * 60000L, SYNC_CLOSED = 6 * 3600000L;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService disk = Executors.newSingleThreadExecutor();
    private final Map<String, Monitor> monitors = new LinkedHashMap<String, Monitor>();
    private JSONObject cfg = new JSONObject();
    private NotificationManager notes;
    private boolean visible, ended;
    private AlarmManager clock;
    private PowerManager.WakeLock awake;
    private Wifi wifi;
    /** On a chosen Wi-Fi: with the app closed, nothing is searched for. */
    private boolean home;

    /** Moved on by the tests. */
    static long ahead;
    static long now() { return System.currentTimeMillis() + ahead; }

    static void log(String line) {
        synchronized (LOG) {
            LOG.add(new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date(now())) + " " + line);
            while (LOG.size() > 3000) LOG.poll();
        }
    }

    static String logText() {
        StringBuilder b = new StringBuilder();
        synchronized (LOG) { for (String s : LOG) b.append(s).append('\n'); }
        return b.toString();
    }

    private static void push(String type, JSONObject o) { if (ui != null) ui.push(type, o.toString()); }

    // ---------------------------------------------------------------- lifecycle

    @Override public IBinder onBind(Intent i) { return null; }

    static void makeChannels(Context c) {
        Compat.channel(c, "monitor", "Monitoring", "Shown while the app looks after your batteries", 2);
        Compat.channel(c, "alarm", "Battery alarms", "Voltage, charge, temperature and cranking warnings", 4);
        Compat.channel(c, "report", "Battery updates", "How your battery is doing, as often as you choose", 2);
    }

    @Override public void onCreate() {
        super.onCreate();
        notes = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        makeChannels(this);
        clock = (AlarmManager) getSystemService(ALARM_SERVICE);
        awake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OpenBM:look");
        awake.setReferenceCounted(false);
        wifi = new Wifi(this, h, new Runnable() { @Override public void run() { wifiChanged(); } });
        registerReceiver(radio, new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED));
        h.postDelayed(minute, 60000);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        cfg = Config.load(this);
        goForeground();
        if (!Config.shouldRun(this)) { stopSelf(); return START_NOT_STICKY; }
        me = this;
        reload();
        check("started");
        return START_STICKY;
    }

    private void goForeground() {
        Notification n = note();
        boolean gps = (cfg.optBoolean("gps") || !Wifi.names(cfg).isEmpty()) && Compat.has(this, "android.permission.ACCESS_FINE_LOCATION");
        // Below Android 12 the scan itself counts as using location.
        if (android.os.Build.VERSION.SDK_INT < 31) gps = Compat.has(this, "android.permission.ACCESS_FINE_LOCATION");
        if (gps && Compat.startForeground(this, NOTE, n, Compat.TYPE_LOCATION | Compat.TYPE_CONNECTED_DEVICE)) return;
        if (!Compat.startForeground(this, NOTE, n, Compat.TYPE_CONNECTED_DEVICE)) stopSelf();
    }

    @Override public void onDestroy() {
        ended = true;
        if (me == this) me = null;
        h.removeCallbacksAndMessages(null);
        stopChecks();
        stopScan();
        for (Monitor m : new ArrayList<Monitor>(monitors.values())) { m.wanted = false; m.link.close("stopped"); }
        monitors.clear();
        updateGps();
        wifi.stop();
        unregisterReceiver(radio);
        disk.shutdown();
        super.onDestroy();
    }

    /** The screen came or went. Without background monitoring the service leaves shortly after it. */
    void setVisible(boolean v) {
        boolean came = v && !visible, went = !v && visible;
        visible = v;
        h.removeCallbacks(leave);
        if (v) {
            stopChecks();
            restartScan = true;
            updateScan();
            goForeground();
            if (came) for (Monitor m : monitors.values()) {
                m.checked = m.still = false;
                m.drops = m.missed = 0;
                if (now() - m.lastSync > 5 * 60000) m.sync(false);
            }
        } else if (!background()) {
            h.postDelayed(leave, 20000);
        } else if (went) {
            linger = now() + 45000; // often it is only a glance at another app
            check("app closed");
        }
    }

    private final Runnable leave = new Runnable() { @Override public void run() { stopSelf(); } };

    private final Runnable minute = new Runnable() {
        @Override public void run() {
            long now = now();
            for (Monitor m : monitors.values()) {
                if (visible) m.link.askRssi();
                if (m.link.session != null && now - Math.max(m.lastSync, m.lastTry) > (visible ? SYNC_EVERY : SYNC_CLOSED)) m.sync(false);
            }
            if (now - scanStart > 8 * 60000) restartScan = true; // Android weakens scans left running
            updateScan();
            showNote();
            h.postDelayed(this, 60000);
        }
    };

    private final BroadcastReceiver radio = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int s = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0);
            if (s == BluetoothAdapter.STATE_TURNING_OFF || s == BluetoothAdapter.STATE_OFF) {
                scanning = null;
                for (Monitor m : monitors.values()) m.link.close("Bluetooth off");
            }
            if (s == BluetoothAdapter.STATE_ON) { updateScan(); check("Bluetooth on"); }
            if (ui != null) ui.push("env", "{}");
        }
    };

    /** Settings changed. */
    void reload() {
        cfg = Config.load(this);
        Map<String, JSONObject> want = new LinkedHashMap<String, JSONObject>();
        JSONArray a = Config.devices(cfg);
        for (int i = 0; i < a.length(); i++) {
            JSONObject d = a.optJSONObject(i);
            if (d != null && BluetoothAdapter.checkBluetoothAddress(d.optString("id"))) want.put(d.optString("id"), d);
        }
        for (String id : new ArrayList<String>(monitors.keySet())) {
            if (!want.containsKey(id)) {
                Monitor m = monitors.remove(id);
                m.wanted = false;
                m.link.close("removed");
            }
        }
        for (Map.Entry<String, JSONObject> e : want.entrySet()) {
            Monitor m = monitors.get(e.getKey());
            if (m == null) { m = new Monitor(e.getKey()); monitors.put(e.getKey(), m); }
            m.configure(e.getValue());
        }
        wifi.choose(cfg);
        wifiChanged();
        restartScan = true;
        updateScan();
        updateGps();
        showNote();
        if (monitors.isEmpty()) stopSelf();
    }

    // ---------------------------------------------------------------- checks while the app is closed

    /**
     * With the app closed the link is not kept up. Every so often the service looks for the monitors for a few
     * seconds, takes some readings and any engine start, and lets go again. It stays connected only while a drive is
     * being recorded, or when the settings say so. An alarm starts each check, because timers stop while the phone sleeps.
     */
    private static final long LOOK = 15000;
    /** Connections to one monitor in one check. On the edge of its reach they can keep failing. */
    private static final int TRIES = 2;
    private boolean checking, armed;
    private long scanUntil, linger, lastCheck, next;
    private int idle; // checks in a row, started by movement, that found nothing

    private static final long HOME = 15 * 60000L;

    /** Came to a chosen Wi-Fi, or left it. A drive being recorded is finished first. */
    private void wifiChanged() {
        boolean was = home;
        home = wifi.favourite();
        if (home == was) return;
        log(home ? "on a favourite Wi-Fi" : "left the favourite Wi-Fi");
        if (!home) for (Monitor m : monitors.values()) { m.drops = m.missed = 0; m.still = false; }
        if (ended || visible || !background()) return;
        if (home) {
            updateScan();
            check("to let go");
        } else {
            // A weak Wi-Fi can come and go.
            long wait = lastCheck + 60000 - now();
            if (wait <= 0) check("left the Wi-Fi"); else schedule(wait);
        }
        showNote();
    }

    private boolean linked() {
        for (Monitor m : monitors.values()) if (m.link.state != Link.OFF) return true;
        return false;
    }

    private boolean background() { return cfg.optBoolean("background", true); }
    /** Milliseconds between checks; 0 to stay connected. */
    private long every() { return Config.look(cfg) * 60000L; }

    void check(String why) {
        if (ended || visible || checking || !background()) return;
        home = wifi.favourite();
        if (home && !linked()) { schedule(HOME); showNote(); return; } // the alarm is only in case Android says nothing
        BluetoothAdapter a = adapter();
        if (a == null || !a.isEnabled() || !Compat.canUseBluetooth(this)) { schedule(pause()); return; }
        log("look: " + why);
        // Above the longest a check can take. The end of the check lets go much sooner.
        awake.acquire(5 * 60000L);
        checking = true;
        lastCheck = now();
        scanUntil = lastCheck + LOOK;
        for (Monitor m : monitors.values()) {
            m.checked = false;
            m.tries = 0;
            if (m.link.state == Link.ON) { m.since = lastCheck; m.lives = 0; }
        }
        restartScan = true;
        updateScan();
        h.removeCallbacks(beat);
        beat.run();
    }

    private final Runnable beat = new Runnable() {
        @Override public void run() {
            if (ended || visible) return;
            long now = now();
            boolean busy = false, holding = false;
            for (Monitor m : new ArrayList<Monitor>(monitors.values())) {
                if (!m.wanted || m.checked) continue;
                if (m.link.state == Link.OFF) busy |= !home && checking && now < scanUntil && m.tries < TRIES;
                else if (m.link.state == Link.CONNECTING) busy = true;
                else if (m.hold()) holding = true;
                else if (now < linger || !m.satisfied(now)) busy = true;
                else m.rest();
            }
            if (checking && !busy) endCheck();
            if (checking || busy || holding) h.postDelayed(this, checking ? 1000 : 5000);
        }
    };

    private void endCheck() {
        checking = false;
        boolean found = false;
        for (Monitor m : monitors.values()) {
            found |= m.checked || m.link.state == Link.ON;
            m.missed = m.checked || m.link.state == Link.ON ? 0 : m.missed + 1;
            // Lost and not found again: the waits grow until they reach the usual one.
            if (m.wanted && !m.checked && m.link.state == Link.OFF && m.drops > 0 && backoff(++m.drops) >= usual()) m.drops = 0;
        }
        idle = found ? 0 : idle + 1;
        updateScan();
        schedule(pause());
        watchMovement();
        showNote();
        awake.release();
    }

    private long usual() { return every() == 0 ? 5 * 60000L : every(); }
    private static long backoff(int drops) { return 60000L << Math.min(10, Math.max(0, drops - 2)); }

    private static final long AWAY = 10 * 60000L;

    private long pause() {
        if (home) return HOME;
        long p = usual();
        boolean away = true;
        int missed = 99;
        for (Monitor m : monitors.values()) if (m.wanted) {
            if (m.drops > 0) p = Math.min(p, backoff(m.drops));
            missed = Math.min(missed, m.missed);
            away &= m.missed > 2 && m.drops == 0;
        }
        // Searching costs the most, so with nothing in reach the waits grow, up to ten minutes.
        return away && every() != 0 ? Math.max(p, Math.min(AWAY, p << Math.min(8, missed - 2))) : p;
    }

    private PendingIntent alarmIntent() {
        return PendingIntent.getBroadcast(this, 1, new Intent(this, BootReceiver.class).setAction(BootReceiver.CHECK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void schedule(long ms) {
        if (ended || visible || !background()) return;
        next = SystemClock.elapsedRealtime() + ms;
        // Without the exemption from battery optimisation Android may be late, and allows few of these an hour while it sleeps.
        if (((PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName())) {
            try {
                clock.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, next, alarmIntent());
                return;
            } catch (SecurityException e) {
                log("exact alarm refused");
            }
        }
        clock.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, next, alarmIntent());
    }

    private void stopChecks() {
        checking = false;
        linger = 0;
        h.removeCallbacks(beat);
        clock.cancel(alarmIntent());
        SensorManager s = (SensorManager) getSystemService(SENSOR_SERVICE);
        if (armed) s.cancelTriggerSensor(movement, s.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION));
        armed = false;
        if (awake.isHeld()) awake.release();
    }

    /** To catch the start of a drive for its route, the phone's own motion detector brings the next check forward. */
    private void watchMovement() {
        boolean away = false; // moving may bring the monitor back within reach
        for (Monitor m : monitors.values()) away |= m.wanted && m.missed > 2;
        if (armed || home || !wantsGps() && !away) return;
        SensorManager s = (SensorManager) getSystemService(SENSOR_SERVICE);
        Sensor motion = s == null ? null : s.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION);
        armed = motion != null && s.requestTriggerSensor(movement, motion);
    }

    private final TriggerEventListener movement = new TriggerEventListener() {
        @Override public void onTrigger(TriggerEvent e) {
            armed = false;
            if (ended || visible || checking || home) return;
            for (Monitor m : monitors.values()) m.still = false;
            // Further apart while walking about with no monitor near
            long wait = lastCheck + Math.min(6, 3 + idle) * 60000L - now();
            if (wait <= 0) check("moving");
            else if (SystemClock.elapsedRealtime() + wait < next) schedule(wait);
        }
    };

    String stateJson() {
        JSONObject o = new JSONObject();
        try {
            for (Monitor m : monitors.values()) o.put(m.id, m.json());
        } catch (JSONException ignored) {}
        return o.toString();
    }

    void chargeStep(String id, int step) {
        Monitor m = monitors.get(id);
        if (m != null && m.link.session != null) m.link.session.requestCharge(step);
    }

    void sync(String id, boolean full) {
        Monitor m = monitors.get(id);
        if (m != null) m.sync(full);
    }

    // ---------------------------------------------------------------- finding monitors

    private ScanCallback scanning;
    private long scanStart;
    private boolean restartScan;
    private final Runnable scanLater = new Runnable() { @Override public void run() { updateScan(); } };

    private BluetoothAdapter adapter() {
        BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        return bm == null ? null : bm.getAdapter();
    }

    private void stopScan() {
        if (scanning == null) return;
        BluetoothAdapter a = adapter();
        BluetoothLeScanner s = a == null ? null : a.getBluetoothLeScanner();
        try { if (s != null) s.stopScan(scanning); } catch (RuntimeException ignored) {}
        scanning = null;
    }

    /** Scan while any wanted monitor is missing, though in the background only during a check; connect the moment one is heard, one at a time. */
    private void updateScan() {
        h.removeCallbacks(scanLater);
        if (ended) return;
        BluetoothAdapter a = adapter();
        if (a == null || !a.isEnabled() || !Compat.canUseBluetooth(this)) { scanning = null; return; }
        List<ScanFilter> f = new ArrayList<ScanFilter>();
        boolean busy = false;
        for (Monitor m : monitors.values()) {
            if (m.link.state == Link.CONNECTING) busy = true;
            if (m.wanted && m.link.state == Link.OFF && (visible || !m.checked && m.tries < TRIES)) f.add(new ScanFilter.Builder().setDeviceAddress(m.id).build());
        }
        if (!visible && (home || !(checking && now() < scanUntil))) f.clear();
        if (busy || f.isEmpty()) { stopScan(); return; }
        if (scanning != null && !restartScan) return;
        // Android blocks apps that start more than five scans in 30 seconds.
        long wait = scanStart + 6500 - now();
        if (wait > 0) { h.postDelayed(scanLater, wait); return; }
        stopScan();
        restartScan = false;
        BluetoothLeScanner s = a.getBluetoothLeScanner();
        if (s == null) return;
        scanStart = now();
        scanning = new ScanCallback() {
            @Override public void onScanResult(int type, final ScanResult r) {
                final ScanCallback from = this;
                h.post(new Runnable() {
                    @Override public void run() {
                        Monitor m = monitors.get(r.getDevice().getAddress());
                        if (scanning != from || m == null || !m.wanted || m.link.state != Link.OFF) return;
                        m.link.rssi = r.getRssi();
                        stopScan();
                        m.link.connect(r.getDevice());
                    }
                });
            }
            @Override public void onScanFailed(final int code) {
                final ScanCallback from = this;
                h.post(new Runnable() {
                    @Override public void run() {
                        log("scan failed " + code);
                        if (scanning == from) scanning = null;
                        h.postDelayed(scanLater, 30000);
                    }
                });
            }
        };
        try {
            s.startScan(f, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanning);
        } catch (RuntimeException e) {
            log("scan refused: " + e);
            scanning = null;
        }
    }

    // ---------------------------------------------------------------- one monitor

    private final class Monitor implements Link.Owner {
        final String id;
        final Link link = new Link(MonitorService.this, h, this);
        final AlarmEngine engine = new AlarmEngine();
        JSONObject dev = new JSONObject();
        boolean wanted, running, syncFull;
        Proto.Live last;
        long lastAt, lastSync, lastTry, runningSince, stoppedAt;
        String version = "", syncError = "";
        int got, expect;
        // For checks in the background: done with this time, on charge without moving, readings and failures so far
        boolean checked, still;
        int lives, drops, missed, tries;
        long since;

        Monitor(String id) {
            this.id = id;
            // "sync2" rather than "sync": history saved by 1.0 is fetched again with better times.
            lastSync = Config.prefs(MonitorService.this).getLong("sync2_" + id, 0);
        }

        void configure(JSONObject d) {
            dev = d;
            if (link.session != null) sendType();
            wanted = d.optBoolean("connect", true);
            if (!wanted) link.close("released");
        }

        /** From the settings, or as found out while nobody was looking. */
        @Override public int model() {
            int m = dev.optInt("model", Proto.BM7);
            return m != Proto.UNKNOWN ? m : Config.prefs(MonitorService.this).getInt("model_" + id, Proto.UNKNOWN);
        }

        @Override public void identified(int model) {
            Config.prefs(MonitorService.this).edit().putInt("model_" + id, model).apply();
            link.identified(model);
            tell();
        }

        /** Worth staying connected to with the app closed. */
        boolean hold() {
            if (every() == 0 && !home) return true;
            return running && wantsGps() && now() - Math.max(runningSince, movedAt) < STILL;
        }

        /** Everything this check came for has arrived. */
        boolean satisfied(long now) {
            if (now - since > 180000) return true;
            if (engine.pending) return now - since > 130000;
            return link.session != null && !link.session.busy() && lives >= 3;
        }

        void rest() {
            still |= running && wantsGps(); // the engine seems on but the car does not move: a charger, most likely
            checked = true;
            drops = missed = 0;
            link.close("rest");
        }

        String name() { return dev.optString("name", id); }
        int soc() { return last.soc; }

        /** A battery type chosen in the settings stays pending until the monitor confirms it. */
        boolean typePending() {
            long rev = dev.optLong("typeRev", 0);
            return rev != 0 && rev != Config.prefs(MonitorService.this).getLong("type_" + id, 0);
        }

        private void sendType() {
            if (!typePending()) return;
            JSONArray t = dev.optJSONArray("table");
            double[] table = null;
            if (t != null && t.length() == 11) {
                table = new double[11];
                for (int i = 0; i < 11; i++) table[i] = t.optDouble(i, 0);
            }
            link.session.requestType(dev.optInt("code"), table);
        }

        @Override public void typeSaved() {
            Config.prefs(MonitorService.this).edit().putLong("type_" + id, dev.optLong("typeRev", 0)).apply();
            log("battery type saved");
            tell();
            if (ui != null) ui.push("toast", JSONObject.quote("Battery type saved to the monitor"));
        }

        @Override public void charge(Proto.Charge c) {
            try {
                push("charge", new JSONObject().put("id", id).put("st", c.status).put("idle", c.idle)
                        .put("rev", c.load).put("ripple", c.rippleMv));
            } catch (JSONException ignored) {}
        }

        JSONObject json() throws JSONException {
            JSONObject o = new JSONObject().put("id", id).put("link", link.state).put("rssi", link.rssi)
                    .put("fw", version).put("sync", lastSync).put("syncing", link.session != null && link.session.syncing())
                    .put("got", got).put("expect", expect).put("syncError", syncError)
                    .put("typePending", typePending()).put("model", model());
            if (last != null) {
                o.put("t", lastAt).put("v", last.volts).put("soc", soc()).put("temp", last.temp)
                        .put("st", last.status).put("acc", last.accel).put("dec", last.decel);
            }
            return o;
        }

        private void tell() { try { push("state", json()); } catch (JSONException ignored) {} }

        void sync(boolean full) {
            syncFull = full;
            if (link.session == null) return;
            int n = historyWanted();
            if (n > 0) link.session.requestHistory(n);
            tell();
        }

        @Override public int historyWanted() {
            lastTry = now();
            long gap = now() - lastSync;
            if (!visible && !syncFull && gap >= 0 && gap < SYNC_CLOSED) return 0;
            if (syncFull || lastSync == 0 || gap < 0) return Proto.MAX_RECORDS;
            // Extra room: each engine stop adds a record that is not a time step.
            return (int) Math.min(Proto.MAX_RECORDS, gap / Proto.SLOT_MS * 12 / 10 + 40);
        }

        @Override public void state(Link l) {
            long now = now();
            if (l.state == Link.ON) {
                sendType();
                since = now;
                lives = 0;
                for (Monitor m : monitors.values()) if (m != this && m.wanted && !m.checked && m.link.state == Link.OFF) {
                    scanUntil = Math.max(scanUntil, now + 10000); // the others get their turn
                }
            }
            if (l.state == Link.OFF) {
                // The phone usually leaves the car soon after the engine stops.
                if (running) setRunning(false);
                restartScan = true;
                if (!visible && wanted && !checked) {
                    if (since > 0 && now - since > 5 * 60000) drops = 0;
                    drops++;
                    tries++;
                    // Lost while staying connected: look again at once the first time, then after growing waits.
                    if (!checking && drops == 1) h.post(new Runnable() { @Override public void run() { check("link lost"); } });
                    else if (!checking) schedule(pause());
                }
                since = 0;
            }
            tell();
            updateScan();
            showNote();
        }

        @Override public boolean write(byte[] d) { return link.write(d); }
        @Override public void log(String s) { MonitorService.log(id.substring(9) + " " + s); }
        @Override public void version(String s) { version = s; tell(); }
        @Override public void stalled() { link.close("monitor stopped answering"); }

        @Override public void live(Proto.Live l) {
            boolean first = last == null;
            last = l;
            lastAt = now();
            lives++;
            if (l.status == 2) {
                stoppedAt = 0;
                if (!running && !still) setRunning(true);
            } else if (!running) {
                still = false;
            } else {
                if (stoppedAt == 0) stoppedAt = lastAt;
                if (lastAt - stoppedAt > 20000) setRunning(false);
            }
            tell();
            alarms();
            if (first || !visible && lives == 3) showNote();
        }

        private void setRunning(boolean r) {
            running = r;
            stoppedAt = 0;
            if (r) { runningSince = now(); anchor = null; }
            else if (lastFix != null && lastFix.getTime() >= runningSince - 60000) {
                final Location at = lastFix;
                disk.execute(new Runnable() {
                    @Override public void run() {
                        Store.get(MonitorService.this).addEvent(id, "park", at.getTime(),
                                "{\"lat\":" + at.getLatitude() + ",\"lon\":" + at.getLongitude() + "}");
                    }
                });
            }
            updateGps();
        }

        @Override public void progress(int n, int of) {
            if (n / 400 != got / 400 || n == 0) { got = n; expect = of; tell(); if (n == 0) link.fast(true); }
            got = n;
        }

        @Override public void history(final List<Proto.Rec> recs, final long now, boolean complete) {
            log("history: " + recs.size() + " records" + (complete ? "" : ", no end marker"));
            link.fast(false);
            syncFull = false;
            syncError = "";
            disk.execute(new Runnable() {
                @Override public void run() {
                    String err = "";
                    try { Store.get(MonitorService.this).putHistory(id, recs); }
                    catch (RuntimeException e) { err = "Could not save: " + e.getMessage(); }
                    final String error = err;
                    h.post(new Runnable() {
                        @Override public void run() {
                            syncError = error;
                            if (error.isEmpty()) {
                                lastSync = now;
                                Config.prefs(MonitorService.this).edit().putLong("sync2_" + id, now).apply();
                            }
                            tell();
                            if (ui != null) ui.push("history", JSONObject.quote(id));
                        }
                    });
                }
            });
        }

        @Override public void historyFailed() {
            link.fast(false);
            syncError = "The monitor did not send its history. Move closer and try again.";
            tell();
        }

        @Override public void crank(final Proto.Crank c) {
            final StringBuilder b = new StringBuilder("{\"v\":").append(c.volts).append(",\"ms\":").append(c.durationMs)
                    .append(",\"st\":").append(c.status).append(",\"s\":[");
            for (int i = 0; i < c.samples.length; i++) b.append(i == 0 ? "" : ",").append(Math.round(c.samples[i] * 100));
            b.append("]}");
            disk.execute(new Runnable() {
                @Override public void run() {
                    Store.get(MonitorService.this).addEvent(id, "crank", c.time, b.toString());
                    if (ui != null) ui.push("crank", JSONObject.quote(id));
                }
            });
            JSONObject al = dev.optJSONObject("alarms");
            if (c.status == 2 && al != null && al.optBoolean("crank", true)) {
                alarm("crank", "Weak engine start", String.format(Locale.getDefault(),
                        "The battery dropped to %.2f V while cranking.", c.volts));
            }
        }

        private void alarms() {
            JSONObject al = dev.optJSONObject("alarms");
            engine.pending = false;
            if (al == null) return;
            update(al.optLong("every", 0) * 3600000);
            List<AlarmEngine.Rule> rules = new ArrayList<AlarmEngine.Rule>();
            rule(rules, al, "lowV", true, 0.1);
            rule(rules, al, "highV", false, 0.1);
            rule(rules, al, "lowSoc", true, 3);
            if (last.temp != Proto.NO_TEMP) { rule(rules, al, "lowT", true, 2); rule(rules, al, "highT", false, 2); }
            if (rules.isEmpty()) return;
            Map<String, Double> v = new HashMap<String, Double>();
            v.put("lowV", last.volts); v.put("highV", last.volts); v.put("lowSoc", (double) soc());
            v.put("lowT", (double) last.temp); v.put("highT", (double) last.temp);
            for (String k : engine.check(rules, v, al.optLong("delay", 30) * 1000,
                    al.optLong("repeat", 60) * 60000, lastAt)) {
                String title = k.equals("lowV") ? "Low voltage" : k.equals("highV") ? "High voltage"
                        : k.equals("lowSoc") ? "Low charge" : k.equals("lowT") ? "Battery is cold" : "Battery is hot";
                alarm(k, title, reading());
            }
        }

        /** The regular "how is it doing" message. */
        private void update(long every) {
            if (every <= 0) return;
            android.content.SharedPreferences p = Config.prefs(MonitorService.this);
            long since = lastAt - p.getLong("update_" + id, 0);
            if (since >= 0 && since < every) return;
            p.edit().putLong("update_" + id, lastAt).apply();
            String how = last.status == 2 ? "Charging" : last.status == 1 ? "Low battery" : "All fine";
            notes.notify((id + "update").hashCode(), Compat.builder(MonitorService.this, "report")
                    .setSmallIcon(R.drawable.ic_note).setContentTitle(name() + ": " + how).setContentText(reading())
                    .setContentIntent(open()).setAutoCancel(true).build());
        }

        private void rule(List<AlarmEngine.Rule> out, JSONObject al, String k, boolean below, double margin) {
            JSONObject r = al.optJSONObject(k);
            double limit = r == null ? Double.NaN : r.optDouble("val");
            if (r != null && r.optBoolean("on") && !Double.isNaN(limit)) out.add(new AlarmEngine.Rule(k, below, limit, margin));
        }

        String reading() {
            boolean f = "F".equals(cfg.optString("temp"));
            if (last.temp == Proto.NO_TEMP) return String.format(Locale.getDefault(), "%.2f V, %d %%", last.volts, soc());
            return String.format(Locale.getDefault(), "%.2f V, %d %%, %d °%s", last.volts, soc(),
                    f ? Math.round(last.temp * 1.8 + 32) : (long) last.temp, f ? "F" : "C");
        }

        private void alarm(String kind, String title, String text) {
            log("alarm " + kind + " " + text);
            notes.notify((id + kind).hashCode(), Compat.builder(MonitorService.this, "alarm")
                    .setSmallIcon(R.drawable.ic_note).setContentTitle(name() + ": " + title).setContentText(text)
                    .setContentIntent(open()).setAutoCancel(true).build());
        }
    }

    // ---------------------------------------------------------------- notification

    private PendingIntent open() {
        return PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private String stamp(java.text.DateFormat f, long t) {
        Date d = new Date(t);
        return (android.text.format.DateUtils.isToday(t) ? "" : new SimpleDateFormat("d MMM ", Locale.getDefault()).format(d)) + f.format(d);
    }

    private void showNote() { if (!ended) notes.notify(NOTE, note()); }

    private Notification note() {
        StringBuilder b = new StringBuilder();
        int on = 0;
        long seen = 0;
        java.text.DateFormat f = android.text.format.DateFormat.getTimeFormat(this);
        for (Monitor m : monitors.values()) {
            if (m.last == null || !m.wanted) continue;
            boolean now = m.link.state == Link.ON;
            if (now) on++;
            seen = Math.max(seen, m.lastAt);
            b.append(b.length() == 0 ? "" : "\n").append(m.name()).append(": ").append(m.reading());
            if (!now && monitors.size() > 1) b.append(", at ").append(stamp(f, m.lastAt));
        }
        String title = on == 1 ? "1 battery connected" : on > 1 ? on + " batteries connected"
                : home && !visible ? "Paused on your favourite Wi-Fi"
                : seen > 0 ? "Battery last seen at " + stamp(f, seen) : "Waiting for your battery monitor";
        return Compat.builder(this, "monitor").setSmallIcon(R.drawable.ic_note).setContentTitle(title)
                .setContentText(b.toString()).setStyle(new Notification.BigTextStyle().bigText(b.toString()))
                .setContentIntent(open()).setOngoing(true).setOnlyAlertOnce(true).build();
    }

    // ---------------------------------------------------------------- trips by GPS

    private boolean gpsOn;
    private Location lastFix, lastSaved, anchor;
    private long movedAt;
    /** Engine on without moving this long is taken for a battery charger. */
    private static final long STILL = 30 * 60000L;

    private boolean wantsGps() { return cfg.optBoolean("gps") && Compat.has(this, "android.permission.ACCESS_FINE_LOCATION"); }

    private void updateGps() {
        boolean want = false;
        for (Monitor m : monitors.values()) want |= m.running;
        want &= wantsGps();
        if (want == gpsOn) return;
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        try {
            if (want) lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 3000, 10, fixes, Looper.getMainLooper());
            else lm.removeUpdates(fixes);
            gpsOn = want;
            log("gps " + (want ? "on" : "off"));
        } catch (RuntimeException e) {
            log("gps refused: " + e);
        }
    }

    private final LocationListener fixes = new LocationListener() {
        @Override public void onLocationChanged(final Location l) {
            if (l.hasAccuracy() && l.getAccuracy() > 50) return;
            lastFix = l;
            if (anchor == null || l.distanceTo(anchor) > 100) { anchor = l; movedAt = now(); }
            if (lastSaved != null && l.getTime() - lastSaved.getTime() < 60000 && l.distanceTo(lastSaved) < 15) return;
            lastSaved = l;
            final List<String> ids = new ArrayList<String>();
            for (Monitor m : monitors.values()) if (m.running) ids.add(m.id);
            disk.execute(new Runnable() {
                @Override public void run() {
                    for (String id : ids) Store.get(MonitorService.this).addPoint(id, l.getTime(),
                            l.getLatitude(), l.getLongitude(), l.getSpeed() * 3.6);
                }
            });
        }
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) {}
    };
}
