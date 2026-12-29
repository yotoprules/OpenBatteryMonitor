package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

/**
 * Finds out which kind of monitor this is. A BM2 talks without being asked; the others answer a request for a
 * reading, but only one made with their own key. Nothing else is sent.
 */
final class Probe extends Session {
    private static final int LISTEN = 2500, WAIT = 3000, ROUNDS = 4;
    private long next;
    private int asked, heard;
    private boolean on;

    Probe(Io io) { super(io, Proto.UNKNOWN); }

    @Override void ready(long now, int historyCount) { on = true; next = now + LISTEN; }
    @Override boolean busy() { return true; }
    @Override boolean syncing() { return false; }
    @Override void requestHistory(int count) {}
    @Override void requestType(int code, double[] table) {}
    @Override void requestCharge(int step) {}

    @Override void tick(long now) {
        if (!on || now < next) return;
        if (asked >= ROUNDS * 2) { on = false; io.stalled(); return; }
        int model = asked % 2 == 0 ? Proto.BM7 : Proto.BM6;
        if (!io.write(Proto.encrypt(Proto.command(Proto.OP_LIVE), model))) { next = now + 200; return; }
        io.log("> is it a " + Proto.modelName(model) + "?");
        asked++;
        next = now + WAIT;
    }

    @Override void received(byte[] data, long now) {
        if (!on) return;
        for (int model : new int[]{Proto.BM7, Proto.BM6}) {
            byte[] p = Proto.decrypt(data, model);
            if (p == null || !Proto.isFrame(p, 0, Proto.OP_LIVE)) continue;
            if (p.length > 16) { io.log("a jump starter, not a monitor"); on = false; io.stalled(); return; }
            // The acknowledgement is the same on a jump starter, so wait for a reading.
            if (Proto.parseLive(p, 0) == null) { next = Math.max(next, now + WAIT); return; }
            found(model);
            return;
        }
        byte[] p = Proto.decrypt(data, Proto.BM2);
        if (p != null && Proto.parseBm2(p) != null) { if (++heard == 2) found(Proto.BM2); }
        else io.log("? " + Proto.hex(data));
    }

    private void found(int model) {
        on = false;
        io.log("it is a " + Proto.modelName(model));
        io.identified(model);
    }
}
