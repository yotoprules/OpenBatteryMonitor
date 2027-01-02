// GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
import SwiftUI

struct SettingsScreen: View {
    @EnvironmentObject private var m: Monitor
    @AppStorage("fahrenheit") private var fahrenheit = false
    @State private var asking = false

    var body: some View {
        Page(title: "Settings") {
            Card { Toggle("Temperature in Fahrenheit", isOn: $fahrenheit) }
            if let s = m.saved, !m.demo {
                Card {
                    Text("Monitor").font(.headline)
                    Text(s.name + (m.firmware.isEmpty ? "" : ", firmware " + m.firmware))
                    Button("Remove this monitor", role: .destructive) { asking = true }.buttonStyle(.bordered).foregroundStyle(Color.bad)
                }
                .confirmationDialog("Remove this monitor?", isPresented: $asking, titleVisibility: .visible) {
                    Button("Remove", role: .destructive) { m.remove() }
                } message: {
                    Text("This deletes the history saved on this iPhone. The monitor keeps its own.")
                }
            }
            Card {
                Text("Diagnostic log").font(.headline)
                Text("What this app and the monitor said to each other. Send it if something doesn't work.").foregroundStyle(Color.soft)
                ShareLink("Share the log", item: m.logText).buttonStyle(.bordered)
            }
            Card {
                Text("About").font(.headline)
                Text("OpenBatteryMonitor for iPhone, trial \(Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "").")
                Text("It has no account, ads or trackers, and doesn't use the internet. Readings stay on this iPhone. It is not made or supported by Ancel.").foregroundStyle(Color.soft)
                Text("Free software under the GNU General Public License version 3, with an added credit term. It comes with no warranty.").foregroundStyle(Color.soft)
                Link("Source code and licence", destination: URL(string: "https://github.com/yotoprules/OpenBatteryMonitor")!).foregroundStyle(Color.go)
            }
        }
    }
}
