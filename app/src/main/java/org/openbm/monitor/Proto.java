package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * BM300 Pro / BM7 wire format, which the BM200 / BM6 shares except for its key, and the older BM2's own. Pure Java, no Android classes, so it can be tested on a desktop.
 *
 * Every frame is made of 16-byte blocks, each encrypted on its own with a fixed AES-128 key.
 * Commands are "D1 55 op args..." zero-padded to one block.
 *
 * Command 02 (lock/unlock) is deliberately NOT implemented.
 */
final class Proto {
    static final int OP_VERSION = 0x01, OP_CRANK = 0x03, OP_CHARGE = 0x04, OP_HISTORY = 0x05, OP_LIVE = 0x07,
            OP_TYPE = 0x08, OP_CLOCK = 0x09;
    static final long SLOT_MS = 120000L;
    /** 72 days of 2-minute records, the monitor's stated capacity. */
    static final int MAX_RECORDS = 51840;

    /** Families of monitors. UNKNOWN is worked out on the first connection. */
    static final int UNKNOWN = 0, BM2 = 2, BM6 = 6, BM7 = 7;
    /** Stands for the temperature of a monitor that does not measure it. */
    static final int NO_TEMP = -128;

    /** All start with "leagend" FF FE. */
    private static byte[] key(int model) {
        byte[] k = {0x6c, 0x65, 0x61, 0x67, 0x65, 0x6e, 0x64, (byte) 0xff, (byte) 0xfe, 0, 0, 0, 0, 0, 0, 0};
        String end = model == BM2 ? "1882466" : model == BM6 ? "0100009" : "010000@";
        for (int i = 0; i < 7; i++) k[9 + i] = (byte) end.charAt(i);
        return k;
    }

    static String modelName(int model) {
        return model == BM7 ? "BM300 Pro / BM7" : model == BM6 ? "BM200 / BM6" : model == BM2 ? "BM2" : "";
    }

    /** From the name a monitor sends out. Only the BM7's names are taken at their word: some rebrands reuse the others. */
    static int modelOf(String name) { return name.startsWith("BM300") || name.startsWith("BM7") ? BM7 : UNKNOWN; }

    static boolean monitorName(String name) {
        return modelOf(name) == BM7 || name.startsWith("BM6") || name.startsWith("BM200") || name.startsWith("BM2")
                || name.equals("Battery Monitor") || name.equals("Li Battery Monitor") || name.equals("ZX-1689");
    }

    /** Ancel's jump starters look like battery monitors on the air, but start engines. They are left alone. */
    static boolean jumpStarter(String name) {
        return name.startsWith("Engine Booster") || name.startsWith("Super Starter") || name.matches("JS\\d{3}.*");
    }

    private Proto() {}

    static byte[] encrypt(byte[] plain) { return encrypt(plain, BM7); }
    static byte[] encrypt(byte[] plain, int model) { return crypt(Cipher.ENCRYPT_MODE, plain, key(model)); }

    static byte[] decrypt(byte[] data) { return decrypt(data, BM7); }

    /** Returns null when the data cannot be a monitor frame. */
    static byte[] decrypt(byte[] data, int model) {
        if (data == null || data.length == 0 || data.length % 16 != 0) return null;
        return crypt(Cipher.DECRYPT_MODE, data, key(model));
    }

    private static byte[] crypt(int mode, byte[] data, byte[] key) {
        try {
            Cipher c = Cipher.getInstance("AES/ECB/NoPadding");
            c.init(mode, new SecretKeySpec(key, "AES"));
            return c.doFinal(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] command(int op) {
        byte[] b = new byte[16];
        b[0] = (byte) 0xd1; b[1] = 0x55; b[2] = (byte) op;
        return b;
    }

    /** Asks for records [0, count), newest first. Start and end are 24-bit big-endian. */
    static byte[] historyCommand(int count) { return historyCommand(0, count); }

    static byte[] historyCommand(int from, int count) {
        byte[] b = command(OP_HISTORY);
        b[3] = (byte) (from >> 16); b[4] = (byte) (from >> 8); b[5] = (byte) from;
        b[6] = (byte) (count >> 16); b[7] = (byte) (count >> 8); b[8] = (byte) count;
        return b;
    }

    /** The monitor stamps engine starts and power cuts with its own clock, which it cannot set itself. */
    static byte[] clockCommand(long now) {
        byte[] b = command(OP_CLOCK);
        long s = now / 1000;
        for (int i = 0; i < 4; i++) b[3 + i] = (byte) (s >> (24 - 8 * i));
        return b;
    }

    /** step 1: idle with everything on, 2: revving, 3: idle with everything off. Step 3 returns the result. */
    static byte[] chargeCommand(int step) {
        byte[] b = command(OP_CHARGE);
        b[3] = (byte) step;
        return b;
    }

    /**
     * code: high digit 1/2/3 for 6/12/24 V, low digit the battery kind. Kinds with a custom table
     * (3 4 6 7 a b d e) take 11 voltages, 100 % first, packed as three hex digits each in two frames.
     */
    static List<byte[]> typeCommands(int code, double[] table) {
        List<byte[]> out = new ArrayList<byte[]>();
        if (!customType(code)) {
            byte[] b = command(OP_TYPE);
            b[3] = (byte) code;
            out.add(b);
            return out;
        }
        if (table == null || table.length != 11) return out;
        for (int part = 0; part < 2; part++) {
            StringBuilder s = new StringBuilder();
            for (int i = part * 6; i < (part == 0 ? 6 : 11); i++) {
                int v = (int) Math.round(table[i] * 100);
                if (v < 0x100 || v > 0xfff) return new ArrayList<byte[]>();
                s.append(Integer.toHexString(v));
            }
            while (s.length() < 22) s.append('0');
            byte[] b = command(OP_TYPE);
            b[3] = (byte) code;
            b[4] = (byte) (part + 1);
            for (int i = 0; i < 11; i++) b[5 + i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
            out.add(b);
        }
        return out;
    }

    static boolean customType(int code) {
        int k = code & 15;
        return k == 3 || k == 4 || k == 6 || k == 7 || k == 10 || k == 11 || k == 13 || k == 14;
    }

    static final class Charge {
        int status, rippleMv; // status: 1 ok, 2 high, 3 low
        double idle, load;
    }

    static Charge parseCharge(byte[] p, int off) {
        if (!isFrame(p, off, OP_CHARGE) || u8(p, off + 3) != 3) return null;
        Charge c = new Charge();
        c.status = u8(p, off + 4);
        c.idle = u16(p, off + 5) / 100.0;
        c.load = u16(p, off + 7) / 100.0;
        c.rippleMv = u16(p, off + 9);
        return c;
    }

    static boolean isFrame(byte[] p, int off, int op) {
        return p.length >= off + 16 && u8(p, off) == 0xd1 && u8(p, off + 1) == 0x55 && u8(p, off + 2) == op;
    }

    static int u8(byte[] b, int i) { return b[i] & 0xff; }
    static int u16(byte[] b, int i) { return u8(b, i) << 8 | u8(b, i + 1); }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder(b.length * 2);
        for (byte x : b) {
            s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        }
        return s.toString();
    }

    // ---------------------------------------------------------------- live reading

    static final class Live {
        double volts;
        int soc, temp, status, accel, decel;
    }

    /** Null for acknowledgements and anything that is not a reading. */
    static Live parseLive(byte[] p, int off) {
        if (!isFrame(p, off, OP_LIVE) || u8(p, off + 3) == 0xff) return null;
        Live l = new Live();
        l.temp = u8(p, off + 3) == 1 ? -u8(p, off + 4) : u8(p, off + 4);
        l.status = u8(p, off + 5);
        l.soc = Math.min(100, u8(p, off + 6));
        l.volts = u16(p, off + 7) / 100.0;
        int a = u16(p, off + 9), b = u16(p, off + 11);
        l.accel = Math.max(a, b);
        l.decel = Math.min(a, b);
        return l.volts <= 0 ? null : l;
    }

    // ---------------------------------------------------------------- history

    static final class Rec {
        long time;
        double volts;
        /** event: 0 none, 1 engine start, 2 engine stop */
        int soc, temp, event, accel, decel;
    }

    /** Collects one history reply. */
    static final class HistoryRx {
        private byte[] buf = new byte[8192];
        private int len;
        int announced = -1;
        private int declared = -1;
        boolean ended, empty;

        /** Feed one decrypted notification. Returns false when it was not part of the history. */
        boolean feed(byte[] p) {
            if (ended) return false;
            if (p.length == 16 && (isFrame(p, 0, OP_LIVE) || isFrame(p, 0, OP_VERSION)
                    || isFrame(p, 0, OP_CRANK))) return false;
            int i = 0;
            if (announced < 0 && len == 0 && isFrame(p, 0, OP_HISTORY)) {
                announced = u16(p, 3);
                i = 16;
            }
            while (i + 4 <= p.length) {
                int mark = u8(p, i) << 16 | u8(p, i + 1) << 8 | u8(p, i + 2);
                if (mark == 0xfffefe) {
                    ended = true;
                    if (i + 6 <= p.length) declared = u8(p, i + 3) << 16 | u16(p, i + 4);
                    return true;
                }
                if (mark == 0xfefefe) { empty = true; i = (i / 16 + 1) * 16; continue; }
                if (len + 4 > buf.length) buf = Arrays.copyOf(buf, buf.length * 2);
                System.arraycopy(p, i, buf, len, 4);
                len += 4;
                i += 4;
            }
            return true;
        }

        int received() { return len / 4; }

        /**
         * BM6 monitors zero-pad the last packet and give the real length in the trailer. The BM300
         * Pro does neither, so everything received counts. Returns -1 when packets were lost, since every later timestamp would be wrong.
         */
        int count() {
            if (empty && len == 0) return 0;
            if (declared < 9) return len / 4;
            int surplus = len - (declared - 9);
            if (surplus < 0 || surplus >= 160) surplus = (surplus % 65536 + 65536) % 65536;
            return surplus < 160 && surplus <= len ? (len - surplus) / 4 : -1;
        }

        /** Fewer records than announced: either lost packets or a monitor with little history. */
        boolean looksShort() { return declared < 9 && !empty && announced > 0 && received() < announced; }

        List<Rec> records(long now) { return decodeHistory(buf, Math.max(0, count()), now); }

        byte[] bytes() { return Arrays.copyOf(buf, Math.max(0, count()) * 4); }
    }

    /** The latest odd minute at or before t. */
    static long oddMinute(long t) { return (t - 60000) / SLOT_MS * SLOT_MS + 60000; }

    /** Records arrive newest first, 2 minutes apart. Returned oldest first. */
    static List<Rec> decodeHistory(byte[] b, int words, long now) { return decodeHistory(b, words, now, BM7); }

    static List<Rec> decodeHistory(byte[] b, int words, long now, int model) {
        ArrayList<Rec> out = new ArrayList<Rec>(words);
        // Records are taken on odd minutes.
        long time = oddMinute(now);
        for (int w = 0; w < words; w++) {
            int i = w * 4;
            int mv = u16(b, i) >> 4;
            if (mv < 300) continue; // blank and marker records take up no time
            Rec r = new Rec();
            r.volts = mv / 100.0;
            r.soc = Math.min(100, (u8(b, i + 1) & 15) << 4 | u8(b, i + 2) >> 4);
            r.temp = (u8(b, i + 2) & 15) << 4 | u8(b, i + 3) >> 4;
            int flags = u8(b, i + 3) & 15;
            if ((flags & 8) != 0) r.temp = -r.temp;
            int ev = flags & 7;
            r.event = ev == 2 ? 1 : ev == 4 ? 2 : 0;
            // Around a power cut the next word is the monitor's clock, and older records count from it.
            // Not known to happen on the BM6.
            if (model == BM7 && (ev & 1) != 0 && w + 1 < words) {
                w++;
                long t = ((long) u16(b, w * 4) << 16 | u16(b, w * 4 + 2)) * 1000;
                t = oddMinute(t);
                if (t < time && t > 1600000000000L) time = t;
                if (ev == 5) r.event = 2;
                if (ev == 3) r.event = 1;
            }
            // A stop is followed by one extra word holding hard acceleration/braking counts.
            if (r.event == 2 && w + 1 < words && u16(b, w * 4 + 4) < 500) {
                int x = u16(b, w * 4 + 4), y = u16(b, w * 4 + 6);
                r.accel = Math.max(x, y);
                r.decel = Math.min(x, y);
                w++;
            }
            r.time = time;
            time -= SLOT_MS;
            out.add(r);
        }
        java.util.Collections.reverse(out);
        return out;
    }

    // ---------------------------------------------------------------- cranking

    static final class Crank {
        int status;       // 1 normal, 2 low
        double volts;     // the monitor's own cranking voltage
        int durationMs;
        long time;
        double[] samples; // 100 per second
    }

    /** Collects one cranking reply; samples are packed three hex digits each. */
    static final class CrankRx {
        private final StringBuilder hex = new StringBuilder();
        boolean acked, collecting;

        /** Feed one decrypted 16-byte block. Returns the result when complete. */
        Crank feed(byte[] p, int off, long now) {
            if (isFrame(p, off, OP_CRANK) && !collecting) {
                if (u8(p, off + 3) == 0xff) { acked = true; return null; }
                collecting = true;
                hex.setLength(0);
            }
            if (!collecting) return null;
            hex.append(Proto.hex(Arrays.copyOfRange(p, off, off + 16)));
            int start = hex.indexOf("fffffe");
            int end = start < 0 ? -1 : hex.indexOf("fffefe", start + 6);
            if (end < 0) {
                if (hex.length() > 40000) collecting = false;
                return null;
            }
            collecting = false;
            if (start < 20) return null;
            Crank c = new Crank();
            c.status = num(6, 8);
            c.volts = num(8, 12) / 100.0;
            c.durationMs = num(12, 16);
            // The BM6 gives an age in 2-minute steps in place of the time.
            c.time = start < 24 ? now - num(16, 20) * SLOT_MS : Long.parseLong(hex.substring(16, 24), 16) * 1000;
            // A monitor whose clock was never set gives nonsense; the best guess is then "just now".
            if (c.time > now + 3600000L || c.time < now - 100 * 86400000L) c.time = now;
            int n = (end - start - 6) / 3;
            c.samples = new double[n];
            for (int i = 0; i < n; i++) c.samples[i] = num(start + 6 + i * 3, start + 9 + i * 3) / 100.0;
            return c;
        }

        private int num(int a, int b) { return Integer.parseInt(hex.substring(a, b), 16); }
    }

    // ---------------------------------------------------------------- BM2

    /** The BM2 sends "F5 volts(3 digits) status(1 digit) charge" every second without being asked. */
    static Live parseBm2(byte[] p) {
        if (p.length < 16 || u8(p, 0) != 0xf5) return null;
        Live l = new Live();
        l.volts = (u16(p, 1) >> 4) / 100.0;
        l.soc = u8(p, 3);
        l.temp = NO_TEMP;
        if (l.volts < 3 || l.volts > 35 || l.soc > 100) return null;
        // Published notes disagree on the status digit, so the voltage decides.
        l.status = l.volts >= BM2_CHARGING ? 2 : l.volts < 11.8 ? 1 : 0;
        return l;
    }

    static final double BM2_CHARGING = 13.2;

    /**
     * Records are "volts(3 digits) ? lowest(3 digits) kind(1 digit)", oldest first, 2 minutes apart, with no charge and
     * no temperature. Engine starts and stops are judged from the voltage.
     */
    static List<Rec> decodeBm2(byte[] b, int words, long now) {
        ArrayList<Rec> out = new ArrayList<Rec>(words);
        long time = oddMinute(now) - (words - 1) * SLOT_MS;
        boolean on = false, first = true;
        for (int w = 0; w < words; w++, time += SLOT_MS) {
            int cv = u16(b, w * 4) >> 4;
            if (cv < 300) continue;
            Rec r = new Rec();
            r.time = time;
            r.volts = cv / 100.0;
            r.temp = NO_TEMP;
            boolean high = r.volts >= BM2_CHARGING;
            if (!first && high != on) r.event = high ? 1 : 2;
            on = high;
            first = false;
            out.add(r);
        }
        return out;
    }
}
