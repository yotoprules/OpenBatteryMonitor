package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

/** The three-step charging test. */
final class ChargeScreen extends Screen {
    private static final String[][] STEPS = {
            {"Idle, with everything on", "Let the engine idle. Switch on the headlights, blower, heated screen and interior lights."},
            {"Hold 2,500 to 3,000 rpm", "Switch everything off again. Handbrake on, out of gear, and keep the revs steady."},
            {"Idle, with everything off", "Let the engine settle back to idle. This checks the alternator for ripple."}};
    private static final long MEASURE = 7000, WAIT = 4000;

    private final String id;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final double[] average = new double[3];
    private int step, n;
    private boolean running;
    private long since, lastReading;
    private double sum;
    private Proto.Charge answer;
    private ChargeResult result;
    private TextView volts;
    private ProgressBar bar;

    ChargeScreen(MainActivity a, String id) { super(a); this.id = id; }

    @Override void build() {
        Ui u = a.u;
        LinearLayout body = a.begin("Charging test", null), c = u.card(body);
        body.setKeepScreenOn(running);
        if (result != null) { done(u, body, c); return; }
        u.margin(u.text(c, "Step " + (step + 1) + " of 3", 14, u.soft), 0, 0, 0, 4);
        u.heading(c, STEPS[step][0]);
        if (!running) {
            u.para(c, STEPS[step][1]);
            u.button(c, "Measure now", true, this::measure);
            return;
        }
        volts = u.text(c, Fmt.volts(a.live.get(id).v), 48, u.ink);
        volts.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        bar = u.bar(c);
    }

    private void measure() {
        Live s = a.live.get(id);
        if (s == null || !s.connected()) { a.toast("Connect to the monitor first."); return; }
        running = true;
        since = SystemClock.uptimeMillis();
        sum = n = 0;
        answer = null;
        build();
        a.data.chargeStep(id, step + 1);
        h.postDelayed(tick, 200);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long t = SystemClock.uptimeMillis() - since;
            bar.setProgress((int) Math.min(1000, t * 1000 / MEASURE));
            Live s = a.live.get(id);
            if (s == null || !s.connected()) {
                stop();
                step = 0;
                a.toast("Lost the connection. Try again closer to the battery.");
                build();
                return;
            }
            // The last step's answer from the monitor may take a little longer.
            if (t < MEASURE || step == 2 && answer == null && t < MEASURE + WAIT) { h.postDelayed(this, 200); return; }
            average[step] = n > 0 ? sum / n : s.v;
            stop();
            if (step < 2) step++;
            else finish();
            build();
        }
    };

    private void stop() { running = false; h.removeCallbacks(tick); }

    private void finish() {
        Device d = a.cfg.device(id);
        result = ChargeResult.of(answer, average[0], average[1], d.volts, d.lithium());
        try {
            JSONObject o = new JSONObject().put("idle", Device.round(result.idle)).put("rev", Device.round(result.rev))
                    .put("ripple", result.ripple == null ? JSONObject.NULL : result.ripple).put("cls", result.cls).put("res", result.title);
            Data to = a.data;
            long now = System.currentTimeMillis();
            a.load(() -> { to.addEvent(id, "charge", now, o); return null; }, null);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private void done(Ui u, LinearLayout body, LinearLayout c) {
        u.margin(u.tag(c, result.cls, result.title), 0, 0, 0, 4).setTextSize(18);
        u.text(c, result.advice, 16, u.soft);
        u.figures(c, "Idle", Fmt.volts(result.idle), "Revving", Fmt.volts(result.rev), "Ripple", result.ripple == null ? "–" : result.ripple + " mV");
        if (!result.own) {
            u.margin(u.text(c, "The monitor did not return its own result, so this uses the live readings and has no ripple figure.", 14, u.soft), 0, 12, 0, 0);
        }
        u.button(body, "Done", true, a::back);
    }

    @Override void state(Live s) {
        if (!running || !s.id.equals(id) || s.t == lastReading) return;
        lastReading = s.t;
        sum += s.v;
        n++;
        volts.setText(Fmt.volts(s.v));
    }

    @Override void charge(String from, Proto.Charge c) { if (running && step == 2 && from.equals(id)) answer = c; }
    @Override void leave() { stop(); a.body.setKeepScreenOn(false); }
}
