# OpenBatteryMonitor

Installs as "OpenBM", so that the name fits on the home screen.

An unofficial Android app for the Ancel BM300 Pro (BM7) battery monitor. Android 8 or newer.
No account, no ads and no trackers. Only the map uses the internet.

## Download

[OpenBM-1.4.1.apk](releases/OpenBM-1.4.1.apk)

## Status

Tried on one real BM300 Pro (firmware 2.2) on 28 December 2026. "Ancel app" means the command was read
from version 1.1.12 of the official app; no code was taken from it.

| Part | Basis |
| --- | --- |
| Live readings, 72-day history, cranking results and their times, trip starts and stops | Seen working on the real monitor |
| Setting the monitor's clock (09) | Ancel app |
| Battery type and custom table (08) | Ancel app, not yet tried |
| Charging test with ripple (04) | Ancel app, not yet tried; falls back to live readings |
| Power-cut markers in the history | Ancel app, not yet seen |

## Protocol notes for the BM300 Pro

- History: `D15505 start(3) end(3)`, newest first. The trailer `FFFEFE` carries no length and the last
  packet is not padded, unlike the BM6. Readings fall on odd minutes.
- History flags, low digit: 8 below zero, 4 stop (next word: driving counters), 2 start, 1 power cut
  (next word: Unix time).
- Cranking: `D15503 status volts(2) ms(2) unixtime(4) FFFFFE samples FFFEFE`. The BM6 has an age here instead.
- Clock: `D15509 unixtime(4)`, sent on every connection.
- Battery type: `D15508 VK`, V = 1/2/3 for 6/12/24 V. K: 1 lead, EFB or gel, 2 AGM, 3 custom smart, 4 custom by
  voltage, 5 lithium, 6 and 7 custom lithium; add 7 for energy storage. Custom kinds send a table in two frames.
- Charging test: `D1550401`, `02`, `03`; reply `D1550403 status idle(2) revving(2) ripple mV(2)`,
  status 1 good, 2 high, 3 low.

Command 02 (lock/unlock) is never sent. Firmware updates are not supported.

## Layout

- `Proto.java`, `Session.java`, `AlarmEngine.java`: protocol and logic, plain Java
- `Link.java`: one Bluetooth connection
- `MonitorService.java`: scanning, background monitoring, alarms, GPS
- `Store.java`: SQLite storage
- `ScanActivity.java`, `CodeReader.java`: barcode scanning, using ZXing
- `MainActivity.java`: the window, tabs, permissions and files; `*Screen.java`: one class for each screen
- `Ui.java`: colours and shared parts; `BatteryView`, `ChartView`, `BarsView`, `StripeView`, `Flow`: drawn or laid out by hand
- `MapServer.java`: the only class that uses the internet; `Maps.java`, `MapTile.java`: drawing; `MapView.java`, `MapBox.java`: the view
- `Data.java`: what the screens ask for, answered by `PhoneData.java` or, in the demo, `DemoData.java`

Since 1.3 the screens are native Android views in Java, with no web view and no libraries besides ZXing. Settings and
records keep the form they had in 1.2.

## Map

Vector squares from OpenFreeMap (https://openfreemap.org/tos/): no key; needs its own User-Agent and the credit line on the map;
offline saving is allowed up to 3,000 squares and 50 MB at a time, four requests at once. The app stays inside that.
For a version without internet, replace `MapServer` and take INTERNET out of the manifest.
`tools/offline-map` holds a tried script that makes a small regional PMTiles file, and an untried reader for it.

## Build

- `./build.sh` on Ubuntu; the packages it needs are listed at the top of the script
- or open the folder in Android Studio (Gradle files are included but have not been tried)

`openbm.keystore` signs the app and `openbm.keystore.pass` holds its password. Neither is in this repository; `build.sh` makes
new ones when they are missing. Updates only install over the app when signed with the same key, so uninstall the released app
before trying your own build.

Tests: `tests/run.sh` (protocol) and `tests/screens.sh` (the real screens, on simulated Android 14, with pictures).

## Releases

The `Release` workflow publishes a tested build. It only does so when someone with write access starts it:

1. Install and try `releases/OpenBM-<version>.apk`.
2. Open [Actions, Release](https://github.com/yotoprules/OpenBatteryMonitor/actions/workflows/release.yml), press **Run workflow**, and type the version that was tested.

GitHub then builds the app from this source, checks that the result holds exactly the same as the tested APK and that the APK has
the usual signature, and publishes that same APK. The signing key is not needed there and is not on GitHub. A push only builds and tests.

For a new version: build it with the signing key, and put the APK and its notes in `releases/` as `OpenBM-<version>.apk` and `.md`.

## Licence

[GNU GPL version 3](LICENSE), with an [additional term](ADDITIONAL-TERMS.md): keep the credit to this repository.
[Third-party material](THIRD-PARTY.md) has its own licence.

## Credits

Protocol facts come from slydiman/bm7-battery-monitor, marcomc/bmgateway, antonkostryukov/bm6-ble-protocol,
ilVolpi/bm6-pro and caduaraxa/zm6-battery-monitor. No code was copied from them or from the Ancel app.
Barcode reading uses ZXing core (Apache License 2.0).
