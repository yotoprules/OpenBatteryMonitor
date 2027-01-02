// GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
import CoreBluetooth
import SwiftUI

func nowMs() -> Int { Int(Date().timeIntervalSince1970 * 1000) }

/// The one battery monitor, and the Bluetooth connection to it. Connected only while the app is on screen.
final class Monitor: NSObject, ObservableObject {
    enum Link { case off, connecting, on }
    struct Saved: Codable, Equatable { var id: String, name: String }
    struct Found: Identifiable { let id: UUID; var name: String, rssi: Int, likely: Bool }
    struct Sample: Identifiable { let id = UUID(); let date: Date, volts: Double }

    static let demoID = "demo"
    private static let service = CBUUID(string: "FFF0"), writeTo = CBUUID(string: "FFF3"), notify = CBUUID(string: "FFF4")

    @Published private(set) var saved: Saved?
    @Published private(set) var link = Link.off
    @Published private(set) var problem = ""
    @Published private(set) var found: [Found] = []
    @Published private(set) var live: Proto.Live?
    @Published private(set) var liveAt: Date?
    @Published private(set) var recent: [Sample] = []
    @Published private(set) var firmware = ""
    @Published private(set) var syncing = false
    @Published private(set) var got = 0
    @Published private(set) var expect = 0
    @Published private(set) var syncError = ""
    @Published private(set) var lastSync = 0
    /// Goes up when there is new history to show.
    @Published private(set) var revision = 0
    /// Off after Disconnect, so that another phone can use the monitor.
    @Published private(set) var wanted = true
    @Published private(set) var demo = false
    @Published private(set) var slow = false

    private(set) var store: Store
    private let kept: Store
    private var central: CBCentralManager?
    private var peripheral: CBPeripheral?, out: CBCharacteristic?
    private var seen: [UUID: CBPeripheral] = [:]
    private var session: Session?
    private var timer: Timer?, giveUp: Timer?, retry: Timer?, patience: Timer?
    private var visible = false, looking = false, full = false
    private var lastTry = 0
    private var lines: [String] = []
    private let logFile = URL.documentsDirectory.appending(path: "log.txt")
    private let stamp: DateFormatter = { let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "MM-dd HH:mm:ss.SSS"; return f }()

    override init() {
        kept = Store(URL.documentsDirectory.appending(path: "openbm.db").path)
        store = kept
        super.init()
        if let d = UserDefaults.standard.data(forKey: "monitor") { saved = try? JSONDecoder().decode(Saved.self, from: d) }
        loadSync()
        if let s = try? String(contentsOf: logFile, encoding: .utf8) { lines = s.split(separator: "\n").suffix(2000).map(String.init) }
        if ProcessInfo.processInfo.arguments.contains("-demo") { startDemo() }
    }

    var id: String { saved?.id ?? "" }
    private var syncKey: String { "sync_" + id }
    private func loadSync() { lastSync = UserDefaults.standard.integer(forKey: syncKey) }

    // MARK: what the screens ask for

    func appeared() {
        visible = true
        resume()
    }

    /// The monitor talks to one phone at a time, so it is let go as soon as the app is left.
    func left() {
        visible = false
        if demo { return }
        find(false)
        close("app left")
        try? lines.joined(separator: "\n").write(to: logFile, atomically: true, encoding: .utf8)
    }

    func find(_ on: Bool) {
        looking = on
        if on { found = []; seen = [:]; ready() }
        scan()
    }

    func choose(_ f: Found) {
        saved = Saved(id: f.id.uuidString, name: f.name)
        UserDefaults.standard.set(try? JSONEncoder().encode(saved), forKey: "monitor")
        peripheral = seen[f.id]
        loadSync()
        wanted = true
        find(false)
        resume()
    }

    func connect() { wanted = true; resume() }
    func disconnect() { wanted = false; close("asked to") }

    func remove() {
        close("removed")
        store.forget(id)
        UserDefaults.standard.removeObject(forKey: syncKey)
        UserDefaults.standard.removeObject(forKey: "monitor")
        saved = nil
        peripheral = nil
        clear()
    }

    func sync(full: Bool) {
        if demo { return }
        self.full = full
        session?.requestHistory(historyWanted())
        syncing = session?.syncing ?? false
    }

    var logText: String { lines.joined(separator: "\n") }

    private func clear() {
        live = nil; liveAt = nil; recent = []; firmware = ""; lastSync = 0; syncError = ""; problem = ""; syncing = false
        revision += 1
    }

    // MARK: connecting

    private func ready() {
        // Creating this is what makes iOS ask for permission.
        if central == nil { central = CBCentralManager(delegate: self, queue: .main) }
    }

    private func scan() {
        guard let c = central, c.state == .poweredOn else { return }
        let missing = visible && wanted && link == .off && peripheral == nil && saved != nil && !demo
        if looking || missing {
            c.scanForPeripherals(withServices: nil, options: looking ? [CBCentralManagerScanOptionAllowDuplicatesKey: true] : nil)
        } else if c.isScanning {
            c.stopScan()
        }
    }

    private func resume() {
        guard visible, wanted, !demo, let s = saved, link == .off else { return }
        ready()
        guard let c = central, c.state == .poweredOn else { return }
        retry?.invalidate()
        if peripheral == nil, let u = UUID(uuidString: s.id) { peripheral = c.retrievePeripherals(withIdentifiers: [u]).first }
        guard let p = peripheral else { scan(); wait(); return }
        link = .connecting
        log("connecting")
        p.delegate = self
        c.connect(p) // has no time limit: it connects whenever the monitor is heard
        wait()
    }

    private func wait() {
        patience?.invalidate()
        patience = .scheduledTimer(withTimeInterval: 15, repeats: false) { [weak self] _ in
            guard let self, self.link != .on else { return }
            self.slow = true
        }
    }

    private func close(_ why: String) {
        for t in [timer, giveUp, retry, patience] { t?.invalidate() }
        session = nil
        out = nil
        slow = false
        syncing = false
        if let p = peripheral, link != .off { central?.cancelPeripheralConnection(p) }
        if link != .off { log("closed: " + why) }
        link = .off
    }

    private func again(_ why: String, after s: TimeInterval = 2) {
        close(why)
        guard visible, wanted else { return }
        retry = .scheduledTimer(withTimeInterval: s, repeats: false) { [weak self] _ in self?.resume() }
    }

    private func historyWanted() -> Int {
        let now = nowMs(), gap = now - lastSync
        lastTry = now
        if full || lastSync == 0 || gap < 0 { return Proto.maxRecords }
        // Extra room: each engine stop adds a record that is not a time step.
        return min(Proto.maxRecords, gap / Proto.slot * 12 / 10 + 40)
    }

    private func started() {
        giveUp?.invalidate()
        patience?.invalidate()
        link = .on
        slow = false
        problem = ""
        session = Session(self, now: nowMs(), history: historyWanted())
        timer = .scheduledTimer(withTimeInterval: 0.2, repeats: true) { [weak self] _ in self?.tick() }
    }

    private func tick() {
        guard let s = session else { return }
        let now = nowMs()
        s.tick(now)
        // Keeps the newest hours fresh while the app stays open.
        if now - max(lastTry, lastSync) > 600_000, !s.syncing { s.requestHistory(historyWanted()) }
        let b = session?.syncing ?? false
        if b != syncing {
            syncing = b
            if b { got = 0; expect = 0; syncError = "" }
        }
    }

    private func add(_ l: Proto.Live) {
        live = l
        liveAt = Date()
        recent.append(Sample(date: Date(), volts: l.volts))
        if recent.count > 300 { recent.removeFirst(recent.count - 300) }
    }

    // MARK: demo

    func startDemo() {
        close("demo")
        demo = true
        clear()
        store = Store(":memory:")
        saved = Saved(id: Self.demoID, name: "Demo car")
        let now = nowMs()
        _ = store.put(id, Demo.history(now))
        firmware = "2.2"
        lastSync = now - 4 * 60000
        link = .on
        for i in 0..<90 { recent.append(Sample(date: Date(timeIntervalSinceNow: Double(i - 90)), volts: Demo.live(i).volts)) }
        var n = 90
        add(Demo.live(n))
        timer = .scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in n += 1; self?.add(Demo.live(n)) }
        revision += 1
    }

    func stopDemo() {
        timer?.invalidate()
        demo = false
        link = .off
        store = kept
        saved = nil
        clear()
    }
}

extension Monitor: SessionOwner {
    func write(_ data: [UInt8]) -> Bool {
        guard let p = peripheral, let o = out, p.state == .connected else { return false }
        if o.properties.contains(.write) { p.writeValue(Data(data), for: o, type: .withResponse); return true }
        guard p.canSendWriteWithoutResponse else { return false }
        p.writeValue(Data(data), for: o, type: .withoutResponse)
        return true
    }

    func onLive(_ l: Proto.Live) { add(l) }

    func onHistory(_ recs: [Proto.Rec], at: Int, complete: Bool) {
        log("history: \(recs.count) records" + (complete ? "" : ", no end marker"))
        full = false
        if let e = store.put(id, recs) { syncError = "Could not save: " + e; return }
        syncError = complete ? "" : "The download stopped early. Older readings may be missing."
        if complete {
            lastSync = at
            UserDefaults.standard.set(at, forKey: syncKey)
        }
        revision += 1
    }

    func historyFailed() {
        full = false
        syncError = "The download didn't work. Move closer and try again."
        log("history failed")
    }

    func onVersion(_ v: String) { firmware = v }
    func progress(_ received: Int, of expected: Int) {
        // Not for every packet: a full download has over a thousand.
        if received - got >= 200 || received < got || expect != expected { got = received; expect = expected }
    }

    func log(_ line: String) {
        lines.append(stamp.string(from: Date()) + " " + line.prefix(700))
        if lines.count > 2500 { lines.removeFirst(500) }
    }

    func stalled() {
        problem = live == nil ? "Connected, but it doesn't answer like a BM300 Pro. Trying again." : "The monitor went quiet. Trying again."
        again("no answer", after: 5)
    }
}

extension Monitor: CBCentralManagerDelegate, CBPeripheralDelegate {
    func centralManagerDidUpdateState(_ c: CBCentralManager) {
        log("bluetooth state \(c.state.rawValue)")
        switch c.state {
        case .poweredOn: problem = ""; scan(); resume()
        case .poweredOff: drop("Bluetooth is off. Turn it on in Control Centre.")
        case .unauthorized: drop("OpenBM isn't allowed to use Bluetooth. Allow it in Settings, Privacy & Security, Bluetooth.")
        case .unsupported: drop("This device has no Bluetooth that OpenBM can use.")
        default: drop("")
        }
    }

    /// Connections and the devices themselves are void once Bluetooth goes away.
    private func drop(_ why: String) {
        if demo { return }
        close("bluetooth unavailable")
        peripheral = nil
        seen = [:]
        found = []
        problem = why
    }

    func centralManager(_ c: CBCentralManager, didDiscover p: CBPeripheral, advertisementData a: [String: Any], rssi: NSNumber) {
        let name = a[CBAdvertisementDataLocalNameKey] as? String ?? p.name ?? ""
        if !looking {
            if p.identifier.uuidString == saved?.id, peripheral == nil { peripheral = p; c.stopScan(); resume() }
            return
        }
        guard !name.isEmpty, !Proto.jumpStarter(name), rssi.intValue < 0 else { return }
        seen[p.identifier] = p
        if let i = found.firstIndex(where: { $0.id == p.identifier }) {
            if abs(found[i].rssi - rssi.intValue) > 5 { found[i].rssi = rssi.intValue }
        } else {
            let f = Found(id: p.identifier, name: name, rssi: rssi.intValue, likely: Proto.monitorName(name))
            if f.likely { log("found \(name), \(rssi) dBm") }
            found.append(f)
        }
    }

    func centralManager(_ c: CBCentralManager, didConnect p: CBPeripheral) {
        guard p === peripheral, link == .connecting else { c.cancelPeripheralConnection(p); return }
        log("connected, packets up to \(p.maximumWriteValueLength(for: .withoutResponse))")
        giveUp = .scheduledTimer(withTimeInterval: 15, repeats: false) { [weak self] _ in self?.again("timed out") }
        p.discoverServices([Self.service])
    }

    func centralManager(_ c: CBCentralManager, didFailToConnect p: CBPeripheral, error: Error?) {
        if p === peripheral, link != .off { again("could not connect: " + (error?.localizedDescription ?? "")) }
    }

    func centralManager(_ c: CBCentralManager, didDisconnectPeripheral p: CBPeripheral, error: Error?) {
        // One that was let go and is already being connected to again reports here late, still without an error.
        if p === peripheral, link == .on || link == .connecting && error != nil { again("link lost: " + (error?.localizedDescription ?? "")) }
    }

    func peripheral(_ p: CBPeripheral, didDiscoverServices error: Error?) {
        guard p === peripheral, link == .connecting else { return }
        guard let s = p.services?.first(where: { $0.uuid == Self.service }) else { stranger(); return }
        p.discoverCharacteristics([Self.writeTo, Self.notify], for: s)
    }

    func peripheral(_ p: CBPeripheral, didDiscoverCharacteristicsFor s: CBService, error: Error?) {
        guard p === peripheral, link == .connecting else { return }
        out = s.characteristics?.first { $0.uuid == Self.writeTo }
        guard out != nil, let n = s.characteristics?.first(where: { $0.uuid == Self.notify }) else { stranger(); return }
        p.setNotifyValue(true, for: n)
    }

    private func stranger() {
        problem = "This isn't a monitor that OpenBM knows."
        again("not a monitor this app knows", after: 10)
    }

    func peripheral(_ p: CBPeripheral, didUpdateNotificationStateFor ch: CBCharacteristic, error: Error?) {
        guard p === peripheral, link == .connecting else { return }
        if let e = error { again("could not subscribe: " + e.localizedDescription) } else if ch.isNotifying { started() }
    }

    func peripheral(_ p: CBPeripheral, didUpdateValueFor ch: CBCharacteristic, error: Error?) {
        guard p === peripheral, let v = ch.value else { return }
        session?.received([UInt8](v), nowMs())
    }

    func peripheral(_ p: CBPeripheral, didWriteValueFor ch: CBCharacteristic, error: Error?) {
        if let e = error { log("! write: " + e.localizedDescription) }
    }
}
