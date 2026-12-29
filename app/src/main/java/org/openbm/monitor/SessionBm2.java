package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import java.io.ByteArrayOutputStream;

/**
 * The BM2 sends its voltage and charge by itself and can hand over its history, always all of it. It has no
 * temperature, and no cranking or charging tests that are known.
 *
 * History: "E7 01" is answered with "E7 size(3)", then "E3 00 00 size(4)" with FFFFFE, the records, and "FFFEFE length(3)".
 */
final class SessionBm2 extends Session {
    private static final int IDLE = 0, SIZE = 1, PAUSE = 2, DATA = 3;
    private int step, size, tries;
    private long due, lastRx;
    private boolean ready, wanted, started;
    private final ByteArrayOutputStream in = new ByteArrayOutputStream();

    SessionBm2(Io io) { super(io, Proto.BM2); }

    @Override void ready(long now, int historyCount) {
        ready = true;
        lastRx = now;
        due = now + 1500;
        wanted = historyCount > 0;
    }

    @Override boolean busy() { return !ready || syncing(); }
    @Override boolean syncing() { return wanted || step != IDLE; }
    @Override void requestHistory(int count) { if (step == IDLE) wanted = true; }
    @Override void requestType(int code, double[] table) {}
    @Override void requestCharge(int step) {}

    @Override void tick(long now) {
        if (!ready) return;
        if (now - lastRx > 30000) { lastRx = now; io.stalled(); return; }
        if (now < due) return;
        if (step == IDLE && wanted) {
            if (!send(new byte[]{(byte) 0xe7, 1}, now)) return;
            step = SIZE;
            due = now + 5000;
        } else if (step == PAUSE) {
            if (!send(new byte[]{(byte) 0xe3, 0, 0, 0, (byte) (size >> 16), (byte) (size >> 8), (byte) size}, now)) return;
            step = DATA;
            started = false;
            in.reset();
            due = now + 8000;
        } else if (step == SIZE || step == DATA) {
            again(now);
        }
    }

    private boolean send(byte[] cmd, long now) {
        byte[] b = java.util.Arrays.copyOf(cmd, 16);
        if (!io.write(Proto.encrypt(b, Proto.BM2))) { due = now + 200; return false; }
        io.log("> " + Proto.hex(b));
        return true;
    }

    private void again(long now) {
        step = IDLE;
        due = now + 1000;
        if (++tries < 3) return; // still wanted
        tries = 0;
        wanted = false;
        io.historyFailed();
    }

    @Override void received(byte[] data, long now) {
        byte[] all = Proto.decrypt(data, Proto.BM2);
        if (all == null) { io.log("? " + Proto.hex(data)); return; }
        lastRx = now;
        for (int off = 0; off < all.length; off += 16) block(java.util.Arrays.copyOfRange(all, off, off + 16), now);
    }

    private void block(byte[] p, long now) {
        // No record can start with F5: that would be over 39 volts.
        Proto.Live l = Proto.parseBm2(p);
        if (l != null) { io.live(l); return; }
        int mark = Proto.u8(p, 0) << 16 | Proto.u16(p, 1);
        if (step == SIZE && Proto.u8(p, 0) == 0xe7) {
            io.log("< " + Proto.hex(p));
            size = Proto.u8(p, 1) << 16 | Proto.u16(p, 2);
            if (size == 0) { finish(0, now); return; }
            step = PAUSE;
            due = now + 1000; // it ignores a request that comes sooner
        } else if (step == DATA && mark == 0xfffffe) {
            started = true;
            in.reset();
            io.progress(0, 0);
            due = now + 5000;
        } else if (step == DATA && started && mark == 0xfffefe) {
            io.log("< " + Proto.hex(p));
            int length = (Proto.u8(p, 3) << 16 | Proto.u16(p, 4)) - 9;
            if (length < 0 || length > in.size()) again(now); // something was lost, which would shift every time
            else finish(length / 4, now);
        } else if (step == DATA && started) {
            in.write(p, 0, 16);
            due = now + 5000;
            io.progress(in.size() / 4, 0);
        } else {
            io.log("< " + Proto.hex(p));
        }
    }

    private void finish(int words, long now) {
        step = IDLE;
        wanted = false;
        tries = 0;
        io.history(Proto.decodeBm2(in.toByteArray(), words, now), now, true);
    }
}
