package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import java.util.ArrayDeque;
import java.util.List;

/**
 * The conversation with one connected monitor: sends one command at a time, waits for its answer,
 * retries, and keeps the once-a-second live stream going. Pure Java; the caller drives tick().
 */
final class Session {
    interface Io {
        /** Send an encrypted command. False when the radio is busy; it is tried again. */
        boolean write(byte[] data);
        void live(Proto.Live l);
        void history(List<Proto.Rec> recs, long now, boolean complete);
        void historyFailed();
        void crank(Proto.Crank c);
        void version(String hex);
        void charge(Proto.Charge c);
        void typeSaved();
        void progress(int received, int expected);
        void log(String line);
        /** The link is up but the monitor has gone silent. */
        void stalled();
    }

    private static final int GAP_MS = 250;
    private final Io io;
    private final ArrayDeque<byte[]> queue = new ArrayDeque<byte[]>();
    private byte[] current;
    private long sentAt, lastRx, nextSend, lastLive, readyAt;
    private boolean ready;
    private Proto.HistoryRx hist;
    private int histTries, shortCount = -1;
    private final Proto.CrankRx crank = new Proto.CrankRx();

    Session(Io io) { this.io = io; }

    void ready(long now, int historyCount) {
        ready = true;
        readyAt = lastLive = now;
        nextSend = now + 500;
        queue.add(Proto.command(Proto.OP_VERSION));
        queue.add(Proto.clockCommand(now));
        queue.add(Proto.command(Proto.OP_LIVE));
        requestHistory(historyCount);
        queue.add(Proto.command(Proto.OP_CRANK));
        queue.add(Proto.command(Proto.OP_LIVE));
    }

    void requestType(int code, double[] table) {
        java.util.Iterator<byte[]> it = queue.iterator();
        while (it.hasNext()) if (it.next()[2] == Proto.OP_TYPE) it.remove();
        queue.addAll(Proto.typeCommands(code, table));
    }

    void requestCharge(int step) { queue.addFirst(Proto.chargeCommand(step)); }

    private void requestLive() {
        for (byte[] q : queue) if (q[2] == Proto.OP_LIVE) return;
        queue.add(Proto.command(Proto.OP_LIVE));
    }

    void requestHistory(int count) {
        count = Math.max(1, Math.min(Proto.MAX_RECORDS, count));
        for (byte[] q : queue) if (q[2] == Proto.OP_HISTORY) return;
        queue.add(Proto.historyCommand(count));
    }

    boolean syncing() {
        if (current != null && current[2] == Proto.OP_HISTORY) return true;
        for (byte[] q : queue) if (q[2] == Proto.OP_HISTORY) return true;
        return false;
    }

    void tick(long now) {
        if (!ready) return;
        if (current == null) {
            if (queue.isEmpty()) {
                if (now - lastLive > 30000) { lastLive = now; io.stalled(); }
                else if (now - lastLive > 8000) queue.add(Proto.command(Proto.OP_LIVE));
            }
            if (!queue.isEmpty() && now >= nextSend) send(now);
            return;
        }
        long quiet = now - Math.max(sentAt, lastRx);
        switch (current[2]) {
            case Proto.OP_HISTORY:
                if (quiet > 5000) finishHistory(now);
                break;
            case Proto.OP_CRANK:
                if (quiet > (crank.collecting ? 3000 : 1500)) { crank.collecting = false; done(now); }
                break;
            case Proto.OP_CLOCK:
                if (now - sentAt > 500) done(now);
                break;
            case Proto.OP_TYPE:
                // Only the last frame is acknowledged.
                boolean firstHalf = Proto.customType(Proto.u8(current, 3)) && current[4] == 1;
                if (now - sentAt > (firstHalf ? 500 : 3000)) done(now);
                break;
            case Proto.OP_CHARGE:
                if (now - sentAt > (current[3] == 3 ? 9000 : 1000)) done(now);
                break;
            default:
                if (now - sentAt > 3000) done(now);
        }
    }

    private void send(long now) {
        byte[] cmd = queue.peek();
        if (!io.write(Proto.encrypt(cmd))) { nextSend = now + 200; return; }
        io.log("> " + Proto.hex(cmd));
        queue.poll();
        current = cmd;
        sentAt = lastRx = now;
        if (cmd[2] == Proto.OP_HISTORY) hist = new Proto.HistoryRx();
    }

    private void done(long now) {
        current = null;
        nextSend = now + GAP_MS;
    }

    void received(byte[] data, long now) {
        byte[] p = Proto.decrypt(data);
        if (p == null) { io.log("? " + Proto.hex(data)); return; }
        if (current != null && current[2] == Proto.OP_HISTORY && hist != null) {
            boolean first = hist.received() == 0;
            if (hist.feed(p)) {
                lastRx = now;
                if (first || hist.ended) io.log("< " + Proto.hex(p));
                int asked = Proto.u8(current, 6) << 16 | Proto.u16(current, 7);
                int expect = hist.announced > 0 ? Math.min(asked, hist.announced) : asked;
                io.progress(hist.received(), expect);
                if (hist.ended) finishHistory(now);
                return;
            }
        }
        for (int off = 0; off < p.length; off += 16) {
            Proto.Live l = Proto.parseLive(p, off);
            if (l != null && !crank.collecting) {
                if (now - readyAt < 5000) io.log("< " + Proto.hex(p));
                lastLive = now;
                if (current != null && current[2] == Proto.OP_LIVE) done(now);
                io.live(l);
            } else if (Proto.isFrame(p, off, Proto.OP_VERSION) && !crank.collecting) {
                io.log("< " + Proto.hex(p));
                io.version(Proto.u8(p, off + 3) + "." + Proto.u8(p, off + 4));
                if (current != null && current[2] == Proto.OP_VERSION) done(now);
            } else if (Proto.isFrame(p, off, Proto.OP_CHARGE) && !crank.collecting) {
                io.log("< " + Proto.hex(p));
                Proto.Charge c = Proto.parseCharge(p, off);
                if (c != null) {
                    io.charge(c);
                    if (current != null && current[2] == Proto.OP_CHARGE) done(now);
                }
            } else if (Proto.isFrame(p, off, Proto.OP_TYPE) && !crank.collecting) {
                io.log("< " + Proto.hex(p));
                if (current != null && current[2] == Proto.OP_TYPE) {
                    done(now);
                    io.typeSaved();
                }
            } else {
                if (off == 0 && !Proto.isFrame(p, 0, Proto.OP_LIVE)) io.log("< " + Proto.hex(p));
                boolean was = crank.collecting;
                // The monitor also sends a cranking result unasked when the engine is started.
                Proto.Crank c = crank.feed(p, off, now);
                if (was || crank.collecting) lastRx = now;
                if (c != null) {
                    io.crank(c);
                    if (current != null && current[2] == Proto.OP_CRANK) done(now);
                }
            }
        }
    }

    private void finishHistory(long now) {
        byte[] cmd = current;
        Proto.HistoryRx h = hist;
        hist = null;
        done(now);
        // Nothing at all, or lost packets: ask again before believing it.
        boolean bad = h.count() < 0 || h.count() == 0 && !(h.ended && histTries > 0);
        if (bad && ++histTries < 3) {
            io.log("! history incomplete, trying again");
            queue.addFirst(cmd);
            nextSend = now + 800;
            return;
        }
        // Short of what was announced: ask once more, and believe it only if it comes out the same.
        if (!bad && h.looksShort() && h.received() != shortCount) {
            shortCount = h.received();
            if (++histTries < 4) {
                io.log("! history shorter than announced, checking");
                queue.addFirst(cmd);
                nextSend = now + 800;
                return;
            }
            bad = true;
        }
        histTries = 0;
        shortCount = -1;
        if (bad) io.historyFailed();
        else io.history(h.records(now), now, h.ended);
        requestLive();
    }
}
