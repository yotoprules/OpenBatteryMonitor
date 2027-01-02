package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.*;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.shadows.*;

import java.util.*;
import java.util.concurrent.TimeUnit;

/** The real service on a pretend radio: how often it searches, connects and lets go with the app closed. */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = {24, 34}, shadows = ServiceTest.Radio.class)
public class ServiceTest {
    /** Robolectric's pretend connection only answers from Android 8. This makes it do so on Android 7 too. Nothing older can be simulated. */
    @org.robolectric.annotation.Implements(BluetoothGatt.class)
    public static class Radio extends ShadowBluetoothGatt {
        @org.robolectric.annotation.Implementation @Override protected boolean requestConnectionPriority(int p) { return true; }
        @org.robolectric.annotation.Implementation @Override protected boolean requestMtu(int n) { return super.requestMtu(n); }
        @org.robolectric.annotation.Implementation @Override protected boolean discoverServices() { return super.discoverServices(); }
        @org.robolectric.annotation.Implementation @Override protected List<BluetoothGattService> getServices() { return super.getServices(); }
        @org.robolectric.annotation.Implementation @Override protected BluetoothGattService getService(UUID u) { return super.getService(u); }
        @org.robolectric.annotation.Implementation @Override protected boolean setCharacteristicNotification(BluetoothGattCharacteristic c, boolean on) { return super.setCharacteristicNotification(c, on); }
        @org.robolectric.annotation.Implementation @Override protected boolean readRemoteRssi() { return super.readRemoteRssi(); }
        @org.robolectric.annotation.Implementation @Override protected boolean writeDescriptor(BluetoothGattDescriptor d) { return super.writeDescriptor(d); }
        @org.robolectric.annotation.Implementation @Override protected boolean writeCharacteristic(BluetoothGattCharacteristic c) { return super.writeCharacteristic(c); }
    }

    static final String ID = "50:54:7B:12:34:56";
    static final String LIVE = "d155070010005c04ec00000000000000", CHARGING = "d155070010025c058c00000000000000", LOW = "d15507001001140 45000000000000000".replace(" ", "");
    ServiceController<MonitorService> ctl;
    MonitorService s;
    Application app;
    BluetoothDevice dev;
    boolean near = true;
    String reading = LIVE;
    int connections, drops, historyAsked;
    long searched, connected, next;
    BluetoothGatt up;
    final List<String> sent = new ArrayList<>();
    final Deque<byte[]> replies = new ArrayDeque<>();

    void begin(String more) {
        app = RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions("android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT", "android.permission.ACCESS_FINE_LOCATION");
        BluetoothAdapter a = ((BluetoothManager) app.getSystemService(Context.BLUETOOTH_SERVICE)).getAdapter();
        shadowOf(a).setEnabled(true);
        dev = a.getRemoteDevice(ID);
        // History was fetched just now
        Config.prefs(app).edit().putLong("sync2_" + ID, MonitorService.now())
                .putString("config", "{\"v\":2" + more + ",\"devices\":[{\"id\":\"" + ID + "\",\"name\":\"Car\",\"alarms\":{\"lowV\":{\"on\":true,\"val\":11.8},\"delay\":30}}]}").commit();
        ctl = Robolectric.buildService(MonitorService.class).create().startCommand(0, 1);
        s = ctl.get();
    }

    @After public void end() { if (ctl != null) ctl.destroy(); }

    ShadowBluetoothLeScanner air() {
        return shadowOf(((BluetoothManager) app.getSystemService(Context.BLUETOOTH_SERVICE)).getAdapter().getBluetoothLeScanner());
    }

    /** Lets time go by in fifths of a second, with the monitor behaving as the real one does. */
    void pass(long ms) {
        ShadowAlarmManager al = shadowOf((AlarmManager) app.getSystemService(Context.ALARM_SERVICE));
        for (long t = 0; t < ms; t += 200) {
            MonitorService.ahead += 200;
            shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS);
            ShadowAlarmManager.ScheduledAlarm n = al.peekNextScheduledAlarm();
            if (n != null && n.getTriggerAtMs() <= SystemClock.elapsedRealtime()) { al.fireAlarm(n); shadowOf(Looper.getMainLooper()).idle(); }
            if (up != null && shadowOf(up).isClosed()) up = null;
            if (!air().getScanCallbacks().isEmpty()) {
                searched += 200;
                if (near && up == null && searched % 2000 == 0) for (ScanCallback c : new ArrayList<>(air().getScanCallbacks()))
                    c.onScanResult(1, new ScanResult(dev, null, -90, 0));
            }
            List<BluetoothGatt> g = shadowOf(dev).getBluetoothGatts();
            BluetoothGatt last = g.isEmpty() ? null : g.get(g.size() - 1);
            if (last != null && last != up && !shadowOf(last).isClosed() && near) { up = last; connections++; join(); }
            if (up != null) { connected += 200; talk(); }
        }
    }

    void join() {
        BluetoothGattService f = new BluetoothGattService(Link.SERVICE, 0);
        f.addCharacteristic(new BluetoothGattCharacteristic(Link.WRITE, BluetoothGattCharacteristic.PROPERTY_WRITE, 16));
        BluetoothGattCharacteristic in = new BluetoothGattCharacteristic(Link.NOTIFY, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 1);
        in.addDescriptor(new BluetoothGattDescriptor(Link.CCCD, 17));
        f.addCharacteristic(in);
        ShadowBluetoothGatt q = shadowOf(up);
        q.addDiscoverableService(f);
        q.allowCharacteristicNotification(in);
        shadowOf(dev).simulateGattConnectionChange(0, BluetoothProfile.STATE_CONNECTED);
        shadowOf(Looper.getMainLooper()).idle();
        next = 0;
    }

    byte[] seen;
    int saved;
    long lastSaved() { return Config.prefs(app).getLong("sync2_" + ID, 0); }
    void talk() {
        byte[] w = shadowOf(up).getLatestWrittenBytes();
        if (w != null && w.length == 16 && w != seen) {
            seen = w;
            String c = Proto.hex(Proto.decrypt(w));
            sent.add(c);
            if (c.startsWith("d15501")) reply("d1550102021125000000000000000000");
            if (c.startsWith("d15503")) reply("d15503ff000000000000000000000000");
            if (c.startsWith("d15507")) reply("d15507ff000000000000000000000000");
            if (c.startsWith("d15505")) { historyAsked++; reply("d1550500010000000000000000000000"); reply("53b620f0000000000000000000000000"); reply("fffefe00000000000000000000000000"); }
            if (c.startsWith("d15507")) next = SystemClock.elapsedRealtime() + 1000;
        }
        // Saving takes real time, while an hour here takes a moment
        if (historyAsked > saved && replies.isEmpty() && up != null) {
            saved = historyAsked;
            for (int i = 0; i < 300 && lastSaved() < MonitorService.now() - 60000; i++) { try { Thread.sleep(10); } catch (InterruptedException e) {} shadowOf(Looper.getMainLooper()).idle(); }
        }
        if (next != 0 && SystemClock.elapsedRealtime() >= next) { next += 1000; reply(reading); }
        while (up != null && !replies.isEmpty()) {
            BluetoothGattCharacteristic in = new BluetoothGattCharacteristic(Link.NOTIFY, 16, 1);
            in.setValue(replies.poll());
            shadowOf(up).getGattCallback().onCharacteristicChanged(up, in);
            shadowOf(Looper.getMainLooper()).idle();
        }
    }
    void reply(String h) {
        byte[] b = new byte[h.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
        replies.add(Proto.encrypt(b));
    }
    void lose() { drops++; near = false; shadowOf(dev).simulateGattConnectionChange(8, BluetoothProfile.STATE_DISCONNECTED); up = null; shadowOf(Looper.getMainLooper()).idle(); }
    void zero() { connections = 0; searched = connected = 0; historyAsked = saved = 0; sent.clear(); }
    String notice(String channelText) {
        for (Notification n : shadowOf((NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE)).getAllNotifications())
            if ((n.extras.getString("android.title") + "").contains(channelText)) return n.extras.getString("android.title") + "|" + n.extras.getCharSequence("android.text");
        return null;
    }
    boolean awake() { PowerManager.WakeLock w = ShadowPowerManager.getLatestWakeLock(); return w != null && w.isHeld(); }

    @Test public void restsWhileTheAppIsClosed() {
        begin(",\"look\":15"); pass(60000);
        assertEquals(1, connections); assertNull("let go", up); assertFalse(awake());
        assertTrue(notice("last seen"), notice("last seen").contains("12.60 V, 92 %"));
        zero(); pass(4 * 3600000);
        assertEquals("every quarter of an hour", 16, connections, 1);
        assertTrue("connected for " + connected, connected < 16 * 12000); assertTrue("searched for " + searched, searched < 16 * 6000);
        assertEquals("history can wait", 0, historyAsked); assertTrue("engine starts are fetched", sent.toString().contains("d15503"));
        zero(); pass(3 * 3600000); assertEquals("until six hours are up", 1, historyAsked);
        System.out.println("closed, 1 h: connected " + connected / 3000 + " s, searching " + searched / 3000 + " s");
    }

    @Test public void staysConnectedWhileOpen() {
        begin(""); s.setVisible(true); pass(10000); assertEquals(1, connections); assertNotNull(up);
        zero(); pass(3600000); assertEquals(0, connections); assertNotNull("never let go", up); assertEquals(3600000, connected, 1000); assertTrue(historyAsked >= 1);
        lose(); near = true; pass(15000); assertNotNull("straight back", up);
        s.setVisible(false); pass(20000); assertNotNull("a glance elsewhere", up); s.setVisible(true); pass(120000); assertNotNull(up);
        s.setVisible(false); pass(70000); assertNull(up); assertFalse(awake());
        zero(); s.setVisible(true); pass(10000); assertNotNull("opening connects at once", up);
    }

    @Test public void notFound() {
        near = false; begin(",\"look\":15"); zero(); pass(60000); pass(4 * 3600000);
        assertTrue("searched for " + searched, searched <= 17 * 16000); assertTrue(searched >= 14 * 8000); assertEquals(0, connections); assertFalse(awake());
        near = true; pass(16 * 60000); assertEquals(1, connections);
    }

    @Test public void alwaysOnBacksOff() {
        begin(",\"always\":true"); pass(60000); assertNotNull(up); assertFalse("no need to hold the phone awake", awake());
        zero(); pass(3600000); assertEquals("one connection all along", 0, connections); assertEquals(3600000, connected, 1000);
        // On the edge of the range: every link is lost after 20 seconds
        zero(); int n = 0;
        for (long t = 0; t < 3600000; t += 1000) { near = true; pass(1000); if (up != null && ++n % 20 == 0) lose(); }
        assertTrue("connected again " + connections + " times in an hour", connections <= 16);
    }

    @Test public void recordsADrive() {
        begin(",\"gps\":true"); pass(60000); assertNull(up);
        reading = CHARGING; pass(16 * 60000); assertNotNull("stays for the drive", up);
        assertFalse(shadowOf((android.location.LocationManager) app.getSystemService(Context.LOCATION_SERVICE)).getLocationUpdateListeners().isEmpty());
        long t = SystemClock.elapsedRealtime();
        for (int i = 0; i < 40; i++) { move(51 + i * .01); pass(60000); }
        assertNotNull("still driving", up);
        zero(); reading = LIVE; pass(40000); assertNull("engine off", up); assertEquals(0, connections);
        assertTrue(shadowOf((android.location.LocationManager) app.getSystemService(Context.LOCATION_SERVICE)).getLocationUpdateListeners().isEmpty());
        for (int i = 0; i < 200 && Store.get(app).events(ID, "park", 5).isEmpty(); i++) try { Thread.sleep(10); } catch (InterruptedException e) {}
        assertEquals("parked", 1, Store.get(app).events(ID, "park", 5).size());
        // A charger looks like a running engine, but goes nowhere
        reading = CHARGING; pass(60 * 60000); assertNull("let go of the charger", up);
        zero(); pass(2 * 3600000); assertTrue("connected for " + connected, connected < 25 * 12000);
    }
    void move(double lat) {
        android.location.Location l = new android.location.Location("gps");
        l.setLatitude(lat); l.setLongitude(0); l.setAccuracy(5); l.setTime(MonitorService.now()); l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        shadowOf((android.location.LocationManager) app.getSystemService(Context.LOCATION_SERVICE)).simulateLocation(l);
    }

    @Test public void alarmsStillCome() {
        begin(""); pass(60000); assertNull(notice("Low voltage"));
        reading = LOW; pass(17 * 60000);
        assertNotNull("told at the first look", notice("Low voltage")); assertNull(up); assertFalse(awake());
    }

    @Test public void fiveMinutesToBeginWith() {
        begin(",\"check\":15"); pass(60000); zero(); pass(3600000); assertEquals(12, connections, 1);
        System.out.println("closed, every 5: connected " + connected / 1000 + " s, searching " + searched / 1000 + " s");
    }

    @Test public void everyMinute() {
        begin(",\"look\":1"); pass(60000); zero(); pass(3600000); assertEquals(55, connections, 6); assertEquals(0, historyAsked);
        System.out.println("closed, every 1: connected " + connected / 1000 + " s, searching " + searched / 1000 + " s");
        near = false; pass(30 * 60000); zero(); pass(3 * 3600000);
        System.out.println("closed, every 1, away 1 h: searching " + searched / 3000 + " s");
        assertTrue("searched for " + searched, searched <= 19 * 16000);
        near = true; pass(11 * 60000); assertTrue("found again", connections >= 1);
        zero(); pass(10 * 60000); assertEquals("and back to every minute", 9, connections, 2);
        // Barely in reach: each link is lost after two seconds
        zero(); int n = 0;
        for (long t = 0; t < 3600000; t += 1000) { near = true; pass(1000); if (up != null && ++n % 2 == 0) lose(); }
        System.out.println("closed, every 1, edge: " + connections + " connections, searching " + searched / 1000 + " s");
        assertTrue("connected " + connections + " times", connections < 60);
    }

    @Test public void onTimeWhenExempt() {
        begin(",\"look\":1"); shadowOf((PowerManager) app.getSystemService(Context.POWER_SERVICE)).setIgnoringBatteryOptimizations(app.getPackageName(), true);
        pass(150000);
        assertEquals("exact", 0, shadowOf((AlarmManager) app.getSystemService(Context.ALARM_SERVICE)).peekNextScheduledAlarm().getWindowLengthMs());
    }

    final List<android.net.Network> nets = new ArrayList<>();
    void wifi(String name) {
        ShadowConnectivityManager m = shadowOf((android.net.ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE));
        android.net.wifi.WifiManager w = (android.net.wifi.WifiManager) app.getSystemService(Context.WIFI_SERVICE);
        w.setWifiEnabled(true);
        shadowOf(w.getConnectionInfo()).setSSID(name == null ? "<unknown ssid>" : name);
        shadowOf(w.getConnectionInfo()).setNetworkId(name == null ? -1 : 3);
        for (android.net.ConnectivityManager.NetworkCallback c : m.getNetworkCallbacks()) {
            for (android.net.Network n : nets) c.onLost(n);
            if (name != null) { nets.add(ShadowNetwork.newInstance(70 + nets.size())); c.onAvailable(nets.get(nets.size() - 1)); }
        }
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void pausesOnFavouriteWifi() {
        begin(",\"look\":1,\"wifi\":[\"Home\"]"); pass(60000); assertTrue(connections > 0); pass(40000);
        wifi("Home"); pass(15000); assertNull(up); zero(); pass(3 * 3600000);
        assertEquals("no searching at home", 0, searched); assertEquals(0, connections); assertFalse(awake());
        assertTrue(notice("Paused on your favourite Wi-Fi").contains("12.60 V"));
        s.setVisible(true); pass(10000); assertNotNull("opening the app connects", up); pass(600000); assertNotNull("and stays", up);
        s.setVisible(false); pass(70000); assertNull("closed again", up); zero(); pass(3600000); assertEquals(0, searched);
        wifi(null); pass(15000); assertEquals("connects when the phone leaves", 1, connections); zero(); pass(3600000); assertEquals(55, connections, 6);
        // A weak Wi-Fi that comes and goes does not make it search all the time
        zero(); for (int i = 0; i < 180; i++) { wifi("Home"); pass(10000); wifi(null); pass(10000); }
        System.out.println("closed, flickering Wi-Fi 1 h: " + connections + " connections, searching " + searched / 1000 + " s"); assertTrue(connections <= 62);
    }

    @Test public void onlyThatWifi() {
        begin(",\"wifi\":[\"Home\"]"); pass(60000); wifi("Cafe"); zero(); pass(3600000); assertEquals("another network", 12, connections, 1);
        wifi("<unknown ssid>"); zero(); pass(3600000); assertEquals("a name kept back", 12, connections, 1);
        Config.prefs(app).edit().putString("config", Config.raw(app).replace("Home", "Cafe")).commit(); wifi("Cafe"); s.reload();
        zero(); pass(3600000); assertEquals("once chosen", 0, connections);
        wifi("<unknown ssid>"); s.reload(); zero(); near = true; pass(3600000); assertTrue("a new network without a name", connections > 0);
    }

    @Test public void letsGoOnWifi() {
        begin(",\"always\":true,\"wifi\":[\"Home\"]"); pass(60000); assertNotNull(up);
        wifi("Home"); pass(15000); assertNull("also when always connected", up); zero(); pass(3600000); assertEquals(0, searched);
        wifi(null); pass(75000); assertNotNull(up); pass(3600000); assertNotNull(up);
    }

    @Test public void finishesTheDriveOnWifi() {
        begin(",\"look\":1,\"gps\":true,\"wifi\":[\"Home\"]"); pass(40000); reading = CHARGING; pass(120000); assertNotNull(up);
        for (int i = 0; i < 5; i++) { move(51 + i * .01); pass(60000); }
        wifi("Home"); pass(60000); assertNotNull("engine still on", up); zero();
        reading = LIVE; pass(40000); assertNull("parked", up); pass(3600000); assertEquals(0, searched);
    }

    @Test public void backgroundOff() {
        begin(",\"background\":false"); zero(); pass(3600000); assertEquals(0, searched); assertEquals(0, connections);
    }

    @Test public void wokenAfterBeingStopped() {
        begin(""); pass(60000); ctl.destroy(); ctl = null; assertNull(MonitorService.me);
        new BootReceiver().onReceive(app, new android.content.Intent(BootReceiver.CHECK));
        assertEquals(MonitorService.class.getName(), shadowOf(app).getNextStartedService().getComponent().getClassName());
    }
}
