package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Finding a new monitor: nearby, by barcode, or by typing its code. */
final class AddScreen extends Screen {
    private final Map<String, TextView> signals = new HashMap<>();
    private LinearLayout near, others;
    private View none;
    private TextView more;
    private EditText code;
    private String typed = "";
    private boolean open;
    private int extra;

    AddScreen(MainActivity a) { super(a); }

    @Override void build() {
        Ui u = a.u;
        LinearLayout body = a.begin("Add a battery", null);
        signals.clear();
        extra = 0;
        a.troubles(body);
        u.para(body, "Searching nearby. The code on your monitor's case should match the address shown here.");
        near = u.list(body);
        near.setVisibility(View.GONE);
        LinearLayout c = u.card(body);
        none = c;
        u.text(c, "No monitor heard yet. If the Ancel app is open on any phone, close it: a connected monitor goes silent.", 16, u.soft);
        more = Ui.medium(u.text(body, "", 14, u.soft));
        more.setPadding(0, u.dp(12), 0, u.dp(12));
        more.setAccessibilityDelegate(Ui.BUTTON);
        more.setOnClickListener(v -> { open = !open; count(); });
        others = u.list(body);
        count();
        u.section(body, "Not listed?");
        c = u.card(body);
        u.margin(u.button(c, "Scan the barcode", true, a::scanCode), 0, 0, 0, 16);
        code = u.field(c, "Or type the code from the case", typed, false);
        code.setHint("12 letters and numbers");
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
        u.button(c, "Add by code", false, () -> {
            String s = CodeReader.serial(code.getText().toString().toUpperCase(Locale.ROOT).replaceAll("[^0-9A-Z]", ""));
            if (s == null) a.toast("The code should be 12 characters, using 0–9 and A–F.");
            else a.added(s, Proto.UNKNOWN);
        });
        a.data.find(true);
    }

    private void count() {
        more.setVisibility(extra > 0 ? View.VISIBLE : View.GONE);
        more.setText((open ? "Hide other Bluetooth devices (" : "Show other Bluetooth devices (") + extra + ")");
        others.setVisibility(open && extra > 0 ? View.VISIBLE : View.GONE);
    }

    @Override void found(Data.Found f) {
        if (a.cfg.device(f.id) != null || !f.likely && f.name.isEmpty()) return;
        Ui u = a.u;
        String signal = f.rssi > -65 ? "Strong signal" : f.rssi > -82 ? "Fair signal" : "Weak signal";
        if (signals.containsKey(f.id)) {
            if (!signals.get(f.id).getText().toString().equals(signal)) signals.get(f.id).setText(signal);
            return;
        }
        LinearLayout r = u.item(f.likely ? near : others, f.name.isEmpty() ? "Battery monitor" : f.name, f.id, () -> a.added(f.id, Proto.modelOf(f.name)));
        signals.put(f.id, u.margin(u.text(r, signal, 14, u.soft), 8, 0, 0, 0));
        if (f.likely) {
            near.setVisibility(View.VISIBLE);
            none.setVisibility(View.GONE);
        } else {
            extra++;
            count();
        }
    }

    @Override void keep() { typed = code.getText().toString(); }
    @Override void leave() { keep(); a.data.find(false); }
    @Override void changed() { keep(); build(); }
}
