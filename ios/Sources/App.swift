// GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
import SwiftUI

@main struct OpenBMApp: App {
    @StateObject private var m = Monitor()
    @Environment(\.scenePhase) private var phase
    // "-tab 1" opens another tab, for the pictures taken by build.sh
    @State private var tab = UserDefaults.standard.integer(forKey: "tab")

    var body: some Scene {
        WindowGroup {
            TabView(selection: $tab) {
                BatteryScreen().tabItem { Label("Battery", systemImage: "minus.plus.batteryblock") }.tag(0)
                HistoryScreen().tabItem { Label("History", systemImage: "chart.xyaxis.line") }.tag(1)
                SettingsScreen().tabItem { Label("Settings", systemImage: "slider.horizontal.3") }.tag(2)
            }
            .tint(.go)
            .environmentObject(m)
            .onChange(of: phase, initial: true) { _, p in
                if p == .active { m.appeared() } else if p == .background { m.left() }
            }
            .onChange(of: m.syncing) { _, on in UIApplication.shared.isIdleTimerDisabled = on }
        }
    }
}

/// The Android app's colours.
extension Color {
    static func pair(_ light: UInt32, _ dark: UInt32) -> Color {
        func c(_ x: UInt32) -> UIColor {
            UIColor(red: CGFloat(x >> 16 & 255) / 255, green: CGFloat(x >> 8 & 255) / 255, blue: CGFloat(x & 255) / 255, alpha: 1)
        }
        return Color(UIColor { $0.userInterfaceStyle == .dark ? c(dark) : c(light) })
    }

    static let page = pair(0xedf1f7, 0x0d131c), card = pair(0xffffff, 0x172130), ink = pair(0x0e2749, 0xe8eef7)
    static let soft = pair(0x53617a, 0x9dabc0), rule = pair(0xd9e0ea, 0x2a374a), go = pair(0x0a7f48, 0x3bd089), onGo = pair(0xffffff, 0x06231a)
    static let warn = pair(0xa35c00, 0xf0a63c), bad = pair(0xc62f2f, 0xff7d72), chg = pair(0x1b66d6, 0x6aa8ff)
    static let shell = pair(0xcad5e4, 0x2a384d), inside = pair(0xf7f9fc, 0x141c28), post = pair(0xb5c1d3, 0x44546d)
}

struct Card<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 10) { content }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(16)
            .background(Color.card, in: RoundedRectangle(cornerRadius: 14))
    }
}

/// The one main button of a screen.
struct MainButton: View {
    let title: String, act: () -> Void
    init(_ title: String, act: @escaping () -> Void) { self.title = title; self.act = act }
    var body: some View {
        Button(action: act) { Text(title).fontWeight(.medium).foregroundStyle(Color.onGo) }.buttonStyle(.borderedProminent)
    }
}

/// A scrolling page of cards.
struct Page<Content: View>: View {
    let title: String
    @ViewBuilder var content: Content
    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) { content }.padding(16)
            }
            .background(Color.page)
            .foregroundStyle(Color.ink)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

func volts(_ v: Double) -> String { String(format: "%.2f", v) }

/// The monitor always sends Celsius.
func degrees(_ c: Int, _ fahrenheit: Bool) -> Double { fahrenheit ? Double(c) * 1.8 + 32 : Double(c) }
