package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.widget.LinearLayout;

import java.util.List;

/** Where the car was left. */
final class FindScreen extends Screen {
    FindScreen(MainActivity a) { super(a); }
    @Override int tab() { return 3; }

    @Override void build() {
        if (!a.haveDevice("Find car")) return;
        Data from = a.data;
        String id = a.cur;
        load(() -> from.events(id, "park", 1), this::show);
    }

    private void show(List<Data.Event> parked) {
        Ui u = a.u;
        LinearLayout body = a.begin("Find car", null);
        a.picker(body);
        if (parked.isEmpty()) {
            LinearLayout c = u.card(body);
            u.heading(c, "No parking spot yet");
            u.para(c, "OpenBM notes where your phone is when the engine stops, if you let it use your location.");
            if (!a.cfg.gps) u.button(c, "Use my location", true, () -> { a.cfg.gps = true; a.save(); a.ask("location"); build(); });
            return;
        }
        Data.Event p = parked.get(0);
        double lat = p.d.optDouble("lat", 0), lon = p.d.optDouble("lon", 0);
        LinearLayout c = u.card(body);
        u.text(c, "Parked", 14, u.soft);
        Ui.medium(u.text(c, a.fmt.when(p.ts), 20, u.ink));
        a.mapTrouble(body);
        MapBox m = new MapBox(a, body, MapView.one(lat, lon), 340);
        u.button(body, "Take me to it", true, () -> a.showOnMap(lat, lon)).setLayoutParams(Ui.size(Ui.FILL, Ui.WRAP));
        m.saver(body);
    }

    @Override void history(String id) { if (id.equals(a.cur)) build(); }
}
