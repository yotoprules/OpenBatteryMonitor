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
    private final int minutes;

    SettingsScreen(MainActivity a) { super(a); money = a.cfg.currency; minutes = a.cfg.look; }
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
        u.toggle(c, "Always stay connected", "Also while the app is closed. Quickest to warn you, but Bluetooth never rests.", s.always, v -> {
            s.always = v;
            a.save();
            a.body.postDelayed(() -> { if (showing()) build(); }, 250);
        });
        if (!s.always) every(u, c, s);
        wifi(u, c, s);
        u.toggle(c, "Record routes and parking", "Uses location while the engine runs. The record stays on this phone. The first minutes of a drive can be missing if the app is closed.", s.gps, v -> {
            s.gps = v;
            a.save();
            if (v && !a.env.loc) a.ask("location");
            a.body.postDelayed(() -> { if (showing()) build(); }, 250); // after the switch has moved
        });
        if (s.gps && !a.env.loc) u.item(c, "Allow location", "Not allowed yet, so routes are not being recorded", () -> a.ask("location"));
        else if ((s.gps || !s.wifi.isEmpty()) && !a.env.locAlways) u.item(c, "Allow location all the time", "Lets OpenBM record routes and recognise your Wi-Fi after the phone restarts", () -> a.ask("always"));
        if (!a.env.note) u.item(c, "Allow notifications", "Alarms cannot be shown until you do", () -> a.ask("notifications"));
        u.item(c, "Battery optimisation", a.env.exempt && a.env.sdk < 24 ? "OpenBM is exempt. While your phone sleeps, Android 6 can still hold checks back to about every 9 minutes."
                        : a.env.exempt ? "OpenBM is exempt, so it can check on time"
                        : "Not exempt. While your phone sleeps, Android can then hold checks back to about every 9 minutes, or longer if you rarely open OpenBM.",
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

        u.toggle(u.list(body), "Keep the screen on", "While OpenBM is open", s.awake, v -> { s.awake = v; a.save(); });

        u.section(body, "Help");
        c = u.list(body);
        u.item(c, "Save diagnostic log", "Raw messages to and from the monitor, for fixing problems. Includes its Bluetooth address.",
                () -> a.saveFile("OpenBM-log.txt", "text/plain", MonitorService.logText()));
        u.item(c, "Source code and licence", "Based on OpenBatteryMonitor by yotoprules. Free software under the GNU GPL version 3 with a credit term, without warranty.",
                () -> a.launch(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/yotoprules/OpenBatteryMonitor"))));
        if (!a.data.demo()) u.item(c, "Try the demo", "Look around with made-up batteries", () -> a.boot(true));
        u.small(body, "OpenBM " + a.version() + ". An unofficial app, not made or supported by Ancel. Only the map uses the internet. Maps by OpenFreeMap, © OpenMapTiles, data from OpenStreetMap and its contributors (openstreetmap.org/copyright). Built on protocol work published by slydiman, bmgateway, antonkostryukov, bm6-pro, zm6-battery-monitor, KrystianD, haxrob and batmon-ha. Barcode reading by ZXing (Apache 2.0).");
    }

    /** One switch for each chosen network, and one for the network in use. */
    private void wifi(Ui u, LinearLayout c, Settings s) {
        if (!s.background) return;
        String now = a.env.wifi;
        boolean named = now != null && !now.isEmpty();
        String about = "While the app is closed and your phone is on a Wi-Fi you choose, OpenBM leaves the battery alone. It cannot warn you then. "
                + "It starts again when you leave the Wi-Fi or open the app.";
        if (!a.env.loc) {
            u.item(c, "Pause on favourite Wi-Fi", about + " Tap to allow location, which Android needs to tell OpenBM the Wi-Fi's name.", () -> a.ask("location"));
        } else if (now != null && !named && !a.env.locSwitch) {
            u.item(c, "Pause on favourite Wi-Fi", about + " Tap to turn on your phone's location, which Android needs to tell OpenBM the Wi-Fi's name.",
                    () -> a.launch(new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)));
        } else {
            u.item(c, "Pause on favourite Wi-Fi", named ? about : about + (now == null ? " Join a Wi-Fi to choose it." : " Android does not say which Wi-Fi this is."), null);
        }
        java.util.TreeSet<String> all = new java.util.TreeSet<>(s.wifi);
        if (named) all.add(now);
        for (String n : all) {
            u.toggle(c, "Pause on \u201c" + n + "\u201d", n.equals(now) ? "Your phone is on it now" : "", s.wifi.contains(n), v -> {
                s.wifi.remove(n);
                if (v) s.wifi.add(n);
                a.save();
            });
        }
    }

    private void every(Ui u, LinearLayout c, Settings s) {
        LinearLayout r = u.item(c, "Look at the battery every", "While the app is closed, from 1 to 60 minutes. In between, Bluetooth rests. A short time warns you sooner but uses more of your phone's battery.", null);
        EditText box = u.number(r, "Minutes between looks", "" + s.look, "min");
        u.margin(box, 10, 0, 0, 0);
        box.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        box.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2)});
        final Runnable later = a::save;
        box.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int i, int n, int m) {}
            @Override public void onTextChanged(CharSequence x, int i, int n, int m) {}
            @Override public void afterTextChanged(Editable e) {
                double v = Fmt.num(e.toString(), Double.NaN);
                if (Double.isNaN(v) || (int) v == s.look) return;
                s.look = (int) Math.max(1, Math.min(60, v));
                box.removeCallbacks(later);
                box.postDelayed(later, 700);
            }
        });
        // Shows what was made of it, such as 60 for 75
        box.setOnFocusChangeListener((v, on) -> { if (!on && !box.getText().toString().equals("" + s.look)) box.setText("" + s.look); });
    }

    private void label(LinearLayout c, String s) { a.u.margin(a.u.text(c, s, 14, a.u.soft), 0, 0, 0, 4); }

    @Override void leave() { if (!a.cfg.currency.equals(money) || a.cfg.look != minutes) a.save(); }

    @Override void changed() { if (!(a.getCurrentFocus() instanceof EditText)) build(); }
}
