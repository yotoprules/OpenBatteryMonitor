package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.content.Intent;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.LinearLayout;

final class SettingsScreen extends Screen {
    /** The currency symbol when the screen opened. */
    private final String money;
    private static final int[] CHECK = {5, 15, 30, 60, 0};
    private static final String[] CHECK_NAMES = {"5 min", "15 min", "30 min", "1 hour", "Always"};

    SettingsScreen(MainActivity a) { super(a); money = a.cfg.currency; }
    @Override int tab() { return 4; }

    @Override void build() {
        Ui u = a.u;
        Settings s = a.cfg;
        LinearLayout body = a.begin("Settings", null), c;
        if (!s.devices.isEmpty()) {
            u.margin(u.section(body, "Batteries"), 0, 4, 0, 8);
            c = u.list(body);
            for (Device d : s.devices) u.item(c, d.name, d.volts + " V, " + d.id, () -> a.open(new EditScreen(a, d.id)));
        }
        u.section(body, "Monitoring");
        c = u.list(body);
        u.toggle(c, "Keep monitoring in the background", "Needed for alarms while the app is closed. The monitor keeps its own history either way.",
                s.background, v -> { s.background = v; a.save(); });
        LinearLayout often = u.item(c, "Look at the battery every", "While the app is closed. In between, Bluetooth rests to save your phone's battery. Always stays connected, which uses the most.", null);
        int at = 1;
        for (int i = 0; i < CHECK.length; i++) if (CHECK[i] == s.check) at = i;
        LinearLayout hold = u.column();
        often.addView(hold, Ui.size(u.dp(124), Ui.WRAP));
        u.margin(hold, 8, 0, 0, 0);
        u.margin((android.view.View) u.drop(hold, "Look at the battery every", CHECK_NAMES, at, u.page, i -> { s.check = CHECK[i]; a.save(); }).getParent(), 0, 0, 0, 0);
        u.toggle(c, "Record routes and parking", "Uses location while the engine runs. The record stays on this phone. The first minutes of a drive can be missing if the app is closed.", s.gps, v -> {
            s.gps = v;
            a.save();
            if (v && !a.env.loc) a.ask("location");
            a.body.postDelayed(() -> { if (showing()) build(); }, 250); // after the switch has moved
        });
        if (s.gps && !a.env.loc) u.item(c, "Allow location", "Not allowed yet, so routes are not being recorded", () -> a.ask("location"));
        else if (s.gps && !a.env.locAlways) u.item(c, "Allow location all the time", "Lets routes record after the phone restarts", () -> a.ask("always"));
        if (!a.env.note) u.item(c, "Allow notifications", "Alarms cannot be shown until you do", () -> a.ask("notifications"));
        u.item(c, "Battery optimisation", "Exempt OpenBM if your phone keeps stopping it",
                () -> a.launch(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));

        u.section(body, "Map");
        c = u.list(body);
        u.toggle(c, "Load maps from the internet", "From OpenFreeMap. It can tell which area you look at, but gets no battery readings, routes or names.", s.map, v -> { s.map = v; a.save(); });
        long size = a.maps.server.size();
        if (size > 0) {
            u.item(c, "Delete maps from this phone", Fmt.f(size / 1048576.0, 1) + " MB. They load again when you look at them.",
                    () -> a.load(() -> { a.maps.forget(); return null; }, r -> { if (showing()) build(); }));
        }

        u.section(body, "Display");
        c = u.card(body);
        label(c, "Theme");
        u.choice(c, new String[]{"auto", "light", "dark"}, new String[]{"Automatic", "Light", "Dark"}, s.theme, v -> {
            s.theme = v;
            a.save();
            a.restyle();
        });
        label(c, "Distance and fuel");
        u.choice(c, new String[]{"km", "mi"}, new String[]{"km, L/100 km", "Miles, mpg"}, s.dist, v -> { s.dist = v; a.save(); });
        label(c, "Temperature");
        u.choice(c, new String[]{"C", "F"}, new String[]{"Celsius", "Fahrenheit"}, s.temp, v -> { s.temp = v; a.save(); });
        EditText box = u.margin(u.field(c, "Currency symbol", s.currency, false), 0, 0, 0, 0);
        box.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        final Runnable later = a::save;
        box.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int i, int n, int m) {}
            @Override public void onTextChanged(CharSequence x, int i, int n, int m) {}
            @Override public void afterTextChanged(Editable e) {
                s.currency = e.toString().trim().isEmpty() ? "£" : e.toString().trim();
                box.removeCallbacks(later);
                box.postDelayed(later, 700);
            }
        });

        u.section(body, "Help");
        c = u.list(body);
        u.item(c, "Save diagnostic log", "Raw messages to and from the monitor, for fixing problems. Includes its Bluetooth address.",
                () -> a.saveFile("OpenBM-log.txt", "text/plain", MonitorService.logText()));
        u.item(c, "Source code and licence", "Based on OpenBatteryMonitor by yotoprules. Free software under the GNU GPL version 3 with a credit term, without warranty.",
                () -> a.launch(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/yotoprules/OpenBatteryMonitor"))));
        if (!a.data.demo()) u.item(c, "Try the demo", "Look around with made-up batteries", () -> a.boot(true));
        u.small(body, "OpenBM " + a.version() + ". An unofficial app, not made or supported by Ancel. Only the map uses the internet. Maps by OpenFreeMap, © OpenMapTiles, data from OpenStreetMap and its contributors (openstreetmap.org/copyright). Built on protocol work published by slydiman, bmgateway, antonkostryukov, bm6-pro, zm6-battery-monitor, KrystianD, haxrob and batmon-ha. Barcode reading by ZXing (Apache 2.0).");
    }

    private void label(LinearLayout c, String s) { a.u.margin(a.u.text(c, s, 14, a.u.soft), 0, 0, 0, 4); }

    @Override void leave() { if (!a.cfg.currency.equals(money)) a.save(); }

    @Override void changed() { if (!(a.getCurrentFocus() instanceof EditText)) build(); }
}
