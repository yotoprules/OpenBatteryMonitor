package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

/** What a charging test means. */
final class ChargeResult {
    final String cls, title, advice;
    final double idle, rev;
    /** Millivolts, or null when the monitor gave no result of its own. */
    final Integer ripple;
    final boolean own;

    private ChargeResult(String cls, String title, String advice, double idle, double rev, Integer ripple, boolean own) {
        this.cls = cls; this.title = title; this.advice = advice;
        this.idle = idle; this.rev = rev; this.ripple = ripple; this.own = own;
    }

    /** m: the monitor's own answer, or null; idle and rev: averages of the live readings. */
    static ChargeResult of(Proto.Charge m, double idle, double rev, int volts, boolean lithium) {
        double k = volts / 12.0, lo = (lithium ? 13 : 13.5) * k, hi = 14.7 * k;
        boolean own = m != null && m.idle > 5 * k && m.load > 5 * k;
        if (own) { idle = m.idle; rev = m.load; }
        Integer ripple = own ? (Integer) m.rippleMv : null;
        double top = Math.max(idle, rev), low = Math.min(idle, rev);
        if (top >= hi && (!own || m.status == 2)) {
            return new ChargeResult("bad", "Voltage too high", "This can damage the battery. The regulator may be faulty, though some cars go a little higher in cold weather.", idle, rev, ripple, own);
        }
        if (own ? m.status == 3 : low < lo) {
            return top < 13 * k
                    ? new ChargeResult("bad", "Not charging", "Check the alternator, its belt and the wiring.", idle, rev, ripple, own)
                    : new ChargeResult("warn", "Charging voltage low", "Check the belt and connections. Cars with smart alternators also lower the voltage on purpose, so test again after a drive.", idle, rev, ripple, own);
        }
        if (ripple != null && ripple > 30) {
            return new ChargeResult("warn", "High ripple", "The voltage is fine but uneven, which can mean a failing diode in the alternator.", idle, rev, ripple, own);
        }
        return new ChargeResult("ok", "Charging normally", "The alternator is doing its job.", idle, rev, ripple, own);
    }
}
