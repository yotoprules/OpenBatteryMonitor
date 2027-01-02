// GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
import Foundation
import SQLite3

/// The history, in the same table as the Android app's. Lives only on the phone.
final class Store {
    private var db: OpaquePointer?
    private static let copy = unsafeBitCast(-1, to: sqlite3_destructor_type.self)

    /// ":memory:" for one that is not kept.
    init(_ path: String) {
        if sqlite3_open(path, &db) != SQLITE_OK { NSLog("OpenBM: cannot open the records: %@", error) }
        run("CREATE TABLE IF NOT EXISTS hist(dev TEXT, slot INTEGER, cv INTEGER, soc INTEGER, temp INTEGER,"
            + " ev INTEGER, acc INTEGER, dec INTEGER, PRIMARY KEY(dev, slot)) WITHOUT ROWID")
    }

    deinit { sqlite3_close(db) }

    private var error: String { String(cString: sqlite3_errmsg(db)) }

    @discardableResult private func run(_ sql: String) -> Bool { sqlite3_exec(db, sql, nil, nil, nil) == SQLITE_OK }

    private func prepare(_ sql: String, _ dev: String) -> OpaquePointer? {
        var s: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &s, nil) == SQLITE_OK else { return nil }
        sqlite3_bind_text(s, 1, dev, -1, Store.copy)
        return s
    }

    /// The newest download replaces whatever was stored for the same stretch of time. Returns what went wrong, if anything.
    func put(_ dev: String, _ recs: [Proto.Rec]) -> String? {
        guard let first = recs.first else { return nil }
        guard run("BEGIN") else { return error }
        func fail() -> String { let e = error; run("ROLLBACK"); return e }
        let d = prepare("DELETE FROM hist WHERE dev=? AND slot>=?", dev)
        sqlite3_bind_int64(d, 2, Int64(first.time / Proto.slot))
        let cleared = sqlite3_step(d) == SQLITE_DONE
        sqlite3_finalize(d)
        guard cleared, let s = prepare("INSERT OR REPLACE INTO hist VALUES(?,?,?,?,?,?,0,0)", dev) else { return fail() }
        defer { sqlite3_finalize(s) }
        for r in recs {
            for (i, v) in [r.time / Proto.slot, r.cv, r.soc, r.temp, r.event.rawValue].enumerated() { sqlite3_bind_int64(s, Int32(i + 2), Int64(v)) }
            guard sqlite3_step(s) == SQLITE_DONE else { return fail() }
            sqlite3_reset(s)
        }
        return run("COMMIT") ? nil : fail()
    }

    /// From one time up to, but not including, another. Oldest first.
    func rows(_ dev: String, from: Int, to: Int) -> [Proto.Rec] {
        guard let s = prepare("SELECT slot,cv,soc,temp,ev FROM hist WHERE dev=? AND slot BETWEEN ? AND ? ORDER BY slot", dev) else { return [] }
        defer { sqlite3_finalize(s) }
        sqlite3_bind_int64(s, 2, Int64(from / Proto.slot))
        sqlite3_bind_int64(s, 3, Int64((to - 1) / Proto.slot))
        var out: [Proto.Rec] = []
        while sqlite3_step(s) == SQLITE_ROW {
            let c = (0..<5).map { Int(sqlite3_column_int64(s, Int32($0))) }
            out.append(Proto.Rec(time: c[0] * Proto.slot + 60000, cv: c[1], soc: c[2], temp: c[3], event: Proto.Event(rawValue: c[4]) ?? .none))
        }
        return out
    }

    func forget(_ dev: String) {
        let d = prepare("DELETE FROM hist WHERE dev=?", dev)
        sqlite3_step(d)
        sqlite3_finalize(d)
    }
}

/// A point of a chart: many readings drawn as their average, with the lowest and highest around it.
struct Bucket: Identifiable {
    var time: Int, avg: Double, lo: Double, hi: Double
    /// Counts up where readings are missing, so that the line breaks there.
    var part: Int
    var id: Int { time }

    static func of(_ rows: [Proto.Rec], from: Int, to: Int, count: Int = 360, value: (Proto.Rec) -> Double) -> [Bucket] {
        let size = Double(to - from) / Double(count), gap = max(size * 2.5, 600_000)
        var out: [Bucket] = [], at = -1, n = 0.0, sum = 0.0, lo = 0.0, hi = 0.0
        func flush() {
            guard n > 0 else { return }
            let t = from + Int((Double(at) + 0.5) * size), last = out.last
            out.append(Bucket(time: t, avg: sum / n, lo: lo, hi: hi, part: last.map { Double(t - $0.time) > gap ? $0.part + 1 : $0.part } ?? 0))
        }
        for r in rows {
            let v = value(r), i = Int(Double(r.time - from) / size)
            if i != at { flush(); at = i; n = 0; sum = 0; lo = v; hi = v }
            n += 1; sum += v; lo = min(lo, v); hi = max(hi, v)
        }
        flush()
        return out
    }
}
