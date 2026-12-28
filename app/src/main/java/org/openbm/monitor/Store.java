package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Everything the app remembers about readings. Lives only on the phone. */
final class Store extends SQLiteOpenHelper {
    private static Store one;

    static synchronized Store get(Context c) {
        if (one == null) one = new Store(c.getApplicationContext());
        return one;
    }

    private Store(Context c) {
        super(c, "openbm.db", null, 2);
        setWriteAheadLoggingEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE hist(dev TEXT, slot INTEGER, cv INTEGER, soc INTEGER, temp INTEGER,"
                + " ev INTEGER, acc INTEGER, dec INTEGER, PRIMARY KEY(dev, slot)) WITHOUT ROWID");
        db.execSQL("CREATE TABLE event(id INTEGER PRIMARY KEY, dev TEXT, kind TEXT, ts INTEGER, json TEXT)");
        db.execSQL("CREATE TABLE track(dev TEXT, ts INTEGER, lat REAL, lon REAL, kmh REAL)");
        db.execSQL("CREATE INDEX track_i ON track(dev, ts)");
        db.execSQL("CREATE INDEX event_i ON event(dev, kind, ts)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
        if (from >= 2) return;
        // 1.0 read the top half of the monitor's clock as an age in 2-minute steps, which dated
        // engine starts weeks early. The mistake can be undone exactly (to within seconds).
        Cursor c = db.rawQuery("SELECT id, ts FROM event WHERE kind='crank'", null);
        try {
            while (c.moveToNext()) {
                for (long h = 27000; h < 28500; h++) {
                    long t = c.getLong(1) + h * 120000;
                    if (t / 1000 >> 16 != h) continue;
                    ContentValues v = new ContentValues();
                    v.put("ts", t);
                    db.update("event", v, "id=?", new String[]{String.valueOf(c.getLong(0))});
                    break;
                }
            }
        } finally {
            c.close();
        }
    }

    /** The newest download replaces whatever was stored for the same stretch of time. */
    void putHistory(String dev, List<Proto.Rec> recs) {
        if (recs.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("hist", "dev=? AND slot>=?",
                    new String[]{dev, String.valueOf(recs.get(0).time / Proto.SLOT_MS)});
            SQLiteStatement s = db.compileStatement("INSERT OR REPLACE INTO hist VALUES(?,?,?,?,?,?,?,?)");
            for (Proto.Rec r : recs) {
                s.bindString(1, dev);
                s.bindLong(2, r.time / Proto.SLOT_MS);
                s.bindLong(3, Math.round(r.volts * 100));
                s.bindLong(4, r.soc);
                s.bindLong(5, r.temp);
                s.bindLong(6, r.event);
                s.bindLong(7, r.accel);
                s.bindLong(8, r.decel);
                s.execute();
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Oldest first. */
    List<Data.Row> history(String dev, long from, long to) {
        List<Data.Row> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT slot,cv,soc,temp,ev,acc,dec FROM hist"
                        + " WHERE dev=? AND slot BETWEEN ? AND ? ORDER BY slot",
                new String[]{dev, String.valueOf(from / Proto.SLOT_MS), String.valueOf(to / Proto.SLOT_MS)})) {
            while (c.moveToNext()) {
                out.add(new Data.Row(c.getLong(0) * 120 + 60, c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getInt(5), c.getInt(6)));
            }
        }
        return out;
    }

    void addEvent(String dev, String kind, long ts, String json) {
        getWritableDatabase().delete("event", "dev=? AND kind=? AND ts=?", new String[]{dev, kind, String.valueOf(ts)});
        ContentValues v = new ContentValues();
        v.put("dev", dev); v.put("kind", kind); v.put("ts", ts); v.put("json", json);
        getWritableDatabase().insert("event", null, v);
    }

    /** Newest first. */
    List<Data.Event> events(String dev, String kind, int limit) {
        List<Data.Event> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,ts,json FROM event WHERE dev=? AND kind=?"
                + " ORDER BY ts DESC LIMIT " + limit, new String[]{dev, kind})) {
            while (c.moveToNext()) {
                try {
                    out.add(new Data.Event(c.getLong(0), c.getLong(1), new JSONObject(c.getString(2))));
                } catch (JSONException e) {
                    android.util.Log.w("OpenBM", "unreadable event " + c.getLong(0), e);
                }
            }
        }
        return out;
    }

    void deleteEvent(long id) {
        getWritableDatabase().delete("event", "id=?", new String[]{String.valueOf(id)});
    }

    void addPoint(String dev, long ts, double lat, double lon, double kmh) {
        ContentValues v = new ContentValues();
        v.put("dev", dev); v.put("ts", ts); v.put("lat", lat); v.put("lon", lon); v.put("kmh", kmh);
        getWritableDatabase().insert("track", null, v);
    }

    /** Oldest first. */
    List<Data.Point> track(String dev, long from, long to) {
        List<Data.Point> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT ts,lat,lon FROM track WHERE dev=?"
                + " AND ts BETWEEN ? AND ? ORDER BY ts", new String[]{dev, String.valueOf(from), String.valueOf(to)})) {
            while (c.moveToNext()) out.add(new Data.Point(c.getLong(0) / 1000, c.getDouble(1), c.getDouble(2)));
        }
        return out;
    }

    void forget(String dev) {
        SQLiteDatabase db = getWritableDatabase();
        for (String t : new String[]{"hist", "event", "track"}) db.delete(t, "dev=?", new String[]{dev});
    }
}
