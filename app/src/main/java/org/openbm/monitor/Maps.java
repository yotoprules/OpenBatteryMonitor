package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Draws the map, off the main thread, from squares the phone has or can fetch. */
final class Maps {
    static final String CREDIT = "OpenFreeMap © OpenMapTiles, data from OpenStreetMap";
    /** How much one press of the save button may take; OpenFreeMap allows 50 MB. */
    private static final long LIMIT = 48L << 20;

    /** The middle of a picture, as fractions of the whole world, and its zoom: the world is 256 dp × 2^zoom wide. */
    static final class Camera {
        final double x, y, zoom;
        Camera(double x, double y, double zoom) { this.x = x; this.y = y; this.zoom = zoom; }
    }

    interface Want { boolean still(); }

    /** A square to draw, or part of a larger one that stands in for it. */
    private static final class Piece { MapTile t; float x, y, side; float left, top, size; }

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService painter = Executors.newSingleThreadExecutor(), net = Executors.newFixedThreadPool(4), saver = Executors.newSingleThreadExecutor();
    private final AtomicInteger busy = new AtomicInteger();
    private final Map<Long, Future<Boolean>> coming = new HashMap<>();
    private final float dp;
    private final String language = Locale.getDefault().getLanguage();
    private final LruCache<Long, MapTile> tiles = new LruCache<>(24);
    MapServer server;
    /** Told on the main thread whether the last attempt to fetch squares brought any. */
    Ui.Act<Boolean> news = b -> {};

    Maps(Context c, MapServer server) {
        this.server = server;
        dp = c.getResources().getDisplayMetrics().density;
    }

    boolean idle() { return busy.get() == 0; }

    void stop() {
        painter.shutdownNow();
        net.shutdownNow();
        saver.shutdownNow();
    }

    void forget() {
        server.forget();
        synchronized (tiles) { tiles.evictAll(); }
    }

    /** Hands over a picture from what the phone has, then a better one if more had to be fetched. null means there is no map to show. */
    void paint(Camera at, int w, int hgt, boolean dark, Want want, Ui.Act<Bitmap> then) {
        if (painter.isShutdown()) return;
        busy.incrementAndGet();
        painter.execute(() -> {
            List<int[]> missing = new ArrayList<>();
            Bitmap b = draw(at, w, hgt, dark, missing);
            h.post(() -> {
                then.on(b);
                if (missing.isEmpty() || !server.allowed) { busy.decrementAndGet(); return; }
                h.postDelayed(() -> { // a moment later, so that passing over a place does not fetch it
                    if (!want.still() || net.isShutdown()) { busy.decrementAndGet(); return; }
                    more(at, w, hgt, dark, missing, then);
                }, 150);
            });
        });
    }

    private void more(Camera at, int w, int hgt, boolean dark, List<int[]> missing, Ui.Act<Bitmap> then) {
        List<Future<Boolean>> f = new ArrayList<>();
        for (int[] t : missing) f.add(fetch(t));
        AtomicInteger left = new AtomicInteger(f.size());
        AtomicInteger good = new AtomicInteger();
        // Waits its turn behind the squares themselves, so it needs no thread of its own while they come.
        for (Future<Boolean> one : f) net.execute(() -> {
            try { if (one.get()) good.incrementAndGet(); } catch (Exception ignored) {}
            if (left.decrementAndGet() > 0) return;
            final boolean any = good.get() > 0;
            if (!any || painter.isShutdown()) { h.post(() -> { busy.decrementAndGet(); news.on(false); }); return; }
            painter.execute(() -> {
                Bitmap b = draw(at, w, hgt, dark, new ArrayList<>());
                h.post(() -> { busy.decrementAndGet(); then.on(b); news.on(true); });
            });
        });
    }

    private static long key(int[] t) { return (long) t[0] << 48 | (long) t[1] << 24 | t[2]; }

    private Future<Boolean> fetch(int[] t) {
        long k = key(t);
        synchronized (coming) {
            Future<Boolean> f = coming.get(k);
            if (f != null) return f;
            f = net.submit(() -> {
                try {
                    server.fetch(t[0], t[1], t[2], false);
                    synchronized (tiles) { tiles.remove(k); }
                    return true;
                } catch (IOException | RuntimeException e) {
                    android.util.Log.w("OpenBM", "map: " + e);
                    return false;
                } finally {
                    synchronized (coming) { coming.remove(k); }
                }
            });
            coming.put(k, f);
            return f;
        }
    }

    /** Fetches everything around a place for use without a connection. told gets a percentage now and then; done gets a sentence. */
    void save(double lat, double lon, Ui.Act<Integer> told, Ui.Act<String> done) {
        saver.execute(() -> {
            List<int[]> all = MapServer.around(lat, lon);
            AtomicInteger next = new AtomicInteger(), bad = new AtomicInteger(), ready = new AtomicInteger();
            AtomicLong size = new AtomicLong();
            List<Future<?>> f = new ArrayList<>();
            for (int i = 0; i < 4; i++) f.add(net.submit(() -> {
                for (int n; (n = next.getAndIncrement()) < all.size() && bad.get() < 8 && size.get() < LIMIT && !net.isShutdown(); ) {
                    int[] t = all.get(n);
                    try { if (!server.isSaved(t[0], t[1], t[2]) || server.stale(t[0], t[1], t[2])) size.addAndGet(server.fetch(t[0], t[1], t[2], true)); }
                    catch (IOException | RuntimeException e) { bad.incrementAndGet(); android.util.Log.w("OpenBM", "map: " + e); }
                    int r = ready.incrementAndGet();
                    if (r % 10 == 0) h.post(() -> told.on(r * 100 / all.size()));
                }
            }));
            try { for (Future<?> x : f) x.get(); } catch (Exception e) { return; }
            String s = bad.get() >= 8 ? "The map could not be saved. Check the internet connection and try again."
                    : bad.get() > 0 ? "Most of the map is saved. Save it again to fetch the rest."
                    : size.get() >= LIMIT ? "The map is saved, except for some streets further out." : "The map around here now works without internet.";
            h.post(() -> done.on(s));
        });
    }

    private MapTile tile(int z, int x, int y) {
        long k = key(new int[]{z, x, y});
        synchronized (tiles) {
            MapTile t = tiles.get(k);
            if (t != null) return t;
        }
        byte[] b = server.kept(z, x, y);
        if (b == null) return null;
        MapTile t;
        try { t = new MapTile(b, language); }
        catch (RuntimeException e) { t = new MapTile(new byte[0], language); } // one damaged square should not hide the rest
        synchronized (tiles) { tiles.put(k, t); }
        return t;
    }

    private Bitmap draw(Camera at, int w, int hgt, boolean dark, List<int[]> missing) {
        try { return paint(at, w, hgt, dark, missing); }
        catch (RuntimeException | OutOfMemoryError e) { android.util.Log.w("OpenBM", "map", e); return null; }
    }

    static double x(double lon) { return (lon + 180) / 360; }
    static double y(double lat) {
        double s = Math.sin(Math.toRadians(Math.max(-85, Math.min(85, lat))));
        return .5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI);
    }

    static int land(boolean dark) { return dark ? 0xff1a2330 : 0xfff4f2ec; }

    private static final int[] AREA = {0xffcfe3c4, 0xffdcecd0, 0xffebe7de, 0xffa9cfe9, 0xffdcd6cb}, AREA_DARK = {0xff1f3329, 0xff20352c, 0xff212b3a, 0xff12324e, 0xff2c384a};
    private static final int[] LINE = {0xffa9cfe9, 0xffb5b0a8, 0xffffffff, 0xffffffff, 0xffffffff, 0xfffff3c9, 0xfffbdc8c, 0xfff7c25b, 0xfff0a03a};
    private static final int[] LINE_DARK = {0xff12324e, 0xff465061, 0xff303c50, 0xff36435a, 0xff3f4d64, 0xff55573f, 0xff6e613c, 0xff8b6c33, 0xffb27a2c};
    private static final float[] WIDE = {1.2f, 1, .8f, 1.3f, 1.7f, 2, 2.6f, 3.2f, 3.8f};
    private static final double[] FROM = {0, 9, 14.3, 12, 10.5, 9, 7, 0, 0};

    private Bitmap paint(Camera at, int w, int hgt, boolean dark, List<int[]> missing) {
        int z = Math.max(MapServer.LEAST, Math.min(MapServer.MOST, (int) Math.round(at.zoom - .8)));
        double world = 256 * dp * Math.pow(2, at.zoom), side = world / (1 << z), left = at.x * world - w / 2.0, top = at.y * world - hgt / 2.0;
        int most = (1 << z) - 1, x0 = Math.max(0, (int) Math.floor(left / side)), x1 = Math.min(most, (int) Math.floor((left + w) / side));
        int y0 = Math.max(0, (int) Math.floor(top / side)), y1 = Math.min(most, (int) Math.floor((top + hgt) / side));
        List<Piece> t = new ArrayList<>();
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
            MapTile q = tile(z, x, y);
            if (q == null || server.stale(z, x, y)) missing.add(new int[]{z, x, y});
            int up = 0;
            while (q == null && z - ++up >= MapServer.LEAST) q = tile(z - up, x >> up, y >> up);
            if (q == null) continue;
            Piece p = new Piece();
            p.t = q;
            p.x = (float) (x * side - left);
            p.y = (float) (y * side - top);
            p.side = (float) side;
            p.size = (float) side * (1 << up);
            p.left = p.x - (x & (1 << up) - 1) * p.side;
            p.top = p.y - (y & (1 << up) - 1) * p.side;
            t.add(p);
        }
        if (t.isEmpty()) return null;
        Bitmap out = Bitmap.createBitmap(w, hgt, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(out);
        c.drawColor(land(dark));
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        float grow = (float) Math.max(.55, Math.min(3, 1 + (at.zoom - 11) * .35)) * dp;
        for (Piece q : t) {
            square(c, q);
            p.setStyle(Paint.Style.FILL);
            for (int k : new int[]{MapTile.TOWN, MapTile.PARK, MapTile.WOOD, MapTile.WATER, MapTile.HOUSE}) {
                if (q.t.areas[k] == null || k == MapTile.HOUSE && at.zoom < 14.8) continue;
                p.setColor((dark ? AREA_DARK : AREA)[k]);
                c.drawPath(q.t.areas[k], p);
            }
            c.restore();
        }
        p.setStyle(Paint.Style.STROKE);
        // Edges of all roads first, so that crossings join up; then the roads, small to large.
        for (int pass = 0; pass < 2; pass++) for (int k = pass == 0 ? MapTile.SERVICE : 0; k < MapTile.LINES; k++) {
            if (at.zoom < FROM[k]) continue;
            for (Piece q : t) {
                if (q.t.lines[k] == null) continue;
                square(c, q);
                p.setColor(pass == 0 ? (dark ? 0xff121a25 : 0xffcfc8ba) : (dark ? LINE_DARK : LINE)[k]);
                p.setStrokeWidth((WIDE[k] * grow + (pass == 0 ? 1.2f * dp : 0)) / q.size);
                c.drawPath(q.t.lines[k], p);
                c.restore();
            }
        }
        names(c, p, at, t, w, hgt, dark);
        return out;
    }

    /** Works in fractions of the square, and stays inside it. */
    private static void square(Canvas c, Piece q) {
        c.save();
        c.clipRect(q.x, q.y, q.x + q.side, q.y + q.side);
        c.translate(q.left, q.top);
        c.scale(q.size, q.size);
    }

    private static final class Name { MapTile.Label l; float x, y; }

    private void names(Canvas c, Paint p, Camera at, List<Piece> t, int w, int hgt, boolean dark) {
        List<Name> places = new ArrayList<>(), roads = new ArrayList<>();
        for (Piece q : t) for (int k = 0; k < 2; k++) for (MapTile.Label l : k == 0 ? q.t.places : q.t.roads) {
            double from = "ctvhMABs".indexOf(l.size) < 0 ? 99 : new double[]{0, 8.5, 11.2, 12.8, 8.5, 9.5, 11, 14.6}["ctvhMABs".indexOf(l.size)];
            if (at.zoom < from) continue;
            Name n = new Name();
            n.l = l;
            n.x = q.left + l.x * q.size;
            n.y = q.top + l.y * q.size;
            if (n.x >= q.x && n.y >= q.y && n.x < q.x + q.side && n.y < q.y + q.side) (k == 0 ? places : roads).add(n);
        }
        Collections.sort(places, (a, b) -> a.l.size != b.l.size ? "ctvh".indexOf(a.l.size) - "ctvh".indexOf(b.l.size) : a.l.rank - b.l.rank);
        Collections.sort(roads, (a, b) -> (a.l.size == 's') != (b.l.size == 's') ? (a.l.size == 's' ? 1 : -1) : a.l.rank - b.l.rank);
        List<RectF> taken = new ArrayList<>();
        p.setTextAlign(Paint.Align.CENTER);
        for (Name n : places) {
            boolean big = n.l.size == 'c';
            p.setTypeface(Typeface.create(big || n.l.size == 't' ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
            p.setTextSize(dp * (big ? 15 : n.l.size == 't' ? 12.5f : 11));
            if (room(taken, n, p.measureText(n.l.name) / 2, p.getTextSize() * .6f, w, hgt) != null) write(c, p, n, dark);
        }
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(dp * 9.5f);
        Set<String> seen = new HashSet<>();
        for (Name n : roads) {
            if (seen.contains(n.l.name)) continue;
            if (n.l.size == 's') {
                if (room(taken, n, p.measureText(n.l.name) / 2, 7 * dp, w, hgt) != null) { seen.add(n.l.name); write(c, p, n, dark); }
                continue;
            }
            RectF r = room(taken, n, p.measureText(n.l.name) / 2 + 3 * dp, 7 * dp, w, hgt);
            if (r == null) continue;
            seen.add(n.l.name);
            p.setStyle(Paint.Style.FILL);
            p.setColor(n.l.size == 'M' ? 0xff2466b8 : n.l.size == 'A' ? 0xff17704a : dark ? 0xff3a475c : 0xffffffff);
            c.drawRoundRect(r, 3 * dp, 3 * dp, p);
            p.setColor(n.l.size == 'B' && !dark ? 0xff2b3646 : 0xffffffff);
            c.drawText(n.l.name, n.x, n.y + p.getTextSize() * .35f, p);
        }
    }

    private void write(Canvas c, Paint p, Name n, boolean dark) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3 * dp);
        p.setColor(dark ? 0xd01a2330 : 0xd9ffffff);
        c.drawText(n.l.name, n.x, n.y + p.getTextSize() * .35f, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(dark ? 0xffd5deea : 0xff2b3646);
        c.drawText(n.l.name, n.x, n.y + p.getTextSize() * .35f, p);
    }

    /** The space a name takes, or null if it would run off the edge or into another. */
    private RectF room(List<RectF> taken, Name n, float half, float tall, int w, int hgt) {
        RectF r = new RectF(n.x - half, n.y - tall, n.x + half, n.y + tall), wide = new RectF(r);
        if (r.left < 0 || r.top < 0 || r.right > w || r.bottom > hgt) return null;
        wide.inset(-5 * dp, -4 * dp);
        for (RectF t : taken) if (RectF.intersects(t, wide)) return null;
        taken.add(r);
        return r;
    }
}
