package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

/**
 * Where map squares come from, and the only part of the app that uses the internet. Asks OpenFreeMap (https://openfreemap.org),
 * which needs no account and serves OpenStreetMap data for the whole world. Squares are kept on the phone, so each is fetched once.
 * A version without internet would replace this class and leave everything else alone.
 */
class MapServer {
    static final int LEAST = 4, MOST = 14;
    private static final String HOME = "https://tiles.openfreemap.org/";
    private static final long DAY = 86400000L, FRESH = 60 * DAY, ROOM = 80L << 20;
    private static final int BIGGEST = 6 << 20;

    private final Context c;
    private final File seen, saved;
    private final SharedPreferences notes;
    private final String agent;
    private long fetched = -1;
    /** Whether the user lets the app load maps. Squares already on the phone show either way. */
    volatile boolean allowed = true;

    MapServer(Context c, String version) {
        this.c = c;
        // Not backed up: maps would use up the space Android allows for the settings.
        seen = new File(c.getNoBackupFilesDir(), "map-seen");
        saved = new File(c.getNoBackupFilesDir(), "map-saved");
        notes = c.getSharedPreferences("map", 0);
        agent = "OpenBM/" + version + " (Android battery monitor app)";
    }

    private static String name(int z, int x, int y) { return z + "-" + x + "-" + y; }

    /** From the phone, or null. */
    byte[] kept(int z, int x, int y) {
        for (File dir : new File[]{saved, seen}) {
            File f = new File(dir, name(z, x, y));
            if (!f.exists()) continue;
            try (InputStream i = new GZIPInputStream(new FileInputStream(f))) { return all(i); }
            catch (IOException e) { f.delete(); }
        }
        return null;
    }

    boolean stale(int z, int x, int y) {
        File f = new File(saved, name(z, x, y));
        if (!f.exists()) f = new File(seen, name(z, x, y));
        return System.currentTimeMillis() - f.lastModified() > FRESH;
    }

    /** Fetches a square and keeps it. Returns its size on the phone. */
    long fetch(int z, int x, int y, boolean forGood) throws IOException {
        if (!allowed) throw new IOException("maps are turned off");
        byte[] b;
        try { b = get(address(false), z, x, y); }
        catch (java.io.FileNotFoundException e) { b = get(address(true), z, x, y); } // that edition of the map has gone
        File dir = forGood || new File(saved, name(z, x, y)).exists() ? saved : seen, part;
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new IOException("no room for maps");
        part = File.createTempFile("part", null, dir);
        try {
            try (OutputStream o = new GZIPOutputStream(new FileOutputStream(part))) { o.write(b); }
            long size = part.length();
            if (!part.renameTo(new File(dir, name(z, x, y)))) throw new IOException("the map could not be kept");
            if (dir == seen) tidy(size);
            return size;
        } finally {
            part.delete();
        }
    }

    boolean isSaved(int z, int x, int y) { return new File(saved, name(z, x, y)).exists(); }

    private byte[] get(String address, int z, int x, int y) throws IOException {
        return open(address.replace("{z}", "" + z).replace("{x}", "" + x).replace("{y}", "" + y));
    }

    private static byte[] all(InputStream i) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] part = new byte[16384];
        for (int n; (n = i.read(part)) > 0; ) {
            if (o.size() + n > BIGGEST) throw new IOException("too big");
            o.write(part, 0, n);
        }
        return o.toByteArray();
    }

    /** One request. Tests answer in its place. */
    byte[] open(String address) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        if (android.os.Build.VERSION.SDK_INT < 26 && c instanceof HttpsURLConnection) {
            SSLSocketFactory f = Roots.get(this.c);
            if (f != null) ((HttpsURLConnection) c).setSSLSocketFactory(f);
        }
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("User-Agent", agent);
        try {
            int code = c.getResponseCode();
            if (code == 204) return new byte[0];
            if (code == 404 || code == 410) throw new java.io.FileNotFoundException(address);
            if (code != 200) throw new IOException("the map server answered " + code);
            try (InputStream i = c.getInputStream()) { return all(i); }
        } finally {
            c.disconnect();
        }
    }

    /** Where squares are this week; the server moves to a new address with each edition of the map. */
    private synchronized String address(boolean again) throws IOException {
        String now = notes.getString("tiles", null);
        long age = System.currentTimeMillis() - notes.getLong("asked", 0);
        if (now != null && (age >= 0 && age < DAY && !again || again && age >= 0 && age < 60000)) return now;
        try {
            String s = new JSONObject(new String(open(HOME + "planet"), "UTF-8")).getJSONArray("tiles").getString(0);
            if (!s.startsWith(HOME) || !s.contains("{z}") || !s.contains("{x}") || !s.contains("{y}")) throw new IOException("the map server gave an odd address");
            notes.edit().putString("tiles", s).putLong("asked", System.currentTimeMillis()).apply();
            return s;
        } catch (JSONException e) {
            throw new IOException("the map server gave an odd answer");
        } catch (IOException e) {
            if (now != null && !again) return now;
            throw e;
        }
    }

    /** Keeps what was only looked at within bounds, dropping the oldest first. */
    private synchronized void tidy(long more) {
        if (fetched < 0) fetched = size(seen); else fetched += more;
        if (fetched < ROOM) return;
        File[] f = seen.listFiles();
        if (f == null) return;
        final java.util.Map<File, Long> when = new java.util.HashMap<>();
        for (File x : f) when.put(x, x.lastModified());
        Arrays.sort(f, (a, b) -> Long.compare(when.get(a), when.get(b)));
        for (int i = 0; i < f.length && fetched > ROOM * 3 / 4; i++) {
            long n = f[i].length();
            if (f[i].delete()) fetched -= n;
        }
    }

    private static long size(File dir) {
        long n = 0;
        File[] f = dir.listFiles();
        if (f != null) for (File x : f) n += x.length();
        return n;
    }

    long savedSize() { return size(saved); }
    long size() { return size(saved) + size(seen); }

    synchronized void forget() {
        for (File dir : new File[]{saved, seen}) {
            File[] f = dir.listFiles();
            if (f != null) for (File x : f) x.delete();
        }
        fetched = 0;
    }

    /** The squares for about 25 km around a place, with streets for the nearest few. OpenFreeMap allows 3,000 at a time. */
    static List<int[]> around(double lat, double lon) {
        List<int[]> l = new ArrayList<>();
        double km = 1 / (40075 * Math.max(.1, Math.cos(Math.toRadians(lat)))), x = Maps.x(lon), y = Maps.y(lat);
        for (int z = LEAST; z <= MOST; z++) {
            double r = (z == MOST ? 7 : 25) * km;
            int n = 1 << z;
            for (int ty = Math.max(0, (int) ((y - r) * n)); ty <= Math.min(n - 1, (int) ((y + r) * n)); ty++) {
                for (int tx = Math.max(0, (int) ((x - r) * n)); tx <= Math.min(n - 1, (int) ((x + r) * n)); tx++) if (l.size() < 3000) l.add(new int[]{z, tx, ty});
            }
        }
        return l;
    }
}
