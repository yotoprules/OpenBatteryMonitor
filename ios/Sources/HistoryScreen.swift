// GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
import Charts
import SwiftUI

struct HistoryScreen: View {
    private enum What: String, CaseIterable { case volts = "Voltage", charge = "Charge", temp = "Temperature" }

    @EnvironmentObject private var m: Monitor
    @AppStorage("fahrenheit") private var fahrenheit = false
    @State private var days = ProcessInfo.processInfo.arguments.contains("-demo") ? 7 : 1
    @State private var back = 0
    @State private var what = What.volts
    @State private var touched: Date?
    @State private var points: [Bucket] = []
    @State private var figures: (lo: Double, avg: Double, hi: Double)?

    /// Midnight, days from today. Steps over changes to and from summer time.
    private func midnight(_ d: Int) -> Date {
        let c = Calendar.current
        return c.date(byAdding: .day, value: d, to: c.startOfDay(for: Date()))!
    }
    private var first: Int { 1 - (back + 1) * days }
    private var start: Date { midnight(first) }
    private var end: Date { midnight(first + days) }
    private var unit: String { what == .volts ? "V" : what == .charge ? "%" : fahrenheit ? "°F" : "°C" }
    private func text(_ v: Double) -> String { String(format: what == .volts ? "%.2f" : "%.0f", v) + " " + unit }

    private var title: String {
        if days == 1 { return back == 0 ? "Today" : start.formatted(.dateTime.weekday().day().month()) }
        return start.formatted(.dateTime.day().month()) + " – " + midnight(first + days - 1).formatted(.dateTime.day().month())
    }

    var body: some View {
        Page(title: "History") {
            if m.demo { DemoNote() }
            if m.saved == nil {
                Card { Text("Add your monitor on the Battery tab first.") }
            } else {
                Picker("Period", selection: $days) {
                    Text("Day").tag(1); Text("Week").tag(7); Text("Month").tag(30); Text("72 days").tag(72)
                }
                .pickerStyle(.segmented)
                Card {
                    HStack {
                        Button { back += 1 } label: { Image(systemName: "chevron.left").frame(width: 44, height: 36) }.accessibilityLabel("Earlier")
                        Text(title).font(.headline).frame(maxWidth: .infinity)
                        Button { back -= 1 } label: { Image(systemName: "chevron.right").frame(width: 44, height: 36) }.accessibilityLabel("Later").disabled(back == 0).opacity(back == 0 ? 0.25 : 1)
                    }
                    Picker("What to show", selection: $what) { ForEach(What.allCases, id: \.self) { Text($0.rawValue) } }.pickerStyle(.segmented)
                    if points.isEmpty {
                        Text("Nothing recorded for this period").foregroundStyle(Color.soft).frame(maxWidth: .infinity, minHeight: 240)
                    } else {
                        Text(hint).font(.footnote).foregroundStyle(Color.soft).monospacedDigit()
                        chart
                    }
                    if let f = figures {
                        HStack {
                            figure("Lowest", f.lo); figure("Average", f.avg); figure("Highest", f.hi)
                        }
                    }
                }
                Card {
                    Text("Download from the monitor").font(.headline)
                    SyncLine()
                    if !m.demo {
                        HStack {
                            Button("Update now") { m.sync(full: false) }
                            Button("Fetch all 72 days") { m.sync(full: true) }
                        }
                        .buttonStyle(.bordered).disabled(m.link != .on || m.syncing)
                        if m.link != .on { Text("Connect to the monitor to update.").font(.footnote).foregroundStyle(Color.soft) }
                    }
                }
            }
        }
        .onAppear(perform: load)
        .onChange(of: days) { back = 0; load() }
        .onChange(of: back) { load() }
        .onChange(of: what) { load() }
        .onChange(of: fahrenheit) { load() }
        .onChange(of: m.revision) { load() }
    }

    private func load() {
        touched = nil
        let a = Int(start.timeIntervalSince1970 * 1000), z = Int(end.timeIntervalSince1970 * 1000)
        let rows = m.store.rows(m.id, from: a, to: z)
        let value: (Proto.Rec) -> Double = what == .volts ? { $0.volts } : what == .charge ? { Double($0.soc) } : { degrees($0.temp, fahrenheit) }
        points = Bucket.of(rows, from: a, to: z, value: value)
        let all = rows.map(value)
        figures = all.isEmpty ? nil : (all.min()!, all.reduce(0, +) / Double(all.count), all.max()!)
    }

    private func date(_ b: Bucket) -> Date { Date(timeIntervalSince1970: Double(b.time) / 1000) }

    private var picked: Bucket? {
        touched.flatMap { t in points.min { abs(date($0).timeIntervalSince(t)) < abs(date($1).timeIntervalSince(t)) } }
    }

    private var hint: String {
        guard let p = picked else { return "Slide along the chart to read it" }
        let when = days == 1 ? date(p).formatted(date: .omitted, time: .shortened) : date(p).formatted(.dateTime.day().month().hour().minute())
        let close = p.hi - p.lo < (what == .volts ? 0.015 : 1)
        return when + ": " + (close ? text(p.avg) : text(p.lo).replacingOccurrences(of: " " + unit, with: "") + "–" + text(p.hi))
    }

    private var range: ClosedRange<Double> {
        var lo = points.map(\.lo).min()!, hi = points.map(\.hi).max()!
        let least = what == .volts ? 0.5 : 10.0
        if hi - lo < least { let mid = (hi + lo) / 2; lo = mid - least / 2; hi = mid + least / 2 }
        let spare = (hi - lo) * 0.05
        return lo - spare...(what == .charge ? max(100, min(hi + spare, 100)) : hi + spare)
    }

    private var chart: some View {
        Chart {
            ForEach(points) { p in
                AreaMark(x: .value("Time", date(p)), yStart: .value("Lowest", p.lo), yEnd: .value("Highest", p.hi), series: .value("Part", p.part))
                    .foregroundStyle(Color.go.opacity(0.2))
                LineMark(x: .value("Time", date(p)), y: .value(what.rawValue, p.avg), series: .value("Part", p.part))
                    .foregroundStyle(Color.go).lineStyle(StrokeStyle(lineWidth: 1.8, lineJoin: .round))
            }
            if let p = picked {
                RuleMark(x: .value("Time", date(p))).foregroundStyle(Color.soft).lineStyle(StrokeStyle(lineWidth: 1))
                PointMark(x: .value("Time", date(p)), y: .value(what.rawValue, p.avg)).foregroundStyle(Color.go)
            }
        }
        .chartXScale(domain: start...end)
        .chartYScale(domain: range)
        .chartXSelection(value: $touched)
        .chartYAxis { AxisMarks(position: .leading) { AxisGridLine(); AxisValueLabel(format: FloatingPointFormatStyle<Double>().precision(.fractionLength(what == .volts ? 1 : 0))) } }
        .chartXAxis {
            switch days {
            case 1: AxisMarks(values: .stride(by: .hour, count: 6)) { AxisGridLine(); AxisValueLabel(format: .dateTime.hour()) }
            case 7: AxisMarks(values: .stride(by: .day)) { AxisGridLine(); AxisValueLabel(format: .dateTime.weekday()) }
            default: AxisMarks(values: .stride(by: .day, count: days == 30 ? 7 : 18)) { AxisGridLine(); AxisValueLabel(format: .dateTime.day().month()) }
            }
        }
        .frame(height: 220)
        .accessibilityLabel("\(what.rawValue) over time")
    }

    private func figure(_ name: String, _ v: Double) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(name).font(.footnote).foregroundStyle(Color.soft)
            Text(text(v)).font(.headline).monospacedDigit()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
