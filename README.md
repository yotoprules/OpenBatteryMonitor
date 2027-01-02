# <img src="docs/images/icon.svg" width="40" alt=""> OpenBatteryMonitor

An open source Android app for the Ancel BM300 Pro (BM7), the small Bluetooth monitor that sits on a car battery. It shows how the battery is doing and warns you when it runs low, without an account, ads or trackers.

[**Download for Android**](https://github.com/yotoprules/OpenBatteryMonitor/releases/latest)

![Three screens of the app: the battery's charge, voltage and temperature, a week of voltage history, and trips with a map](docs/images/overview.png)

OpenBatteryMonitor is not made or supported by Ancel. It has been used with one BM300 Pro, on firmware 2.2. The BM200, BM6 and BM2 should work too, but nobody has tried them yet. On your phone it is called **OpenBM**, so that the name fits on the home screen.

## What it does

- Shows voltage, charge and temperature live, for 6, 12 and 24 V batteries
- Downloads the history that the monitor keeps by itself, up to 72 days, even if your phone was away
- Shows how the battery coped each time you started the engine
- Tests the alternator in three guided steps, including diode ripple
- Warns you about low or high voltage, low charge, heat, cold and weak engine starts, at limits you choose
- Lists your trips with times, fuel costs, tolls, parking and notes, for business or personal use
- Records routes and where you parked, if you let it use your location
- Keeps map areas for offline use
- Exports history and trips as CSV, and routes as GPX
- Sets the battery type, or your own voltage table for lead-acid and lithium
- Watches several batteries
- Checks the battery every so often while it is closed, to go easy on your phone's battery
- Can pause while your phone is on a Wi-Fi you choose, such as the one at home
- Can keep the screen on while it is open
- Has a light and a dark theme, km or miles, and Celsius or Fahrenheit
- Has a demo, so you can look around without a monitor

## Screenshots

| Engine start | A trip | Find your car |
|---|---|---|
| <img src="docs/images/cranking.png" width="260" alt="Result of an engine start: 10.21 V, 0.86 seconds, and a chart of the voltage"> | <img src="docs/images/trip.png" width="260" alt="A trip on a map, with its time, distance, fuel cost and average voltage"> | <img src="docs/images/find-car.png" width="260" alt="The parking spot on a map, with a button that leads you there"> |

| Battery and alarms | Several batteries | Dark theme |
|---|---|---|
| <img src="docs/images/battery-settings.png" width="260" alt="Voltage, use and type of a battery, and the limits for its alarms"> | <img src="docs/images/all-batteries.png" width="260" alt="A car and a lorry battery side by side"> | <img src="docs/images/dark.png" width="260" alt="The battery screen in the dark theme"> |

The pictures show version 1.4.1 with its built-in demo. The batteries, trips and places are made up. Maps by [OpenFreeMap](https://openfreemap.org), © [OpenMapTiles](https://www.openmaptiles.org/), data from [OpenStreetMap](https://www.openstreetmap.org/copyright).

## Setup guide

You need one of the [supported monitors](#supported-monitors), and a phone or tablet with Android 6 or newer and Bluetooth.

### 1. Fit the monitor

Connect it to the battery as its own manual says.

### 2. Install OpenBM

Get the `.apk` file from the [newest release](https://github.com/yotoprules/OpenBatteryMonitor/releases/latest) and open it on your phone. Allow your browser or file manager to install apps when it asks.

OpenBM doesn't update itself. To update, install a newer release over it. Your batteries and records stay.

### 3. Add your battery

1. Close the Ancel app on every phone. The monitor can only talk to one app at a time, and goes silent for the others.
2. Stay near the battery, open OpenBM, choose **Find my monitor** and allow Bluetooth.
3. Pick your monitor. The code on its case matches the address on the screen. If it isn't listed, scan the barcode on the case or type the code.
4. Choose the battery's voltage. The battery type can stay as it is set in the monitor. Then choose **Save**.

### 4. Choose what it may do

- **Alarms**: allow notifications, and set the limits with the pencil at the top of the battery screen.
- **Routes and parking**: turn on **Record routes and parking** in the settings. It is off until you do.
- **Checks while the app is closed**: every 5 minutes, unless you choose another time from 1 to 60 minutes in the settings, or **Always stay connected**. For checks that are on time while your phone sleeps, exempt OpenBM under **Battery optimisation**.
- **Pause at home**: while your phone is on your home Wi-Fi, turn on its switch under **Pause on favourite Wi-Fi** in the settings. With the app closed, OpenBM then does nothing until you leave that Wi-Fi or open the app. It can't warn you during that time. Android only tells apps the name of a Wi-Fi while location is allowed and on.
- **If your phone keeps stopping it**: exempt OpenBM under **Battery optimisation** in the settings.

To use the Ancel app again, choose **Release the connection** on the battery screen first.

## Supported monitors

| Monitor | What works | Tried on a real one |
|---|---|---|
| Ancel BM300 Pro, BM7 | Everything | Yes |
| Ancel BM200, QuickLynks BM6, Sealey BT2020 | Everything, for 12 V batteries only | Not yet |
| QuickLynks BM2 | Voltage, charge and voltage history. No temperature, engine starts or battery type | Not yet |

Ancel's jump starters, such as the BS400, are left out on purpose, because one of their commands starts an engine. For the BM3 no description of how it talks was found. More is in [docs/other-monitors.md](docs/other-monitors.md). If you have one of the untried monitors, please [say how it goes](https://github.com/yotoprules/OpenBatteryMonitor/issues).

## What has been tested

This is about the BM300 Pro. Tried on a real one on 28 and 29 December 2026. "Ancel app" means that the command was read from version 1.1.12 of the official app. No code was taken from it.

| Part | Basis |
|---|---|
| Live readings, 72-day history, engine starts and their times, trip starts and stops | Seen working on the real monitor |
| Setting the monitor's clock | Ancel app |
| Battery type and custom voltage table | Ancel app, not yet tried |
| Charging test with ripple | Ancel app, not yet tried. Falls back to live readings |
| Power-cut markers in the history | Ancel app, not yet seen |

Android 6 and 7 came with version 1.7. They were only tried in an emulator, which has no Bluetooth, so nobody has connected a monitor with them yet.

## Good to know

- Bluetooth only reaches a few metres to a few rooms. Live readings and alarms need your phone near the battery. The history catches up when you come back.
- With the app closed, an alarm can come as late as the time between two checks, or a little more. A recorded route can miss its first minutes. More is in [docs/background.md](docs/background.md).
- On Android 6, checks can be about 9 minutes apart while your phone sleeps, even if OpenBM is exempt from battery optimisation.
- OpenBM can't update the monitor's firmware, because a failed update could ruin it. It also never sends the command that locks or unlocks a monitor.
- It sets the BM300 Pro's clock each time it connects.
- The battery type is saved in the monitor. The Ancel app sets its own choice again whenever it connects.
- The monitor doesn't run engine start and charging tests on 6 V batteries.
- The monitor spots trips by voltage, so a mains charger can show up as one.
- If the map stays empty while other apps are online, your phone may be blocking OpenBM. Its button **Open data settings** leads to the right page.

## Privacy

There is no account, and the app has no ads, trackers or server of its own. Readings, routes and notes are stored on your phone.

Only the map uses the internet. It loads from OpenFreeMap, which can tell which area you look at, but gets no battery readings, routes or names. You can turn this off with **Load maps from the internet** in the settings.

If your phone's own backup is on, Android may include the app's data in it.

| Permission | What it is for |
|---|---|
| Bluetooth | Talking to the monitor. Before Android 12, this comes under Location |
| Location | Routes and parking, and the name of your Wi-Fi, only if you turn those on |
| Camera | Scanning the barcode on the monitor |
| Notifications | Alarms and battery updates |
| Internet | The map |
| Wi-Fi and network state | Pausing on a Wi-Fi you choose |
| Vibration | Alarms, on Android 6 and 7 only |

It also keeps the phone awake for the few seconds that a check takes.

## Reporting a problem

[Open an issue](https://github.com/yotoprules/OpenBatteryMonitor/issues) and say what you did, what happened, your phone, its Android version and the monitor's firmware version, which is on the battery screen. **Save diagnostic log** in the settings helps a lot. The log includes your monitor's Bluetooth address, so remove that before you post it.

## Building

On Ubuntu, install the packages listed at the top of `build.sh`, then run `./build.sh`. The app appears as `build/OpenBM.apk`. You can also open the folder in Android Studio, but its Gradle files haven't been tried.

An app you build yourself has another signature, so Android only installs it after you remove the published one, which also deletes its records. `build.sh` makes a signing key when there is none. Keep `openbm.keystore` and `openbm.keystore.pass` private.

Run the tests with `tests/run.sh` for the protocol, and `tests/screens.sh` for the real screens on a simulated Android 14 and the background checks on 7 and 14. The second one also saves pictures of them, and lists what it needs at the top.

The screens are native Android views in Java. The only library is ZXing, for barcodes. These are in `app/src/main/java/org/openbm/monitor`:

| File | |
|---|---|
| `Proto`, `Session`, `AlarmEngine` | the protocol and logic, in plain Java |
| `Probe`, `SessionBm2` | telling the kinds of monitor apart, and the BM2's own protocol |
| `Link` | one Bluetooth connection |
| `MonitorService` | scanning, monitoring in the background, alarms and location |
| `Store` | saved records, in SQLite |
| `MainActivity`, `*Screen` | the window, and one class for each screen |
| `Ui`, `*View`, `Flow` | colours, shared parts and drawings |
| `Data`, `PhoneData`, `DemoData` | what the screens ask for, answered by the phone or the demo |
| `MapServer` | the only class that uses the internet |
| `Roots` | lets Android 6 and 7 trust the map server's certificate |
| `Maps`, `MapTile`, `MapBox` | the map |
| `ScanActivity`, `CodeReader` | barcode scanning |

More is in [docs/protocol.md](docs/protocol.md), about how the monitor talks, [docs/other-monitors.md](docs/other-monitors.md), [docs/background.md](docs/background.md), and [docs/map.md](docs/map.md), about the map's source and its limits.

### Releasing a version

1. Build it with the signing key, and put the APK and its notes in `releases/` as `OpenBM-<version>.apk` and `.md`.
2. Install and try that APK.
3. Open [Actions, Release](https://github.com/yotoprules/OpenBatteryMonitor/actions/workflows/release.yml), choose **Run workflow** and type the version.

GitHub then builds the app from this source, checks that the result holds the same as the tested APK and that the APK has the usual signature, and publishes that APK. The signing key is not on GitHub. A push only builds and tests.

## Credits

The protocol was worked out with the help of what these projects published: [bm7-battery-monitor](https://github.com/slydiman/bm7-battery-monitor), [bmgateway](https://github.com/marcomc/bmgateway), [bm6-ble-protocol](https://github.com/antonkostryukov/bm6-ble-protocol), [bm6-pro](https://github.com/ilVolpi/bm6-pro), [zm6-battery-monitor](https://github.com/caduaraxa/zm6-battery-monitor), [vehicle-ble-monitor](https://github.com/thatchmanai/vehicle-ble-monitor), [batmon-ha](https://github.com/fl4p/batmon-ha), [bm2-battery-monitor](https://github.com/KrystianD/bm2-battery-monitor) and [haxrob's BM2 notes](https://haxrob.net/bm2/bm2-reversing-the-ble-protocol-of-the-bm2-battery-monitor/). No code was copied from them.

## Licence

[GNU General Public License version 3](LICENSE), with an [added term](ADDITIONAL-TERMS.md): anything you build from OpenBatteryMonitor must credit it. [Third-party material](THIRD-PARTY.md) has its own licence. Ancel is a trademark of its owner.
