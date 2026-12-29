package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Decides when a reading deserves a notification. A limit must be broken for a while, not once. */
final class AlarmEngine {
    static final class Rule {
        final String kind;
        final boolean below;
        final double limit, margin;
        Rule(String kind, boolean below, double limit, double margin) {
            this.kind = kind; this.below = below; this.limit = limit; this.margin = margin;
        }
    }

    private static final class State { long since = -1, fired = -1; }

    private final Map<String, State> states = new HashMap<String, State>();

    /** A limit is broken and its alarm is due within two minutes. */
    boolean pending;

    /** Returns the kinds to announce now. repeatMs of 0 announces once until it recovers. */
    List<String> check(List<Rule> rules, Map<String, Double> values, long delayMs, long repeatMs, long now) {
        List<String> out = new ArrayList<String>();
        pending = false;
        for (Rule r : rules) {
            Double v = values.get(r.kind);
            if (v == null) continue;
            State s = states.get(r.kind);
            if (s == null) { s = new State(); states.put(r.kind, s); }
            boolean broken = r.below ? v < r.limit : v > r.limit;
            boolean clear = r.below ? v >= r.limit + r.margin : v <= r.limit - r.margin;
            if (broken) {
                if (s.since < 0) s.since = now;
                boolean due = s.fired < 0 || repeatMs > 0 && now - s.fired >= repeatMs;
                if (now - s.since >= delayMs && due) { s.fired = now; out.add(r.kind); }
                else if (s.fired < 0 && s.since + delayMs - now < 120000) pending = true;
            } else {
                s.since = -1;
                if (clear) s.fired = -1;
            }
        }
        return out;
    }
}
