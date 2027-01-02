package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The window: title, tabs, whichever screen is showing, and everything that needs the phone's help. */
public class MainActivity extends Activity implements Data.Listener {
    interface Job<T> { T run() throws Exception; }

    private static final int PERMISSION = 1, FILE = 2, BLUETOOTH = 3, CODE = 4, CAMERA = 5;
    private static final String[] TABS = {"Battery", "History", "Trips", "Find car", "Settings"};
    private static final int[] ICONS = {R.drawable.ic_bat, R.drawable.ic_hist, R.drawable.ic_road, R.drawable.ic_trip, R.drawable.ic_set};

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService disk = Executors.newSingleThreadExecutor();
    private final ArrayDeque<Screen> stack = new ArrayDeque<>();
    private PhoneData phone;
    private LinearLayout root, top, tabs;
    private ScrollView scroll;
    private Toast toast;
    private String pendingFile;

    Data data;
    Settings cfg;
    Data.Env env;
    Ui u;
    Fmt fmt;
    Screen now;
    /** Where a screen puts its contents. */
    LinearLayout body;
    Maps maps;
    /** The battery that every tab is about. */
    String cur;
    Map<String, Live> live = new HashMap<>();
    /** The last ten minutes of voltage for each battery. */
    final Map<String, List<ChartView.P>> recent = new HashMap<>();

    // ---------------------------------------------------------------- lifecycle

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MonitorService.makeChannels(this);
        phone = new PhoneData(this, this, this::startMonitoring);
        maps = new Maps(this, new MapServer(this, version()));
        boot(false);
    }

    String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException e) { return ""; }
    }

    @Override protected void onStart() {
        super.onStart();
        MonitorService.ui = phone;
        startMonitoring();
        phone.push("env", "{}");
    }

    @Override protected void onStop() {
        phone.find(false);
        MonitorService.ui = null;
        if (MonitorService.me != null) MonitorService.me.setVisible(false);
        super.onStop();
    }

    @Override protected void onDestroy() {
        now.leave();
        data.stop();
        disk.shutdown();
        maps.stop();
        h.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        restyle();
    }

    /** Draws everything again, for a new theme or window size. */
    void restyle() {
        now.keep();
        int y = scroll.getScrollY();
        chrome();
        show(now, y);
    }

    private void startMonitoring() {
        if (!Config.shouldRun(this)) {
            if (MonitorService.me != null) MonitorService.me.reload();
            return;
        }
        if (MonitorService.me == null) Compat.startForegroundService(this, new Intent(this, MonitorService.class));
        else MonitorService.me.reload();
        h.postDelayed(() -> { if (MonitorService.me != null) MonitorService.me.setVisible(MonitorService.ui == phone); }, 500);
    }

    /** Starts from the first screen, with the real batteries or the pretend ones. */
    void boot(boolean demo) {
        if (now != null) now.leave();
        if (data != null) data.stop();
        phone.muted = demo;
        data = demo ? new DemoData(this) : phone;
        cfg = Settings.from(data.config());
        recent.clear();
        if (cfg.migrated) save();
        env = data.env();
        live = data.states();
        maps.server.allowed = cfg.map;
        cur = demo ? null : Config.prefs(this).getString("last", null);
        stack.clear();
        now = new BatteriesScreen(this);
        chrome();
        show(now, 0);
    }

    /** The battery last chosen, or the first if that one has gone; null when there are none. */
    Device current() {
        Device d = cfg.device(cur);
        if (d == null && !cfg.devices.isEmpty()) d = cfg.devices.get(0);
        cur = d == null ? null : d.id;
        return d;
    }

    /** Makes a battery the current one, also for the next time the app opens. */
    void select(String id) {
        cur = id;
        if (!data.demo()) Config.prefs(this).edit().putString("last", id).apply();
    }

    /** Only while this window is showing; Android sees to that. */
    private void keepOn() {
        int f = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        getWindow().setFlags(cfg.awake ? f : 0, f);
    }

    void save() {
        keepOn();
        maps.server.allowed = cfg.map;
        data.saveConfig(cfg.json());
        live = data.states();
    }

    // ---------------------------------------------------------------- the frame around the screens

    /** Limits the width of the contents on tablets. */
    private static final class Column extends LinearLayout {
        private final int most;
        Column(Ui u) { super(u.c); most = u.dp(720); setOrientation(VERTICAL); }
        @Override protected void onMeasure(int w, int h) {
            super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(most, MeasureSpec.getSize(w)), MeasureSpec.EXACTLY), h);
        }
    }

    /** Scrolls up and down, and notices a swipe sideways. */
    private final class Pages extends ScrollView {
        private float x, y;
        private boolean aside;
        Pages(Context c) { super(c); }

        /** Whether this finger has started to move sideways. */
        private boolean aside(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { x = e.getX(); y = e.getY(); aside = false; }
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE && e.getPointerCount() == 1) {
                float dx = Math.abs(e.getX() - x), dy = Math.abs(e.getY() - y);
                aside |= dx > u.dp(28) && dx > dy * 2;
            }
            return aside;
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) { return aside(e) || super.onInterceptTouchEvent(e); }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!aside(e)) return super.onTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                aside = false;
                float dx = e.getX() - x;
                if (Math.abs(dx) > u.dp(60)) now.swipe((dx < 0) == (getLayoutDirection() == LAYOUT_DIRECTION_LTR) ? 1 : -1);
            }
            if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) aside = false;
            return true;
        }
    }

    @SuppressLint("InlinedApi")
    void chrome() {
        boolean dark = cfg.theme.equals("dark") || !cfg.theme.equals("light") && Ui.systemDark(this);
        u = new Ui(this, dark);
        keepOn();
        fmt = new Fmt(this, cfg);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(u.page));
        getWindow().setStatusBarColor(0); // the title bar's colours run up behind the clock
        bottom(u.card);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | (dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | 0x10 /* light navigation bar */));

        root = u.column();
        top = u.row();
        top.setMinimumHeight(u.dp(62));
        top.setBackground(Ui.blend(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, u.head));
        top.setPadding(u.dp(6), u.dp(4), u.dp(6), u.dp(4));
        root.addView(top, Ui.size(Ui.FILL, Ui.WRAP));
        final LinearLayout bar = top;
        root.setOnApplyWindowInsetsListener((v, i) -> {
            bar.setPadding(u.dp(6), i.getSystemWindowInsetTop() + u.dp(4), u.dp(6), u.dp(4));
            bar.setMinimumHeight(i.getSystemWindowInsetTop() + u.dp(62));
            v.setPadding(i.getSystemWindowInsetLeft(), 0, i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom()); // the keyboard
            return i.consumeSystemWindowInsets();
        });
        scroll = new Pages(u.c);
        scroll.setClipToPadding(false);
        body = new Column(u);
        body.setPadding(u.dp(14), u.dp(12), u.dp(14), u.dp(24));
        body.setFocusableInTouchMode(true); // keeps the keyboard closed until a box is tapped
        scroll.addView(body, new FrameLayout.LayoutParams(Ui.FILL, Ui.WRAP, Gravity.CENTER_HORIZONTAL));
        root.addView(scroll, new LinearLayout.LayoutParams(Ui.FILL, 0, 1));

        tabs = u.row();
        tabs.setBackgroundColor(u.card);
        tabs.setBaselineAligned(false);
        for (int i = 0; i < TABS.length; i++) {
            final int k = i;
            LinearLayout t = u.column();
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, u.dp(7), 0, u.dp(7));
            t.setBackground(u.pressable(null, 0));
            t.setOnClickListener(v -> tab(k));
            t.setContentDescription(TABS[i]);
            t.setAccessibilityDelegate(Ui.BUTTON);
            ImageView icon = new ImageView(u.c);
            icon.setImageResource(ICONS[i]);
            t.addView(icon, Ui.size(u.dp(24), u.dp(24)));
            TextView name = u.text(t, TABS[i], 12, u.soft);
            name.setGravity(Gravity.CENTER);
            name.setSingleLine(true);
            tabs.addView(t, Ui.share());
        }
        root.addView(tabs, Ui.size(Ui.FILL, Ui.WRAP));
        setContentView(root);
        root.requestApplyInsets();
    }

    /** Before Android 8 the phone's own buttons at the bottom are always white, so they need something dark behind them. */
    private void bottom(int colour) { getWindow().setNavigationBarColor(Build.VERSION.SDK_INT < 26 && !u.dark ? getResources().getColor(R.color.ink, null) : colour); }

    private void show(Screen s, int y) {
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        im.hideSoftInputFromWindow(body.getWindowToken(), 0);
        now = s;
        tabs.setVisibility(stack.isEmpty() ? View.VISIBLE : View.GONE);
        bottom(stack.isEmpty() ? u.card : u.page);
        for (int i = 0; i < tabs.getChildCount(); i++) {
            boolean on = i == s.tab();
            ViewGroup t = (ViewGroup) tabs.getChildAt(i);
            t.setSelected(on);
            ((ImageView) t.getChildAt(0)).setImageTintList(ColorStateList.valueOf(on ? u.go : u.soft));
            ((TextView) t.getChildAt(1)).setTextColor(on ? u.go : u.soft);
        }
        body.removeAllViews();
        s.scroll = y;
        s.build();
        if (y == 0) scroll.scrollTo(0, 0);
    }

    LinearLayout begin(String title, View action) { return begin(title, null, null, action); }

    /** Every screen starts its contents here, once it has what it needs. below, left and action may be null. */
    LinearLayout begin(String title, String below, View left, View action) {
        top.removeAllViews();
        if (!stack.isEmpty()) left = action(R.drawable.ic_back, "Back", this::back);
        LinearLayout[] end = {u.row(), u.row()};
        View[] in = {left, action};
        for (int i = 0; i < 2; i++) {
            end[i].setMinimumWidth(u.dp(48));
            end[i].setGravity(i == 0 ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.END | Gravity.CENTER_VERTICAL);
            if (in[i] == null) continue;
            if (in[i].getParent() != null) ((ViewGroup) in[i].getParent()).removeView(in[i]);
            end[i].addView(in[i]);
        }
        LinearLayout words = u.column();
        TextView t = Ui.medium(u.text(words, title, 18, u.ink));
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setAccessibilityDelegate(Ui.HEADING);
        if (below != null) {
            TextView b = u.text(words, below, 13, u.soft);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
        }
        top.addView(end[0]);
        top.addView(words, Ui.share());
        top.addView(end[1]);
        body.requestFocus();
        body.removeAllViews();
        if (data.demo()) {
            LinearLayout r = u.row();
            u.text(r, "Demo data.", 14, u.soft);
            TextView out = Ui.medium(u.text(r, "Leave the demo", 14, u.go));
            out.setPadding(u.dp(8), u.dp(8), u.dp(8), u.dp(8));
            out.setBackground(u.pressable(null, 8));
            out.setOnClickListener(v -> boot(false));
            out.setAccessibilityDelegate(Ui.BUTTON);
            body.addView(r);
            u.margin(r, 0, 0, 0, 4);
        }
        final int y = now.scroll;
        if (y > 0) { // back to where this screen was
            now.scroll = 0;
            scroll.post(() -> scroll.scrollTo(0, y));
        }
        return body;
    }

    TextView action(String label, Runnable tap) {
        TextView t = u.button(null, label, false, tap);
        t.setTextSize(15);
        t.setMinHeight(u.dp(40));
        t.setPadding(u.dp(12), u.dp(4), u.dp(12), u.dp(4));
        t.setBackground(u.pressable(u.box(u.card & 0xffffff | 0xa0000000, 20), 20));
        return u.margin(t, 0, 0, 4, 0);
    }

    ImageView action(int icon, String label, Runnable tap) { return u.icon(top, icon, label, tap); }

    int scrolled() { return scroll.getScrollY(); }

    void toTop() { scroll.scrollTo(0, 0); }

    // ---------------------------------------------------------------- moving between screens

    void tab(int i) {
        now.leave();
        stack.clear();
        show(i == 0 ? new BatteriesScreen(this) : i == 1 ? new HistoryScreen(this) : i == 2 ? new TripsScreen(this)
                : i == 3 ? new FindScreen(this) : new SettingsScreen(this), 0);
    }

    void open(Screen s) {
        now.leave();
        now.scroll = scroll.getScrollY();
        stack.push(now);
        show(s, 0);
    }

    void back() {
        now.leave();
        Screen s = stack.pop();
        show(s, s.scroll);
    }

    /** After a battery is added: straight to its settings, with Batteries behind them. */
    void added(String id, int model) {
        if (cfg.device(id) != null) { toast("That monitor is already added."); return; }
        now.leave();
        Device d = new Device(id, "Battery " + (cfg.devices.size() + 1), 12);
        d.model = model;
        cfg.devices.add(d);
        save();
        select(id);
        stack.clear();
        stack.push(new BatteriesScreen(this));
        show(new EditScreen(this, id), 0);
    }

    @Override public void onBackPressed() {
        if (!stack.isEmpty()) back();
        else if (now.tab() != 0) tab(0);
        else moveTaskToBack(true);
    }

    /** False, with a hint on the screen instead, when there is no battery to show. */
    boolean haveDevice(String title) {
        if (!cfg.devices.isEmpty()) {
            current();
            return true;
        }
        LinearLayout c = u.card(begin(title, null));
        u.heading(c, "No battery added yet");
        u.para(c, "Add your monitor first and its readings will show here.");
        u.button(c, "Add a battery", true, () -> open(new AddScreen(this)));
        return false;
    }

    /** Chooses the battery, when there are several. */
    void picker(LinearLayout in) {
        if (cfg.devices.size() < 2) return;
        String[] names = new String[cfg.devices.size()];
        int at = 0;
        for (int i = 0; i < names.length; i++) {
            names[i] = cfg.devices.get(i).name;
            if (cfg.devices.get(i).id.equals(cur)) at = i;
        }
        u.drop(in, "Battery", names, at, u.card, i -> { select(cfg.devices.get(i).id); now.build(); });
    }

    /** A place for the notice that maps are not loading. Some Android versions can keep a single app off the network. */
    void mapTrouble(LinearLayout in) {
        LinearLayout c = u.card(in);
        c.setVisibility(View.GONE);
        u.margin(u.text(c, "The map can't load. If other apps are online, your phone may be blocking OpenBM. Look for \"Allow network access\" in its data settings, or for a firewall or blocker app.", 16, u.ink), 0, 0, 0, 12);
        u.button(c, "Open data settings", true, () -> {
            Uri me = Uri.parse("package:" + getPackageName());
            // This one app's data usage page, where LineageOS and its relatives keep the switch
            Intent i = new Intent("android.settings.IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS", me);
            launch(i.resolveActivity(getPackageManager()) != null ? i : new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me));
        });
        maps.news = ok -> c.setVisibility(ok ? View.GONE : View.VISIBLE);
    }

    /** Anything that stops the phone from finding monitors, with a button that puts it right. */
    void troubles(LinearLayout in) {
        if (data.demo()) return;
        if (!env.btPerm) {
            trouble(in, "OpenBM needs permission to use Bluetooth" + (env.sdk < 31 ? ". On this version of Android that comes under Location." : "."),
                    "Allow", () -> ask("bluetooth"));
        } else if (!env.bt) {
            trouble(in, "Bluetooth is off.", "Turn on", this::turnOnBluetooth);
        } else if (env.locOff) {
            trouble(in, "This version of Android only finds Bluetooth devices while Location is on.", "Open settings",
                    () -> launch(new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)));
        }
    }

    private void trouble(LinearLayout in, String what, String fix, Runnable tap) {
        LinearLayout c = u.card(in);
        u.margin(u.text(c, what, 16, u.ink), 0, 0, 0, 12);
        u.button(c, fix, true, tap);
    }

    // ---------------------------------------------------------------- news from the monitors

    @Override public void state(Live s) {
        Live old = live.put(s.id, s);
        if (s.has() && (old == null || old.t != s.t)) {
            List<ChartView.P> r = recent.get(s.id);
            if (r == null) recent.put(s.id, r = new ArrayList<>());
            r.add(new ChartView.P(s.t, s.v));
            while (r.get(0).x < s.t - 600000) r.remove(0);
        }
        Device d = cfg.device(s.id);
        if (d != null && d.model == Proto.UNKNOWN && s.model != Proto.UNKNOWN) { // just found out
            d.model = s.model;
            save();
            now.identified(d);
        }
        now.state(s);
    }

    @Override public void changed() {
        env = data.env();
        live = data.states();
        now.changed();
    }

    @Override public void found(Data.Found f) { now.found(f); }
    @Override public void history(String id) { now.history(id); }
    @Override public void crank(String id) { toast("Engine start recorded"); now.crank(id); }
    @Override public void charge(String id, Proto.Charge c) { now.charge(id, c); }
    @Override public void code(String id) { added(id, Proto.UNKNOWN); }

    @Override public void toast(String s) {
        if (toast != null) toast.cancel();
        toast = Toast.makeText(this, s, Toast.LENGTH_LONG);
        toast.show();
    }

    // ---------------------------------------------------------------- work off the main thread

    <T> void load(Job<T> job, Ui.Act<T> then) {
        if (disk.isShutdown()) return;
        disk.execute(() -> {
            T r = null;
            Exception e = null;
            try { r = job.run(); } catch (Exception x) { e = x; }
            final T result = r;
            final Exception error = e;
            h.post(() -> {
                if (isDestroyed()) return;
                if (error == null) { if (then != null) then.on(result); return; }
                android.util.Log.e("OpenBM", "storage", error);
                toast("Could not read or save on this phone: " + error.getMessage());
            });
        });
    }

    // ---------------------------------------------------------------- the phone's help

    /** what: bluetooth, notifications, location, always */
    void ask(String what) {
        if (data.demo()) return;
        List<String> p = new ArrayList<>();
        if (what.equals("bluetooth")) {
            if (Build.VERSION.SDK_INT >= 31) {
                p.add("android.permission.BLUETOOTH_SCAN");
                p.add("android.permission.BLUETOOTH_CONNECT");
            } else {
                p.add("android.permission.ACCESS_FINE_LOCATION");
            }
            if (Build.VERSION.SDK_INT >= 33) p.add("android.permission.POST_NOTIFICATIONS");
        } else if (what.equals("notifications")) {
            p.add("android.permission.POST_NOTIFICATIONS");
        } else if (what.equals("location")) {
            p.add("android.permission.ACCESS_FINE_LOCATION");
            p.add("android.permission.ACCESS_COARSE_LOCATION");
        } else {
            p.add("android.permission.ACCESS_BACKGROUND_LOCATION");
        }
        requestPermissions(p.toArray(new String[0]), PERMISSION);
    }

    private void turnOnBluetooth() {
        try { startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), BLUETOOTH); }
        catch (RuntimeException e) { launch(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)); }
    }

    void launch(Intent i) {
        if (data.demo()) { toast("This works outside the demo."); return; }
        try { startActivity(i); }
        catch (ActivityNotFoundException e) { toast("No app on this phone can open that."); }
    }

    void showOnMap(double lat, double lon) {
        String at = lat + "," + lon;
        launch(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + at + "?q=" + at + "(Parked%20here)")));
    }

    void scanCode() {
        if (data.demo()) code("D0:00:00:00:00:03");
        else if (Compat.has(this, "android.permission.CAMERA")) startActivityForResult(new Intent(this, ScanActivity.class), CODE);
        else requestPermissions(new String[]{"android.permission.CAMERA"}, CAMERA);
    }

    /** Asks where to put a file, then writes it. */
    void saveFile(String name, String mime, String text) {
        pendingFile = text;
        if (data.demo()) { toast("Demo: " + name + " was not saved"); return; }
        try {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name), FILE);
        } catch (ActivityNotFoundException e) {
            toast("This phone has no file picker.");
        }
    }

    // For tests
    PhoneData phone() { return phone; }
    String lastFile() { return pendingFile; }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (code == CAMERA) {
            if (Compat.has(this, "android.permission.CAMERA")) scanCode();
            else toast("Without the camera, type the code from the case instead.");
            return;
        }
        startMonitoring();
        phone.push("env", "{}");
    }

    @Override protected void onActivityResult(int code, int result, Intent d) {
        if (code == FILE) {
            final String text = pendingFile;
            pendingFile = null;
            if (result == RESULT_OK && d != null && d.getData() != null && text != null) {
                load(() -> {
                    try (OutputStream o = getContentResolver().openOutputStream(d.getData())) { o.write(text.getBytes("UTF-8")); }
                    return null;
                }, r -> toast("Saved"));
            }
        }
        if (code == CODE && result == RESULT_OK && d != null && d.getStringExtra("code") != null) code(d.getStringExtra("code"));
        phone.push("env", "{}");
    }
}
