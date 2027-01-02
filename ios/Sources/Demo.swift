// GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
import Foundation

/// A made-up car, to look around without a monitor.
enum Demo {
    static func live(_ i: Int) -> Proto.Live {
        Proto.Live(volts: 12.89 + Double((i * 7) % 5 - 2) / 200, soc: 98, temp: 10, status: 0)
    }

    static func history(_ now: Int) -> [Proto.Rec] {
        var out: [Proto.Rec] = []
        var cal = Calendar.current
        cal.timeZone = .current
        var t = Proto.oddMinute(now) - (Proto.maxRecords - 1) * Proto.slot, was = false, since = 0
        while t <= now {
            let d = Date(timeIntervalSince1970: Double(t) / 1000), c = cal.dateComponents([.hour, .minute], from: d)
            let m = c.hour! * 60 + c.minute!, day = t / 86_400_000
            let morning = 480 + day * 37 % 50, evening = 1020 + day * 53 % 90
            let on = (morning..<morning + 18 + day % 17).contains(m) || (evening..<evening + 20 + day % 13).contains(m)
            since = on == was ? since + 1 : 0
            let v = on ? 1425 - day % 4 * 4 : 1286 + max(0, 20 - since) + day % 3
            let warm = 7 + 5 * sin(Double(m - 540) / 1440 * 2 * .pi) + 3 * sin(Double(day) / 9) + (on ? 4 : 0)
            out.append(Proto.Rec(time: t, cv: v, soc: on ? 100 : max(93, 99 - since / 90), temp: Int(warm.rounded()),
                                 event: on && !was ? .start : was && !on ? .stop : .none))
            was = on
            t += Proto.slot
        }
        return out
    }
}
