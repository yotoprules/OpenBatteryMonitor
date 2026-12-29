package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.app.AlertDialog;
import android.text.InputFilter;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** A battery's settings. Nothing is kept until Save. */
final class EditScreen extends Screen {
    private static final int[] EVERY = {0, 6, 12, 24, 48, 168};
    private static final String[] EVERY_NAMES = {"Off", "6 hours", "12 hours", "Daily", "2 days", "Weekly"};

    private final Device d;
    /** Each reads one box back into d. */
    private final List<Runnable> boxes = new ArrayList<>();

    EditScreen(MainActivity a, String id) { super(a); d = a.cfg.device(id).copy(); }

    private interface Set { void to(double v); }

    /** Leaves the setting alone unless the text was changed, so rounding on screen never creeps in. */
    private void read(EditText e, Set set) {
        final String was = e.getText().toString();
        boxes.add(() -> {
            String s = e.getText().toString();
            double v = Fmt.num(s, Double.NaN);
            if (!s.equals(was) && !Double.isNaN(v)) set.to(v);
        });
    }

    @Override void build() {
        Ui u = a.u;
        boxes.clear();
        LinearLayout body = a.begin("Edit battery", null), c = u.card(body);
        EditText name = u.field(c, "Name", d.name, false);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(40)});
        boxes.add(() -> { String s = name.getText().toString().trim(); d.name = s.isEmpty() ? d.id : s; });
        if (d.model != Proto.BM7) u.margin(u.small(c, d.model == Proto.UNKNOWN ? "OpenBM works out which monitor this is when it first connects. More settings may appear then."
                : "Monitor: " + Proto.modelName(d.model) + ". OpenBM has not been tried on a real one yet, so check its readings against another meter or its own app."), 0, 0, 0, 12);
        if (d.model == Proto.BM7) {
        label(c, "Battery voltage");
        u.choice(c, new String[]{"6", "12", "24"}, new String[]{"6 V", "12 V", "24 V"}, "" + d.volts,
                v -> redo(() -> d.setVolts(Integer.parseInt(v))));
        label(c, "Used in");
        u.choice(c, new String[]{"car", "store"}, new String[]{"Vehicle or boat", "Energy storage"}, d.use, v -> d.use = v);
        }
        if (d.model == Proto.BM7 || d.model == Proto.BM6) {
        label(c, "Battery type");
        u.drop(c, "Battery type", Device.TYPE_NAMES, Math.max(0, Arrays.asList(Device.TYPES).indexOf(d.type)), u.page,
                i -> redo(() -> d.setType(Device.TYPES[i])));
        u.margin(u.small(c, d.type.equals("monitor") ? "The monitor keeps whatever type was last set, here or in the Ancel app."
                : "Saved to the monitor itself, which works out the charge percentage. The Ancel app sets its own choice again whenever it connects."),
                0, 0, 0, d.table == null ? 0 : 12);
        if (d.table != null) table(u, c);
        }

        u.section(body, "Alarms and updates");
        c = u.list(body);
        limit(u, c, "lowV", "Voltage below", "V");
        limit(u, c, "highV", "Voltage above", "V");
        limit(u, c, "lowSoc", "Charge below", "%");
        if (d.model != Proto.BM2) {
        limit(u, c, "lowT", "Colder than", a.cfg.fahrenheit() ? "°F" : "°C");
        limit(u, c, "highT", "Hotter than", a.cfg.fahrenheit() ? "°F" : "°C");
        u.toggle(c, "Weak engine start", null, d.crank, v -> d.crank = v);
        }
        LinearLayout r = u.item(c, "Battery update", "A quiet message with the current level", null);
        int at = 0;
        for (int i = 0; i < EVERY.length; i++) if (EVERY[i] == d.every) at = i;
        LinearLayout hold = u.column();
        r.addView(hold, Ui.size(u.dp(124), Ui.WRAP));
        u.margin(hold, 8, 0, 0, 0);
        u.margin((android.view.View) u.drop(hold, "Battery update", EVERY_NAMES, at, u.page, i -> d.every = EVERY[i]).getParent(), 0, 0, 0, 0);
        r = u.item(c, "Wait before alarming", "Ignores brief dips", null);
        read(u.number(r, "Seconds to wait", "" + d.delay, "s"), v -> d.delay = (int) Math.max(0, Math.min(3600, v)));
        r = u.item(c, "Remind me every", "0 means once only", null);
        read(u.number(r, "Minutes between reminders", "" + d.repeat, "min"), v -> d.repeat = (int) Math.max(0, Math.min(10080, v)));

        u.section(body, "Fuel, for trip costs");
        c = u.list(body);
        boolean mi = a.cfg.miles();
        r = u.item(c, mi ? "Miles per gallon" : "Litres per 100 km", null, null);
        read(u.number(r, "Fuel use", Fmt.plain(Math.round((mi ? Fmt.mpg(d.fuel) : d.fuel) * 10) / 10.0), null),
                v -> { if (v > 0) d.fuel = mi ? Fmt.mpg(v) : v; });
        r = u.item(c, "Price per litre (" + a.cfg.currency + ")", null, null);
        read(u.number(r, "Price per litre", Fmt.plain(d.price), null), v -> d.price = Math.max(0, v));

        Flow last = u.margin(u.flow(body, 10, 10), 0, 4, 0, 0);
        u.button(last, "Save", true, this::save);
        u.button(last, "Remove battery", false, this::remove).setTextColor(u.bad);
    }

    private void label(LinearLayout c, String s) { a.u.margin(a.u.text(c, s, 14, a.u.soft), 0, 0, 0, 4); }

    private void table(Ui u, LinearLayout c) {
        label(c, "How the percentage is worked out");
        u.choice(c, new String[]{"volt", "smart"}, new String[]{"From voltage", "Smart estimate"}, d.method, v -> redo(() -> d.method = v));
        u.small(c, d.method.equals("smart") ? "The monitor's own algorithm, guided by this table. Steadier."
                : "Follows the table directly, so it jumps when the voltage does.");
        LinearLayout r = null;
        for (int i = 0; i < 11; i++) {
            final int k = i;
            if (i % 2 == 0) {
                r = u.row();
                c.addView(r, Ui.size(Ui.FILL, Ui.WRAP));
                u.margin(r, 0, 0, 0, 8);
            }
            LinearLayout one = u.row();
            u.text(one, 100 - i * 10 + " %", 14, u.soft).setLayoutParams(Ui.share());
            read(u.number(one, "Volts at " + (100 - i * 10) + " %", Fmt.f(d.table[i], 2), null), v -> d.table[k] = v);
            r.addView(one, Ui.share());
            u.margin(one, i % 2 == 0 ? 0 : 8, 0, i % 2 == 0 ? 8 : 0, 0);
            if (i == 10) { r.addView(new android.view.View(u.c), Ui.share()); u.margin(r.getChildAt(1), 8, 0, 0, 0); }
        }
    }

    private void limit(Ui u, LinearLayout c, String key, String title, String unit) {
        Device.Limit l = d.limits.get(key);
        boolean f = key.endsWith("T") && a.cfg.fahrenheit();
        LinearLayout r = u.item(c, title, null, null);
        EditText e = u.number(r, title + ", " + unit, f ? "" + Math.round(l.val * 1.8 + 32) : Fmt.plain(l.val), unit);
        read(e, v -> l.val = f ? (v - 32) / 1.8 : v);
        usable(e, l.on);
        u.toggle(r, title, l.on, on -> { l.on = on; usable(e, on); });
    }

    private void usable(EditText e, boolean on) { e.setEnabled(on); e.setAlpha(on ? 1 : .45f); }

    /** For choices that change what else is on the screen. */
    private void redo(Runnable change) { keep(); change.run(); build(); }

    @Override void identified(Device now) { if (now.id.equals(d.id)) redo(() -> d.model = now.model); }

    @Override void keep() { for (Runnable r : boxes) r.run(); }

    void save() {
        keep();
        if (!d.tableFalls()) { a.toast("Each voltage must be lower than the one above it."); return; }
        int at = a.cfg.devices.indexOf(a.cfg.device(d.id));
        d.stampType(a.cfg.devices.get(at), System.currentTimeMillis());
        d.connect = a.cfg.devices.get(at).connect;
        a.cfg.devices.set(at, d);
        a.save();
        a.toast("Saved");
        a.back();
    }

    private void remove() {
        new AlertDialog.Builder(a.u.c).setTitle("Remove " + d.name + "?")
                .setMessage("Its saved history, tests and trips are deleted from this phone. The monitor keeps its own last 72 days.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (x, w) -> {
                    a.cfg.devices.remove(a.cfg.device(d.id));
                    a.save();
                    a.live.remove(d.id);
                    a.recent.remove(d.id);
                    Data from = a.data;
                    a.load(() -> { from.forget(d.id); return null; }, null);
                    if (d.id.equals(a.cur) && !a.cfg.devices.isEmpty()) a.select(a.cfg.devices.get(0).id);
                    a.tab(0);
                }).show();
    }
}
