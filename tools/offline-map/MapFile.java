package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Reads tiles out of a PMTiles map: one file holding a whole region. https://github.com/protomaps/PMTiles (version 3).
 * The file comes from outside the app, so every size in it is checked before it is believed.
 */
final class MapFile implements Closeable {
    static final class Bad extends IOException { Bad(String why) { super(why); } }

    private static final int MOST = 32 << 20;

    private static final class Folder { long[] id, at; int[] run, size; }

    private final RandomAccessFile in;
    private final long rootAt, leafAt, dataAt;
    private final int rootSize, inside, packing;
    private final Map<Long, Folder> folders = new LinkedHashMap<Long, Folder>(16, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, Folder> e) { return size() > 16; }
    };
    final int least, most;
    final double west, south, east, north;

    MapFile(File f) throws IOException {
        in = new RandomAccessFile(f, "r");
        try {
            if (in.length() < 127) throw new Bad("too short");
            byte[] b = read(0, 127);
            if (!new String(b, 0, 7, "US-ASCII").equals("PMTiles") || b[7] != 3) throw new Bad("not a PMTiles 3 file");
            ByteBuffer h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
            rootAt = h.getLong(8);
            rootSize = size(h.getLong(16));
            leafAt = h.getLong(40);
            dataAt = h.getLong(56);
            inside = b[97];
            packing = b[98];
            if (b[99] != 1) throw new Bad("not a vector map");
            if (inside < 1 || inside > 2 || packing < 1 || packing > 2) throw new Bad("compressed in a way OpenBM cannot read");
            least = b[100];
            most = b[101];
            if (least < 0 || most < least || most > 20) throw new Bad("odd zoom levels");
            west = h.getInt(102) / 1e7;
            south = h.getInt(106) / 1e7;
            east = h.getInt(110) / 1e7;
            north = h.getInt(114) / 1e7;
            folder(rootAt, rootSize);
        } catch (IOException | RuntimeException e) {
            in.close();
            throw e instanceof RuntimeException ? new Bad("damaged") : (IOException) e;
        }
    }

    boolean covers(double lat, double lon) { return lat >= south && lat <= north && lon >= west && lon <= east; }

    /** The unpacked tile, or null if the map has nothing there. */
    synchronized byte[] tile(int z, int x, int y) throws IOException {
        if (z < least || z > most || x < 0 || y < 0 || x >= 1 << z || y >= 1 << z) return null;
        long id = number(z, x, y), at = rootAt;
        int size = rootSize;
        try {
            for (int deep = 0; deep < 4; deep++) {
                Folder f = folder(at, size);
                int i = java.util.Arrays.binarySearch(f.id, id);
                if (i < 0) i = -i - 2;
                if (i < 0) return null;
                if (f.run[i] > 0) return id - f.id[i] < f.run[i] ? unpack(read(dataAt + f.at[i], f.size[i]), packing) : null;
                at = leafAt + f.at[i];
                size = f.size[i];
            }
        } catch (RuntimeException e) {
            throw new Bad("damaged");
        }
        return null;
    }

    private Folder folder(long at, int size) throws IOException {
        Folder f = folders.get(at);
        if (f != null) return f;
        ByteBuffer b = ByteBuffer.wrap(unpack(read(at, size), inside));
        long n = varint(b);
        if (n < 1 || n > b.remaining()) throw new Bad("damaged");
        f = new Folder();
        f.id = new long[(int) n];
        f.at = new long[(int) n];
        f.run = new int[(int) n];
        f.size = new int[(int) n];
        for (int i = 0; i < n; i++) f.id[i] = varint(b) + (i > 0 ? f.id[i - 1] : 0);
        for (int i = 0; i < n; i++) f.run[i] = (int) varint(b);
        for (int i = 0; i < n; i++) f.size[i] = size(varint(b));
        for (int i = 0; i < n; i++) {
            long v = varint(b);
            f.at[i] = v == 0 && i > 0 ? f.at[i - 1] + f.size[i - 1] : v - 1;
        }
        folders.put(at, f);
        return f;
    }

    private static int size(long n) throws IOException {
        if (n < 0 || n > MOST) throw new Bad("damaged");
        return (int) n;
    }

    private byte[] read(long at, int size) throws IOException {
        if (at < 0 || at + size > in.length()) throw new Bad("incomplete");
        byte[] b = new byte[size];
        in.seek(at);
        in.readFully(b);
        return b;
    }

    private static byte[] unpack(byte[] b, int how) throws IOException {
        if (how == 1) return b;
        ByteArrayOutputStream o = new ByteArrayOutputStream(b.length * 3);
        byte[] part = new byte[16384];
        try (InputStream i = new GZIPInputStream(new ByteArrayInputStream(b))) {
            for (int n; (n = i.read(part)) > 0; ) {
                if (o.size() + n > MOST) throw new Bad("damaged");
                o.write(part, 0, n);
            }
        }
        return o.toByteArray();
    }

    static long varint(ByteBuffer b) {
        long v = 0;
        for (int s = 0; s < 64; s += 7) {
            byte x = b.get();
            v |= (long) (x & 127) << s;
            if (x >= 0) return v;
        }
        throw new IllegalStateException("varint");
    }

    /** Where a tile comes in the file: zoom by zoom, along a Hilbert curve. */
    static long number(int z, int x, int y) {
        long id = 0;
        for (int i = 0; i < z; i++) id += 1L << 2 * i;
        for (int s = 1 << z >> 1; s > 0; s >>= 1) {
            int rx = (x & s) > 0 ? 1 : 0, ry = (y & s) > 0 ? 1 : 0;
            id += (long) s * s * (3 * rx ^ ry);
            if (ry == 0) {
                if (rx == 1) { x = s - 1 - (x & s - 1); y = s - 1 - (y & s - 1); }
                int t = x; x = y; y = t;
            }
            x &= s - 1;
            y &= s - 1;
        }
        return id;
    }

    @Override public synchronized void close() throws IOException { in.close(); }
}
