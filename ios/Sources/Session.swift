// GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

protocol SessionOwner: AnyObject {
    /// Send an encrypted command. False when the radio is busy; it is tried again.
    func write(_ data: [UInt8]) -> Bool
    func onLive(_ l: Proto.Live)
    func onHistory(_ recs: [Proto.Rec], at: Int, complete: Bool)
    func historyFailed()
    func onVersion(_ v: String)
    func progress(_ received: Int, of expected: Int)
    func log(_ line: String)
    /// The link is up, but no monitor that this app knows is answering.
    func stalled()
}

/// The conversation with one connected monitor: sends one command at a time, waits for its answer and retries. Carried over from
/// Session.java. The caller drives tick().
///
/// Until the first reading arrives it only asks for a reading, so a device that is not a BM300 Pro is sent nothing else.
final class Session {
    private unowned let owner: SessionOwner
    private var queue: [[UInt8]] = [], current: [UInt8]?
    private var sentAt: Int, lastRx: Int, nextSend: Int, lastLive: Int
    private let readyAt: Int
    private let wanted: Int
    private var known = false, over = false
    private var hist = Proto.HistoryRx(), tries = 0, shortCount = -1

    init(_ owner: SessionOwner, now: Int, history: Int) {
        self.owner = owner
        readyAt = now; sentAt = now; lastRx = now; lastLive = now
        nextSend = now + 500
        wanted = history
        queue = [Proto.command(Proto.live)]
    }

    var syncing: Bool { current?[2] == Proto.history || queue.contains { $0[2] == Proto.history } }

    func requestHistory(_ count: Int) {
        if !known || syncing { return }
        queue.append(Proto.historyCommand(max(1, min(Proto.maxRecords, count))))
    }

    private func requestLive() {
        if !queue.contains(where: { $0[2] == Proto.live }) { queue.append(Proto.command(Proto.live)) }
    }

    func tick(_ now: Int) {
        if over { return }
        if !known, now - readyAt > 20000 { over = true; owner.stalled(); return }
        guard let c = current else {
            if queue.isEmpty {
                if now - lastLive > 30000 { over = true; owner.stalled(); return }
                if !known || now - lastLive > 8000 { requestLive() }
            }
            if !queue.isEmpty, now >= nextSend { send(now) }
            return
        }
        switch c[2] {
        case Proto.history: if now - max(sentAt, lastRx) > 5000 { finishHistory(now) }
        case Proto.clock: if now - sentAt > 500 { done(now) }
        default: if now - sentAt > 3000 { done(now) }
        }
    }

    private func send(_ now: Int) {
        let c = queue[0]
        guard owner.write(Proto.encrypt(c)) else { nextSend = now + 200; return }
        owner.log("> " + Proto.hex(c))
        queue.removeFirst()
        current = c
        sentAt = now
        lastRx = now
        if c[2] == Proto.history { hist = Proto.HistoryRx() }
    }

    private func done(_ now: Int) {
        current = nil
        nextSend = now + 250
    }

    func received(_ data: [UInt8], _ now: Int) {
        if over { return }
        guard let p = Proto.decrypt(data) else { owner.log("? " + Proto.hex(data)); return }
        if !known {
            owner.log("< " + Proto.hex(p))
            guard Proto.isFrame(p, Proto.live) else { return }
            if p.count > 16 { owner.log("a jump starter, not a monitor"); over = true; owner.stalled(); return }
            // The acknowledgement is the same on a jump starter, so wait for a reading.
            guard let l = Proto.parseLive(p) else { return }
            known = true
            lastLive = now
            done(now)
            queue = [Proto.command(Proto.version), Proto.clockCommand(now)]
            if wanted > 0 { requestHistory(wanted) }
            requestLive()
            owner.onLive(l)
            return
        }
        if let c = current, c[2] == Proto.history {
            let first = hist.received == 0
            if hist.feed(p) {
                lastRx = now
                if first || hist.ended { owner.log("< " + Proto.hex(p)) }
                let asked = Proto.u24(c, 6)
                owner.progress(hist.received, of: hist.announced > 0 ? min(asked, hist.announced) : asked)
                if hist.ended { finishHistory(now) }
                return
            }
        }
        for i in stride(from: 0, to: p.count, by: 16) {
            if let l = Proto.parseLive(p, at: i) {
                if now - readyAt < 5000 { owner.log("< " + Proto.hex(p)) }
                lastLive = now
                if current?[2] == Proto.live { done(now) }
                owner.onLive(l)
            } else if Proto.isFrame(p, Proto.version, at: i) {
                owner.log("< " + Proto.hex(p))
                owner.onVersion("\(p[i + 3]).\(p[i + 4])")
                if current?[2] == Proto.version { done(now) }
            } else if i == 0, !Proto.isFrame(p, Proto.live) {
                // Such as an engine start, which the monitor reports by itself. This version does not use it.
                owner.log("< " + Proto.hex(p))
            }
        }
    }

    private func finishHistory(_ now: Int) {
        guard let c = current else { return }
        let h = hist, asked = sentAt
        done(now)
        lastLive = now // no readings come during a download
        // Nothing at all: ask again before believing it.
        var bad = h.received == 0 && !(h.ended && tries > 0)
        if bad {
            tries += 1
            if tries < 3 { again(c, now, "history incomplete, trying again"); return }
        }
        // Short of what was announced: ask once more, and believe it only if it comes out the same.
        if !bad, h.looksShort, h.received != shortCount {
            shortCount = h.received
            tries += 1
            if tries < 4 { again(c, now, "history shorter than announced, checking"); return }
            bad = true
        }
        tries = 0
        shortCount = -1
        // The newest record comes first, so the times count from the moment of asking.
        if bad { owner.historyFailed() } else { owner.onHistory(Proto.decodeHistory(h.bytes, now: asked), at: asked, complete: h.ended) }
        requestLive()
    }

    private func again(_ c: [UInt8], _ now: Int, _ why: String) {
        owner.log("! " + why)
        queue.insert(c, at: 0)
        nextSend = now + 800
    }
}
