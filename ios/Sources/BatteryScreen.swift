// GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
import Charts
import SwiftUI

struct BatteryScreen: View {
    @EnvironmentObject private var m: Monitor

    var body: some View {
        Page(title: m.saved?.name ?? "OpenBM") {
            if m.demo { DemoNote() }
            if m.saved == nil { FindMonitor() } else { Reading() }
        }
    }
}

struct DemoNote: View {
    @EnvironmentObject private var m: Monitor
    var body: some View {
        HStack {
            Text("Demo data.").foregroundStyle(Color.soft)
            Button("Leave the demo") { m.stopDemo() }.fontWeight(.medium).foregroundStyle(Color.go)
            Spacer()
        }
    }
}

private struct Reading: View {
    @EnvironmentObject private var m: Monitor
    @AppStorage("fahrenheit") private var fahrenheit = false

    /// An old reading is still shown, but never as if it were current.
    private var fresh: Bool { m.link == .on && m.live != nil }

    private var status: (String, Color) {
        guard let l = m.live else { return (m.link == .on ? "Waiting for a reading" : "No reading yet", .soft) }
        if !fresh { return ("Last reading", .soft) }
        if l.status == 2 { return ("Charging", .chg) }
        if l.status == 1 { return ("Low battery", .bad) }
        return l.soc < 20 ? ("Very low", .bad) : l.soc < 50 ? ("Getting low", .warn) : ("Battery healthy", .go)
    }

    private var line: String {
        switch m.link {
        case .on: return "Connected"
        case .connecting: return "Looking for the monitor"
        case .off: return !m.wanted ? "Disconnected" : m.problem.isEmpty ? "Looking for the monitor" : "Not connected"
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(line).font(.subheadline).foregroundStyle(Color.soft)
            Text(status.0).font(.title3.weight(.medium)).foregroundStyle(status.1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        if !m.problem.isEmpty { Card { Text(m.problem) } }
        if m.slow, m.link != .on, m.problem.isEmpty {
            Card { Text("Not heard yet. Move closer to the battery, and close OpenBM and the Ancel app on your other phones. The monitor only talks to one phone at a time.") }
        }
        BatteryPicture(soc: m.live?.soc, charging: m.live?.status == 2, colour: fresh ? status.1 : .soft)
            .frame(height: 200)
        HStack(spacing: 12) {
            Tile(icon: "bolt.fill", colour: .blue, name: "Voltage", value: m.live.map { volts($0.volts) } ?? "––", unit: "V")
            Tile(icon: "thermometer.medium", colour: .green, name: "Temperature",
                 value: m.live.map { String(format: "%.0f", degrees($0.temp, fahrenheit)) } ?? "––", unit: fahrenheit ? "°F" : "°C")
        }
        .opacity(fresh || m.live == nil ? 1 : 0.55)
        if !fresh, let t = m.liveAt { Text("Read at \(t.formatted(date: .omitted, time: .shortened)).").font(.footnote).foregroundStyle(Color.soft) }
        Card {
            Text("Voltage").font(.headline)
            if m.recent.count > 1 { LiveChart(samples: m.recent) } else {
                Text("Draws the last few minutes while the app is open.").foregroundStyle(Color.soft)
            }
        }
        if m.syncing { SyncLine() }
        if !m.demo {
            if m.wanted {
                Button("Disconnect") { m.disconnect() }.buttonStyle(.bordered)
                Text("Do this before you use the monitor with another phone. Leaving the app does the same.")
                    .font(.footnote).foregroundStyle(Color.soft).multilineTextAlignment(.center)
            } else {
                MainButton("Connect") { m.connect() }
            }
        }
    }
}

private struct Tile: View {
    let icon: String, colour: Color, name: String, value: String, unit: String
    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: icon).foregroundStyle(.white).frame(width: 38, height: 38)
                .background(colour, in: RoundedRectangle(cornerRadius: 10)).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 0) {
                Text(name).font(.footnote).foregroundStyle(Color.soft)
                HStack(alignment: .firstTextBaseline, spacing: 3) {
                    Text(value).font(.title2.weight(.medium)).monospacedDigit()
                    Text(unit).font(.footnote)
                }
            }
            .lineLimit(1).minimumScaleFactor(0.6)
            Spacer(minLength: 0)
        }
        .padding(12)
        .frame(maxWidth: .infinity)
        .background(Color.card, in: RoundedRectangle(cornerRadius: 14))
        .accessibilityElement(children: .combine)
    }
}

/// A big battery, filled as far as it is charged.
private struct BatteryPicture: View {
    let soc: Int?, charging: Bool, colour: Color

    var body: some View {
        VStack(spacing: -4) {
            HStack {
                terminal("minus")
                Spacer()
                terminal("plus")
            }
            .padding(.horizontal, 34)
            GeometryReader { g in
                let level = g.size.height * CGFloat(soc ?? 0) / 100
                ZStack(alignment: .bottom) {
                    Color.inside
                    if soc != nil {
                        LinearGradient(colors: [colour.opacity(0.35), colour.opacity(0.6)], startPoint: .top, endPoint: .bottom).frame(height: level)
                        colour.frame(height: 2.5).offset(y: 2.5 - level)
                    }
                    VStack(spacing: 2) {
                        Text(charging ? "Charging" : "Charge")
                        HStack(alignment: .firstTextBaseline, spacing: 6) {
                            Text(soc.map(String.init) ?? "––").font(.system(size: 66, weight: .medium)).monospacedDigit()
                            Text("%").font(.system(size: 28, weight: .medium))
                        }
                    }
                    .frame(maxHeight: .infinity)
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 13))
            .padding(5)
            .background(Color.shell, in: RoundedRectangle(cornerRadius: 18))
        }
        .frame(maxWidth: 330)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(soc.map { "\($0) % charged" + (charging ? ", charging" : "") } ?? "No reading yet")
    }

    private func terminal(_ icon: String) -> some View {
        Image(systemName: icon).font(.footnote.bold()).foregroundStyle(Color.soft)
            .frame(width: 44, height: 22).background(Color.post, in: RoundedRectangle(cornerRadius: 6))
    }
}

private struct LiveChart: View {
    let samples: [Monitor.Sample]

    var body: some View {
        let v = samples.map(\.volts), lo = v.min()!, hi = v.max()!, spare = max(0, 0.2 - (hi - lo)) / 2 + 0.01
        Chart(samples) { LineMark(x: .value("Time", $0.date), y: .value("Voltage", $0.volts)).foregroundStyle(Color.go) }
            .chartYScale(domain: lo - spare...hi + spare)
            .chartYAxis { AxisMarks(position: .leading) { AxisGridLine(); AxisValueLabel(format: FloatingPointFormatStyle<Double>().precision(.fractionLength(2))) } }
            .chartXAxis { AxisMarks(values: .automatic(desiredCount: 3)) { AxisValueLabel(format: .dateTime.minute().second()) } }
            .frame(height: 170)
            .accessibilityLabel("Voltage while the app is open. Latest: \(volts(v.last!)) volts")
    }
}

/// How a download from the monitor is going.
struct SyncLine: View {
    @EnvironmentObject private var m: Monitor
    var body: some View {
        if m.syncing {
            VStack(alignment: .leading, spacing: 6) {
                Text(m.got == 0 ? "Downloading the history" : "Downloading: \(m.got.formatted()) of \(m.expect.formatted()) readings")
                ProgressView(value: Double(min(m.got, m.expect)), total: Double(max(1, m.expect)))
            }
            .font(.subheadline).foregroundStyle(Color.soft)
        } else {
            Text(!m.syncError.isEmpty ? m.syncError : m.lastSync == 0 ? "Nothing downloaded yet."
                : "Last updated \(Date(timeIntervalSince1970: Double(m.lastSync) / 1000).formatted(date: .abbreviated, time: .shortened)).")
                .font(.subheadline).foregroundStyle(Color.soft)
        }
    }
}

private struct FindMonitor: View {
    @EnvironmentObject private var m: Monitor
    @Environment(\.scenePhase) private var phase
    @State private var searching = false
    @State private var others = false

    var body: some View {
        Group {
            if !searching {
                Card {
                    Text("Trial version").font(.headline)
                    Text("Shows the live voltage and the history of an Ancel BM300 Pro. Stay near the battery, and close OpenBM and the Ancel app on your other phones first: the monitor only talks to one phone at a time.")
                    MainButton("Find my monitor") { searching = true; m.find(true) }
                    Button("Look around with demo data") { m.startDemo() }.buttonStyle(.bordered)
                }
            } else {
                if !m.problem.isEmpty { Card { Text(m.problem) } }
                let near = m.found.filter(\.likely), rest = m.found.filter { !$0.likely }
                Card {
                    HStack { Text("Searching nearby").font(.headline); Spacer(); ProgressView() }
                    if near.isEmpty {
                        Text("No monitor heard yet. If OpenBM or the Ancel app is open on any phone, close it: a connected monitor goes silent.").foregroundStyle(Color.soft)
                    }
                    ForEach(near) { row($0) }
                }
                if !rest.isEmpty {
                    Card {
                        DisclosureGroup("Other Bluetooth devices (\(rest.count))", isExpanded: $others) { ForEach(rest) { row($0) } }
                    }
                }
            }
        }
        .onAppear { if searching { m.find(true) } }
        .onDisappear { m.find(false) }
        // Leaving the app stops the search.
        .onChange(of: phase) { _, p in if p == .active, searching { m.find(true) } }
    }

    private func row(_ f: Monitor.Found) -> some View {
        Button { m.choose(f) } label: {
            HStack {
                Text(f.name).fontWeight(.medium)
                Spacer()
                Text(f.rssi > -65 ? "Strong signal" : f.rssi > -82 ? "Fair signal" : "Weak signal").font(.footnote).foregroundStyle(Color.soft)
            }
            .padding(.vertical, 8).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
