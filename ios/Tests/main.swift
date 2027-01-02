// GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
// Protocol tests, including a simulated monitor. Run with ios/build.sh test. Frames are the ones in tests/ProtoTest.java.
import Foundation

var checks = 0
func eq<T: Equatable>(_ want: T, _ got: T, _ what: String) {
    checks += 1
    if want != got { print("FAILED \(what): wanted \(want), got \(got)"); exit(1) }
}
func h(_ s: String) -> [UInt8] {
    let c = Array(s)
    return stride(from: 0, to: c.count, by: 2).map { UInt8(String(c[$0...$0 + 1]), radix: 16)! }
}
func rec(_ cv: Int, _ soc: Int, _ t: Int, _ flag: Int = 0) -> [UInt8] {
    let x = cv << 20 | soc << 12 | abs(t) << 4 | flag | (t < 0 ? 8 : 0)
    return [UInt8(x >> 24 & 255), UInt8(x >> 16 & 255), UInt8(x >> 8 & 255), UInt8(x & 255)]
}

final class Sim: SessionOwner {
    var store: [[UInt8]] = [], out: [[UInt8]] = [], sent: [String] = []
    var dropOnce = -1, trailer = true, dead = false, liveReply = "d155070010005c053300000000000000"
    var lives: [Proto.Live] = [], recs: [Proto.Rec]?, at = 0, complete = false, failed = 0, stalls = 0, ver = ""
    func tx(_ p: [UInt8]) { out.append(Proto.encrypt(p)) }
    var asked: Int { sent.filter { $0.hasPrefix("d15505") }.count }

    func write(_ d: [UInt8]) -> Bool {
        let c = Proto.decrypt(d)!
        sent.append(Proto.hex(c))
        if dead { return true }
        switch c[2] {
        case 1: tx(h("d1550102021125000000000000000000"))
        case 7: tx(h("d15507ff000000000000000000000000")); if !liveReply.isEmpty { tx(h(liveReply)) }
        case 5:
            let n = min(store.count, Proto.u24(c, 6))
            tx(Proto.command(5, [UInt8(n >> 8 & 255), UInt8(n & 255)]))
            // As the real one: packets of 160 bytes, and the end mark right after the last record, filled up to a block
            var all = store.prefix(n).flatMap { $0 }
            if trailer { all += [0xff, 0xfe, 0xfe]; while all.count % 16 != 0 { all.append(0) } }
            for (k, i) in stride(from: 0, to: all.count, by: 160).enumerated() {
                if k == dropOnce { dropOnce = -1; continue }
                var part = Array(all[i..<min(i + 160, all.count)])
                while part.count % 16 != 0 { part += [0, 0, 0, 0] }
                tx(part)
            }
        default: break
        }
        return true
    }
    func onLive(_ l: Proto.Live) { lives.append(l) }
    func onHistory(_ r: [Proto.Rec], at: Int, complete: Bool) { recs = r; self.at = at; self.complete = complete }
    func historyFailed() { failed += 1 }
    func onVersion(_ v: String) { ver = v }
    func progress(_ received: Int, of expected: Int) {}
    func log(_ line: String) {}
    func stalled() { stalls += 1 }
}
@discardableResult func run(_ s: Session, _ sim: Sim, _ from: Int, _ ms: Int) -> Int {
    for t in stride(from: from, to: from + ms, by: 100) {
        s.tick(t)
        let o = sim.out
        sim.out = []
        for b in o { s.received(b, t) }
    }
    return from + ms
}

// Encryption, against a value worked out separately with OpenSSL
eq("586d7b2377c6924dcd750acb29f5bf8d", Proto.hex(Proto.encrypt(Proto.command(Proto.live))), "AES")
eq(nil, Proto.decrypt([1, 2, 3]), "not a frame")

// Live frames from real BM300 Pros
eq(Proto.Live(volts: 13.31, soc: 92, temp: 16, status: 0), Proto.parseLive(h("d155070010005c053300000000000000")), "live")
eq(Proto.Live(volts: 14.23, soc: 100, temp: -2, status: 2), Proto.parseLive(h("d1550701020264058f00000000020000")), "below zero, charging")
eq(nil, Proto.parseLive(h("d15507ff000000000000000000000000")), "acknowledgement")
eq("d1550500000000010000000000000000", Proto.hex(Proto.historyCommand(256)), "history request")
eq("d1550500000000ca8000000000000000", Proto.hex(Proto.historyCommand(Proto.maxRecords)), "72 days, as the Android app sent it")
eq("d155096a0600000000000000000000", String(Proto.hex(Proto.clockCommand(0x6a060000 * 1000)).prefix(30)), "clock")

// History from real BM300 Pros, with the dates moved
var r = Proto.decodeHistory(h("53b620f053a620e052e6402a"), now: 1_000_000_000)
eq(Proto.Rec(time: Proto.oddMinute(1_000_000_000), cv: 1339, soc: 98, temp: 15, event: .none), r[2], "newest")
eq(Proto.Rec(time: Proto.oddMinute(1_000_000_000) - 240000, cv: 1326, soc: 100, temp: -2, event: .start), r[0], "start, below zero")
let synced = 1_778_795_051_000
r = Proto.decodeHistory(h("4e0480d04fd480b40000000059a480b058a470a059f460a059c450a059d440924db440804dc44090"), now: synced)
eq(9, r.count, "nine readings and a counter")
eq(.start, r[2].event, "start"); eq(1_778_794_260_000, r[2].time, "start time")
eq(.stop, r[7].event, "stop"); eq(1_778_794_860_000, r[7].time, "stop time")
r = Proto.decodeHistory(h("4db440804db440816a0600004db440804db44080"), now: synced)
let cut = Proto.oddMinute(0x6a060000 * 1000)
eq(4, r.count, "clock word is not a reading"); eq(cut, r[2].time, "anchored"); eq(cut - 240000, r[0].time, "older follow"); eq(true, r[3].time > cut, "newer do not")

// A whole visit with a full monitor
let now = 2_000_000_000_000
var sim = Sim()
for i in 0..<50801 { sim.store.append(rec(1240 + i % 50, 80, i % 7 - 3)) }
sim.store[10] = rec(1390, 90, 5, 4)
sim.store[11] = [0, 3, 0, 7]
sim.store[20] = rec(1410, 85, 5, 2)
var s = Session(sim, now: now, history: Proto.maxRecords)
var t = run(s, sim, now, 20000)
eq("2.2", sim.ver, "version")
eq(["d15507", "d15501", "d15509", "d15505", "d15507"], sim.sent.prefix(5).map { String($0.prefix(6)) }, "a reading comes first")
eq(50800, sim.recs!.count, "all but the counter word"); eq(true, sim.complete, "complete"); eq(1, sim.asked, "asked once")
let stop = sim.recs![50800 - 1 - 10], start = sim.recs![50800 - 1 - 19]
eq(.stop, stop.event, "stop"); eq(.start, start.event, "start"); eq(9 * Proto.slot, stop.time - start.time, "counter word takes no time")
eq(Proto.oddMinute(sim.at), sim.recs!.last!.time, "newest time"); eq(true, sim.lives.count >= 2, "live before and after"); eq(false, s.syncing, "done")

let allowed: Set = ["d15501", "d15505", "d15507", "d15509"]
func sentOnly() { eq(true, sim.sent.allSatisfy { allowed.contains(String($0.prefix(6))) }, "only known commands") }
sentOnly()

sim.sent = []; sim.dropOnce = 3; sim.recs = nil // a lost packet is noticed and retried
s.requestHistory(1000); t = run(s, sim, t, 10000)
eq(2, sim.asked, "retried"); eq(999, sim.recs!.count, "retry result")
sim.trailer = false; sim.recs = nil // no end mark: keep what came
s.requestHistory(80); t = run(s, sim, t, 10000)
eq(79, sim.recs!.count, "kept"); eq(false, sim.complete, "marked incomplete")
sim.trailer = true; sim.store = []; sim.recs = nil // a new monitor
s.requestHistory(100); t = run(s, sim, t, 15000)
eq(0, sim.recs!.count, "empty"); eq(0, sim.failed, "not an error")
// An engine start reported by itself is passed over
let n = sim.lives.count
for b in ["d155030203ab01f46a064230fffffe4e", "74e74e74e749436bfffefe0000000000"] { s.received(Proto.encrypt(h(b)), t) }
eq(n, sim.lives.count, "no reading"); eq(0, sim.stalls, "no harm")

// Things that are not a BM300 Pro get one kind of question only
for reply in ["", "d155070000006305070000000000000000".prefix(32) + String(repeating: "0", count: 64)] {
    sim = Sim(); sim.liveReply = String(reply)
    s = Session(sim, now: now, history: 100)
    run(s, sim, now, 60000)
    eq(1, sim.stalls, "let go"); eq(0, sim.lives.count, "no reading"); eq(true, sim.sent.allSatisfy { $0.hasPrefix("d15507") }, "asked for a reading only")
}
sim = Sim()
s = Session(sim, now: now, history: 0)
t = run(s, sim, now, 5000); eq(0, sim.asked, "no history when not wanted")
sim.dead = true; run(s, sim, t, 60000); eq(1, sim.stalls, "silence noticed")
eq(true, Proto.jumpStarter("Engine Booster") && Proto.jumpStarter("JS400") && !Proto.jumpStarter("BM300 Pro"), "jump starters by name")
eq(true, Proto.monitorName("BM300 Pro") && !Proto.monitorName("Headphones"), "monitors by name")

// Records
let db = Store(":memory:")
let recs = (0..<1000).map { Proto.Rec(time: Proto.oddMinute(now) + $0 * Proto.slot, cv: 1200 + $0 % 100, soc: 80, temp: -3, event: $0 == 5 ? .start : .none) }
eq(nil, db.put("a", recs), "saved"); eq(nil, db.put("b", [recs[0]]), "another monitor")
eq(recs, db.rows("a", from: recs[0].time, to: recs[999].time + 1), "the same back")
eq(nil, db.put("a", Array(recs[990..<995])), "newer download"); eq(995, db.rows("a", from: 0, to: now * 2).count, "replaces the same stretch")
db.forget("a"); eq(0, db.rows("a", from: 0, to: now * 2).count, "forgotten"); eq(1, db.rows("b", from: 0, to: now * 2).count, "only that one")
let day = 86_400_000, from = now / day * day
let holes = (0..<720).filter { !(200..<300).contains($0) }.map { Proto.Rec(time: from + 60000 + $0 * Proto.slot, cv: 1200 + $0 % 2, soc: 80, temp: 0, event: .none) }
let b = Bucket.of(holes, from: from, to: from + day) { $0.volts }
eq(310, b.count, "two readings a point"); eq(12.0, b[0].lo, "lowest"); eq(12.01, b[0].hi, "highest"); eq([0, 1], Array(Set(b.map(\.part))).sorted(), "broken where readings are missing")
eq(51840, Demo.history(now).count, "demo")
print("\(checks) checks passed")
