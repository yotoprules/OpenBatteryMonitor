package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Walks through every screen as a finger would, on Android's own drawing code. Run with tests/screens.sh */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 34, qualifiers = "en-rGB-w400dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreensTest {
    ActivityController<MainActivity> ctl;
    MainActivity a;
    String prefix = "";

    static final String REAL = "50:54:7B:12:34:56";

    void start(String config) {
        android.content.Context c = RuntimeEnvironment.getApplication();
        if (config != null) org.openbm.monitor.Config.prefs(c).edit().putString("config", config).commit();
        ctl = Robolectric.buildActivity(MainActivity.class).setup();
        a = ctl.get();
        a.maps.server = new Tiles(c);
        a.maps.server.allowed = a.cfg.map;
        settle();
    }

    /** The real map server, asked only once for each square: answers are kept in build/tiles. */
    static class Tiles extends MapServer {
        static boolean offline; static int asked;
        Tiles(android.content.Context c) { super(c, "test"); }
        @Override byte[] open(String address) throws IOException {
            asked++;
            if (offline) throw new IOException("offline");
            File f = new File(System.getProperty("shots"), "../tiles/" + address.replaceAll("[^A-Za-z0-9]+", "_"));
            if (!f.exists()) { byte[] b = super.open(address); f.getParentFile().mkdirs(); java.nio.file.Files.write(f.toPath(), b); return b; }
            return java.nio.file.Files.readAllBytes(f.toPath());
        }
    }

    void demo() { start(null); tap("Try the demo"); settle(); }

    @After public void end() { if (ctl != null) ctl.pause().stop().destroy(); }

    /** Lets storage finish and the screen catch up. */
    void settle() {
        for (int round = 0; round < 3; round++) {
            final boolean[] done = {false};
            a.load(() -> null, r -> done[0] = true);
            for (int i = 0; i < 2000 && !done[0]; i++) {
                shadowOf(Looper.getMainLooper()).idle();
                try { Thread.sleep(2); } catch (InterruptedException e) { throw new RuntimeException(e); }
            }
            assertTrue("storage never finished", done[0]);
        }
        for (int i = 0; i < 6000 && !a.maps.idle(); i++) {
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS);
            try { Thread.sleep(5); } catch (InterruptedException e) { throw new RuntimeException(e); }
        }
        assertTrue("map never finished", a.maps.idle());
        layout();
    }

    void pass(long ms) { shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS); settle(); }

    void layout() { shadowOf(Looper.getMainLooper()).idle(); }

    static boolean seen(View v) { return v.isShown(); }

    List<View> all() { List<View> l = new ArrayList<>(); walk(a.getWindow().getDecorView(), l); return l; }
    static void walk(View v, List<View> out) {
        out.add(v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) walk(((ViewGroup) v).getChildAt(i), out);
    }

    TextView text(String s) {
        for (View v : all()) if (v instanceof TextView && seen(v) && ((TextView) v).getText().toString().equals(s)) return (TextView) v;
        throw new AssertionError("not on screen: " + s + "\nscreen has: " + words());
    }
    String words() {
        StringBuilder b = new StringBuilder();
        for (View v : all()) if (v instanceof TextView && seen(v)) b.append(((TextView) v).getText()).append(" | ");
        return b.toString();
    }
    void has(String s) { assertTrue("missing: " + s + "\nscreen has: " + words(), words().contains(s)); }
    void hasNot(String s) { assertFalse("should not show: " + s, words().contains(s)); }

    void tap(String s) { tap((View) text(s)); }
    void tapLabel(String s) {
        for (View v : all()) if (seen(v) && s.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())) { tap(v); return; }
        throw new AssertionError("no button " + s);
    }
    void tap(View v) {
        while (!v.hasOnClickListeners()) { assertTrue("nothing to tap", v.getParent() instanceof View); v = (View) v.getParent(); }
        assertTrue(v.isEnabled());
        v.performClick();
        settle();
    }
    void tab(String s) { tapLabel(s); }

    EditText box(String label) {
        for (View v : all()) if (v instanceof EditText && seen(v)) {
            android.view.accessibility.AccessibilityNodeInfo i = v.createAccessibilityNodeInfo();
            if (i.getContentDescription() != null && i.getContentDescription().toString().startsWith(label)) return (EditText) v;
        }
        throw new AssertionError("no box " + label);
    }
    void pick(String label, String option) {
        for (View v : all()) if (v instanceof Spinner && label.contentEquals(v.getContentDescription())) {
            Spinner s = (Spinner) v;
            for (int i = 0; i < s.getCount(); i++) if (s.getItemAtPosition(i).toString().startsWith(option)) { s.setSelection(i); layout(); settle(); return; }
        }
        throw new AssertionError("no choice " + label + "/" + option);
    }
    void flip(String label) {
        for (View v : all()) if (v instanceof Switch && label.contentEquals(v.getContentDescription())) { v.performClick(); settle(); return; }
        throw new AssertionError("no switch " + label);
    }
    String toast() { return ShadowToast.getTextOfLatestToast(); }

    /** Saves what is on the screen, and checks that no words are cut off or squeezed to nothing. */
    void shot(String name) throws IOException {
        layout();
        View v = a.getWindow().getDecorView();
        for (View x : all()) {
            if (!(x instanceof TextView) || !seen(x) || ((TextView) x).length() == 0 || x instanceof Switch) continue;
            TextView t = (TextView) x;
            assertTrue(name + ": no room for " + t.getText(), t.getWidth() > 0 && t.getHeight() > 0);
            if (t.getLayout() != null && !(t instanceof EditText)) {
                for (int i = 0; i < t.getLineCount(); i++) if (t.getEllipsize() == null)
                    assertTrue(name + ": cut off: " + t.getText(), t.getLayout().getLineMax(i) <= t.getWidth() - t.getTotalPaddingLeft() - t.getTotalPaddingRight() + 2);
                String all = t.getText().toString();
                for (int i = 0; i + 1 < t.getLineCount(); i++) {
                    int end = t.getLayout().getLineEnd(i);
                    assertTrue(name + ": word broken in two: " + all, " \n-–/".indexOf(all.charAt(end - 1)) >= 0);
                }
                assertTrue(name + ": too tall: " + t.getText(), t.getLayout().getHeight() <= t.getHeight() + 2);
            }
            Rect r = new Rect();
            t.getHitRect(r);
            int[] at = new int[2];
            t.getLocationInWindow(at);
            assertTrue(name + ": off the side: " + t.getText(), at[0] >= 0 && at[0] + t.getWidth() <= v.getWidth());
        }
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        File f = new File(System.getProperty("shots"), prefix + name + ".png");
        try (OutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 90, o); }
    }

    void everyScreen() throws IOException {
        demo();
        pass(5000); shot("01-battery");
        tapLabel("All batteries"); shot("02-all"); tap("Demo lorry"); has("Demo lorry"); tapLabel("All batteries"); tap("Demo car");
        tapLabel("Edit battery"); shot("03-edit");
        pick("Battery type", "Custom lead"); shot("04-edit-custom"); tapLabel("Back");
        tap("Cranking test"); shot("05-cranking"); tapLabel("Back"); tap("Charging test"); shot("05-charging"); tapLabel("Back");
        tab("History"); shot("06-history"); tap("Week"); shot("07-week"); tap("72 days"); tap("Charge"); shot("08-72-days");
        tab("Trips"); shot("09-trips"); tap(trip()); shot("10-trip"); tapLabel("Back");
        tab("Find car"); shot("10-find");
        tab("Settings"); shot("11-settings");
        tab("Battery"); tapLabel("Add a battery"); pass(1500); shot("12-add");
    }

    /** The first trip's card. */
    TextView trip() {
        for (View v : all()) if (v instanceof TextView && seen(v) && ((TextView) v).getText().toString().matches(".*\\d:\\d\\d( to .*)?")) return (TextView) v;
        throw new AssertionError("no trip: " + words());
    }

    @Test @org.robolectric.annotation.Config(qualifiers = "en-rGB-w400dp-h1900dp-xhdpi") public void light() throws IOException { prefix = "light-"; everyScreen(); }
    @Test @org.robolectric.annotation.Config(qualifiers = "en-rGB-w400dp-h1900dp-night-xhdpi") public void dark() throws IOException { prefix = "dark-"; everyScreen(); }
    @Test @org.robolectric.annotation.Config(qualifiers = "en-rGB-w320dp-h1900dp-xhdpi") public void smallPhoneBigText() throws IOException {
        prefix = "big-"; RuntimeEnvironment.setFontScale(1.3f); everyScreen();
    }
    @Test @org.robolectric.annotation.Config(qualifiers = "en-rGB-w1000dp-h700dp-land-xhdpi") public void tablet() throws IOException { prefix = "tablet-"; everyScreen(); }
    @Test @Ignore("needs android-all-instrumented for Android 8") @org.robolectric.annotation.Config(sdk = 26) public void android8() throws IOException { prefix = "a8-"; everyScreen(); }

    @Test public void editing() throws IOException {
        demo(); tapLabel("Edit battery");
        pick("Battery type", "Custom lead"); tap("24 V");
        assertEquals("25.40", box("Volts at 100 %").getText().toString());
        assertEquals("23.6", box("Voltage below").getText().toString());
        tap("12 V"); box("Volts at 90 %").setText("13"); tap("Save");
        assertEquals("Each voltage must be lower than the one above it.", toast());
        box("Volts at 90 %").setText("12,8"); box("Voltage below").setText("12,1"); pick("Battery update", "Daily"); box("Name").setText("Van");
        assertFalse(box("Charge below").isEnabled()); flip("Charge below"); assertTrue(box("Charge below").isEnabled());
        tap("Save"); has("Van");
        Device d = a.cfg.devices.get(0);
        assertEquals(12.1, d.limits.get("lowV").val, 0); assertEquals(0x24, d.code); assertEquals(24, d.every); assertTrue(d.typeRev > 0); assertTrue(d.limits.get("lowSoc").on);
        // Opening and saving without a change keeps everything exactly
        String before = a.cfg.json(); tapLabel("Edit battery"); tap("Save"); assertEquals(before, a.cfg.json());
        tab("Settings"); tap("Fahrenheit"); tap("Miles, mpg"); before = a.cfg.json();
        tap("Van"); assertEquals("5", box("Colder than").getText().toString()); has("Miles per gallon"); tap("Save"); assertEquals(before, a.cfg.json());
    }

    @Test public void typingSurvivesTurningThePhone() {
        demo(); tapLabel("Edit battery"); box("Name").setText("Half typed"); box("Voltage below").setText("11.1");
        RuntimeEnvironment.setQualifiers("+land"); a.onConfigurationChanged(a.getResources().getConfiguration()); settle();
        assertEquals("Half typed", box("Name").getText().toString()); assertEquals("11.1", box("Voltage below").getText().toString());
        tapLabel("Back"); has("Demo car"); hasNot("Half typed");
    }

    @Test public void chargingTest() throws IOException {
        demo(); ((DemoData) a.data).engine = true; pass(1500); has("Charging");
        tap("Charging test"); tap("Start charging test"); has("Step 1 of 3");
        tap("Measure now"); pass(3000); shot("20-measuring"); pass(5000); has("Step 2 of 3"); tap("Measure now"); pass(8000); has("Step 3 of 3");
        tap("Measure now"); pass(8000); has("Charging normally"); has("12 mV"); has("14.12 V"); shot("21-charging"); tap("Done"); has("Diode ripple"); has("12 mV"); shot("22-tests-after");
        // Leaving half way stops it
        tap("Start charging test"); tap("Measure now"); pass(1000); a.onBackPressed(); settle(); pass(9000); has("Start charging test");
        // And a lost connection says so
        tap("Start charging test"); tap("Measure now"); Live l = a.live.get("D0:00:00:00:00:01").copy(); l.link = 0; a.cfg.devices.get(0).connect = false; a.data.saveConfig(a.cfg.json()); a.state(l);
        pass(500); assertTrue(toast(), toast().startsWith("Lost the connection")); has("Step 1 of 3");
    }

    @Test public void historyAndExport() throws IOException {
        demo(); tab("History"); has("Today"); tapLabel("Earlier"); hasNot("Today"); tapLabel("Later"); has("Today");
        ChartView c = null; for (View v : all()) if (v instanceof ChartView) c = (ChartView) v;
        long t = android.os.SystemClock.uptimeMillis();
        c.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, c.getWidth() / 3f, 100, 0)); shot("23-touch");
        c.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_UP, c.getWidth() / 3f, 100, 0));
        tap("72 days"); tap("Export"); settle();
        String[] rows = a.lastFile().split("\r\n");
        assertTrue("" + rows.length, rows.length > 50000);
        assertTrue(rows[1], rows[1].matches("\\d{4}-\\d\\d-\\d\\d,\\d\\d:\\d\\d,1[1-4]\\.\\d\\d,\\d+,-?\\d+,"));
        tap("Fetch all 72 days"); assertTrue(toast().startsWith("Fetching")); pass(300); has("Downloading: "); pass(4000); has("Last updated just now.");
        pick("Battery", "Demo lorry"); has("Average"); assertEquals("D0:00:00:00:00:02", a.cur);
    }

    @Test public void tripNotes() throws IOException {
        demo(); tab("Trips"); tap(trip()); tap("Business"); pick("Purpose", "Delivery"); box("Tolls").setText("2,50"); box("Parking").setText("4"); box("Notes").setText("=Leeds, \"A\" depot");
        tap("Save"); has("=Leeds"); shot("24-trips-noted"); pick("Kind of trip", "Business"); tap("Export");
        String[] rows = a.lastFile().split("\r\n"); assertEquals(2, rows.length);
        assertTrue(rows[1], rows[1].contains(",Business,Delivery,") && rows[1].contains(",2.50,4.00,") && rows[1].contains(",\"'=Leeds, \"\"A\"\" depot\","));
        tap(trip()); assertEquals("2.50", box("Tolls").getText().toString()); has("Total cost"); tap("Export route (GPX)"); assertTrue(a.lastFile().contains("<trkpt lat="));
        box("Tolls").setText(""); box("Parking").setText(""); box("Notes").setText(""); tap("Unsorted"); pick("Purpose", "None"); tap("Save"); has("None of this kind");
        pick("Kind of trip", "All"); tab("Settings"); tap("Miles, mpg"); tab("Trips"); has("miles");
    }

    @Test public void addingAndRemoving() {
        demo(); tapLabel("Add a battery"); pass(1500); has("BM300 Pro"); hasNot("Headphones"); tap("Show other Bluetooth devices (1)"); has("Headphones");
        box("Or type").setText("12"); tap("Add by code"); assertTrue(toast().startsWith("The code should be 12"));
        box("Or type").setText("50:54:7b-123456"); tap("Add by code"); has("Edit battery"); has("Save"); assertNotNull(a.cfg.device(REAL)); tap("Save"); has("Battery 3"); has("Searching…");
        tapLabel("Add a battery"); tap("Scan the barcode"); tap("Save"); assertEquals(4, a.cfg.devices.size());
        tab("History"); pick("Battery", "Battery 4"); tab("Settings"); tap("Battery 4"); tap("Remove battery");
        AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog(); assertTrue(d.isShowing()); assertEquals(4, a.cfg.devices.size());
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); settle(); assertEquals(3, a.cfg.devices.size()); has("Demo car"); hasNot("Battery 4");
    }

    @Test public void backButton() {
        demo(); tab("Trips"); a.onBackPressed(); settle(); assertEquals(0, a.now.tab());
        tapLabel("Edit battery"); a.onBackPressed(); settle(); assertEquals(0, a.now.tab()); a.onBackPressed(); assertFalse(a.isFinishing());
    }

    @Test public void themes() {
        demo(); tab("Settings"); assertFalse(a.u.dark); tap("Dark"); assertTrue(a.u.dark); has("Settings"); tap("Light"); assertFalse(a.u.dark);
        tap("Automatic"); RuntimeEnvironment.setQualifiers("+night"); a.onConfigurationChanged(a.getResources().getConfiguration()); settle(); assertTrue(a.u.dark);
    }

    /** The settings and records that 1.2 left on the phone. */
    static final String V12 = "{\"temp\":\"C\",\"theme\":\"auto\",\"background\":true,\"gps\":true,\"currency\":\"€\",\"dist\":\"mi\",\"devices\":[{\"id\":\"" + REAL + "\",\"name\":\"My real car\",\"volts\":12,\"type\":\"agm\",\"method\":\"volt\",\"use\":\"car\",\"table\":null,\"connect\":true,\"fuel\":6.4,\"price\":1.52,\"alarms\":{\"lowV\":{\"on\":true,\"val\":11.9},\"highV\":{\"on\":true,\"val\":15.2},\"lowSoc\":{\"on\":true,\"val\":35},\"lowT\":{\"on\":false,\"val\":-15},\"highT\":{\"on\":false,\"val\":60},\"crank\":true,\"delay\":30,\"repeat\":60,\"every\":24},\"code\":34,\"typeRev\":1798455000000}],\"v\":2}";

    @Test public void updatingFrom12() throws Exception {
        android.content.Context c = RuntimeEnvironment.getApplication();
        // The same tables 1.2 made
        long now = System.currentTimeMillis(), slot = now / 120000;
        android.database.sqlite.SQLiteDatabase db = Store.get(c).getWritableDatabase();
        Object[][] h = {{slot - 30, 1262, 80, 8, 0, 0, 0}, {slot - 20, 1410, 80, 8, 1, 0, 0}, {slot - 15, 1425, 82, 8, 0, 0, 0}, {slot - 10, 1290, 85, 9, 2, 3, 1}, {slot - 1, 1271, 85, 9, 0, 0, 0}};
        for (Object[] r : h) db.execSQL("INSERT INTO hist VALUES('" + REAL + "',?,?,?,?,?,?,?)", r);
        long start = (slot - 20) * 120000 + 60000;
        Store.get(c).addEvent(REAL, "crank", start, "{\"v\":9.03,\"ms\":812,\"st\":2,\"s\":[1212,1000,903,1100,1250]}");
        Store.get(c).addEvent(REAL, "charge", now, "{\"idle\":{\"avg\":14.1},\"rev\":14.3,\"ripple\":null,\"cls\":\"ok\",\"res\":\"Charging normally\"}");
        Store.get(c).addEvent(REAL, "trip", start, "{\"cat\":\"b\",\"why\":\"Meeting\",\"toll\":2.5,\"park\":0,\"text\":\"Depot\"}");
        Store.get(c).addEvent(REAL, "park", now, "{\"lat\":51.5,\"lon\":-0.1}");
        for (int i = 0; i < 10; i++) Store.get(c).addPoint(REAL, start + i * 60000, 51.5 + i * .01, -.1, 40);
        shadowOf((android.app.Application) c).grantPermissions("android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT", "android.permission.ACCESS_FINE_LOCATION");
        start(V12);
        has("My real car"); hasNot("Demo data"); has("No reading yet"); shot("30-real");
        assertTrue(new JSONObject(V12).getJSONArray("devices").getJSONObject(0).getJSONObject("alarms").toString().length() > 0);
        same(new JSONObject(V12), new JSONObject(a.cfg.json()));
        a.phone().push("state", "{\"id\":\"" + REAL + "\",\"link\":2,\"rssi\":-60,\"fw\":\"2.2\",\"sync\":1,\"syncing\":false,\"t\":" + now + ",\"v\":12.55,\"soc\":68,\"temp\":9,\"st\":0,\"acc\":0,\"dec\":0}"); settle();
        has("12.55 V"); assertTrue(label("68 % charged")); has("Connected");
        tap("Cranking test"); has("Weak start"); has("9.03 V"); tapLabel("Back"); tap("Charging test"); has("14.10 V"); has("14.30 V"); has("Charging normally"); tapLabel("Back");
        a.phone().push("crank", "\"" + REAL + "\""); settle(); assertEquals("Engine start recorded", toast());
        tab("History"); has("Average"); tab("Trips"); has("Business"); has("Depot"); has("miles"); Tiles.offline = true; tab("Find car"); tap("Open data settings"); Tiles.offline = false; assertEquals("package:org.openbm.monitor", shadowOf(a).getNextStartedActivity().getDataString()); shot("33-find-real"); tap("Take me to it");
        assertEquals("geo:51.5,-0.1?q=51.5,-0.1(Parked%20here)", shadowOf(a).getNextStartedActivity().getDataString());
        // Into the demo and out again: real monitors stay out of it, and nothing of it is saved
        tab("Settings"); tap("Try the demo"); has("Demo car"); a.phone().push("state", "{\"id\":\"" + REAL + "\",\"link\":2,\"t\":5,\"v\":1}"); settle(); hasNot("My real car");
        tap("Leave the demo"); has("My real car"); hasNot("Demo car"); assertFalse(org.openbm.monitor.Config.raw(c).contains("Demo"));
        same(new JSONObject(V12), new JSONObject(org.openbm.monitor.Config.raw(c)));
    }

    /** Everything in the old settings is still there, unchanged. */
    static void same(JSONObject old, JSONObject now) throws Exception {
        for (Iterator<String> i = old.keys(); i.hasNext(); ) {
            String k = i.next(); Object o = old.get(k);
            if (o instanceof JSONObject) same((JSONObject) o, now.getJSONObject(k));
            else if (o instanceof JSONArray) for (int n = 0; n < ((JSONArray) o).length(); n++) same(((JSONArray) o).getJSONObject(n), now.getJSONArray(k).getJSONObject(n));
            else if (o instanceof Number) assertEquals(k, ((Number) o).doubleValue(), now.getDouble(k), 0);
            else if (o != JSONObject.NULL) assertEquals(k, o, now.get(k));
        }
    }

    boolean label(String s) { for (View v : all()) if (seen(v) && s.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())) return true; return false; }

    void swipe(float from, float to) {
        View v = a.body; while (!(v instanceof ScrollView)) v = (View) v.getParent();
        long t = android.os.SystemClock.uptimeMillis(); float y = 200;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, from, y, 0));
        for (int i = 1; i <= 10; i++) v.dispatchTouchEvent(MotionEvent.obtain(t, t + i * 10, MotionEvent.ACTION_MOVE, from + (to - from) * i / 10, y, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 110, MotionEvent.ACTION_UP, to, y, 0)); settle();
    }

    static final String TWO = V12.replace("\"devices\":[", "\"devices\":[{\"id\":\"50:54:7B:00:00:01\",\"name\":\"First one\",\"volts\":12},");

    @Test public void opensOnTheLastBattery() {
        start(TWO); has("First one"); swipe(700, 100); has("My real car"); hasNot("First one");
        ctl.pause().stop().destroy(); start(null); has("My real car"); hasNot("First one");
        tab("History"); pick("Battery", "First one"); ctl.pause().stop().destroy(); start(null); has("First one");
        tapLabel("All batteries"); tap("My real car"); has("My real car"); tab("Settings"); tap("Try the demo"); has("Demo car"); swipe(100, 700); has("Demo lorry");
        tap("Leave the demo"); has("My real car");
        // The one it remembers is removed
        tapLabel("Edit battery"); tap("Remove battery"); ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick(); settle(); has("First one");
        ctl.pause().stop().destroy(); start(null); has("First one");
    }

    MapView map() { for (View v : all()) if (v instanceof MapView && seen(v)) return (MapView) v; throw new AssertionError("no map"); }

    @Test public void mapOnAndOffline() throws IOException {
        Tiles.offline = true;
        try {
            demo(); tab("Trips"); assertFalse(map().showsMap()); has("The map can't load."); shot("25-no-connection"); tap(trip()); assertFalse(map().showsMap());
            tap("Save this area for offline use"); for (int i = 0; i < 200 && !toast().startsWith("The map could not"); i++) pass(20); assertTrue(toast(), toast().startsWith("The map could not be saved"));
        } finally { Tiles.offline = false; }
        tapLabel("Back"); tab("Find car"); assertTrue(map().showsMap()); hasNot("The map can't load."); shot("26-parked");
        tapLabel("Zoom in"); tapLabel("Zoom in"); tapLabel("Zoom in"); shot("27-streets"); for (int i = 0; i < 6; i++) tapLabel("Zoom out"); shot("28-far"); tapLabel("Centre the map");
        tap("Save this area for offline use"); for (int i = 0; i < 3000 && !toast().contains("without internet"); i++) pass(20); assertTrue(toast(), toast().contains("without internet"));
        long saved = a.maps.server.savedSize(); System.out.println("\nsaved " + saved / 1024 + " KB, " + MapServer.around(51.4779, -.0015).size() + " squares");
        assertTrue(saved > 1 << 20 && saved < 50 << 20);
        // Now without a connection, from what was saved; and with maps turned off nothing is asked for
        Tiles.offline = true;
        try { tab("Trips"); assertTrue(map().showsMap()); tab("Settings"); has("Delete maps from this phone"); flip("Load maps from the internet"); int n = Tiles.asked; tap("Delete maps from this phone"); hasNot("Delete maps from this phone");
            tab("Trips"); assertFalse(map().showsMap()); assertEquals(n, Tiles.asked); }
        finally { Tiles.offline = false; }
    }

    @Test public void savingAFile() throws Exception {
        android.content.Context c = RuntimeEnvironment.getApplication(); start(V12); tab("Settings"); tap("Save diagnostic log");
        ShadowActivity.IntentForResult i = shadowOf(a).getNextStartedActivityForResult(); assertEquals(Intent.ACTION_CREATE_DOCUMENT, i.intent.getAction());
        android.net.Uri u = android.net.Uri.parse("content://test/log"); ByteArrayOutputStream o = new ByteArrayOutputStream(); shadowOf(c.getContentResolver()).registerOutputStream(u, o);
        shadowOf(a).receiveResult(i.intent, -1, new Intent().setData(u)); settle(); assertEquals("Saved", toast());
    }

    @Test public void otherMonitors() throws IOException {
        String two = "{\"v\":2,\"devices\":[{\"id\":\"" + REAL + "\",\"name\":\"Old\",\"model\":2},{\"id\":\"50:54:7B:12:34:57\",\"name\":\"New\",\"model\":0}]}";
        start(two); MonitorService.ui = null;
        a.phone().push("state", "{\"id\":\"" + REAL + "\",\"link\":2,\"t\":" + System.currentTimeMillis() + ",\"v\":12.88,\"soc\":100,\"temp\":-128,\"model\":2}"); settle();
        has("12.88 V"); shot("40-bm2"); tap("Cranking test"); has("Not available for the BM2"); tapLabel("Back");
        tab("History"); has("Day"); hasNot("Temperature");
        tab("Settings"); has("GNU GPL"); shot("41-settings");
        tap("Old"); has("Monitor: BM2"); hasNot("Battery type"); hasNot("Colder than"); shot("42-edit-bm2"); tapLabel("Back");
        tap("New"); has("works out which monitor"); hasNot("Battery type"); box("Name").setText("Third");
        a.phone().push("state", "{\"id\":\"50:54:7B:12:34:57\",\"link\":2,\"model\":6}"); settle();
        assertEquals("kept what was typed", "Third", box("Name").getText().toString()); has("Monitor: BM200 / BM6"); hasNot("24 V"); shot("43-edit-bm6");
        pick("Battery type", "AGM"); tap("Save"); assertEquals(2, a.cfg.device("50:54:7B:12:34:57").code); assertEquals(6, a.cfg.device("50:54:7B:12:34:57").model);
    }

    static int look(String more) throws Exception { return org.openbm.monitor.Config.look(new JSONObject("{\"v\":2" + more + "}")); }

    @Test public void howOftenAndScreenOn() throws Exception {
        assertEquals("new", 5, look("")); assertEquals("1.5's own default", 5, look(",\"check\":15"));
        assertEquals("chosen in 1.5", 30, look(",\"check\":30")); assertEquals("always in 1.5", 0, look(",\"check\":0"));
        assertEquals(0, look(",\"check\":30,\"look\":7,\"always\":true")); assertEquals(7, look(",\"check\":0,\"look\":7,\"always\":false"));
        assertEquals(60, look(",\"look\":999")); assertEquals(1, look(",\"look\":0"));
        demo(); tab("Settings"); assertEquals("5", box("Minutes between").getText().toString());
        box("Minutes between").setText("17"); pass(1000); assertEquals(17, a.cfg.look); assertEquals(17, Settings.from(a.data.config()).look);
        box("Minutes between").setText(""); pass(1000); assertEquals("empty while typing", 17, a.cfg.look);
        box("Minutes between").setText("75"); tab("Battery"); tab("Settings"); assertEquals("60", box("Minutes between").getText().toString());
        flip("Always stay connected"); pass(400); hasNot("Look at the battery every"); assertTrue(a.cfg.always); flip("Always stay connected"); pass(400); has("Look at the battery every"); assertEquals(60, a.cfg.look);
        int f = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        assertEquals(0, a.getWindow().getAttributes().flags & f); flip("Keep the screen on"); assertEquals(f, a.getWindow().getAttributes().flags & f);
        tap("Dark"); assertEquals("after redrawing", f, a.getWindow().getAttributes().flags & f); tab("Battery"); assertEquals(f, a.getWindow().getAttributes().flags & f);
        tab("Settings"); shot("44-look"); flip("Keep the screen on"); assertEquals(0, a.getWindow().getAttributes().flags & f);
    }

    @Test public void firstRunWithoutPermission() throws IOException {
        start(null); has("Connect your battery monitor"); shot("31-first-run"); tap("Find my monitor"); has("OpenBM needs permission to use Bluetooth."); shot("32-permission"); tap("Allow");
        assertTrue(Arrays.asList(shadowOf(a).getLastRequestedPermission().requestedPermissions).contains("android.permission.BLUETOOTH_SCAN"));
        tapLabel("Back"); for (String t : new String[]{"History", "Trips", "Find car"}) { tab(t); has("No battery added yet"); }
    }

    /** All tests, or only the ones named. */
    public static void main(String[] only) {
        org.junit.runner.Request r = org.junit.runner.Request.classes(ScreensTest.class, ServiceTest.class);
        if (only.length > 0) r = r.filterWith(new org.junit.runner.manipulation.Filter() {
            @Override public boolean shouldRun(org.junit.runner.Description d) {
                if (d.getMethodName() == null) return true;
                for (String s : only) if (d.getMethodName().replaceAll("\\[.*", "").equals(s)) return true; // also on other versions, as "name[23]"
                return false;
            }
            @Override public String describe() { return "named"; }
        });
        org.junit.runner.JUnitCore j = new org.junit.runner.JUnitCore();
        j.addListener(new org.junit.internal.TextListener(System.out));
        System.exit(j.run(r).wasSuccessful() ? 0 : 1);
    }

    @Test public void favouriteWifi() throws IOException {
        demo(); tab("Settings"); has("Your phone is on it now"); flip("Pause on \u201cHome\u201d"); shot("45-wifi");
        assertEquals(java.util.Arrays.asList("Home"), Settings.from(a.data.config()).wifi);
        flip("Pause on \u201cHome\u201d"); assertTrue(Settings.from(a.data.config()).wifi.isEmpty());
        // Kept in the list away from home, so it can be taken off
        flip("Pause on \u201cHome\u201d"); a.env.wifi = null; a.now.build(); has("Join a Wi-Fi"); has("Pause on \u201cHome\u201d"); hasNot("Your phone is on it now");
        a.env.wifi = ""; a.env.locSwitch = false; a.now.build(); has("turn on your phone's location");
        a.env.loc = false; a.now.build(); has("Tap to allow location");
    }
}
