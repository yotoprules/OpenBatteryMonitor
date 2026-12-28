package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.graphics.Path;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

/** One square of the map, unpacked from a Mapbox Vector Tile in the OpenMapTiles layout, ready to draw. */
final class MapTile {
    static final int WOOD = 0, PARK = 1, TOWN = 2, WATER = 3, HOUSE = 4, AREAS = 5;
    static final int RIVER = 0, RAIL = 1, SERVICE = 2, MINOR = 3, TERTIARY = 4, SECONDARY = 5, PRIMARY = 6, TRUNK = 7, MOTORWAY = 8, LINES = 9;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static final java.util.Set<String> LAYERS = new java.util.HashSet<>(java.util.Arrays.asList(
            "landuse", "landcover", "park", "water", "waterway", "building", "transportation", "transportation_name", "place"));

    static final class Label {
        final String name; final float x, y; final int rank; final char size;
        Label(String name, float x, float y, int rank, char size) { this.name = name; this.x = x; this.y = y; this.rank = rank; this.size = size; }
    }

    /** All positions run from 0 to 1 across the tile. */
    final Path[] areas = new Path[AREAS], lines = new Path[LINES];
    final List<Label> places = new ArrayList<>(), roads = new ArrayList<>();

    private final String language;
    private float extent = 4096, midX, midY;

    /** language: the one to prefer for names, such as "en". */
    MapTile(byte[] data, String language) {
        this.language = language;
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        while (b.hasRemaining()) {
            int tag = (int) varint(b);
            if (tag == 26) layer(part(b)); else skip(b, tag);
        }
    }

    private static ByteBuffer part(ByteBuffer b) {
        int n = (int) varint(b);
        ByteBuffer p = b.slice().order(ByteOrder.LITTLE_ENDIAN);
        p.limit(n);
        b.position(b.position() + n);
        return p;
    }

    private static void skip(ByteBuffer b, int tag) {
        switch (tag & 7) {
            case 0: varint(b); break;
            case 1: b.position(b.position() + 8); break;
            case 2: part(b); break;
            case 5: b.position(b.position() + 4); break;
            default: throw new IllegalStateException("wire type");
        }
    }

    private static String words(ByteBuffer b) {
        byte[] s = new byte[b.remaining()];
        b.get(s);
        return new String(s, UTF8);
    }

    private void layer(ByteBuffer b) {
        String name = "";
        List<ByteBuffer> features = new ArrayList<>();
        List<String> keys = new ArrayList<>(), values = new ArrayList<>();
        extent = 4096;
        while (b.hasRemaining()) {
            int tag = (int) varint(b);
            if (tag == 10) name = words(part(b));
            else if (tag == 18) features.add(part(b));
            else if (tag == 26) keys.add(words(part(b)));
            else if (tag == 34) values.add(value(part(b)));
            else if (tag == 40) extent = Math.max(1, varint(b));
            else skip(b, tag);
        }
        if (LAYERS.contains(name)) for (ByteBuffer f : features) feature(name, f, keys, values);
    }

    private static String value(ByteBuffer b) {
        String s = "";
        while (b.hasRemaining()) {
            int tag = (int) varint(b);
            if (tag == 10) s = words(part(b));
            else if (tag == 32 || tag == 40) s = "" + varint(b);
            else if (tag == 48) { long v = varint(b); s = "" + (v >>> 1 ^ -(v & 1)); }
            else skip(b, tag);
        }
        return s;
    }

    private void feature(String layer, ByteBuffer b, List<String> keys, List<String> values) {
        int type = 0;
        String kind = "", name = "", latin = "", own = "", ref = "", rank = "99";
        ByteBuffer shape = null;
        while (b.hasRemaining()) {
            int tag = (int) varint(b);
            if (tag == 18) {
                for (ByteBuffer t = part(b); t.hasRemaining(); ) {
                    String k = keys.get((int) varint(t)), v = values.get((int) varint(t));
                    switch (k) {
                        case "class": kind = v; break;
                        case "name": name = v; break;
                        case "name_int": latin = v; break;
                        case "ref": ref = v; break;
                        case "rank": rank = v; break;
                        default: if (k.equals("name:" + language) || k.equals("name_" + language)) own = v;
                    }
                }
            } else if (tag == 24) type = (int) varint(b);
            else if (tag == 34) shape = part(b);
            else skip(b, tag);
        }
        if (shape == null) return;
        if (!own.isEmpty()) name = own; else if (!latin.isEmpty()) name = latin;
        if (type == 3) {
            int k = area(layer, kind);
            if (k < 0) return;
            if (areas[k] == null) { areas[k] = new Path(); areas[k].setFillType(Path.FillType.EVEN_ODD); }
            draw(shape, areas[k], true);
        } else if (type == 2 && layer.equals("transportation_name")) {
            int k = road(kind);
            float length = draw(shape, new Path(), false);
            boolean number = !ref.isEmpty() && ref.length() < 9 && k >= PRIMARY;
            if (number && length > .03f) roads.add(new Label(ref, midX, midY, -(int) (length * 1000), k == MOTORWAY ? 'M' : k == TRUNK ? 'A' : 'B'));
            else if (!name.isEmpty() && k >= MINOR && length > .06f) roads.add(new Label(name, midX, midY, -(int) (length * 1000), 's'));
        } else if (type == 2) {
            int k = layer.equals("waterway") ? (kind.equals("river") || kind.equals("canal") ? RIVER : -1) : layer.equals("transportation") ? road(kind) : -1;
            if (k < 0) return;
            if (lines[k] == null) lines[k] = new Path();
            draw(shape, lines[k], false);
        } else if (type == 1 && layer.equals("place") && !name.isEmpty()) {
            char size = kind.equals("city") ? 'c' : kind.equals("town") ? 't' : kind.equals("village") || kind.equals("suburb") ? 'v' : kind.equals("hamlet") ? 'h' : ' ';
            if (size == ' ') return;
            draw(shape, new Path(), false);
            places.add(new Label(name, midX, midY, whole(rank), size));
        }
    }

    private static int whole(String s) { try { return Integer.parseInt(s); } catch (NumberFormatException e) { return 99; } }

    private static int area(String layer, String kind) {
        switch (layer) {
            case "water": return kind.equals("swimming_pool") ? -1 : WATER;
            case "building": return HOUSE;
            case "park": return kind.equals("national_park") || kind.equals("nature_reserve") ? PARK : -1;
            case "landcover": return kind.equals("wood") ? WOOD : kind.equals("grass") ? PARK : -1;
            case "landuse": return kind.equals("residential") || kind.equals("suburb") || kind.equals("neighbourhood") || kind.equals("quarter")
                    || kind.equals("industrial") || kind.equals("commercial") || kind.equals("retail") ? TOWN : -1;
            default: return -1;
        }
    }

    private static int road(String kind) {
        switch (kind) {
            case "motorway": return MOTORWAY;
            case "trunk": return TRUNK;
            case "primary": return PRIMARY;
            case "secondary": return SECONDARY;
            case "tertiary": return TERTIARY;
            case "minor": return MINOR;
            case "service": return SERVICE;
            case "rail": return RAIL;
            default: return -1;
        }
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

    /** Adds a shape to a path. Returns the length of its longest line, and leaves a point well inside it in midX, midY. */
    private float draw(ByteBuffer b, Path to, boolean close) {
        int x = 0, y = 0;
        float best = 0, length = 0;
        while (b.hasRemaining()) {
            int c = (int) varint(b), n = c >>> 3;
            c &= 7;
            if (c == 7) { if (close) to.close(); continue; }
            if (c != 1 && c != 2) throw new IllegalStateException("command");
            for (int i = 0; i < n; i++) {
                int ox = x, oy = y;
                long dx = varint(b), dy = varint(b);
                x += (int) (dx >>> 1 ^ -(dx & 1));
                y += (int) (dy >>> 1 ^ -(dy & 1));
                float px = x / extent, py = y / extent;
                if (c == 1) {
                    to.moveTo(px, py);
                    length = 0;
                    if (best == 0) { midX = px; midY = py; }
                } else {
                    to.lineTo(px, py);
                    length += (float) Math.hypot(x - ox, y - oy) / extent;
                    best = Math.max(best, length);
                    if (i == n / 2) { midX = px; midY = py; }
                }
            }
        }
        return best;
    }
}
