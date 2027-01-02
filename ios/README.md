# OpenBatteryMonitor for iPhone: trial

A small first version, to find out how well an iPhone gets along with the Ancel BM300 Pro. It shows the live charge, voltage and temperature, and downloads the monitor's 72-day history. Nothing else from the Android app is in it yet: no alarms, engine start or charging tests, trips, map or checks in the background.

It has passed its tests on a Mac and its screens have been looked at on a simulated iPhone XS with iOS 18. **Nobody has tried it with a real monitor yet.**

It needs iOS 17 or newer and only knows the BM300 Pro (BM7). It is connected only while it is on screen, and doesn't use the internet.

## Installing it from Windows

Apple only lets an iPhone run apps signed for it, so there is nothing like opening an APK. With a free Apple account, an app installed this way runs for 7 days and then has to be installed again. Its records stay if you install over it without deleting it.

1. Install the versions of iTunes and iCloud from Apple's website. [Sideloadly](https://sideloadly.io) doesn't work with the ones from the Microsoft Store. Then install Sideloadly.
2. Plug in the iPhone, open iTunes, and tap **Trust** on the iPhone.
3. Open Sideloadly, drag in `OpenBM-iPhone-0.1.ipa` (or your own `build/ios/OpenBM.ipa`), enter your Apple account and choose **Start**. Sideloadly is made by someone else, not by Apple or this project, and it asks for that account's password. A separate Apple account for this keeps your main one out of it.
4. On the iPhone, open **Settings, General, VPN & Device Management**, tap your account and trust it.
5. Turn on **Settings, Privacy & Security, Developer Mode**. The iPhone restarts.

## First try

1. Close OpenBM and the Ancel app on every other phone. The monitor only talks to one phone at a time, and goes silent for the others.
2. Stay near the battery, open OpenBM, choose **Find my monitor** and allow Bluetooth.
3. Pick the monitor. iPhones don't show apps its address, so go by the name and the strongest signal.

If something doesn't work, **Share the log** in the settings shows what was said. It doesn't hold the monitor's address.

## Building

On a Mac with Xcode 16 or newer, run `ios/build.sh ipa`. `ios/build.sh test` runs the protocol tests, and `ios/build.sh shots` takes pictures of the demo on a simulated iPhone XS. There is no Xcode project. GitHub does all three for each change, see [the workflow](../.github/workflows/ios.yml).

| File | |
|---|---|
| `Proto`, `Session` | the protocol, carried over from the Java files of the same name |
| `Store` | saved history, in SQLite |
| `Monitor` | Bluetooth, and what the screens show |
| `*Screen`, `App` | the screens, in SwiftUI |
| `Demo` | made-up data |

Until the first reading arrives, the app only asks for a reading, so a device that isn't a BM300 Pro is sent nothing else. After that it asks for the version and the history and sets the clock, as the Android app does.
