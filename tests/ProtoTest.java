package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import java.io.ByteArrayOutputStream;
import java.util.*;

/** Desktop tests, including a simulated monitor. Run with tests/run.sh */
public class ProtoTest {
    static int n;
    static void eq(Object want, Object got, String what) {
        n++;
        if (!want.equals(got)) throw new AssertionError(what + ": wanted " + want + ", got " + got);
    }
    static byte[] h(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return b;
    }
    static byte[] rec(double v, int soc, int t, int flag) {
        long x = Math.round(v * 100) << 20 | soc << 12 | Math.abs(t) << 4 | flag | (t < 0 ? 8 : 0);
        return new byte[]{(byte) (x >> 24), (byte) (x >> 16), (byte) (x >> 8), (byte) x};
    }

    /** Behaves as the BM300 Pro captures and BM6 protocol notes describe. */
    static class Sim implements Session.Io {
        List<byte[]> store = new ArrayList<byte[]>(); // newest first
        String crankHex; int dropChunk = -1; boolean noTrailer;
        List<byte[]> out = new ArrayList<byte[]>();
        List<Proto.Live> lives = new ArrayList<Proto.Live>();
        List<Proto.Rec> hist; boolean complete; int failed, histReq, stalls, saved; List<String> sent = new ArrayList<String>(); Proto.Charge chg; Proto.Crank crank; String ver;
        void tx(byte[] plain) { out.add(Proto.encrypt(plain)); }
        public boolean write(byte[] d) {
            byte[] c = Proto.decrypt(d);
            sent.add(Proto.hex(c));
            switch (c[2]) {
                case 1: tx(h("d1550102021125000000000000000000")); break;
                case 4: if (c[3] == 3) tx(h("d15504030105840592000c0000000000")); break;
                case 8: if (!Proto.customType(Proto.u8(c, 3)) || c[4] == 2) tx(h("d1550800000000000000000000000000")); break;
                case 7: tx(h("d15507ff000000000000000000000000")); tx(h("d155070010005c053300000000000000")); break;
                case 3:
                    tx(h("d15503ff000000000000000000000000"));
                    if (crankHex != null) { byte[] b = h(crankHex); for (int i = 0; i < b.length; i += 16) tx(Arrays.copyOfRange(b, i, i + 16)); crankHex = null; }
                    break;
                case 5:
                    histReq++;
                    int cnt = Math.min(store.size(), Proto.u8(c, 6) << 16 | Proto.u16(c, 7));
                    byte[] ack = Proto.command(5); ack[3] = (byte) (cnt >> 8); ack[4] = (byte) cnt; tx(ack);
                    for (int i = 0, k = 0; i < cnt; i += 40, k++) {
                        byte[] chunk = new byte[160];
                        for (int j = 0; j < 40 && i + j < cnt; j++) System.arraycopy(store.get(i + j), 0, chunk, j * 4, 4);
                        if (k == dropChunk) { dropChunk = -1; continue; }
                        tx(chunk);
                    }
                    if (noTrailer) break;
                    int L = cnt * 4 + 9; byte[] t = new byte[16];
                    t[0] = (byte) 0xff; t[1] = t[2] = (byte) 0xfe; t[3] = (byte) (L >> 16); t[4] = (byte) (L >> 8); t[5] = (byte) L; tx(t);
            }
            return true;
        }
        public void live(Proto.Live l) { lives.add(l); }
        public void history(List<Proto.Rec> r, long now, boolean ok) { hist = r; complete = ok; }
        public void historyFailed() { failed++; }
        public void crank(Proto.Crank c) { crank = c; }
        public void charge(Proto.Charge c) { chg = c; }
        public void typeSaved() { saved++; }
        public void version(String v) { ver = v; }
        public void progress(int a, int b) {}
        public void log(String s) {}
        public void stalled() { stalls++; }
    }
    static long run(Session s, Sim sim, long t, long ms) {
        for (long e = t + ms; t < e; t += 100) {
            s.tick(t);
            List<byte[]> o = sim.out; sim.out = new ArrayList<byte[]>();
            for (byte[] b : o) s.received(b, t);
        }
        return t;
    }

    /** Frames from a real BM300 Pro, with the dates moved. */
    static void real() {
        long synced = 1778795051000L;
        List<Proto.Rec> r = Proto.decodeHistory(h("4e0480d04fd480b40000000059a480b058a470a059f460a059c450a059d440924db440804dc44090"), 10, synced);
        eq(9, r.size(), "nine readings and a counter");
        Proto.Rec start = r.get(2), stop = r.get(7);
        eq(1, start.event, "start"); eq(2, stop.event, "stop");
        eq(1778794260000L, start.time, "history start");
        eq(1778794860000L, stop.time, "history stop");
        // A power cut: the marked record carries the clock, older ones count back from it
        r = Proto.decodeHistory(h("4db440804db440816a0600004db440804db44080"), 5, synced);
        eq(4, r.size(), "clock word is not a reading");
        long cut = Proto.oddMinute(0x6a060000L * 1000);
        eq(cut, r.get(2).time, "anchored"); eq(cut - 240000, r.get(0).time, "older follow"); eq(true, r.get(3).time > cut, "newer do not");
        Proto.CrankRx rx = new Proto.CrankRx(); Proto.Crank c = null;
        byte[] b = h("d155030203ab01f46a064230fffffe4e74e74e74e74e749436bfffefe0000000");
        for (int i = 0; i < b.length; i += 16) c = rx.feed(b, i, 1778795057195L);
        eq(9.39, c.volts, "v"); eq(500, c.durationMs, "ms"); eq(1778795056000L, c.time, "crank time"); eq(2, c.status, "low");
        // The 1.0 mistake is reversible
        long wrong = 1778795057195L - 0x6a06 * 120000L; int hits = 0;
        for (long k = 27000; k < 28500; k++) if ((wrong + k * 120000) / 1000 >> 16 == k) { hits++; eq(1778795057195L, wrong + k * 120000, "repaired"); }
        eq(1, hits, "one answer");
    }

    public static void main(String[] a) {
        // Live frames captured from real BM300 Pro units (bmgateway notes)
        Proto.Live l = Proto.parseLive(h("d155070010005c053300000000000000"), 0);
        eq(13.31, l.volts, "volts"); eq(92, l.soc, "soc"); eq(16, l.temp, "temp"); eq(0, l.status, "status");
        l = Proto.parseLive(h("d1550701020264058f00000000020000"), 0);
        eq(-2, l.temp, "negative temp"); eq(14.23, l.volts, "v"); eq(2, l.status, "charging");
        eq(true, Proto.parseLive(h("d15507ff000000000000000000000000"), 0) == null, "ack ignored");
        eq("d155050000000001000000000000000000".substring(0, 32), Proto.hex(Proto.historyCommand(256)), "matches b7=01, verified on BM300 Pro");
        // Real BM300 Pro and BM6 history records
        List<Proto.Rec> r = Proto.decodeHistory(h("53b620f053a620e052e6402a"), 3, 1000000000L);
        eq(13.39, r.get(2).volts, "hist v"); eq(98, r.get(2).soc, "hist soc"); eq(15, r.get(2).temp, "hist t");
        eq(-2, r.get(0).temp, "hist neg"); eq(1, r.get(0).event, "start flag"); eq(Proto.oddMinute(1000000000L) - 240000, r.get(0).time, "time");
        real();

        long now = 2000000000000L;
        Sim sim = new Sim();
        for (int i = 0; i < 50801; i++) sim.store.add(rec(12.4 + (i % 50) / 100.0, 80, i % 7 - 3, 0));
        sim.store.set(10, rec(13.9, 90, 5, 4));                       // stop ...
        sim.store.set(11, new byte[]{0, 3, 0, 7});                    // ... with its counters
        sim.store.set(20, rec(14.1, 85, 5, 2));                       // start
        StringBuilder c = new StringBuilder("d1550301043306407735" + "9400fffffe");
        for (int i = 0; i < 352; i++) c.append(String.format("%03x", i < 8 ? 1232 : 1075 + i % 90));
        c.append("fffefe"); while (c.length() % 32 != 0) c.append('0');
        sim.crankHex = c.toString();
        Session s = new Session(sim);
        s.ready(now, Proto.MAX_RECORDS);
        long t = run(s, sim, now, 20000);
        eq("2.2", sim.ver, "version");
        eq(50800, sim.hist.size(), "all but the counter word"); eq(true, sim.complete, "complete"); eq(1, sim.histReq, "one request");
        Proto.Rec stop = sim.hist.get(50800 - 1 - 10), start = sim.hist.get(50800 - 1 - 19);
        eq(2, stop.event, "stop"); eq(7, stop.accel, "accel is the larger"); eq(3, stop.decel, "decel"); eq(1, start.event, "start");
        eq(9 * 120000L, stop.time - start.time, "counter word takes no time");
        eq(10.75, sim.crank.volts, "crank v"); eq(1600, sim.crank.durationMs, "crank ms"); eq(352, sim.crank.samples.length, "samples"); eq(2000000000000L, sim.crank.time, "crank clock");
        eq(true, sim.sent.get(1).startsWith("d155097735"), "clock set after version");
        eq(12.32, sim.crank.samples[0], "first sample"); eq(true, sim.lives.size() >= 2, "live before and after");

        sim.dropChunk = 3; sim.histReq = 0; sim.hist = null;             // a lost packet is noticed and retried
        s.requestHistory(1000); t = run(s, sim, t, 10000);
        eq(2, sim.histReq, "retried"); eq(999, sim.hist.size(), "retry result");
        sim.noTrailer = true; sim.hist = null;                            // no end marker: keep what came
        s.requestHistory(80); t = run(s, sim, t, 10000);
        eq(79, sim.hist.size(), "kept"); eq(false, sim.complete, "marked incomplete");
        sim.noTrailer = false; sim.store.clear(); sim.hist = null;        // brand-new monitor
        s.requestHistory(100); t = run(s, sim, t, 15000);
        eq(0, sim.hist.size(), "empty history"); eq(0, sim.failed, "not an error");
        // Cranking result pushed while only listening
        sim.crank = null; byte[] cb = h(c.toString());
        for (int i = 0; i < cb.length; i += 16) s.received(Proto.encrypt(Arrays.copyOfRange(cb, i, i + 16)), t);
        eq(352, sim.crank.samples.length, "pushed crank");
        Sim dead = new Sim() { public boolean write(byte[] d) { return true; } };
        Session ds = new Session(dead); ds.ready(now, 10); run(ds, dead, now, 90000);
        eq(true, dead.stalls > 0, "silent monitor noticed"); eq(1, dead.failed, "failure reported once");

        // Battery type and charging test, as the Ancel app sends them
        double[] tab = {12.9, 12.8, 12.7, 12.6, 12.5, 12.4, 12.3, 12.2, 12.1, 12.0, 11.9};
        eq("d1550822000000000000000000000000", Proto.hex(Proto.typeCommands(0x22, null).get(0)), "12 V AGM");
        eq("d15508240150a5004f64ec4e24d80000", Proto.hex(Proto.typeCommands(0x24, tab).get(0)), "table, first half");
        eq("d1550824024ce4c44ba4b04a60000000", Proto.hex(Proto.typeCommands(0x24, tab).get(1)), "table, second half");
        sim.sent.clear(); s.requestType(0x24, tab); t = run(s, sim, t, 4000);
        eq(1, sim.saved, "one confirmation for two frames");
        s.requestCharge(3); t = run(s, sim, t, 3000);
        eq(14.12, sim.chg.idle, "idle"); eq(14.26, sim.chg.load, "revving"); eq(12, sim.chg.rippleMv, "ripple"); eq(1, sim.chg.status, "ok");

        AlarmEngine e = new AlarmEngine();
        List<AlarmEngine.Rule> rules = Collections.singletonList(new AlarmEngine.Rule("lowV", true, 12.0, 0.1));
        Map<String, Double> v = new HashMap<String, Double>();
        v.put("lowV", 9.5); eq(0, e.check(rules, v, 30000, 3600000, 0).size(), "a dip alone is quiet");
        v.put("lowV", 12.5); e.check(rules, v, 30000, 3600000, 2000);
        v.put("lowV", 11.8); e.check(rules, v, 30000, 3600000, 5000);
        eq(1, e.check(rules, v, 30000, 3600000, 35000).size(), "fires after the delay");
        eq(0, e.check(rules, v, 30000, 3600000, 36000).size(), "once");
        eq(1, e.check(rules, v, 30000, 3600000, 3640000).size(), "reminds");
        System.out.println(n + " checks passed");
    }
}
