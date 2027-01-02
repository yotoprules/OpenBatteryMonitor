// GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
import CommonCrypto
import Foundation

/// BM300 Pro wire format, carried over from Proto.java. Times are in milliseconds, as there.
///
/// Every frame is made of 16-byte blocks, each encrypted on its own with a fixed AES-128 key.
/// Commands are "D1 55 op args..." zero-padded to one block.
///
/// This version only asks for the version, a reading and the history, and sets the clock. Command 02 (lock/unlock) is
/// deliberately NOT implemented.
enum Proto {
    static let version: UInt8 = 0x01, crank: UInt8 = 0x03, history: UInt8 = 0x05, live: UInt8 = 0x07, clock: UInt8 = 0x09
    static let slot = 120_000
    /// 72 days of 2-minute records, the monitor's stated capacity.
    static let maxRecords = 51840

    private static let key: [UInt8] = Array("leagend".utf8) + [0xff, 0xfe] + Array("010000@".utf8)

    /// Names that battery monitors send out. Whether it is one that this app knows shows when it answers.
    static func monitorName(_ n: String) -> Bool {
        ["BM300", "BM7", "BM6", "BM2"].contains { n.hasPrefix($0) } || ["Battery Monitor", "Li Battery Monitor", "ZX-1689"].contains(n)
    }

    /// Ancel's jump starters look like battery monitors on the air, but start engines. They are left alone.
    static func jumpStarter(_ n: String) -> Bool {
        n.hasPrefix("Engine Booster") || n.hasPrefix("Super Starter") || n.range(of: #"^JS\d{3}"#, options: .regularExpression) != nil
    }

    static func encrypt(_ b: [UInt8]) -> [UInt8] { crypt(CCOperation(kCCEncrypt), b) ?? [] }

    /// Nil when the data cannot be a monitor frame.
    static func decrypt(_ b: [UInt8]) -> [UInt8]? { crypt(CCOperation(kCCDecrypt), b) }

    private static func crypt(_ op: CCOperation, _ b: [UInt8]) -> [UInt8]? {
        guard !b.isEmpty, b.count % 16 == 0 else { return nil }
        var out = [UInt8](repeating: 0, count: b.count), n = 0
        let r = CCCrypt(op, CCAlgorithm(kCCAlgorithmAES), CCOptions(kCCOptionECBMode), key, key.count, nil, b, b.count, &out, b.count, &n)
        return r == kCCSuccess && n == b.count ? out : nil
    }

    static func command(_ op: UInt8, _ args: [UInt8] = []) -> [UInt8] {
        let b = [0xd1, 0x55, op] + args
        return b + [UInt8](repeating: 0, count: 16 - b.count)
    }

    /// Asks for the newest records, newest first. Start and end are 24-bit big-endian.
    static func historyCommand(_ count: Int) -> [UInt8] {
        command(history, [0, 0, 0, UInt8(count >> 16 & 255), UInt8(count >> 8 & 255), UInt8(count & 255)])
    }

    /// The monitor stamps power cuts with its own clock, which it cannot set itself.
    static func clockCommand(_ now: Int) -> [UInt8] {
        let s = now / 1000
        return command(clock, [UInt8(s >> 24 & 255), UInt8(s >> 16 & 255), UInt8(s >> 8 & 255), UInt8(s & 255)])
    }

    static func isFrame(_ p: [UInt8], _ op: UInt8, at i: Int = 0) -> Bool {
        p.count >= i + 16 && p[i] == 0xd1 && p[i + 1] == 0x55 && p[i + 2] == op
    }

    static func u16(_ b: [UInt8], _ i: Int) -> Int { Int(b[i]) << 8 | Int(b[i + 1]) }
    static func u24(_ b: [UInt8], _ i: Int) -> Int { Int(b[i]) << 16 | u16(b, i + 1) }
    static func hex(_ b: [UInt8]) -> String { b.map { String(format: "%02x", $0) }.joined() }

    // MARK: live reading

    struct Live: Equatable {
        var volts: Double, soc: Int, temp: Int
        /// 0 resting, 1 low, 2 charging
        var status: Int
    }

    /// Nil for acknowledgements and anything that is not a reading.
    static func parseLive(_ p: [UInt8], at i: Int = 0) -> Live? {
        guard isFrame(p, live, at: i), p[i + 3] != 0xff else { return nil }
        let cv = u16(p, i + 7), t = Int(p[i + 4])
        return cv == 0 ? nil : Live(volts: Double(cv) / 100, soc: min(100, Int(p[i + 6])), temp: p[i + 3] == 1 ? -t : t, status: Int(p[i + 5]))
    }

    // MARK: history

    enum Event: Int { case none, start, stop }

    struct Rec: Equatable {
        var time: Int, cv: Int, soc: Int, temp: Int, event: Event
        var volts: Double { Double(cv) / 100 }
    }

    /// Collects one history reply.
    struct HistoryRx {
        private(set) var bytes: [UInt8] = []
        private(set) var announced = -1, ended = false, empty = false

        /// Feed one decrypted notification. Returns false when it was not part of the history.
        mutating func feed(_ p: [UInt8]) -> Bool {
            if ended { return false }
            if p.count == 16, isFrame(p, live) || isFrame(p, version) || isFrame(p, crank) { return false }
            var i = 0
            if announced < 0, bytes.isEmpty, isFrame(p, history) {
                announced = u16(p, 3)
                i = 16
            }
            while i + 4 <= p.count {
                let mark = u24(p, i)
                if mark == 0xfffefe { ended = true; return true }
                if mark == 0xfefefe { empty = true; i = (i / 16 + 1) * 16; continue }
                bytes += p[i..<i + 4]
                i += 4
            }
            return true
        }

        var received: Int { bytes.count / 4 }
        /// Fewer records than announced: either lost packets or a monitor with little history.
        var looksShort: Bool { !empty && announced > 0 && received < announced }
    }

    /// The latest odd minute at or before t. Records are taken on odd minutes.
    static func oddMinute(_ t: Int) -> Int { (t - 60000) / slot * slot + 60000 }

    /// Records arrive newest first, 2 minutes apart. Returned oldest first.
    static func decodeHistory(_ b: [UInt8], now: Int) -> [Rec] {
        var out: [Rec] = [], time = oddMinute(now), w = 0
        let words = b.count / 4
        out.reserveCapacity(words)
        while w < words {
            let i = w * 4, cv = u16(b, i) >> 4
            w += 1
            if cv < 300 { continue } // blank and marker records take up no time
            let flags = b[i + 3] & 15, ev = flags & 7, t = Int(b[i + 2] & 15) << 4 | Int(b[i + 3]) >> 4
            var r = Rec(time: 0, cv: cv, soc: min(100, Int(b[i + 1] & 15) << 4 | Int(b[i + 2]) >> 4), temp: flags & 8 != 0 ? -t : t,
                        event: ev == 2 ? .start : ev == 4 ? .stop : .none)
            // Around a power cut the next word is the monitor's clock, and older records count from it.
            if ev & 1 != 0, w < words {
                let t = oddMinute((u16(b, w * 4) << 16 | u16(b, w * 4 + 2)) * 1000)
                if t < time, t > 1_600_000_000_000 { time = t }
                if ev == 5 { r.event = .stop }
                if ev == 3 { r.event = .start }
                w += 1
            }
            // A stop is followed by one extra word holding hard acceleration and braking counts.
            if r.event == .stop, w < words, u16(b, w * 4) < 500 { w += 1 }
            r.time = time
            time -= slot
            out.append(r)
        }
        return out.reversed()
    }
}
